package com.shopsphere.order.controller;

import com.shopsphere.order.client.ReservationLine;
import com.shopsphere.order.dto.response.StockShortage;
import com.shopsphere.order.exception.InsufficientStockException;
import com.shopsphere.order.service.OrderService;
import com.shopsphere.order.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Checkout, order history, customer cancellation, admin status changes and expiry. */
class OrderApiTests extends ApiTestSupport {

    @Autowired
    private OrderService orderService;

    @Test
    void checkoutCreatesPendingOrderWithCurrentPricesAndEmptiesCart() throws Exception {
        String token = customerToken("u1");
        setCartItem(token, "p1", 2);
        setCartItem(token, "p2", 1);
        products.put("p1", product("p1", "12.00", "USD", "ACTIVE"));

        ResultActions result = checkout(token)
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", startsWith("/api/orders/")))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.orderNumber").value(matchesPattern("SS-\\d{8}-[A-Z2-9]{6}")))
                .andExpect(jsonPath("$.userId").value("u1"))
                .andExpect(jsonPath("$.userEmail").value("u1@example.com"))
                .andExpect(jsonPath("$.totalAmount").value(34.00))
                .andExpect(jsonPath("$.items[0].unitPrice").value(12.00))
                .andExpect(jsonPath("$.shippingAddress.city").value("Lahore"))
                .andExpect(jsonPath("$.expiresAt").exists())
                .andExpect(jsonPath("$.history[0].toStatus").value("PENDING"));

        UUID orderId = UUID.fromString(read(result, "$.id"));
        verify(inventoryClient).reserve(orderId, List.of(new ReservationLine("p1", 2), new ReservationLine("p2", 1)));
        mockMvc.perform(bearer(get("/api/cart"), token)).andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    void checkoutRejectsEmptyCartAndMissingAddress() throws Exception {
        String token = customerToken("u1");
        checkout(token).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Your cart is empty."));
        setCartItem(token, "p1", 1);
        postJson("/api/orders/checkout", token, "{}").andExpect(status().isBadRequest());
        postJson("/api/orders/checkout", null, "{}").andExpect(status().isUnauthorized());
    }

    @Test
    void checkoutWithShortStockKeepsCartAndCreatesNoOrder() throws Exception {
        String token = customerToken("u1");
        setCartItem(token, "p1", 5);
        doThrow(new InsufficientStockException(List.of(new StockShortage("p1", 5, 2))))
                .when(inventoryClient).reserve(any(), any());

        checkout(token)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.unavailable[0].productId").value("p1"))
                .andExpect(jsonPath("$.unavailable[0].available").value(2));

        mockMvc.perform(bearer(get("/api/cart"), token)).andExpect(jsonPath("$.items.length()").value(1));
        assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM orders", Integer.class));
    }

    @Test
    void checkoutFailsWhenAProductIsNoLongerSold() throws Exception {
        String token = customerToken("u1");
        setCartItem(token, "p1", 1);
        products.put("p1", product("p1", "10.00", "USD", "ARCHIVED"));

        checkout(token).andExpect(status().isBadRequest());
        verify(inventoryClient, never()).reserve(any(), any());
    }

    @Test
    void customersSeeOnlyTheirOwnOrders() throws Exception {
        String orderId = placeOrder("u1");

        mockMvc.perform(bearer(get("/api/orders"), customerToken("u1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(orderId))
                .andExpect(jsonPath("$.content[0].itemCount").value(1));
        mockMvc.perform(bearer(get("/api/orders/" + orderId), customerToken("u1"))).andExpect(status().isOk());

        mockMvc.perform(bearer(get("/api/orders"), customerToken("u2")))
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(bearer(get("/api/orders/" + orderId), customerToken("u2"))).andExpect(status().isNotFound());
    }

    @Test
    void customerCancelsPendingOrderOnce() throws Exception {
        String orderId = placeOrder("u1");

        postJson("/api/orders/" + orderId + "/cancel", customerToken("u2"), "").andExpect(status().isNotFound());
        postJson("/api/orders/" + orderId + "/cancel", customerToken("u1"), "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.expiresAt").doesNotExist())
                .andExpect(jsonPath("$.history[1].changedBy").value("u1"));
        verify(inventoryClient).release(UUID.fromString(orderId));

        postJson("/api/orders/" + orderId + "/cancel", customerToken("u1"), "").andExpect(status().isConflict());
    }

    @Test
    void adminMovesOrderThroughItsLifecycle() throws Exception {
        String orderId = placeOrder("u1");
        String admin = adminToken();

        changeStatus(orderId, customerToken("u1"), "CONFIRMED").andExpect(status().isForbidden());
        changeStatus(orderId, admin, "SHIPPED").andExpect(status().isConflict());

        changeStatus(orderId, admin, "CONFIRMED").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
        verify(inventoryClient).confirm(UUID.fromString(orderId));
        changeStatus(orderId, admin, "CANCELLED").andExpect(status().isConflict());
        changeStatus(orderId, admin, "SHIPPED").andExpect(status().isOk());
        changeStatus(orderId, admin, "DELIVERED").andExpect(status().isOk())
                .andExpect(jsonPath("$.history.length()").value(4))
                .andExpect(jsonPath("$.history[3].fromStatus").value("SHIPPED"));

        mockMvc.perform(bearer(get("/api/admin/orders").param("status", "DELIVERED"), admin))
                .andExpect(jsonPath("$.totalElements").value(1));
        mockMvc.perform(bearer(get("/api/admin/orders").param("status", "PENDING"), admin))
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(bearer(get("/api/admin/orders/" + orderId), admin)).andExpect(status().isOk());
        mockMvc.perform(bearer(get("/api/admin/orders"), customerToken("u1"))).andExpect(status().isForbidden());
        mockMvc.perform(bearer(get("/api/admin/orders").param("status", "NOPE"), admin))
                .andExpect(status().isBadRequest());
    }

    @Test
    void overduePendingOrdersExpireAndReleaseStock() throws Exception {
        String orderId = placeOrder("u1");
        String other = placeOrder("u2");
        jdbcTemplate.update("UPDATE orders SET expires_at = now() - interval '1 minute' WHERE id = ?::uuid", orderId);

        List<UUID> expired = orderService.findExpiredOrderIds(10);
        assertEquals(List.of(UUID.fromString(orderId)), expired);
        assertTrue(orderService.expireOrder(UUID.fromString(orderId)));

        verify(inventoryClient).release(eq(UUID.fromString(orderId)));
        verify(inventoryClient, never()).release(eq(UUID.fromString(other)));
        mockMvc.perform(bearer(get("/api/orders/" + orderId), customerToken("u1")))
                .andExpect(jsonPath("$.status").value("EXPIRED"))
                .andExpect(jsonPath("$.history[1].changedBy").value("system"));
        changeStatus(orderId, adminToken(), "CONFIRMED").andExpect(status().isConflict());
    }

    private String placeOrder(String userId) throws Exception {
        String token = customerToken(userId);
        setCartItem(token, "p1", 1);
        return read(checkout(token).andExpect(status().isCreated()), "$.id");
    }

    private ResultActions changeStatus(String orderId, String token, String target) throws Exception {
        return mockMvc.perform(bearer(patch("/api/admin/orders/" + orderId + "/status")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"" + target + "\",\"note\":\"test\"}"), token));
    }
}
