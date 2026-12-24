package com.shopsphere.payment.controller;

import com.shopsphere.payment.exception.ConflictException;
import com.shopsphere.payment.outbox.OutboxEvent;
import com.shopsphere.payment.outbox.OutboxRepository;
import com.shopsphere.payment.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Payment outcomes are written to the outbox together with the payment change. */
class PaymentEventsTests extends ApiTestSupport {

    @Autowired
    private OutboxRepository outboxRepository;

    @Test
    void succeededAndRefundedPaymentsRecordEventsWithTheCustomersEmail() throws Exception {
        String id = read(pay("u1", "k1", givenOrder("u1", "PENDING"), GOOD_CARD), "$.id");
        postJson("/api/admin/payments/" + id + "/refund", adminToken(), "{\"reason\":\"Damaged\"}").andExpect(status().isOk());

        List<OutboxEvent> events = outboxRepository.findByAggregateIdOrderByCreatedAt(id);
        assertEquals(List.of("PaymentSucceeded", "PaymentRefunded"), events.stream().map(OutboxEvent::getEventType).toList());
        assertTrue(events.getFirst().getPayload().contains("\"email\":\"u1@example.com\""));
        assertTrue(events.getFirst().getPayload().contains("\"cardLast4\":\"4242\""));
        assertTrue(events.get(1).getPayload().contains("\"refundReason\":\"Damaged\""));
    }

    @Test
    void declinedPaymentRecordsPaymentFailed() throws Exception {
        String id = read(pay("u1", "k1", givenOrder("u1", "PENDING"), DECLINED_CARD), "$.id");
        List<OutboxEvent> events = outboxRepository.findByAggregateIdOrderByCreatedAt(id);
        assertEquals(List.of("PaymentFailed"), events.stream().map(OutboxEvent::getEventType).toList());
        assertTrue(events.getFirst().getPayload().contains("\"failureReason\":\"Card declined\""));
    }

    @Test
    void automaticRefundRecordsBothEvents() throws Exception {
        UUID orderId = givenOrder("u1", "PENDING");
        doThrow(new ConflictException("expired")).when(orderClient).paymentSucceeded(eq(orderId), any());
        String id = read(pay("u1", "k1", orderId, GOOD_CARD), "$.id");
        assertEquals(List.of("PaymentSucceeded", "PaymentRefunded"), outboxRepository.findByAggregateIdOrderByCreatedAt(id)
                .stream().map(OutboxEvent::getEventType).toList());
    }

    @Test
    void rejectedRequestsRecordNothing() throws Exception {
        pay("u1", "k1", givenOrder("u2", "PENDING"), GOOD_CARD).andExpect(status().isNotFound());
        pay("u1", "k2", givenOrder("u1", "PENDING"), "4242424242424241").andExpect(status().isBadRequest());
        assertEquals(0, outboxRepository.count());
    }
}
