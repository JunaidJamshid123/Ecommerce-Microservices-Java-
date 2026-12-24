package com.shopsphere.user.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

/** Request body for logging in with email and password. */
public record LoginRequest(

        @NotBlank @Email
        String email,

        @NotBlank
        String password
) {

    @Override
    public String toString() {
        return "LoginRequest[email=" + email + "]";
    }
}
