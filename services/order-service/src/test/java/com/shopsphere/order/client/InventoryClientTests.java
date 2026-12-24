package com.shopsphere.order.client;

import com.shopsphere.order.config.JwtProperties;
import com.shopsphere.order.config.OrderProperties;
import com.shopsphere.order.exception.ConflictException;
import com.shopsphere.order.exception.InsufficientStockException;
import com.shopsphere.order.exception.ServiceUnavailableException;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** InventoryClient against a mocked inventory-service: service token, error mapping and idempotent release. */
class InventoryClientTests {

    private static final String SERVICE_SECRET =
            "c2VydmljZS10ZXN0LW9ubHktc2VjcmV0LWZvci1zaG9wc3BoZXJlLXRlc3RzLTEyMzQ1Njc4OTA=";
    private static final String BASE = "http://inventory-service/internal/inventory/reservations";

    private final UUID orderId = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private ServiceTokenProvider tokenProvider;
    private MockRestServiceServer server;
    private InventoryClient client;

    @BeforeEach
    void setUp() {
        tokenProvider = new ServiceTokenProvider(
                new JwtProperties(null, SERVICE_SECRET, "shopsphere", Duration.ofMinutes(5)), "order-service");
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        OrderProperties properties = new OrderProperties(Duration.ofMinutes(14), 50, 100,
                "http://product-service", "http://user-service", "http://inventory-service");
        client = new InventoryClient(builder, properties, tokenProvider);
    }

    @Test
    void serviceTokenIsSignedWithTheServiceSecretAndReused() {
        String token = tokenProvider.token();
        Claims claims = Jwts.parser()
                .verifyWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(SERVICE_SECRET)))
                .requireIssuer("shopsphere")
                .build()
                .parseSignedClaims(token)
                .getPayload();
        assertEquals("order-service", claims.getSubject());
        assertEquals("SERVICE", claims.get("type", String.class));
        assertEquals(List.of("ROLE_SERVICE"), claims.get("roles", List.class));
        assertSame(token, tokenProvider.token());
    }

    @Test
    void reserveSendsServiceTokenAndItems() {
        server.expect(requestTo(BASE))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer " + tokenProvider.token()))
                .andExpect(content().json("{\"orderId\":\"" + orderId + "\",\"items\":[{\"productId\":\"p1\",\"quantity\":2}]}"))
                .andRespond(withStatus(HttpStatus.CREATED));

        client.reserve(orderId, List.of(new ReservationLine("p1", 2)));
        server.verify();
    }

    @Test
    void reserveConflictWithShortagesBecomesInsufficientStock() {
        server.expect(requestTo(BASE)).andRespond(withStatus(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body("{\"status\":409,\"detail\":\"Insufficient stock\",\"unavailable\":[{\"productId\":\"p1\",\"requested\":2,\"available\":1}]}"));

        InsufficientStockException ex = assertThrows(InsufficientStockException.class,
                () -> client.reserve(orderId, List.of(new ReservationLine("p1", 2))));
        assertEquals(1, ex.getShortages().getFirst().available());
    }

    @Test
    void releaseOfMissingReservationIsIgnoredButConfirmConflictsAreReported() {
        server.expect(requestTo(BASE + "/" + orderId + "/release")).andRespond(withStatus(HttpStatus.NOT_FOUND));
        server.expect(requestTo(BASE + "/" + orderId + "/confirm")).andRespond(withStatus(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body("{\"detail\":\"Reservation is RELEASED and cannot be confirmed.\"}"));
        server.expect(requestTo(BASE + "/" + orderId + "/release")).andRespond(withSuccess());

        client.release(orderId);
        ConflictException ex = assertThrows(ConflictException.class, () -> client.confirm(orderId));
        assertEquals("Reservation is RELEASED and cannot be confirmed.", ex.getMessage());
        client.release(orderId);
        server.verify();
    }

    @Test
    void rejectedServiceTokenOrServerErrorMeansUnavailable() {
        server.expect(requestTo(BASE + "/" + orderId + "/confirm")).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        server.expect(requestTo(BASE + "/" + orderId + "/confirm")).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThrows(ServiceUnavailableException.class, () -> client.confirm(orderId));
        assertThrows(ServiceUnavailableException.class, () -> client.confirm(orderId));
    }
}
