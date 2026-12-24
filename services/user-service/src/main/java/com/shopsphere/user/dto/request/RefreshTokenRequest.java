package com.shopsphere.user.dto.request;

import jakarta.validation.constraints.NotBlank;

/** Request body for exchanging a refresh token for new tokens. */
public record RefreshTokenRequest(

        @NotBlank
        String refreshToken
) {

    @Override
    public String toString() {
        return "RefreshTokenRequest[refreshToken=***]";
    }
}
