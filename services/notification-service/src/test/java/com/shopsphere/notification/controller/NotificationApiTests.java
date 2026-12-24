package com.shopsphere.notification.controller;

import com.shopsphere.notification.entity.Notification;
import com.shopsphere.notification.repository.NotificationRepository;
import com.shopsphere.notification.support.ApiTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Access rules of the notification API: customers see only their own, admins and managers see and filter all. */
class NotificationApiTests extends ApiTestSupport {

    @Autowired
    private NotificationRepository notificationRepository;

    private Notification alicesEmail;
    private Notification bobsEmail;

    @BeforeEach
    void seed() {
        alicesEmail = save("alice", "OrderPlaced", true);
        save("alice", "OrderAudited", false);
        bobsEmail = save("bob", "PaymentSucceeded", true);
    }

    @Test
    void customerListsOnlyOwnNotifications() throws Exception {
        mockMvc.perform(bearer(get("/api/notifications"), token("alice", "ROLE_CUSTOMER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[*].userId").value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is("alice"))));
    }

    @Test
    void customerCannotReadSomeoneElsesNotification() throws Exception {
        mockMvc.perform(bearer(get("/api/notifications/" + alicesEmail.getId()), token("alice", "ROLE_CUSTOMER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subject").value("Subject OrderPlaced"));
        mockMvc.perform(bearer(get("/api/notifications/" + bobsEmail.getId()), token("alice", "ROLE_CUSTOMER")))
                .andExpect(status().isNotFound());
    }

    @Test
    void anonymousAndCustomersAreKeptOutOfAdminApi() throws Exception {
        mockMvc.perform(get("/api/notifications")).andExpect(status().isUnauthorized());
        mockMvc.perform(bearer(get("/api/admin/notifications"), token("alice", "ROLE_CUSTOMER")))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminFiltersByStatusTypeAndUser() throws Exception {
        String admin = token(UUID.randomUUID().toString(), "ROLE_ADMIN");
        mockMvc.perform(bearer(get("/api/admin/notifications"), admin))
                .andExpect(jsonPath("$.content", hasSize(3)));
        mockMvc.perform(bearer(get("/api/admin/notifications").param("status", "SKIPPED"), admin))
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].eventType").value("OrderAudited"));
        mockMvc.perform(bearer(get("/api/admin/notifications").param("userId", "bob").param("eventType", "PaymentSucceeded"), admin))
                .andExpect(jsonPath("$.content", hasSize(1)));
        mockMvc.perform(bearer(get("/api/admin/notifications/" + bobsEmail.getId()), token("m", "ROLE_MANAGER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recipient").value("bob@example.com"));
        mockMvc.perform(bearer(get("/api/admin/notifications").param("status", "BOGUS"), admin))
                .andExpect(status().isBadRequest());
    }

    private Notification save(String userId, String eventType, boolean sent) {
        Notification n = new Notification(UUID.randomUUID(), eventType, "test", userId, Instant.now());
        n.content(userId + "@example.com", "Subject " + eventType, "Body");
        if (sent) {
            n.markSent(1);
        } else {
            n.markSkipped("No email template for " + eventType);
        }
        return notificationRepository.save(n);
    }
}
