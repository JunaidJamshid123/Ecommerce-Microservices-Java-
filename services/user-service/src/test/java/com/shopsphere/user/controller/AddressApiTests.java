package com.shopsphere.user.controller;

import com.shopsphere.user.support.ApiTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** API tests for the address endpoints. */
class AddressApiTests extends ApiTestSupport {

    private String token;

    @BeforeEach
    void setUp() throws Exception {
        token = registerAndGetAccessToken(uniqueEmail());
    }

    private ResultActions createAddress(String city, Boolean makeDefault) throws Exception {
        String defaultField = makeDefault == null ? "" : ",\"defaultAddress\":" + makeDefault;
        return mockMvc.perform(bearer(post("/api/addresses"), token).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"addressLine":"1 Main St","city":"%s","country":"US","postalCode":"12345","addressType":"HOME"%s}
                        """.formatted(city, defaultField)));
    }

    @Test
    void firstAddressBecomesDefaultAndNewDefaultReplacesOld() throws Exception {
        String first = read(createAddress("Austin", null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.defaultAddress").value(true)), "$.id");

        createAddress("Boston", false).andExpect(status().isCreated())
                .andExpect(jsonPath("$.defaultAddress").value(false));
        String third = read(createAddress("Chicago", true).andExpect(status().isCreated())
                .andExpect(jsonPath("$.defaultAddress").value(true)), "$.id");

        mockMvc.perform(bearer(get("/api/addresses"), token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].id").value(third))
                .andExpect(jsonPath("$[?(@.defaultAddress == true)]", hasSize(1)));

        mockMvc.perform(bearer(patch("/api/addresses/" + first + "/default"), token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.defaultAddress").value(true));
        mockMvc.perform(bearer(get("/api/addresses/" + third), token))
                .andExpect(jsonPath("$.defaultAddress").value(false));
    }

    @Test
    void updateAndDeleteAddress() throws Exception {
        String first = read(createAddress("Austin", null).andExpect(status().isCreated()), "$.id");
        String second = read(createAddress("Boston", null).andExpect(status().isCreated()), "$.id");

        mockMvc.perform(bearer(put("/api/addresses/" + second), token).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"addressLine":"9 Elm St","city":"Denver","country":"US","addressType":"WORK"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.city").value("Denver"))
                .andExpect(jsonPath("$.addressType").value("WORK"))
                .andExpect(jsonPath("$.defaultAddress").value(false));

        mockMvc.perform(bearer(delete("/api/addresses/" + first), token)).andExpect(status().isNoContent());
        mockMvc.perform(bearer(get("/api/addresses"), token))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(second))
                .andExpect(jsonPath("$[0].defaultAddress").value(true));
    }

    @Test
    void usersCannotAccessOtherUsersAddresses() throws Exception {
        String address = read(createAddress("Austin", null).andExpect(status().isCreated()), "$.id");
        String otherToken = registerAndGetAccessToken(uniqueEmail());

        mockMvc.perform(bearer(get("/api/addresses/" + address), otherToken)).andExpect(status().isNotFound());
        mockMvc.perform(bearer(delete("/api/addresses/" + address), otherToken)).andExpect(status().isNotFound());
        mockMvc.perform(bearer(get("/api/addresses"), otherToken)).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void validatesAddressInput() throws Exception {
        mockMvc.perform(bearer(post("/api/addresses"), token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"addressLine\":\"1 Main St\",\"city\":\"Austin\",\"country\":\"US\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.addressType").exists());
        mockMvc.perform(bearer(post("/api/addresses"), token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"addressLine\":\"1 Main St\",\"city\":\"Austin\",\"country\":\"US\",\"addressType\":\"CASTLE\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(bearer(get("/api/addresses/not-a-uuid"), token)).andExpect(status().isBadRequest());
    }

    @Test
    void addressesRequireAuthentication() throws Exception {
        mockMvc.perform(get("/api/addresses")).andExpect(status().isUnauthorized());
    }
}
