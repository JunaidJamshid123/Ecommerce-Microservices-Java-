package com.shopsphere.product.controller;

import com.shopsphere.product.support.ApiTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** API tests for the public product and category endpoints. */
class CatalogApiTests extends ApiTestSupport {

    private String electronics;
    private String laptops;
    private String phones;
    private String clothing;

    @BeforeEach
    void seedCatalog() throws Exception {
        electronics = createCategory("Electronics", null);
        laptops = createCategory("Laptops", electronics);
        phones = createCategory("Phones", electronics);
        clothing = createCategory("Clothing", null);

        createProduct("LAP-1", "Acme Book 14", "Acme", laptops, "999.99", "ACTIVE", "laptop", "work");
        createProduct("LAP-2", "Zento Gamer 17", "Zento", laptops, "1899.00", "ACTIVE", "laptop", "gaming");
        createProduct("PHN-1", "Acme Phone X", "Acme", phones, "499.50", "ACTIVE", "phone");
        createProduct("TSH-1", "Cotton T-Shirt", "Basics", clothing, "19.99", "ACTIVE", "shirt");
        createProduct("LAP-3", "Secret Prototype", "Acme", laptops, "5000", "DRAFT", "laptop");
        createProduct("LAP-4", "Old Model", "Acme", laptops, "300", "ARCHIVED", "laptop");
    }

    @Test
    void listsOnlyActiveProductsWithoutToken() throws Exception {
        mockMvc.perform(get("/api/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.content[*].sku", containsInAnyOrder("LAP-1", "LAP-2", "PHN-1", "TSH-1")));
    }

    @Test
    void filtersByCategoryIncludingSubcategories() throws Exception {
        mockMvc.perform(get("/api/products").param("categoryId", electronics))
                .andExpect(jsonPath("$.content[*].sku", containsInAnyOrder("LAP-1", "LAP-2", "PHN-1")));
        mockMvc.perform(get("/api/products").param("categoryId", laptops))
                .andExpect(jsonPath("$.content[*].sku", containsInAnyOrder("LAP-1", "LAP-2")));
        mockMvc.perform(get("/api/products").param("categoryId", "does-not-exist"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void searchesTextBrandPriceAndTag() throws Exception {
        mockMvc.perform(get("/api/products").param("q", "acme"))
                .andExpect(jsonPath("$.content[*].sku", containsInAnyOrder("LAP-1", "PHN-1")));
        mockMvc.perform(get("/api/products").param("q", "gam"))
                .andExpect(jsonPath("$.content[*].sku", contains("LAP-2")));
        mockMvc.perform(get("/api/products").param("brand", "ZENTO"))
                .andExpect(jsonPath("$.content[*].sku", contains("LAP-2")));
        mockMvc.perform(get("/api/products").param("minPrice", "100").param("maxPrice", "1000"))
                .andExpect(jsonPath("$.content[*].sku", containsInAnyOrder("LAP-1", "PHN-1")));
        mockMvc.perform(get("/api/products").param("tag", "Laptop"))
                .andExpect(jsonPath("$.content[*].sku", containsInAnyOrder("LAP-1", "LAP-2")));
    }

    @Test
    void searchInputIsNotTreatedAsRegex() throws Exception {
        mockMvc.perform(get("/api/products").param("q", ".*"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get("/api/products").param("q", "(unclosed"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void sortsAndPaginates() throws Exception {
        mockMvc.perform(get("/api/products").param("sort", "PRICE_ASC"))
                .andExpect(jsonPath("$.content[*].sku", contains("TSH-1", "PHN-1", "LAP-1", "LAP-2")));
        mockMvc.perform(get("/api/products").param("sort", "PRICE_DESC").param("size", "2").param("page", "1"))
                .andExpect(jsonPath("$.content[*].sku", contains("PHN-1", "TSH-1")))
                .andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.totalPages").value(2));
    }

    @Test
    void rejectsInvalidQueryParameters() throws Exception {
        mockMvc.perform(get("/api/products").param("minPrice", "500").param("maxPrice", "100"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/products").param("size", "500")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/products").param("sort", "RANDOM")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/products").param("minPrice", "abc")).andExpect(status().isBadRequest());
    }

    @Test
    void returnsProductDetailsByIdAndSlugButHidesDrafts() throws Exception {
        String id = createProduct("CAM-1", "Pro Camera 3000", "Acme", electronics, "1299.00", "ACTIVE");
        mockMvc.perform(get("/api/products/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slug").value("pro-camera-3000"))
                .andExpect(jsonPath("$.price").value(1299.00))
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.category.name").value("Electronics"))
                .andExpect(jsonPath("$.attributes.Color").value("Black"));
        mockMvc.perform(get("/api/products/slug/pro-camera-3000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id));

        String draft = createProduct("CAM-2", "Hidden Camera", "Acme", electronics, "10", "DRAFT");
        mockMvc.perform(get("/api/products/" + draft)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/products/slug/hidden-camera")).andExpect(status().isNotFound());
    }

    @Test
    void categoryTreeHidesInactiveCategoriesAndTheirSubtrees() throws Exception {
        mockMvc.perform(get("/api/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", contains("Clothing", "Electronics")))
                .andExpect(jsonPath("$[1].children[*].name", contains("Laptops", "Phones")));

        mockMvc.perform(bearer(put("/api/admin/categories/" + electronics), adminToken())
                        .contentType("application/json").content("{\"name\":\"Electronics\",\"active\":false}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/categories")).andExpect(jsonPath("$[*].name", contains("Clothing")));
        mockMvc.perform(get("/api/categories/" + laptops)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/products").param("categoryId", laptops))
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get("/api/categories/slug/clothing"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(clothing));
    }

    @Test
    void writeEndpointsAreNotPublic() throws Exception {
        mockMvc.perform(get("/api/admin/products")).andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/products/" + "x")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mockMvc.perform(get("/api/products").param("size", "1"))
                .andExpect(jsonPath("$.content", hasSize(1)));
    }
}
