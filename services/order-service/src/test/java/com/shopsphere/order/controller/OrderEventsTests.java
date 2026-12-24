package com.shopsphere.order.controller;

import com.shopsphere.order.dto.response.StockShortage;
import com.shopsphere.order.exception.InsufficientStockException;
import com.shopsphere.order.outbox.OutboxEvent;
import com.shopsphere.order.outbox.OutboxRepository;
import com.shopsphere.order.service.OrderService;
import com.shopsphere.order.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Order changes customers hear about are written to the outbox with the order, and failed changes write nothing. */
class OrderEventsTests extends ApiTestSupport {

    @Autowired
    private OutboxRepository outboxRepository;

    @Autowired
    private OrderService orderService;

    @Test
    void checkoutRecordsOrderPlacedWithItemsAndEmail() throws Exception {
        String orderId = placeOrder("u1");

        List<OutboxEvent> events = outboxRepository.findByAggregateIdOrderByCreatedAt(orderId);
        assertEquals(List.of("OrderPlaced"), events.stream().map(OutboxEvent::getEventType).toList());
        String payload = events.getFirst().getPayload();
        assertEquals("order.placed", events.getFirst().getRoutingKey());
        assertTrue(payload.contains("\"email\":\"u1@example.com\""), payload);
        assertTrue(payload.contains("\"productName\":\"Product p1\""), payload);
        assertTrue(payload.contains("\"orderNumber\":\"SS-"), payload);
    }

    @Test
    void lifecycleRecordsShippedDeliveredAndCancelled() throws Exception {
        String shipped = placeOrder("u1");
        String admin = adminToken();
        changeStatus(shipped, admin, "CONFIRMED");
        changeStatus(shipped, admin, "SHIPPED");
        changeStatus(shipped, admin, "DELIVERED");
        assertEquals(List.of("OrderPlaced", "OrderShipped", "OrderDelivered"), types(shipped));

        String cancelled = placeOrder("u2");
        postJson("/api/orders/" + cancelled + "/cancel", customerToken("u2"), "").andExpect(status().isOk());
        assertEquals(List.of("OrderPlaced", "OrderCancelled"), types(cancelled));
    }

    @Test
    void expiryRecordsOrderExpired() throws Exception {
        String orderId = placeOrder("u1");
        jdbcTemplate.update("UPDATE orders SET expires_at = now() - interval '1 minute' WHERE id = ?::uuid", orderId);
        orderService.expireOrder(UUID.fromString(orderId));
        assertEquals(List.of("OrderPlaced", "OrderExpired"), types(orderId));
    }

    @Test
    void failedCheckoutRecordsNothing() throws Exception {
        String token = customerToken("u1");
        setCartItem(token, "p1", 5);
        doThrow(new InsufficientStockException(List.of(new StockShortage("p1", 5, 1)))).when(inventoryClient).reserve(any(), any());
        checkout(token).andExpect(status().isConflict());
        assertEquals(0, outboxRepository.count());
    }

    private List<String> types(String orderId) {
        return outboxRepository.findByAggregateIdOrderByCreatedAt(orderId).stream().map(OutboxEvent::getEventType).toList();
    }

    private void changeStatus(String orderId, String token, String target) throws Exception {
        mockMvc.perform(bearer(patch("/api/admin/orders/" + orderId + "/status")
                        .contentType("application/json").content("{\"status\":\"" + target + "\"}"), token))
                .andExpect(status().isOk());
    }

    private String placeOrder(String userId) throws Exception {
        String token = customerToken(userId);
        setCartItem(token, "p1", 1);
        return read(checkout(token).andExpect(status().isCreated()), "$.id");
    }
}
