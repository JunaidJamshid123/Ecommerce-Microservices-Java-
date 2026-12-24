package com.shopsphere.product.controller;

import com.shopsphere.product.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** API tests for the admin category endpoints. */
class AdminCategoryApiTests extends ApiTestSupport {

    @Test
    void createsCategoriesWithUniqueSlugs() throws Exception {
        String electronics = createCategory("Electronics", null);
        String laptops = createCategory("Laptops", electronics);

        postJson("/api/admin/categories", adminToken(), "{\"name\":\"Accessories\",\"parentId\":\"" + laptops + "\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.slug").value("accessories"))
                .andExpect(jsonPath("$.parentId").value(laptops))
                .andExpect(jsonPath("$.active").value(true));
        postJson("/api/admin/categories", adminToken(), "{\"name\":\"Accessories\"}")
                .andExpect(jsonPath("$.slug").value("accessories-2"));

        mockMvc.perform(bearer(get("/api/admin/categories"), managerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", contains("Accessories", "Accessories", "Electronics", "Laptops")));
    }

    @Test
    void rejectsUnknownParentsAndCycles() throws Exception {
        String root = createCategory("Root", null);
        String child = createCategory("Child", root);
        String grandchild = createCategory("Grandchild", child);

        postJson("/api/admin/categories", adminToken(), "{\"name\":\"X\",\"parentId\":\"missing\"}")
                .andExpect(status().isBadRequest());
        mockMvc.perform(bearer(put("/api/admin/categories/" + root), adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Root\",\"parentId\":\"" + grandchild + "\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(bearer(put("/api/admin/categories/" + root), adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Root\",\"parentId\":\"" + root + "\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(bearer(put("/api/admin/categories/" + grandchild), adminToken())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Grandchild\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.parentId").doesNotExist());
    }

    @Test
    void deletesOnlyEmptyCategoriesAndOnlyAsAdmin() throws Exception {
        String parent = createCategory("Parent", null);
        String child = createCategory("Child", parent);
        createProduct("P-1", "Thing", "Acme", child, "5", "ACTIVE");

        mockMvc.perform(bearer(delete("/api/admin/categories/" + parent), adminToken()))
                .andExpect(status().isConflict());
        mockMvc.perform(bearer(delete("/api/admin/categories/" + child), adminToken()))
                .andExpect(status().isConflict());

        String empty = createCategory("Empty", null);
        mockMvc.perform(bearer(delete("/api/admin/categories/" + empty), managerToken()))
                .andExpect(status().isForbidden());
        mockMvc.perform(bearer(delete("/api/admin/categories/" + empty), adminToken()))
                .andExpect(status().isNoContent());
    }

    @Test
    void customersCannotManageCategories() throws Exception {
        postJson("/api/admin/categories", customerToken(), "{\"name\":\"X\"}").andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/categories")).andExpect(status().isUnauthorized());
        postJson("/api/admin/categories", adminToken(), "{\"name\":\"\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.name").exists());
    }
}
