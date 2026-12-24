package com.shopsphere.notification.controller;

import com.shopsphere.notification.dto.response.NotificationResponse;
import com.shopsphere.notification.dto.response.PageResponse;
import com.shopsphere.notification.enums.NotificationStatus;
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

/** The full notification log for ADMIN and MANAGER. */
@Tag(name = "Admin notifications", description = "All notifications (ADMIN or MANAGER)")
@RestController
@RequestMapping("/api/admin/notifications")
@RequiredArgsConstructor
public class AdminNotificationController {

    private final NotificationService notificationService;

    @Operation(summary = "List notifications", description = "Optionally filtered by status, event type and user; newest first.")
    @GetMapping
    public PageResponse<NotificationResponse> search(@RequestParam(required = false) NotificationStatus status,
                                                     @RequestParam(required = false) String eventType,
                                                     @RequestParam(required = false) String userId,
                                                     @RequestParam(defaultValue = "0") @Min(0) int page,
                                                     @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return notificationService.search(status, eventType, userId, page, size);
    }

    @Operation(summary = "Get any notification")
    @GetMapping("/{notificationId}")
    public NotificationResponse get(@PathVariable UUID notificationId) {
        return notificationService.get(notificationId);
    }
}
