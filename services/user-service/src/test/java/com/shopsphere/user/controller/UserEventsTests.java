package com.shopsphere.user.controller;

import com.shopsphere.user.outbox.OutboxEvent;
import com.shopsphere.user.outbox.OutboxRepository;
import com.shopsphere.user.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Registering writes a UserRegistered event to the outbox in the same transaction; a rejected registration writes none. */
class UserEventsTests extends ApiTestSupport {

    @Autowired
    private OutboxRepository outboxRepository;

    @Test
    void registrationRecordsUserRegisteredOnce() throws Exception {
        String email = "events-" + System.nanoTime() + "@example.com";
        register(email).andExpect(status().isCreated());
        register(email).andExpect(status().isConflict());

        List<OutboxEvent> events = outboxRepository.findAll().stream()
                .filter(e -> e.getPayload().contains(email))
                .toList();
        assertEquals(1, events.size());
        OutboxEvent event = events.getFirst();
        assertEquals("UserRegistered", event.getEventType());
        assertEquals("user.registered", event.getRoutingKey());
        assertTrue(event.getPayload().contains("\"firstName\""));
        assertTrue(event.getPayload().contains("\"source\":\"user-service\""));
        assertNull(event.getPublishedAt());
    }
}
