package com.shopsphere.order.controller;

import com.shopsphere.order.support.ApiTestSupport;
import org.junit.jupiter.api.Test;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Cart API: adding, updating and removing lines, totals, limits and per-user isolation. */
class CartApiTests extends ApiTestSupport {

    @Test
    void cartRequiresAToken() throws Exception {
        mockMvc.perform(get("/api/cart")).andExpect(status().isUnauthorized());
    }

    @Test
    void emptyCartWhenNothingAdded() throws Exception {
        mockMvc.perform(bearer(get("/api/cart"), customerToken("u1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totalQuantity").value(0));
    }

    @Test
    void addUpdateAndTotals() throws Exception {
        String token = customerToken("u1");
        products.put("p2", product("p2", "2.50", "USD", "ACTIVE"));

        setCartItem(token, "p1", 2).andExpect(status().isOk());
        setCartItem(token, "p2", 4).andExpect(status().isOk());
        setCartItem(token, "p1", 3)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].productId").value("p1"))
                .andExpect(jsonPath("$.items[0].quantity").value(3))
                .andExpect(jsonPath("$.items[0].sku").value("SKU-P1"))
                .andExpect(jsonPath("$.items[0].lineTotal").value(30.00))
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.totalQuantity").value(7))
                .andExpect(jsonPath("$.subtotal").value(40.00));

        mockMvc.perform(bearer(get("/api/cart"), token))
                .andExpect(jsonPath("$.subtotal").value(40.00));
    }

    @Test
    void rejectsUnavailableProductsBadQuantitiesAndMixedCurrencies() throws Exception {
        String token = customerToken("u1");
        products.put("gone", product("gone", "5.00", "USD", "INACTIVE"));
        products.put("eur", product("eur", "5.00", "EUR", "ACTIVE"));

        setCartItem(token, "gone", 1).andExpect(status().isBadRequest());
        setCartItem(token, "p1", 0).andExpect(status().isBadRequest());
        setCartItem(token, "p1", 101).andExpect(status().isBadRequest());

        setCartItem(token, "p1", 1).andExpect(status().isOk());
        setCartItem(token, "eur", 1)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Your cart is in USD but product eur is priced in EUR."));
    }

    @Test
    void removeAndClear() throws Exception {
        String token = customerToken("u1");
        setCartItem(token, "p1", 1);
        setCartItem(token, "p2", 1);

        mockMvc.perform(bearer(delete("/api/cart/items/p1"), token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));
        mockMvc.perform(bearer(delete("/api/cart/items/p1"), token)).andExpect(status().isNotFound());

        mockMvc.perform(bearer(delete("/api/cart"), token)).andExpect(status().isNoContent());
        mockMvc.perform(bearer(get("/api/cart"), token))
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.currency").doesNotExist());
    }

    @Test
    void cartsArePerUser() throws Exception {
        setCartItem(customerToken("u1"), "p1", 1);
        mockMvc.perform(bearer(get("/api/cart"), customerToken("u2")))
                .andExpect(jsonPath("$.items.length()").value(0));
    }
}
