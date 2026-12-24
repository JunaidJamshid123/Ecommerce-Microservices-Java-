package com.shopsphere.gateway.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import javax.crypto.SecretKey;
import java.net.URI;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Unit tests for the gateway's JWT filter: public paths, token checks, admin paths and header handling. */
class JwtAuthenticationFilterTests {

    private static final String SECRET =
            "dGVzdC1vbmx5LXNlY3JldC1rZXktZm9yLXNob3BzcGhlcmUtdW5pdC10ZXN0cy0xMjM0NTY3ODkw";
    private static final SecretKey KEY = Keys.hmacShaKeyFor(Decoders.BASE64.decode(SECRET));

    private final JwtAuthenticationFilter filter =
            new JwtAuthenticationFilter(new JwtValidator(new JwtProperties(SECRET, "shopsphere")));

    private final AtomicReference<ServerHttpRequest> forwarded = new AtomicReference<>();
    private final GatewayFilterChain chain = exchange -> {
        forwarded.set(exchange.getRequest());
        return Mono.empty();
    };

    private ServerWebExchange run(MockServerHttpRequest request) {
        MockServerWebExchange exchange = MockServerWebExchange.from(request);
        filter.filter(exchange, chain).block();
        return exchange;
    }

    private static String token(String type, String issuer, Instant expiresAt, List<String> roles) {
        return Jwts.builder()
                .issuer(issuer)
                .subject(UUID.randomUUID().toString())
                .claim("type", type)
                .claim("email", "jane@example.com")
                .claim("roles", roles)
                .issuedAt(new Date())
                .expiration(Date.from(expiresAt))
                .signWith(KEY)
                .compact();
    }

    private static String validToken(List<String> roles) {
        return token("ACCESS", "shopsphere", Instant.now().plusSeconds(600), roles);
    }

    @Test
    void publicEndpointsPassWithoutToken() {
        ServerWebExchange exchange = run(MockServerHttpRequest.post("/api/auth/login").build());
        assertNotNull(forwarded.get());
        assertNull(exchange.getResponse().getStatusCode());
    }

    @Test
    void apiDocsPassWithoutToken() {
        ServerWebExchange exchange = run(MockServerHttpRequest.get("/docs/product-service/v3/api-docs").build());
        assertNotNull(forwarded.get());
        assertNull(exchange.getResponse().getStatusCode());
    }

    @Test
    void missingTokenIsRejected() {
        ServerWebExchange exchange = run(MockServerHttpRequest.get("/api/users/me").build());
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
        assertNull(forwarded.get());
    }

    @Test
    void invalidTokensAreRejected() {
        List<String> badTokens = List.of(
                "garbage",
                token("ACCESS", "shopsphere", Instant.now().minusSeconds(60), List.of("ROLE_CUSTOMER")),
                token("REFRESH", "shopsphere", Instant.now().plusSeconds(600), List.of()),
                token("ACCESS", "someone-else", Instant.now().plusSeconds(600), List.of("ROLE_CUSTOMER")),
                Jwts.builder().subject("x").claim("type", "ACCESS").issuer("shopsphere")
                        .signWith(Keys.hmacShaKeyFor(new byte[64])).compact());

        for (String bad : badTokens) {
            forwarded.set(null);
            ServerWebExchange exchange = run(MockServerHttpRequest.get("/api/orders/1")
                    .header("Authorization", "Bearer " + bad).build());
            assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode(), bad);
            assertNull(forwarded.get());
        }
    }

    @Test
    void validTokenIsForwardedWithUserHeadersAndSpoofedHeadersAreReplaced() {
        run(MockServerHttpRequest.get("/api/orders/1")
                .header("Authorization", "Bearer " + validToken(List.of("ROLE_CUSTOMER")))
                .header(JwtAuthenticationFilter.USER_ROLES_HEADER, "ROLE_ADMIN")
                .build());

        ServerHttpRequest request = forwarded.get();
        assertNotNull(request);
        assertEquals("ROLE_CUSTOMER", request.getHeaders().getFirst(JwtAuthenticationFilter.USER_ROLES_HEADER));
        assertEquals(1, request.getHeaders().get(JwtAuthenticationFilter.USER_ROLES_HEADER).size());
        assertEquals("jane@example.com", request.getHeaders().getFirst(JwtAuthenticationFilter.USER_EMAIL_HEADER));
        assertNotNull(request.getHeaders().getFirst(JwtAuthenticationFilter.USER_ID_HEADER));
        assertTrue(request.getHeaders().getFirst("Authorization").startsWith("Bearer "));
    }

    @Test
    void spoofedHeadersAreRemovedOnPublicEndpoints() {
        run(MockServerHttpRequest.post("/api/auth/login")
                .header(JwtAuthenticationFilter.USER_ID_HEADER, UUID.randomUUID().toString()).build());
        assertNull(forwarded.get().getHeaders().getFirst(JwtAuthenticationFilter.USER_ID_HEADER));
    }

    @Test
    void catalogReadsArePublicButWritesNeedAToken() {
        for (String path : List.of("/api/products", "/api/products/123", "/api/products/slug/x",
                "/api/categories", "/api/categories/abc", "/api/inventory/products/p1",
                "/api/inventory/availability")) {
            forwarded.set(null);
            ServerWebExchange exchange = run(MockServerHttpRequest.get(path).build());
            assertNotNull(forwarded.get(), path);
            assertNull(exchange.getResponse().getStatusCode(), path);
        }

        ServerWebExchange post = run(MockServerHttpRequest.post("/api/products").build());
        assertEquals(HttpStatus.UNAUTHORIZED, post.getResponse().getStatusCode());

        forwarded.set(null);
        ServerWebExchange lookalike = run(MockServerHttpRequest.get("/api/productsX").build());
        assertEquals(HttpStatus.UNAUTHORIZED, lookalike.getResponse().getStatusCode());
        assertNull(forwarded.get());
    }

    @Test
    void catalogAdminPathsRequireAdminOrManager() {
        ServerWebExchange anonymous = run(MockServerHttpRequest.get("/api/admin/products").build());
        assertEquals(HttpStatus.UNAUTHORIZED, anonymous.getResponse().getStatusCode());

        ServerWebExchange customer = run(MockServerHttpRequest.post("/api/admin/categories")
                .header("Authorization", "Bearer " + validToken(List.of("ROLE_CUSTOMER"))).build());
        assertEquals(HttpStatus.FORBIDDEN, customer.getResponse().getStatusCode());
        assertNull(forwarded.get());

        ServerWebExchange inventoryAdmin = run(MockServerHttpRequest.get("/api/admin/inventory")
                .header("Authorization", "Bearer " + validToken(List.of("ROLE_CUSTOMER"))).build());
        assertEquals(HttpStatus.FORBIDDEN, inventoryAdmin.getResponse().getStatusCode());
        assertNull(forwarded.get());

        ServerWebExchange inventoryWrite = run(MockServerHttpRequest.post("/api/inventory/products/p1").build());
        assertEquals(HttpStatus.UNAUTHORIZED, inventoryWrite.getResponse().getStatusCode());
    }

    @Test
    void dotSegmentsAreRejected() {
        for (String path : List.of("/api/products/../admin/users", "/api/products/%2e%2e/admin/users",
                "/api/categories/./x")) {
            forwarded.set(null);
            ServerWebExchange exchange = run(MockServerHttpRequest.method(HttpMethod.GET, URI.create(path)).build());
            assertEquals(HttpStatus.BAD_REQUEST, exchange.getResponse().getStatusCode(), path);
            assertNull(forwarded.get(), path);
        }
    }

    @Test
    void adminPathsRequireAdminOrManagerRole() {
        ServerWebExchange customer = run(MockServerHttpRequest.get("/api/admin/users")
                .header("Authorization", "Bearer " + validToken(List.of("ROLE_CUSTOMER"))).build());
        assertEquals(HttpStatus.FORBIDDEN, customer.getResponse().getStatusCode());
        assertNull(forwarded.get());

        run(MockServerHttpRequest.get("/api/admin/users")
                .header("Authorization", "Bearer " + validToken(List.of("ROLE_MANAGER"))).build());
        assertNotNull(forwarded.get());
    }
}
