package com.shopsphere.user.controller;

import com.shopsphere.user.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.emptyString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** API tests for register, login, refresh and the current user's profile. */
class AuthAndProfileApiTests extends ApiTestSupport {

    @Test
    void registerReturnsTokensAndCustomerRole() throws Exception {
        String email = uniqueEmail();
        register(email)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accessToken", not(emptyString())))
                .andExpect(jsonPath("$.refreshToken", not(emptyString())))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andExpect(jsonPath("$.user.email").value(email))
                .andExpect(jsonPath("$.user.roles", contains("ROLE_CUSTOMER")))
                .andExpect(jsonPath("$.user.password").doesNotExist());
    }

    @Test
    void registerNormalizesEmailAndRejectsDuplicates() throws Exception {
        String email = uniqueEmail();
        register(email.toUpperCase()).andExpect(status().isCreated())
                .andExpect(jsonPath("$.user.email").value(email));
        register(email).andExpect(status().isConflict());
    }

    @Test
    void registerValidatesInput() throws Exception {
        postJson("/api/auth/register", """
                {"firstName":"","lastName":"Doe","email":"not-an-email","password":"short"}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.firstName").exists())
                .andExpect(jsonPath("$.errors.email").exists())
                .andExpect(jsonPath("$.errors.password").exists());
    }

    @Test
    void loginSucceedsOnlyWithCorrectCredentials() throws Exception {
        String email = uniqueEmail();
        register(email).andExpect(status().isCreated());

        login(email, PASSWORD).andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken", not(emptyString())));
        login(email, "WrongPass123").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Invalid email or password."));
        login(uniqueEmail(), PASSWORD).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Invalid email or password."));
    }

    @Test
    void protectedEndpointsRequireAValidAccessToken() throws Exception {
        String email = uniqueEmail();
        ResultActions registered = register(email).andExpect(status().isCreated());
        String accessToken = read(registered, "$.accessToken");
        String refreshToken = read(registered, "$.refreshToken");

        mockMvc.perform(get("/api/users/me")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(bearer(get("/api/users/me"), "not-a-jwt")).andExpect(status().isUnauthorized());
        mockMvc.perform(bearer(get("/api/users/me"), tamperSignature(accessToken))).andExpect(status().isUnauthorized());
        mockMvc.perform(bearer(get("/api/users/me"), refreshToken)).andExpect(status().isUnauthorized());

        mockMvc.perform(bearer(get("/api/users/me"), accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));
    }

    @Test
    void refreshIssuesNewTokensAndRejectsAccessTokens() throws Exception {
        ResultActions registered = register(uniqueEmail()).andExpect(status().isCreated());
        String accessToken = read(registered, "$.accessToken");
        String refreshToken = read(registered, "$.refreshToken");

        postJson("/api/auth/refresh", "{\"refreshToken\":\"%s\"}".formatted(refreshToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken", not(emptyString())));
        postJson("/api/auth/refresh", "{\"refreshToken\":\"%s\"}".formatted(accessToken))
                .andExpect(status().isUnauthorized());
        postJson("/api/auth/refresh", "{\"refreshToken\":\"garbage\"}")
                .andExpect(status().isUnauthorized());
    }

    @Test
    void userCanUpdateProfileAndChangePassword() throws Exception {
        String email = uniqueEmail();
        String token = registerAndGetAccessToken(email);

        mockMvc.perform(bearer(put("/api/users/me"), token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\"Janet\",\"lastName\":\"Smith\",\"phoneNumber\":\"+44 20 7946 0000\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.firstName").value("Janet"))
                .andExpect(jsonPath("$.lastName").value("Smith"));

        mockMvc.perform(bearer(put("/api/users/me/password"), token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"WrongPass123\",\"newPassword\":\"NewSecret456\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(bearer(put("/api/users/me/password"), token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"%s\",\"newPassword\":\"NewSecret456\"}".formatted(PASSWORD)))
                .andExpect(status().isNoContent());

        login(email, PASSWORD).andExpect(status().isUnauthorized());
        login(email, "NewSecret456").andExpect(status().isOk());
    }

    private static String tamperSignature(String token) {
        int i = token.lastIndexOf('.') + 1;
        char replacement = token.charAt(i) == 'A' ? 'B' : 'A';
        return token.substring(0, i) + replacement + token.substring(i + 1);
    }

    @Test
    void healthEndpointIsPublic() throws Exception {
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }
}
