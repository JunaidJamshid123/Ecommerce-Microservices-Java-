package com.shopsphere.notification.security;

import com.shopsphere.notification.config.JwtProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.DecodingException;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.util.List;

/** Verifies user access tokens issued by user-service (signature, issuer, type ACCESS, subject). */
@Component
public class JwtValidator {

    private static final String CLAIM_TYPE = "type";
    private static final String CLAIM_EMAIL = "email";
    private static final String CLAIM_ROLES = "roles";
    private static final String ACCESS_TOKEN_TYPE = "ACCESS";
    private static final int MIN_KEY_BYTES = 32;

    private final JwtProperties properties;
    private final SecretKey userKey;

    public JwtValidator(JwtProperties properties) {
        this.properties = properties;
        this.userKey = hmacKey(properties.secret(), "security.jwt.secret (JWT_SECRET)");
    }

    /** Decodes a Base64 HMAC secret, failing fast when it is missing or shorter than 256 bits. */
    public static SecretKey hmacKey(String secret, String name) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException(name + " is not set.");
        }
        byte[] keyBytes;
        try {
            keyBytes = Decoders.BASE64.decode(secret.replaceAll("\\s", ""));
        } catch (DecodingException ex) {
            throw new IllegalStateException(name + " must be Base64-encoded.", ex);
        }
        if (keyBytes.length < MIN_KEY_BYTES) {
            throw new IllegalStateException(name + " must decode to at least 256 bits (32 bytes).");
        }
        return Keys.hmacShaKeyFor(keyBytes);
    }

    public AuthenticatedUser validateAccessToken(String token) {
        Claims claims = parse(token, userKey, ACCESS_TOKEN_TYPE);
        return new AuthenticatedUser(claims.getSubject(), claims.get(CLAIM_EMAIL, String.class), extractRoles(claims));
    }

    private Claims parse(String token, SecretKey key, String expectedType) {
        if (token == null || token.isBlank()) {
            throw new JwtException("Token is empty");
        }
        Claims claims = Jwts.parser()
                .verifyWith(key)
                .requireIssuer(properties.issuer())
                .build()
                .parseSignedClaims(token)
                .getPayload();
        if (!expectedType.equals(claims.get(CLAIM_TYPE, String.class))) {
            throw new JwtException("Expected a " + expectedType + " token");
        }
        if (claims.getSubject() == null || claims.getSubject().isBlank()) {
            throw new JwtException("Token has no subject");
        }
        return claims;
    }

    private static List<String> extractRoles(Claims claims) {
        Object roles = claims.get(CLAIM_ROLES);
        if (roles instanceof List<?> list) {
            return list.stream().map(String::valueOf).toList();
        }
        return List.of();
    }
}
