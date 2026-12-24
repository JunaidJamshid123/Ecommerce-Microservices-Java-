package com.shopsphere.gateway.ratelimit;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;

import java.net.InetSocketAddress;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Checks which key each request is rate-limited under. */
class RateLimitConfigTests {

    private static final InetSocketAddress CLIENT = new InetSocketAddress("203.0.113.7", 50000);

    private static String key(KeyResolver resolver, MockServerHttpRequest.BaseBuilder<?> request) {
        return resolver.resolve(MockServerWebExchange.from(request.remoteAddress(CLIENT))).block();
    }

    @Test
    void loggedInCallerIsLimitedByUserId() {
        KeyResolver resolver = new RateLimitConfig(0).userOrIpKeyResolver();
        assertEquals("user:42", key(resolver, MockServerHttpRequest.get("/api/users/me").header("X-User-Id", "42")));
    }

    @Test
    void anonymousCallerIsLimitedByIp() {
        KeyResolver resolver = new RateLimitConfig(0).userOrIpKeyResolver();
        assertEquals("ip:203.0.113.7", key(resolver, MockServerHttpRequest.get("/api/products")));
    }

    @Test
    void authRouteIgnoresUserHeader() {
        KeyResolver resolver = new RateLimitConfig(0).ipKeyResolver();
        assertEquals("ip:203.0.113.7",
                key(resolver, MockServerHttpRequest.post("/api/auth/login").header("X-User-Id", "42")));
    }

    @Test
    void forwardedForIsIgnoredWithoutTrustedProxies() {
        KeyResolver resolver = new RateLimitConfig(0).ipKeyResolver();
        assertEquals("ip:203.0.113.7",
                key(resolver, MockServerHttpRequest.post("/api/auth/login").header("X-Forwarded-For", "198.51.100.1")));
    }

    @Test
    void forwardedForIsUsedBehindATrustedProxy() {
        KeyResolver resolver = new RateLimitConfig(1).ipKeyResolver();
        assertEquals("ip:198.51.100.1",
                key(resolver, MockServerHttpRequest.post("/api/auth/login").header("X-Forwarded-For", "198.51.100.1")));
    }
}
