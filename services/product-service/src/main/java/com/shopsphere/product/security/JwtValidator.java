package com.shopsphere.product.security;

import com.shopsphere.product.config.JwtProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.DecodingException;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.util.List;

/** Verifies access tokens issued by user-service and extracts the caller's details. */
@Component
public class JwtValidator {

    private static final String CLAIM_TYPE = "type";
    private static final String CLAIM_EMAIL = "email";
    private static final String CLAIM_ROLES = "roles";
    private static final String ACCESS_TOKEN_TYPE = "ACCESS";
    private static final int MIN_KEY_BYTES = 32;

    private final JwtProperties properties;
    private final SecretKey key;

    public JwtValidator(JwtProperties properties) {
        this.properties = properties;
        this.key = buildKey(properties.secret());
    }

    private static SecretKey buildKey(String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException(
                    "security.jwt.secret is not set. Provide the same JWT_SECRET that user-service uses.");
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
    public AuthenticatedUser validateAccessToken(String token) {
        if (token == null || token.isBlank()) {
            throw new JwtException("Token is empty");
        }
        Claims claims = Jwts.parser()
                .verifyWith(key)
                .requireIssuer(properties.issuer())
                .build()
                .parseSignedClaims(token)
                .getPayload();
        if (!ACCESS_TOKEN_TYPE.equals(claims.get(CLAIM_TYPE, String.class))) {
            throw new JwtException("Not an access token");
        }
        if (claims.getSubject() == null || claims.getSubject().isBlank()) {
            throw new JwtException("Token has no subject");
        }
        return new AuthenticatedUser(claims.getSubject(), claims.get(CLAIM_EMAIL, String.class), extractRoles(claims));
    }

    private static List<String> extractRoles(Claims claims) {
        Object roles = claims.get(CLAIM_ROLES);
        if (roles instanceof List<?> list) {
            return list.stream().map(String::valueOf).toList();
        }
        return List.of();
    }
}
