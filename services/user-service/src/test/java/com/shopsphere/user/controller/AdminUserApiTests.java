package com.shopsphere.user.controller;

import com.shopsphere.user.support.ApiTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** API tests for the admin user endpoints. */
class AdminUserApiTests extends ApiTestSupport {

    private String adminToken;
    private String adminId;

    @BeforeEach
    void setUp() throws Exception {
        ResultActions adminLogin = login(ADMIN_EMAIL, ADMIN_PASSWORD).andExpect(status().isOk());
        adminToken = read(adminLogin, "$.accessToken");
        adminId = read(adminLogin, "$.user.id");
    }

    private String registerAndGetId(String email) throws Exception {
        return read(register(email).andExpect(status().isCreated()), "$.user.id");
    }

    @Test
    void customersCannotUseAdminEndpoints() throws Exception {
        String customerToken = registerAndGetAccessToken(uniqueEmail());
        mockMvc.perform(bearer(get("/api/admin/users"), customerToken)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        mockMvc.perform(get("/api/admin/users")).andExpect(status().isUnauthorized());
    }

    @Test
    void adminCanListAndViewUsers() throws Exception {
        String userId = registerAndGetId(uniqueEmail());

        mockMvc.perform(bearer(get("/api/admin/users?page=0&size=5"), adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(5))
                .andExpect(jsonPath("$.totalElements", greaterThanOrEqualTo(2)));
        mockMvc.perform(bearer(get("/api/admin/users/" + userId), adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(userId));
        mockMvc.perform(bearer(get("/api/admin/users?size=1000"), adminToken))
                .andExpect(status().isBadRequest());
    }

    @Test
    void disablingAUserBlocksLoginAndExistingTokens() throws Exception {
        String email = uniqueEmail();
        String userToken = registerAndGetAccessToken(email);
        String userId = read(mockMvc.perform(bearer(get("/api/users/me"), userToken)), "$.id");

        mockMvc.perform(bearer(patch("/api/admin/users/" + userId + "/status"), adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));

        login(email, PASSWORD).andExpect(status().isForbidden());
        mockMvc.perform(bearer(get("/api/users/me"), userToken)).andExpect(status().isUnauthorized());
    }

    @Test
    void adminCanChangeRolesAndManagerIsReadOnly() throws Exception {
        String email = uniqueEmail();
        String userId = registerAndGetId(email);

        mockMvc.perform(bearer(put("/api/admin/users/" + userId + "/roles"), adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"manager\",\"ROLE_CUSTOMER\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles", containsInAnyOrder("ROLE_MANAGER", "ROLE_CUSTOMER")));

        String managerToken = loginAndGetAccessToken(email, PASSWORD);
        mockMvc.perform(bearer(get("/api/admin/users"), managerToken)).andExpect(status().isOk());
        mockMvc.perform(bearer(delete("/api/admin/users/" + adminId), managerToken)).andExpect(status().isForbidden());

        mockMvc.perform(bearer(put("/api/admin/users/" + userId + "/roles"), adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"SUPERHERO\"]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void adminCannotModifyThemselvesButCanDeleteOthers() throws Exception {
        mockMvc.perform(bearer(patch("/api/admin/users/" + adminId + "/status"), adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(bearer(delete("/api/admin/users/" + adminId), adminToken))
                .andExpect(status().isBadRequest());

        String userId = registerAndGetId(uniqueEmail());
        mockMvc.perform(bearer(delete("/api/admin/users/" + userId), adminToken)).andExpect(status().isNoContent());
        mockMvc.perform(bearer(get("/api/admin/users/" + userId), adminToken)).andExpect(status().isNotFound());
    }
}
