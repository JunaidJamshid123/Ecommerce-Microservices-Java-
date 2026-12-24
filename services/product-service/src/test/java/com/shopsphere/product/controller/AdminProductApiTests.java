package com.shopsphere.product.controller;

import com.shopsphere.product.entity.Product;
import com.shopsphere.product.support.ApiTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** API tests for the admin product endpoints. */
class AdminProductApiTests extends ApiTestSupport {

    private String category;

    @BeforeEach
    void setUp() throws Exception {
        category = createCategory("Laptops", null);
    }

    private String productJson(String sku, String name, String price) {
        return """
                {"sku":"%s","name":"%s","brand":"Acme","categoryId":"%s","price":%s,
                 "tags":["Laptop","laptop"," Work "],"attributes":{"RAM":"16 GB","CPU":"8 cores"}}
                """.formatted(sku, name, category, price);
    }

    @Test
    void requiresAdminOrManagerRole() throws Exception {
        String body = productJson("A-1", "Book", "10");
        mockMvc.perform(post("/api/admin/products").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        postJson("/api/admin/products", customerToken(), body).andExpect(status().isForbidden());
        postJson("/api/admin/products", "not-a-token", body).andExpect(status().isUnauthorized());
        postJson("/api/admin/products", managerToken(), body).andExpect(status().isCreated());
    }

    @Test
    void createsProductWithNormalizedFieldsAndAuditInfo() throws Exception {
        String adminId = UUID.randomUUID().toString();
        String id = read(postJson("/api/admin/products", token(adminId, "ROLE_ADMIN"),
                productJson("lap-x1-16gb", "Acme Book Pro 14\\\"", "1499.90"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sku").value("LAP-X1-16GB"))
                .andExpect(jsonPath("$.slug").value("acme-book-pro-14"))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.tags", contains("laptop", "work")))
                .andExpect(jsonPath("$.attributes.RAM").value("16 GB"))
                .andExpect(jsonPath("$.category.id").value(category))
                .andExpect(jsonPath("$.createdAt").exists()), "$.id");

        Product stored = mongoTemplate.findById(id, Product.class);
        assertEquals(adminId, stored.getCreatedBy());
        assertEquals(0, stored.getPrice().compareTo(new java.math.BigDecimal("1499.90")));
    }

    @Test
    void generatesUniqueSlugsAndRejectsDuplicateSku() throws Exception {
        postJson("/api/admin/products", adminToken(), productJson("A-1", "Same Name", "10"))
                .andExpect(jsonPath("$.slug").value("same-name"));
        postJson("/api/admin/products", adminToken(), productJson("A-2", "Same Name", "10"))
                .andExpect(jsonPath("$.slug").value("same-name-2"));
        postJson("/api/admin/products", adminToken(), productJson("a-1", "Other", "10"))
                .andExpect(status().isConflict());
    }

    @Test
    void validatesInput() throws Exception {
        postJson("/api/admin/products", adminToken(), """
                {"sku":"bad sku!","name":"","categoryId":"%s","price":-5,"currency":"usd",
                 "images":["ftp://x"],"attributes":{"a.b":"x"}}
                """.formatted(category))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.sku").exists())
                .andExpect(jsonPath("$.errors.name").exists())
                .andExpect(jsonPath("$.errors.price").exists())
                .andExpect(jsonPath("$.errors.currency").exists());
        postJson("/api/admin/products", adminToken(), productJson("A-1", "Book", "10.999"))
                .andExpect(status().isBadRequest());
        postJson("/api/admin/products", adminToken(),
                productJson("A-1", "Book", "10").replace(category, "missing-category"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Category not found: missing-category"));
    }

    @Test
    void updatesProductKeepingSlugAndChangesStatus() throws Exception {
        String id = createProduct("UPD-1", "Original Name", "Acme", category, "100", "DRAFT");

        mockMvc.perform(bearer(put("/api/admin/products/" + id), managerToken())
                        .contentType(MediaType.APPLICATION_JSON).content(productJson("UPD-1", "New Name", "120.50")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("New Name"))
                .andExpect(jsonPath("$.slug").value("original-name"))
                .andExpect(jsonPath("$.price").value(120.50))
                .andExpect(jsonPath("$.status").value("DRAFT"));

        mockMvc.perform(get("/api/products/" + id)).andExpect(status().isNotFound());
        mockMvc.perform(bearer(patch("/api/admin/products/" + id + "/status"), managerToken())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));
        mockMvc.perform(get("/api/products/" + id)).andExpect(status().isOk());

        createProduct("TAKEN-1", "Other", "Acme", category, "1", "DRAFT");
        mockMvc.perform(bearer(put("/api/admin/products/" + id), adminToken())
                        .contentType(MediaType.APPLICATION_JSON).content(productJson("TAKEN-1", "New Name", "1")))
                .andExpect(status().isConflict());
    }

    @Test
    void adminListSeesAllStatusesAndFiltersByStatus() throws Exception {
        createProduct("S-1", "Draft One", "Acme", category, "1", "DRAFT");
        createProduct("S-2", "Active One", "Acme", category, "1", "ACTIVE");
        createProduct("S-3", "Archived One", "Acme", category, "1", "ARCHIVED");

        mockMvc.perform(bearer(get("/api/admin/products"), managerToken()))
                .andExpect(jsonPath("$.totalElements").value(3));
        mockMvc.perform(bearer(get("/api/admin/products").param("status", "ARCHIVED"), managerToken()))
                .andExpect(jsonPath("$.content[*].sku", contains("S-3")));
        mockMvc.perform(bearer(get("/api/admin/products/does-not-exist"), managerToken()))
                .andExpect(status().isNotFound());
    }

    @Test
    void onlyAdminsCanDelete() throws Exception {
        String id = createProduct("DEL-1", "To Delete", "Acme", category, "1", "ACTIVE");

        mockMvc.perform(bearer(delete("/api/admin/products/" + id), managerToken())).andExpect(status().isForbidden());
        mockMvc.perform(bearer(delete("/api/admin/products/" + id), adminToken())).andExpect(status().isNoContent());
        mockMvc.perform(bearer(get("/api/admin/products/" + id), adminToken())).andExpect(status().isNotFound());
        mockMvc.perform(bearer(delete("/api/admin/products/" + id), adminToken())).andExpect(status().isNotFound());
    }
}
