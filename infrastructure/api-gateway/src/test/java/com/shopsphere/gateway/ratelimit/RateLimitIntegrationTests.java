package com.shopsphere.gateway.ratelimit;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.crypto.SecretKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Real requests through the gateway with Redis in a Testcontainer. No services run, so allowed
 * requests end in 503 (no instance) and rate-limited ones get 429.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "security.jwt.secret=" + RateLimitIntegrationTests.SECRET,
        "spring.cloud.config.enabled=false",
        "eureka.client.enabled=false",
        "rate-limit.standard.replenish-rate=1",
        "rate-limit.standard.burst-capacity=3"
})
class RateLimitIntegrationTests {

    static final String SECRET = "dGVzdC1vbmx5LXNlY3JldC1rZXktZm9yLXNob3BzcGhlcmUtdW5pdC10ZXN0cy0xMjM0NTY3ODkw";
    private static final SecretKey KEY = Keys.hmacShaKeyFor(Decoders.BASE64.decode(SECRET));

    @Container
    @ServiceConnection(name = "redis")
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:8.0").withExposedPorts(6379);

    @LocalServerPort
    private int port;

    private WebTestClient client;

    @BeforeEach
    void setUp() {
        client = WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    @Test
    void loginAllowsBurstOfFiveThenReturns429() {
        List<HttpStatus> statuses = IntStream.range(0, 6).mapToObj(i -> login()).toList();

        statuses.subList(0, 5).forEach(status -> assertNotEquals(HttpStatus.TOO_MANY_REQUESTS, status));
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, statuses.get(5));
    }

    @Test
    void eachUserHasTheirOwnBucket() {
        String alice = token();
        String bob = token();

        assertTrue(burstUntilLimited(alice), "alice should eventually be limited");
        assertNotEquals(HttpStatus.TOO_MANY_REQUESTS, get("/api/users/me", bob));
    }

    @Test
    void anonymousCallersAreLimitedByIpAndSeeRateLimitHeaders() {
        client.get().uri("/api/products").exchange()
                .expectHeader().valueEquals("X-RateLimit-Burst-Capacity", "3")
                .expectHeader().exists("X-RateLimit-Remaining");

        assertTrue(burstUntilLimited(null), "anonymous IP should eventually be limited");
    }

    private boolean burstUntilLimited(String token) {
        String path = token == null ? "/api/products" : "/api/users/me";
        return IntStream.range(0, 8).mapToObj(i -> get(path, token)).anyMatch(HttpStatus.TOO_MANY_REQUESTS::equals);
    }

    private HttpStatus login() {
        return HttpStatus.valueOf(client.post().uri("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"email\":\"a@example.com\",\"password\":\"secret123\"}")
                .exchange().returnResult(String.class).getStatus().value());
    }

    private HttpStatus get(String path, String token) {
        WebTestClient.RequestHeadersSpec<?> request = client.get().uri(path);
        if (token != null) {
            request = request.header("Authorization", "Bearer " + token);
        }
        return HttpStatus.valueOf(request.exchange().returnResult(String.class).getStatus().value());
    }

    private static String token() {
        return Jwts.builder()
                .issuer("shopsphere")
                .subject(UUID.randomUUID().toString())
                .claim("type", "ACCESS")
                .claim("email", "user@example.com")
                .claim("roles", List.of("ROLE_CUSTOMER"))
                .issuedAt(new Date())
                .expiration(Date.from(Instant.now().plusSeconds(600)))
                .signWith(KEY)
                .compact();
    }
}
