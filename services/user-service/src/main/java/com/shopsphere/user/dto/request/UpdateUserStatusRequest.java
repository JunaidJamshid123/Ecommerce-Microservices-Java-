package com.shopsphere.user.dto.request;

import jakarta.validation.constraints.NotNull;

/** Request body for enabling or disabling a user account. */
public record UpdateUserStatusRequest(

        @NotNull
        Boolean enabled
) {
}
