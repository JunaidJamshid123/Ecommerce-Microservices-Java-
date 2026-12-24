package com.shopsphere.order.controller;

import com.shopsphere.order.exception.ConflictException;
import com.shopsphere.order.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The /internal API used by payment-service: service tokens only, paying and refunding orders. */
class InternalOrderApiTests extends ApiTestSupport {

    private final String paymentId = UUID.randomUUID().toString();

    @Test
    void internalApiAcceptsOnlyServiceTokens() throws Exception {
        String orderId = placeOrder("u1");
        mockMvc.perform(bearer(get("/internal/orders/" + orderId), customerToken("u1"))).andExpect(status().isUnauthorized());
        mockMvc.perform(bearer(get("/internal/orders/" + orderId), adminToken())).andExpect(status().isUnauthorized());
        mockMvc.perform(bearer(get("/api/orders"), serviceToken())).andExpect(status().isUnauthorized());
        mockMvc.perform(bearer(get("/internal/orders/" + orderId), serviceToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value("u1"))
                .andExpect(jsonPath("$.totalAmount").value(10.00));
    }

    @Test
    void paymentSucceededConfirmsOrderOnce() throws Exception {
        String orderId = placeOrder("u1");

        paid(orderId).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.history[1].changedBy").value("payment-service"))
                .andExpect(jsonPath("$.history[1].note").value("Paid (payment " + paymentId + ")"));
        paid(orderId).andExpect(status().isOk()).andExpect(jsonPath("$.history.length()").value(2));
        verify(inventoryClient, times(1)).confirm(UUID.fromString(orderId));
        postJson("/internal/orders/" + orderId + "/payment-succeeded", serviceToken(), "{}").andExpect(status().isBadRequest());
    }

    @Test
    void cancelledOrExpiredOrdersCannotBePaid() throws Exception {
        String cancelled = placeOrder("u1");
        postJson("/api/orders/" + cancelled + "/cancel", customerToken("u1"), "").andExpect(status().isOk());
        paid(cancelled).andExpect(status().isConflict());

        String expired = placeOrder("u2");
        jdbcTemplate.update("UPDATE orders SET expires_at = now() - interval '1 minute' WHERE id = ?::uuid", expired);
        paid(expired).andExpect(status().isConflict());
        verify(inventoryClient, never()).confirm(any());
    }

    @Test
    void refundReturnsStockOnlyBeforeShipping() throws Exception {
        String orderId = placeOrder("u1");
        refund(orderId).andExpect(status().isConflict());
        paid(orderId);

        refund(orderId).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"))
                .andExpect(jsonPath("$.history[2].note").value("Refunded (payment " + paymentId + "): Damaged"));
        refund(orderId).andExpect(status().isOk());
        verify(inventoryClient, times(1)).returnStock(UUID.fromString(orderId));

        String shipped = placeOrder("u2");
        paid(shipped);
        changeStatus(shipped, "SHIPPED");
        refund(shipped).andExpect(status().isConflict());
    }

    @Test
    void refundFailsWhenInventoryRefusesAndOrderStaysConfirmed() throws Exception {
        String orderId = placeOrder("u1");
        paid(orderId);
        doThrow(new ConflictException("nope")).when(inventoryClient).returnStock(any());

        refund(orderId).andExpect(status().isConflict());
        mockMvc.perform(bearer(get("/api/orders/" + orderId), customerToken("u1")))
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
    }

    private ResultActions paid(String orderId) throws Exception {
        return postJson("/internal/orders/" + orderId + "/payment-succeeded", serviceToken(),
                "{\"paymentId\":\"" + paymentId + "\"}");
    }

    private ResultActions refund(String orderId) throws Exception {
        return postJson("/internal/orders/" + orderId + "/refund", serviceToken(),
                "{\"paymentId\":\"" + paymentId + "\",\"reason\":\"Damaged\"}");
    }

    private void changeStatus(String orderId, String target) throws Exception {
        mockMvc.perform(bearer(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .patch("/api/admin/orders/" + orderId + "/status")
                        .contentType("application/json")
                        .content("{\"status\":\"" + target + "\"}"), adminToken()))
                .andExpect(status().isOk());
    }

    private String placeOrder(String userId) throws Exception {
        String token = customerToken(userId);
        setCartItem(token, "p1", 1);
        return read(checkout(token).andExpect(status().isCreated()), "$.id");
    }
}
