package com.shopsphere.user.security;

import com.shopsphere.user.config.JwtProperties;
import com.shopsphere.user.enums.TokenType;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.DecodingException;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.UUID;

/** Creates and verifies access and refresh tokens (HMAC-signed with JWT_SECRET). */
@Service
public class JwtService {

    public static final String CLAIM_TYPE = "type";
    public static final String CLAIM_EMAIL = "email";
    public static final String CLAIM_ROLES = "roles";

    private static final int MIN_KEY_BYTES = 32;

    private final JwtProperties properties;
    private final SecretKey signingKey;

    public JwtService(JwtProperties properties) {
        this.properties = properties;
        this.signingKey = buildKey(properties.secret());
    }

    private static SecretKey buildKey(String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException(
                    "security.jwt.secret is not set. Provide a Base64-encoded key via the JWT_SECRET environment variable.");
        }
        byte[] keyBytes;
        try {
            keyBytes = Decoders.BASE64.decode(secret.replaceAll("\\s", ""));
        } catch (DecodingException ex) {
            throw new IllegalStateException("security.jwt.secret must be Base64-encoded.", ex);
        }
        if (keyBytes.length < MIN_KEY_BYTES) {
            throw new IllegalStateException("security.jwt.secret must decode to at least 256 bits (32 bytes).");
        }
        return Keys.hmacShaKeyFor(keyBytes);
    }

    public String generateAccessToken(UserPrincipal principal) {
        return buildToken(principal, TokenType.ACCESS, properties.accessTokenExpiration(), Map.of(
                CLAIM_EMAIL, principal.getEmail(),
                CLAIM_ROLES, principal.getRoleNames()));
    }

    public String generateRefreshToken(UserPrincipal principal) {
        return buildToken(principal, TokenType.REFRESH, properties.refreshTokenExpiration(), Map.of());
    }

    public long getAccessTokenExpiresInSeconds() {
        return properties.accessTokenExpiration().toSeconds();
    }

    public Claims parseAccessToken(String token) {
        return parse(token, TokenType.ACCESS);
    }

    public Claims parseRefreshToken(String token) {
        return parse(token, TokenType.REFRESH);
    }

    public UUID extractUserId(Claims claims) {
        try {
            return UUID.fromString(claims.getSubject());
        } catch (IllegalArgumentException | NullPointerException ex) {
            throw new JwtException("Token subject is not a valid user id");
        }
    }

    private String buildToken(UserPrincipal principal, TokenType type, Duration ttl, Map<String, ?> extraClaims) {
        Instant now = Instant.now();
        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer(properties.issuer())
                .subject(principal.getId().toString())
                .claims(extraClaims)
                .claim(CLAIM_TYPE, type.name())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(ttl)))
                .signWith(signingKey)
                .compact();
    }

    private Claims parse(String token, TokenType expectedType) {
        if (token == null || token.isBlank()) {
            throw new JwtException("Token is empty");
        }
        Claims claims = Jwts.parser()
                .verifyWith(signingKey)
                .requireIssuer(properties.issuer())
                .build()
                .parseSignedClaims(token)
                .getPayload();
        if (!expectedType.name().equals(claims.get(CLAIM_TYPE, String.class))) {
            throw new JwtException("Expected a " + expectedType + " token");
        }
        return claims;
    }
}
