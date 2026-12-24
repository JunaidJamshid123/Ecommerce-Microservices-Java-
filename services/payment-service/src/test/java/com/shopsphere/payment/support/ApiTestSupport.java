package com.shopsphere.payment.support;

import com.jayway.jsonpath.JsonPath;
import com.shopsphere.payment.client.OrderClient;
import com.shopsphere.payment.client.OrderSnapshot;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.crypto.SecretKey;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Base class for API tests: starts a PostgreSQL Testcontainer, mocks order-service and empties the table before each test. */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
public abstract class ApiTestSupport {

    public static final String GOOD_CARD = "4242424242424242";
    public static final String DECLINED_CARD = "4000000000000002";

    private static final SecretKey KEY = Keys.hmacShaKeyFor(Decoders.BASE64.decode(
            "dGVzdC1vbmx5LXNlY3JldC1rZXktZm9yLXNob3BzcGhlcmUtdW5pdC10ZXN0cy0xMjM0NTY3ODkw"));

    @ServiceConnection
    protected static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    static {
        POSTGRES.start();
    }

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @MockitoBean
    protected OrderClient orderClient;

    @BeforeEach
    void resetState() {
        jdbcTemplate.update("DELETE FROM outbox_events");
        jdbcTemplate.update("DELETE FROM payments");
    }

    /** Makes order-service report an order with the given owner and status (49.99 USD, expiring in 10 minutes). */
    protected UUID givenOrder(String userId, String status) {
        UUID orderId = UUID.randomUUID();
        when(orderClient.getOrder(orderId)).thenReturn(new OrderSnapshot(orderId, "SS-20261224-TEST" + userId.length(),
                userId, userId + "@example.com", status, "USD", new BigDecimal("49.99"), Instant.now().plusSeconds(600)));
        return orderId;
    }

    protected static String token(String userId, String... roles) {
        return Jwts.builder()
                .issuer("shopsphere")
                .subject(userId)
                .claim("type", "ACCESS")
                .claim("email", userId + "@example.com")
                .claim("roles", List.of(roles))
                .issuedAt(new Date())
                .expiration(Date.from(Instant.now().plusSeconds(600)))
                .signWith(KEY)
                .compact();
    }

    protected static String customerToken(String userId) {
        return token(userId, "ROLE_CUSTOMER");
    }

    protected static String adminToken() {
        return token(UUID.randomUUID().toString(), "ROLE_ADMIN", "ROLE_CUSTOMER");
    }

    protected static <T extends MockHttpServletRequestBuilder> T bearer(T request, String token) {
        request.header("Authorization", "Bearer " + token);
        return request;
    }

    protected ResultActions postJson(String url, String token, String json) throws Exception {
        MockHttpServletRequestBuilder request = post(url).contentType(MediaType.APPLICATION_JSON).content(json);
        return mockMvc.perform(token == null ? request : bearer(request, token));
    }

    protected ResultActions pay(String userId, String key, UUID orderId, String card) throws Exception {
        return pay(userId, key, orderId, card, 12, 2099);
    }

    protected ResultActions pay(String userId, String key, UUID orderId, String card, int month, int year) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/payments")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"orderId\":\"%s\",\"card\":{\"number\":\"%s\",\"expiryMonth\":%d,\"expiryYear\":%d,\"cvc\":\"123\"}}"
                        .formatted(orderId, card, month, year));
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return mockMvc.perform(bearer(request, customerToken(userId)));
    }

    protected static String read(ResultActions result, String jsonPath) throws Exception {
        return String.valueOf((Object) JsonPath.read(result.andReturn().getResponse().getContentAsString(), jsonPath));
    }
}
