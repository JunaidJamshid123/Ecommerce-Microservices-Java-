package com.shopsphere.inventory.controller;

import com.shopsphere.inventory.exception.BadRequestException;
import com.shopsphere.inventory.exception.ServiceUnavailableException;
import com.shopsphere.inventory.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** API tests for the admin inventory endpoints. */
class AdminInventoryApiTests extends ApiTestSupport {

    @Test
    void createsInventoryUsingProductServiceData() throws Exception {
        postJson("/api/admin/inventory", managerToken(), "{\"productId\":\"p1\",\"initialQuantity\":10}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.productId").value("p1"))
                .andExpect(jsonPath("$.sku").value("SKU-P1"))
                .andExpect(jsonPath("$.quantityOnHand").value(10))
                .andExpect(jsonPath("$.quantityAvailable").value(10))
                .andExpect(jsonPath("$.lowStockThreshold").value(5))
                .andExpect(jsonPath("$.lowStock").value(false));

        postJson("/api/admin/inventory", adminToken(), "{\"productId\":\"p1\",\"initialQuantity\":3}")
                .andExpect(status().isConflict());
    }

    @Test
    void reportsUnknownProductsAndUnavailableProductService() throws Exception {
        when(productClient.getProduct("missing")).thenThrow(new BadRequestException("Product not found: missing"));
        postJson("/api/admin/inventory", adminToken(), "{\"productId\":\"missing\",\"initialQuantity\":1}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Product not found: missing"));

        when(productClient.getProduct("p-down")).thenThrow(new ServiceUnavailableException("Product service is unavailable.", null));
        postJson("/api/admin/inventory", adminToken(), "{\"productId\":\"p-down\",\"initialQuantity\":1}")
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void validatesInput() throws Exception {
        postJson("/api/admin/inventory", adminToken(), "{\"productId\":\"\",\"initialQuantity\":-1}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.productId").exists())
                .andExpect(jsonPath("$.errors.initialQuantity").exists());
        createStock("p1", 5);
        postJson("/api/admin/inventory/p1/restock", adminToken(), "{\"quantity\":0}").andExpect(status().isBadRequest());
        postJson("/api/admin/inventory/p1/adjust", adminToken(), "{\"delta\":0,\"reason\":\"x\"}").andExpect(status().isBadRequest());
        postJson("/api/admin/inventory/p1/adjust", adminToken(), "{\"delta\":-1}").andExpect(status().isBadRequest());
    }

    @Test
    void restocksAdjustsAndKeepsHistory() throws Exception {
        createStock("p1", 10);
        postJson("/api/admin/inventory/p1/restock", adminToken(), "{\"quantity\":5,\"reason\":\"Delivery #42\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantityOnHand").value(15));
        postJson("/api/admin/inventory/p1/adjust", managerToken(), "{\"delta\":-3,\"reason\":\"Damaged in storage\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantityOnHand").value(12));

        mockMvc.perform(bearer(get("/api/admin/inventory/p1/movements"), adminToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[*].type", contains("ADJUSTMENT", "RESTOCK", "INITIAL")))
                .andExpect(jsonPath("$.content[*].quantity", contains(-3, 5, 10)))
                .andExpect(jsonPath("$.content[0].reason").value("Damaged in storage"))
                .andExpect(jsonPath("$.content[0].quantityOnHandAfter").value(12));
    }

    @Test
    void cannotRemoveReservedStock() throws Exception {
        createStock("p1", 10);
        reserve("order-1", "[{\"productId\":\"p1\",\"quantity\":8}]").andExpect(status().isCreated());

        postJson("/api/admin/inventory/p1/adjust", adminToken(), "{\"delta\":-3,\"reason\":\"Count correction\"}")
                .andExpect(status().isBadRequest());
        postJson("/api/admin/inventory/p1/adjust", adminToken(), "{\"delta\":-2,\"reason\":\"Count correction\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantityAvailable").value(0));
        mockMvc.perform(bearer(delete("/api/admin/inventory/p1"), adminToken())).andExpect(status().isConflict());
    }

    @Test
    void listsLowStockItems() throws Exception {
        createStock("plenty", 100);
        createStock("few", 3);
        mockMvc.perform(bearer(patch("/api/admin/inventory/plenty/threshold"), adminToken())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"lowStockThreshold\":150}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lowStock").value(true));
        createStock("normal", 50);

        mockMvc.perform(bearer(get("/api/admin/inventory").param("lowStock", "true"), adminToken()))
                .andExpect(jsonPath("$.content[*].productId", contains("few", "plenty")));
        mockMvc.perform(bearer(get("/api/admin/inventory"), adminToken()))
                .andExpect(jsonPath("$.totalElements").value(3));
    }

    @Test
    void enforcesRoles() throws Exception {
        createStock("p1", 1);
        mockMvc.perform(get("/api/admin/inventory")).andExpect(status().isUnauthorized());
        mockMvc.perform(bearer(get("/api/admin/inventory"), customerToken())).andExpect(status().isForbidden());
        mockMvc.perform(bearer(delete("/api/admin/inventory/p1"), managerToken())).andExpect(status().isForbidden());
        mockMvc.perform(bearer(delete("/api/admin/inventory/p1"), adminToken())).andExpect(status().isNoContent());
        mockMvc.perform(bearer(get("/api/admin/inventory/p1"), adminToken())).andExpect(status().isNotFound());
    }
}
