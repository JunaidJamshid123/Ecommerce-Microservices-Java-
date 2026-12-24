package com.shopsphere.user.controller;

import com.shopsphere.user.dto.request.LoginRequest;
import com.shopsphere.user.dto.request.RefreshTokenRequest;
import com.shopsphere.user.dto.request.RegisterRequest;
import com.shopsphere.user.dto.response.AuthResponse;
import com.shopsphere.user.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Public endpoints under /api/auth: register, login and refresh tokens. */
@Tag(name = "Authentication", description = "Register, log in and refresh tokens (public)")
@SecurityRequirements
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @Operation(summary = "Register a new customer", description = "Creates a ROLE_CUSTOMER account and returns an access and a refresh token.")
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse register(@Valid @RequestBody RegisterRequest request) {
        return authService.register(request);
    }

    @Operation(summary = "Log in", description = "Returns an access token (15 min) and a refresh token (7 days).")
    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    @Operation(summary = "Refresh tokens", description = "Exchanges a valid refresh token for a new access and refresh token.")
    @PostMapping("/refresh")
    public AuthResponse refresh(@Valid @RequestBody RefreshTokenRequest request) {
        return authService.refresh(request);
    }
}
