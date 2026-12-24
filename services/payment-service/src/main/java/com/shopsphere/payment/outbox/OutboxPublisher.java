package com.shopsphere.payment.outbox;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * Sends outbox events to the shopsphere.events exchange, oldest first, waiting for the broker's confirm before marking
 * each one published. If RabbitMQ is down the events simply wait; delivery is at least once (consumers dedupe by eventId).
 */
@Slf4j
@Component
public class OutboxPublisher {

    private static final int BATCH_SIZE = 50;
    private static final long CONFIRM_TIMEOUT_MS = 5000;
    private static final Duration KEEP_PUBLISHED = Duration.ofDays(7);

    private final OutboxRepository outboxRepository;
    private final RabbitTemplate rabbitTemplate;
    private final TransactionTemplate transaction;
    private final ObjectProvider<Tracer> tracer;
    private final ObjectProvider<Propagator> propagator;
    private final boolean enabled;
    private final String source;

    public OutboxPublisher(OutboxRepository outboxRepository, RabbitTemplate rabbitTemplate,
                           PlatformTransactionManager transactionManager, ObjectProvider<Tracer> tracer,
                           ObjectProvider<Propagator> propagator,
                           @Value("${outbox.publisher.enabled:true}") boolean enabled,
                           @Value("${spring.application.name}") String source) {
        this.outboxRepository = outboxRepository;
        this.rabbitTemplate = rabbitTemplate;
        this.transaction = new TransactionTemplate(transactionManager);
        this.tracer = tracer;
        this.propagator = propagator;
        this.enabled = enabled;
        this.source = source;
    }

    @Scheduled(fixedDelayString = "${outbox.publisher.interval-ms:1000}", initialDelayString = "${outbox.publisher.interval-ms:1000}")
    public void scheduledPublish() {
        if (enabled) {
            publishPending();
        }
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT5M")
    public void cleanUp() {
        if (enabled) {
            transaction.executeWithoutResult(status -> outboxRepository.deletePublishedBefore(Instant.now().minus(KEEP_PUBLISHED)));
        }
    }

    /** Publishes everything pending; returns how many events were sent. Stops at the first broker failure. */
    public int publishPending() {
        int total = 0;
        while (true) {
            Integer sent = transaction.execute(status -> publishBatch());
            total += Math.abs(sent == null ? 0 : sent);
            if (sent == null || sent < BATCH_SIZE) {
                return total;
            }
        }
    }

    /** Positive: all sent; negative: a send failed after that many successes. */
    private int publishBatch() {
        List<OutboxEvent> events = outboxRepository.findPendingForUpdate(Limit.of(BATCH_SIZE));
        int sent = 0;
        for (OutboxEvent event : events) {
            try {
                send(event);
                event.markPublished();
                sent++;
            } catch (AmqpException | IllegalStateException ex) {
                event.markFailed(ex.getMessage());
                log.warn("Could not publish {} {} (attempt {}), will retry: {}", event.getEventType(), event.getId(),
                        event.getAttempts(), ex.getMessage());
                return -sent;
            }
        }
        return sent;
    }

    private void send(OutboxEvent event) {
        MessageProperties properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        properties.setContentEncoding(StandardCharsets.UTF_8.name());
        properties.setMessageId(event.getId().toString());
        properties.setType(event.getEventType());
        properties.setAppId(source);
        properties.setTimestamp(Date.from(event.getCreatedAt()));
        properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        Message message = new Message(event.getPayload().getBytes(StandardCharsets.UTF_8), properties);

        Span span = continueTrace(event);
        try (Tracer.SpanInScope ignored = span == null ? null : tracer.getObject().withSpan(span)) {
            rabbitTemplate.invoke(operations -> {
                operations.send(OutboxConfig.EXCHANGE, event.getRoutingKey(), message);
                operations.waitForConfirmsOrDie(CONFIRM_TIMEOUT_MS);
                return null;
            });
        } finally {
            if (span != null) {
                span.end();
            }
        }
    }

    /** A span that is a child of the request that wrote the event, so the whole flow is one trace. */
    private Span continueTrace(OutboxEvent event) {
        Tracer t = tracer.getIfAvailable();
        Propagator p = propagator.getIfAvailable();
        if (t == null || p == null || event.getTraceparent() == null) {
            return null;
        }
        return p.extract(Map.of("traceparent", event.getTraceparent()), Map::get)
                .name("outbox publish " + event.getEventType())
                .kind(Span.Kind.PRODUCER)
                .start();
    }
}
