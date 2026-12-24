package com.shopsphere.user.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.Set;

/** Request body for replacing a user's roles (names ignore case; the ROLE_ prefix is optional). */
public record UpdateUserRolesRequest(

        @NotEmpty
        Set<@NotBlank String> roles
) {
}
