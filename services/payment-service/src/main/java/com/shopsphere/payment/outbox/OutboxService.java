package com.shopsphere.payment.outbox;

import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Records a domain event in the outbox inside the caller's transaction (MANDATORY), so the event exists if and only if
 * the change commits. The current trace context is saved too, so the consumer joins the same trace.
 */
@Service
@RequiredArgsConstructor
public class OutboxService {

    private final OutboxRepository outboxRepository;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<Tracer> tracer;
    private final ObjectProvider<Propagator> propagator;

    @Value("${spring.application.name}")
    private String source;

    @Transactional(propagation = Propagation.MANDATORY)
    public UUID record(String eventType, String routingKey, String aggregateId, String userId, String email,
                       Map<String, Object> data) {
        UUID eventId = UUID.randomUUID();
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", eventId);
        envelope.put("eventType", eventType);
        envelope.put("occurredAt", Instant.now());
        envelope.put("source", source);
        envelope.put("userId", userId);
        envelope.put("email", email);
        envelope.put("data", data);
        outboxRepository.save(new OutboxEvent(eventId, eventType, routingKey, aggregateId,
                objectMapper.writeValueAsString(envelope), currentTraceparent()));
        return eventId;
    }

    private String currentTraceparent() {
        Tracer t = tracer.getIfAvailable();
        Propagator p = propagator.getIfAvailable();
        if (t == null || p == null || t.currentTraceContext().context() == null) {
            return null;
        }
        TraceContext context = t.currentTraceContext().context();
        Map<String, String> carrier = new HashMap<>();
        p.inject(context, carrier, Map::put);
        return carrier.get("traceparent");
    }
}
