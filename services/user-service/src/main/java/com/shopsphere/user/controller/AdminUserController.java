package com.shopsphere.user.controller;

import com.shopsphere.user.dto.request.UpdateUserRolesRequest;
import com.shopsphere.user.dto.request.UpdateUserStatusRequest;
import com.shopsphere.user.dto.response.PageResponse;
import com.shopsphere.user.dto.response.UserResponse;
import com.shopsphere.user.security.UserPrincipal;
import com.shopsphere.user.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Admin endpoints under /api/admin/users: list, view, enable/disable, change roles and delete users. */
@Tag(name = "User administration", description = "ADMIN or MANAGER; changes are ADMIN only")
@RestController
@RequestMapping("/api/admin/users")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('ADMIN', 'MANAGER')")
public class AdminUserController {

    private final UserService userService;

    @Operation(summary = "List users")
    @GetMapping
    public PageResponse<UserResponse> listUsers(@RequestParam(defaultValue = "0") @Min(0) int page,
                                                @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return userService.listUsers(page, size);
    }

    @Operation(summary = "Get a user")
    @GetMapping("/{userId}")
    public UserResponse getUser(@PathVariable UUID userId) {
        return userService.getUser(userId);
    }

    @Operation(summary = "Enable or disable a user", description = "ADMIN only. A disabled user can no longer log in or use existing tokens.")
    @PatchMapping("/{userId}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public UserResponse updateStatus(@AuthenticationPrincipal UserPrincipal admin,
                                     @PathVariable UUID userId,
                                     @Valid @RequestBody UpdateUserStatusRequest request) {
        return userService.updateStatus(admin.getId(), userId, request);
    }

    @Operation(summary = "Replace a user's roles", description = "ADMIN only. Role names ignore case; the ROLE_ prefix is optional.")
    @PutMapping("/{userId}/roles")
    @PreAuthorize("hasRole('ADMIN')")
    public UserResponse updateRoles(@AuthenticationPrincipal UserPrincipal admin,
                                    @PathVariable UUID userId,
                                    @Valid @RequestBody UpdateUserRolesRequest request) {
        return userService.updateRoles(admin.getId(), userId, request);
    }

    @Operation(summary = "Delete a user", description = "ADMIN only.")
    @DeleteMapping("/{userId}")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteUser(@AuthenticationPrincipal UserPrincipal admin, @PathVariable UUID userId) {
        userService.deleteUser(admin.getId(), userId);
    }
}
