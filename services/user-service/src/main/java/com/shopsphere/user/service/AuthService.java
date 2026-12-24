package com.shopsphere.user.service;

import com.shopsphere.user.dto.request.LoginRequest;
import com.shopsphere.user.dto.request.RefreshTokenRequest;
import com.shopsphere.user.dto.request.RegisterRequest;
import com.shopsphere.user.dto.response.AuthResponse;
import com.shopsphere.user.entity.Role;
import com.shopsphere.user.entity.User;
import com.shopsphere.user.enums.RoleName;
import com.shopsphere.user.exception.DuplicateResourceException;
import com.shopsphere.user.exception.InvalidTokenException;
import com.shopsphere.user.mapper.UserMapper;
import com.shopsphere.user.repository.RoleRepository;
import com.shopsphere.user.repository.UserRepository;
import com.shopsphere.user.security.JwtService;
import com.shopsphere.user.security.UserPrincipal;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import com.shopsphere.user.outbox.OutboxService;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.UUID;

/** Business logic for registration, login and token refresh. */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final UserMapper userMapper;
    private final OutboxService outboxService;

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String email = normalizeEmail(request.email());
        if (userRepository.existsByEmail(email)) {
            throw new DuplicateResourceException("An account with this email already exists.");
        }

        Role customerRole = roleRepository.findByName(RoleName.ROLE_CUSTOMER.name())
                .orElseThrow(() -> new IllegalStateException("Role " + RoleName.ROLE_CUSTOMER + " is not seeded"));

        User user = new User();
        user.setFirstName(request.firstName().trim());
        user.setLastName(request.lastName().trim());
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode(request.password()));
        user.setPhoneNumber(blankToNull(request.phoneNumber()));
        user.addRole(customerRole);

        User saved = userRepository.saveAndFlush(user);
        outboxService.record("UserRegistered", "user.registered", String.valueOf(saved.getId()), String.valueOf(saved.getId()),
                saved.getEmail(), Map.of("firstName", saved.getFirstName(), "lastName", saved.getLastName()));
        log.info("Registered user {}", saved.getId());
        return issueTokens(saved);
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        Authentication authentication = authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(normalizeEmail(request.email()), request.password()));
        UserPrincipal principal = (UserPrincipal) authentication.getPrincipal();
        return issueTokens(loadUser(principal.getId()));
    }

    @Transactional(readOnly = true)
    public AuthResponse refresh(RefreshTokenRequest request) {
        UUID userId;
        try {
            Claims claims = jwtService.parseRefreshToken(request.refreshToken());
            userId = jwtService.extractUserId(claims);
        } catch (JwtException | IllegalArgumentException ex) {
            throw new InvalidTokenException("Invalid or expired refresh token.");
        }

        User user = userRepository.findWithRolesById(userId)
                .orElseThrow(() -> new InvalidTokenException("Invalid or expired refresh token."));
        if (!user.isEnabled()) {
            throw new InvalidTokenException("This account is disabled.");
        }
        return issueTokens(user);
    }

    private AuthResponse issueTokens(User user) {
        UserPrincipal principal = UserPrincipal.from(user);
        return AuthResponse.bearer(
                jwtService.generateAccessToken(principal),
                jwtService.generateRefreshToken(principal),
                jwtService.getAccessTokenExpiresInSeconds(),
                userMapper.toResponse(user));
    }

    private User loadUser(UUID id) {
        return userRepository.findWithRolesById(id)
                .orElseThrow(() -> new IllegalStateException("Authenticated user no longer exists: " + id));
    }

    static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
