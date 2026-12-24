package com.shopsphere.user.dto.response;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** User returned by the API (never includes the password hash). */
public record UserResponse(
        UUID id,
        String firstName,
        String lastName,
        String email,
        String phoneNumber,
        boolean enabled,
        boolean emailVerified,
        List<String> roles,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
