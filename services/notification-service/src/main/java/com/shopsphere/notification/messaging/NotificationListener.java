package com.shopsphere.notification.messaging;

import com.shopsphere.notification.config.NotificationProperties;
import com.shopsphere.notification.config.RabbitTopology;
import com.shopsphere.notification.service.NotificationProcessor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

/**
 * Consumes notification.events. A failure is rejected (RabbitMQ parks it in the retry queue for retry-delay); after
 * max-retries, or straight away for unreadable messages, it is moved to the dead-letter queue and logged as FAILED.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationListener {

    public static final String FAILURE_HEADER = "x-failure-reason";

    private final NotificationProcessor processor;
    private final RabbitTemplate rabbitTemplate;
    private final ObjectMapper objectMapper;
    private final NotificationProperties properties;

    @RabbitListener(queues = RabbitTopology.EVENTS_QUEUE)
    public void onEvent(Message message) {
        EventEnvelope event;
        try {
            event = objectMapper.readValue(message.getBody(), EventEnvelope.class);
            if (event.eventId() == null || event.eventType() == null) {
                throw new IllegalArgumentException("eventId and eventType are required");
            }
        } catch (JacksonException | IllegalArgumentException ex) {
            log.error("Unreadable message {} moved to the dead-letter queue: {}",
                    message.getMessageProperties().getMessageId(), ex.getMessage());
            deadLetter(message, "Unreadable event: " + ex.getMessage());
            return;
        }

        int attempt = previousFailures(message) + 1;
        try {
            processor.process(event, attempt);
        } catch (RuntimeException ex) {
            if (attempt > properties.maxRetries()) {
                log.error("{} {} failed {} times, moved to the dead-letter queue: {}",
                        event.eventType(), event.eventId(), attempt, ex.getMessage());
                deadLetter(message, ex.getMessage());
                processor.recordFailure(event, ex.getMessage(), attempt);
                return;
            }
            log.warn("{} {} failed (attempt {}), retrying in {}: {}",
                    event.eventType(), event.eventId(), attempt, properties.retryDelay(), ex.getMessage());
            throw new AmqpRejectAndDontRequeueException("Retry later", ex);
        }
    }

    /** How often this message was already rejected by our queue, from RabbitMQ's x-death header. */
    static int previousFailures(Message message) {
        List<Map<String, ?>> deaths = message.getMessageProperties().getXDeathHeader();
        if (deaths == null) {
            return 0;
        }
        return deaths.stream()
                .filter(death -> RabbitTopology.EVENTS_QUEUE.equals(death.get("queue")) && "rejected".equals(death.get("reason")))
                .mapToInt(death -> death.get("count") instanceof Number count ? count.intValue() : 0)
                .sum();
    }

    private void deadLetter(Message message, String reason) {
        Message copy = MessageBuilder.fromMessage(message).setHeader(FAILURE_HEADER, reason).build();
        rabbitTemplate.send("", RabbitTopology.DEAD_LETTER_QUEUE, copy);
    }
}
