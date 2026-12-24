package com.shopsphere.payment.client;

import com.shopsphere.payment.config.JwtProperties;
import com.shopsphere.payment.security.JwtValidator;
import io.jsonwebtoken.Jwts;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;

/**
 * Signs short-lived service tokens (type SERVICE, role ROLE_SERVICE) with SERVICE_JWT_SECRET for order-service's /internal API.
 * A token is reused until one minute before it expires.
 */
@Component
public class ServiceTokenProvider {

    private static final Duration RENEW_BEFORE_EXPIRY = Duration.ofMinutes(1);

    private final SecretKey key;
    private final String issuer;
    private final String serviceName;
    private final Duration ttl;

    private String token;
    private Instant expiresAt = Instant.EPOCH;

    public ServiceTokenProvider(JwtProperties properties, @Value("${spring.application.name}") String serviceName) {
        this.key = JwtValidator.hmacKey(properties.serviceSecret(), "security.jwt.service-secret (SERVICE_JWT_SECRET)");
        this.issuer = properties.issuer();
        this.serviceName = serviceName;
        this.ttl = properties.serviceTokenTtl();
    }

    public synchronized String token() {
        Instant now = Instant.now();
        if (token == null || !now.isBefore(expiresAt.minus(RENEW_BEFORE_EXPIRY))) {
            expiresAt = now.plus(ttl);
            token = Jwts.builder()
                    .issuer(issuer)
                    .subject(serviceName)
                    .claim("type", "SERVICE")
                    .claim("roles", List.of("ROLE_SERVICE"))
                    .issuedAt(Date.from(now))
                    .expiration(Date.from(expiresAt))
                    .signWith(key)
                    .compact();
        }
        return token;
    }
}
