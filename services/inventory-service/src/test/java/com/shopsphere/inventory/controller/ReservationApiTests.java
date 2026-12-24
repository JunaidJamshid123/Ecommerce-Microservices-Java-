package com.shopsphere.inventory.controller;

import com.shopsphere.inventory.dto.request.ReserveStockRequest;
import com.shopsphere.inventory.exception.InsufficientStockException;
import com.shopsphere.inventory.service.ReservationService;
import com.shopsphere.inventory.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** API tests for reservations, including concurrency, idempotency and expiry. */
class ReservationApiTests extends ApiTestSupport {

    @Autowired
    private ReservationService reservationService;

    private void expectStock(String productId, int onHand, int reserved, int available) throws Exception {
        mockMvc.perform(bearer(get("/api/admin/inventory/" + productId), adminToken()))
                .andExpect(jsonPath("$.quantityOnHand").value(onHand))
                .andExpect(jsonPath("$.quantityReserved").value(reserved))
                .andExpect(jsonPath("$.quantityAvailable").value(available));
    }

    @Test
    void reserveConfirmFlow() throws Exception {
        createStock("p1", 10);
        createStock("p2", 5);

        reserve("order-1", "[{\"productId\":\"p1\",\"quantity\":3},{\"productId\":\"p2\",\"quantity\":2},{\"productId\":\"p1\",\"quantity\":1}]")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("RESERVED"))
                .andExpect(jsonPath("$.items[*].productId", contains("p1", "p2")))
                .andExpect(jsonPath("$.items[0].quantity").value(4))
                .andExpect(jsonPath("$.expiresAt").exists());
        expectStock("p1", 10, 4, 6);
        mockMvc.perform(get("/api/inventory/products/p1"))
                .andExpect(jsonPath("$.quantityAvailable").value(6))
                .andExpect(jsonPath("$.inStock").value(true));

        mockMvc.perform(bearer(post("/internal/inventory/reservations/order-1/confirm"), serviceToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
        expectStock("p1", 6, 0, 6);
        expectStock("p2", 3, 0, 3);

        mockMvc.perform(bearer(post("/internal/inventory/reservations/order-1/confirm"), serviceToken()))
                .andExpect(status().isOk());
        expectStock("p1", 6, 0, 6);
        mockMvc.perform(bearer(post("/internal/inventory/reservations/order-1/release"), serviceToken()))
                .andExpect(status().isConflict());

        mockMvc.perform(bearer(get("/api/admin/inventory/p1/movements"), adminToken()))
                .andExpect(jsonPath("$.content[*].type", contains("SOLD", "RESERVED", "INITIAL")))
                .andExpect(jsonPath("$.content[0].referenceId").value("order-1"));
    }

    @Test
    void releaseMakesStockAvailableAgain() throws Exception {
        createStock("p1", 10);
        reserve("order-2", "[{\"productId\":\"p1\",\"quantity\":7}]").andExpect(status().isCreated());
        expectStock("p1", 10, 7, 3);

        mockMvc.perform(bearer(post("/internal/inventory/reservations/order-2/release"), serviceToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RELEASED"));
        expectStock("p1", 10, 0, 10);

        mockMvc.perform(bearer(post("/internal/inventory/reservations/order-2/release"), serviceToken()))
                .andExpect(status().isOk());
        mockMvc.perform(bearer(post("/internal/inventory/reservations/order-2/confirm"), serviceToken()))
                .andExpect(status().isConflict());
        expectStock("p1", 10, 0, 10);
    }

    @Test
    void insufficientStockReservesNothing() throws Exception {
        createStock("p1", 10);
        createStock("p2", 1);

        reserve("order-3", "[{\"productId\":\"p1\",\"quantity\":5},{\"productId\":\"p2\",\"quantity\":2},{\"productId\":\"ghost\",\"quantity\":1}]")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.unavailable", hasSize(2)))
                .andExpect(jsonPath("$.unavailable[*].productId", contains("ghost", "p2")))
                .andExpect(jsonPath("$.unavailable[1].requested").value(2))
                .andExpect(jsonPath("$.unavailable[1].available").value(1));

        expectStock("p1", 10, 0, 10);
        mockMvc.perform(bearer(get("/internal/inventory/reservations/order-3"), serviceToken()))
                .andExpect(status().isNotFound());
    }

    @Test
    void repeatedReserveIsIdempotent() throws Exception {
        createStock("p1", 10);
        String items = "[{\"productId\":\"p1\",\"quantity\":2}]";
        reserve("order-4", items).andExpect(status().isCreated());
        reserve("order-4", items).andExpect(status().isOk());
        expectStock("p1", 10, 2, 8);

        reserve("order-4", "[{\"productId\":\"p1\",\"quantity\":3}]").andExpect(status().isConflict());
    }

    @Test
    void expiredReservationsReleaseStock() throws Exception {
        createStock("p1", 5);
        reserve("order-5", "[{\"productId\":\"p1\",\"quantity\":5}]").andExpect(status().isCreated());
        reserve("order-6", "[{\"productId\":\"p1\",\"quantity\":1}]").andExpect(status().isConflict());

        jdbcTemplate.update("UPDATE stock_reservations SET expires_at = ? WHERE order_id = 'order-5'",
                java.time.LocalDateTime.now().minusMinutes(1));
        List<Long> expired = reservationService.findExpiredReservationIds(100);
        assertEquals(1, expired.size());
        assertTrue(reservationService.expireReservation(expired.get(0)));
        assertFalse(reservationService.expireReservation(expired.get(0)));

        expectStock("p1", 5, 0, 5);
        mockMvc.perform(bearer(get("/api/admin/inventory/reservations/order-5"), adminToken()))
                .andExpect(jsonPath("$.status").value("EXPIRED"));
        mockMvc.perform(bearer(post("/internal/inventory/reservations/order-5/confirm"), serviceToken()))
                .andExpect(status().isConflict());
        reserve("order-6", "[{\"productId\":\"p1\",\"quantity\":1}]").andExpect(status().isCreated());
    }

    @Test
    void neverOversellsUnderConcurrentReservations() throws Exception {
        createStock("hot", 5);

        int attempts = 20;
        ExecutorService pool = Executors.newFixedThreadPool(10);
        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (int i = 0; i < attempts; i++) {
            String orderId = "race-" + i;
            tasks.add(() -> {
                try {
                    reservationService.reserve(new ReserveStockRequest(orderId,
                            List.of(new ReserveStockRequest.Item("hot", 1))));
                    return true;
                } catch (InsufficientStockException ex) {
                    return false;
                }
            });
        }
        int succeeded = 0;
        for (Future<Boolean> result : pool.invokeAll(tasks)) {
            if (result.get()) {
                succeeded++;
            }
        }
        pool.shutdown();

        assertEquals(5, succeeded, "exactly the 5 units in stock can be reserved");
        expectStock("hot", 5, 5, 0);
    }

    @Test
    void reservationApiRequiresATokenAndValidInput() throws Exception {
        postJson("/internal/inventory/reservations", null, "{\"orderId\":\"o\",\"items\":[]}")
                .andExpect(status().isUnauthorized());
        reserve("o", "[]").andExpect(status().isBadRequest());
        reserve("o", "[{\"productId\":\"p1\",\"quantity\":0}]").andExpect(status().isBadRequest());
        mockMvc.perform(bearer(get("/api/admin/inventory/reservations"), customerToken()))
                .andExpect(status().isForbidden());
    }

    @Test
    void internalApiAcceptsOnlyServiceTokens() throws Exception {
        String items = "{\"orderId\":\"o-user\",\"items\":[{\"productId\":\"p1\",\"quantity\":1}]}";
        postJson("/internal/inventory/reservations", customerToken(), items).andExpect(status().isUnauthorized());
        postJson("/internal/inventory/reservations", adminToken(), items).andExpect(status().isUnauthorized());
        mockMvc.perform(bearer(get("/api/admin/inventory"), serviceToken())).andExpect(status().isUnauthorized());
    }

    @Test
    void returnPutsConfirmedStockBackOnHand() throws Exception {
        createStock("r1", 10);
        reserve("ord-ret", "[{\"productId\":\"r1\",\"quantity\":4}]").andExpect(status().isCreated());
        postJson("/internal/inventory/reservations/ord-ret/return", serviceToken(), "").andExpect(status().isConflict());
        postJson("/internal/inventory/reservations/ord-ret/confirm", serviceToken(), "").andExpect(status().isOk());
        expectStock("r1", 6, 0, 6);

        postJson("/internal/inventory/reservations/ord-ret/return", serviceToken(), "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RETURNED"));
        postJson("/internal/inventory/reservations/ord-ret/return", serviceToken(), "").andExpect(status().isOk());
        expectStock("r1", 10, 0, 10);
        postJson("/internal/inventory/reservations/ord-ret/release", serviceToken(), "").andExpect(status().isConflict());
        mockMvc.perform(bearer(get("/api/admin/inventory/r1/movements"), adminToken()))
                .andExpect(jsonPath("$.content[0].type").value("RETURNED"))
                .andExpect(jsonPath("$.content[0].quantity").value(4));
    }

    @Test
    void publicBatchAvailability() throws Exception {
        createStock("a", 3);
        createStock("b", 0);
        mockMvc.perform(get("/api/inventory/availability").param("productIds", "a", "b", "unknown"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].productId", contains("a", "b", "unknown")))
                .andExpect(jsonPath("$[*].inStock", contains(true, false, false)))
                .andExpect(jsonPath("$[0].quantityAvailable").value(3));
        mockMvc.perform(get("/api/inventory/products/unknown"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inStock").value(false));
    }

    @Test
    void adminCanListAndReleaseReservations() throws Exception {
        createStock("p1", 10);
        reserve("order-7", "[{\"productId\":\"p1\",\"quantity\":1}]");
        reserve("order-8", "[{\"productId\":\"p1\",\"quantity\":1}]");
        mockMvc.perform(bearer(post("/api/admin/inventory/reservations/order-8/release"), managerToken()))
                .andExpect(status().isOk());

        mockMvc.perform(bearer(get("/api/admin/inventory/reservations").param("status", "RESERVED"), adminToken()))
                .andExpect(jsonPath("$.content[*].orderId", contains("order-7")));
        mockMvc.perform(bearer(get("/api/admin/inventory/reservations"), adminToken()))
                .andExpect(jsonPath("$.totalElements").value(2));
    }
}
