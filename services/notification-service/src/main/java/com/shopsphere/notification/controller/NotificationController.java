package com.shopsphere.notification.controller;

import com.shopsphere.notification.dto.response.NotificationResponse;
import com.shopsphere.notification.dto.response.PageResponse;
import com.shopsphere.notification.security.CurrentUser;
import com.shopsphere.notification.service.NotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** The caller's own notifications. */
@Tag(name = "Notifications", description = "Emails sent to me")
@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;

    @Operation(summary = "List my notifications", description = "Newest first.")
    @GetMapping
    public PageResponse<NotificationResponse> listMine(@RequestParam(defaultValue = "0") @Min(0) int page,
                                                       @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return notificationService.listMine(CurrentUser.id(), page, size);
    }

    @Operation(summary = "Get one of my notifications")
    @GetMapping("/{notificationId}")
    public NotificationResponse getMine(@PathVariable UUID notificationId) {
        return notificationService.getMine(CurrentUser.id(), notificationId);
    }
}
