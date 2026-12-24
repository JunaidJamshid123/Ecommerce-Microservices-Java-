package com.shopsphere.payment.controller;

import com.shopsphere.payment.config.PaymentProperties;
import com.shopsphere.payment.exception.ConflictException;
import com.shopsphere.payment.exception.ServiceUnavailableException;
import com.shopsphere.payment.repository.PaymentRepository;
import com.shopsphere.payment.service.PaymentReconciliationScheduler;
import com.shopsphere.payment.service.PaymentSettlement;
import com.shopsphere.payment.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Paying, idempotency, declines, compensation, reconciliation, refunds and access rules. */
class PaymentApiTests extends ApiTestSupport {

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private PaymentSettlement settlement;

    @Autowired
    private PaymentProperties properties;

    @Test
    void successfulPaymentConfirmsTheOrder() throws Exception {
        UUID orderId = givenOrder("u1", "PENDING");

        ResultActions result = pay("u1", "k1", orderId, GOOD_CARD)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.amount").value(49.99))
                .andExpect(jsonPath("$.cardBrand").value("VISA"))
                .andExpect(jsonPath("$.cardLast4").value("4242"))
                .andExpect(jsonPath("$.providerReference").value(startsWith("ch_")))
                .andExpect(jsonPath("$.orderConfirmed").value(true))
                .andExpect(content().string(not(containsString(GOOD_CARD))));

        verify(orderClient).paymentSucceeded(orderId, UUID.fromString(read(result, "$.id")));
    }

    @Test
    void sameIdempotencyKeyReturnsTheSamePayment() throws Exception {
        UUID orderId = givenOrder("u1", "PENDING");
        String id = read(pay("u1", "k1", orderId, GOOD_CARD).andExpect(status().isCreated()), "$.id");

        pay("u1", "k1", orderId, GOOD_CARD).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
        verify(orderClient, times(1)).paymentSucceeded(any(), any());

        pay("u1", "k1", givenOrder("u1", "PENDING"), GOOD_CARD).andExpect(status().isConflict());
        pay("u1", "k2", orderId, GOOD_CARD).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("This order already has a payment in progress or completed."));
    }

    @Test
    void declinedCardFailsAndCanBeRetriedWithANewKey() throws Exception {
        UUID orderId = givenOrder("u1", "PENDING");

        pay("u1", "k1", orderId, DECLINED_CARD).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.failureReason").value("Card declined"));
        pay("u1", "k2", orderId, "4000000000009995").andExpect(jsonPath("$.failureReason").value("Insufficient funds"));
        verify(orderClient, never()).paymentSucceeded(any(), any());

        pay("u1", "k3", orderId, GOOD_CARD).andExpect(jsonPath("$.status").value("SUCCEEDED"));
    }

    @Test
    void rejectsInvalidRequests() throws Exception {
        UUID orderId = givenOrder("u1", "PENDING");
        pay("u1", null, orderId, GOOD_CARD).andExpect(status().isBadRequest());
        pay("u1", "k1", orderId, "4242424242424241").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Card number is not valid."));
        pay("u1", "k1", orderId, GOOD_CARD, 1, 2020).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Card has expired."));
        pay("u1", "k1", orderId, "42abc", 1, 2099).andExpect(status().isBadRequest());
        postJson("/api/payments", null, "{}").andExpect(status().isUnauthorized());
    }

    @Test
    void onlyTheOwnerCanPayAPendingOrder() throws Exception {
        pay("u1", "k1", givenOrder("u2", "PENDING"), GOOD_CARD).andExpect(status().isNotFound());
        pay("u1", "k2", givenOrder("u1", "CANCELLED"), GOOD_CARD).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Order is CANCELLED and cannot be paid."));
    }

    @Test
    void orderThatCannotBeConfirmedIsRefundedAutomatically() throws Exception {
        UUID orderId = givenOrder("u1", "PENDING");
        doThrow(new ConflictException("This order has expired and can no longer be paid."))
                .when(orderClient).paymentSucceeded(eq(orderId), any());

        pay("u1", "k1", orderId, GOOD_CARD).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("REFUNDED"))
                .andExpect(jsonPath("$.refundReason").value("Automatic refund: This order has expired and can no longer be paid."))
                .andExpect(jsonPath("$.refundedBy").value("system"));
    }

    @Test
    void orderServiceOutageIsReconciledLater() throws Exception {
        UUID orderId = givenOrder("u1", "PENDING");
        doThrow(new ServiceUnavailableException("down", null)).when(orderClient).paymentSucceeded(eq(orderId), any());

        String id = read(pay("u1", "k1", orderId, GOOD_CARD)
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.orderConfirmed").value(false)), "$.id");

        doNothing().when(orderClient).paymentSucceeded(eq(orderId), any());
        new PaymentReconciliationScheduler(paymentRepository, settlement, properties).reconcile();
        mockMvc.perform(bearer(get("/api/payments/" + id), customerToken("u1")))
                .andExpect(jsonPath("$.orderConfirmed").value(true));
    }

    @Test
    void stuckProcessingPaymentsFail() throws Exception {
        UUID orderId = givenOrder("u1", "PENDING");
        String id = read(pay("u1", "k1", orderId, GOOD_CARD), "$.id");
        jdbcTemplate.update("UPDATE payments SET status = 'PROCESSING', created_at = now() - interval '1 hour' WHERE id = ?::uuid", id);

        new PaymentReconciliationScheduler(paymentRepository, settlement, properties).reconcile();
        mockMvc.perform(bearer(get("/api/payments/" + id), customerToken("u1")))
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.failureReason").value("Payment timed out"));
    }

    @Test
    void adminRefundsOnlySucceededPaymentsOfUnshippedOrders() throws Exception {
        UUID orderId = givenOrder("u1", "PENDING");
        String id = read(pay("u1", "k1", orderId, GOOD_CARD), "$.id");
        String failed = read(pay("u1", "k2", givenOrder("u1", "PENDING"), DECLINED_CARD), "$.id");

        refund(id, customerToken("u1")).andExpect(status().isForbidden());
        refund(failed, adminToken()).andExpect(status().isConflict());

        refund(id, adminToken()).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"))
                .andExpect(jsonPath("$.refundReason").value("Damaged in transit"));
        refund(id, adminToken()).andExpect(status().isOk());
        verify(orderClient, times(1)).refund(orderId, UUID.fromString(id), "Damaged in transit");

        UUID shipped = givenOrder("u1", "PENDING");
        String shippedPayment = read(pay("u1", "k3", shipped, GOOD_CARD), "$.id");
        doThrow(new ConflictException("Only paid orders that have not shipped can be refunded; this order is SHIPPED."))
                .when(orderClient).refund(eq(shipped), any(), anyString());
        refund(shippedPayment, adminToken()).andExpect(status().isConflict());
        mockMvc.perform(bearer(get("/api/admin/payments/" + shippedPayment), adminToken()))
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
    }

    @Test
    void customersSeeOnlyTheirOwnPaymentsAndAdminsCanFilter() throws Exception {
        UUID orderId = givenOrder("u1", "PENDING");
        String id = read(pay("u1", "k1", orderId, DECLINED_CARD), "$.id");
        pay("u1", "k2", orderId, GOOD_CARD);
        pay("u2", "k1", givenOrder("u2", "PENDING"), GOOD_CARD);

        mockMvc.perform(bearer(get("/api/payments").param("orderId", orderId.toString()), customerToken("u1")))
                .andExpect(jsonPath("$.totalElements").value(2));
        mockMvc.perform(bearer(get("/api/payments/" + id), customerToken("u2"))).andExpect(status().isNotFound());

        String admin = adminToken();
        mockMvc.perform(bearer(get("/api/admin/payments"), admin)).andExpect(jsonPath("$.totalElements").value(3));
        mockMvc.perform(bearer(get("/api/admin/payments").param("status", "FAILED"), admin))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(id));
        mockMvc.perform(bearer(get("/api/admin/payments").param("status", "SUCCEEDED").param("orderId", orderId.toString()), admin))
                .andExpect(jsonPath("$.totalElements").value(1));
        mockMvc.perform(bearer(get("/api/admin/payments"), customerToken("u1"))).andExpect(status().isForbidden());
    }

    private ResultActions refund(String paymentId, String token) throws Exception {
        return postJson("/api/admin/payments/" + paymentId + "/refund", token, "{\"reason\":\"Damaged in transit\"}");
    }
}
