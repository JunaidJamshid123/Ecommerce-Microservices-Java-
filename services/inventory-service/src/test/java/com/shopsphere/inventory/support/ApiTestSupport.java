package com.shopsphere.inventory.support;

import com.jayway.jsonpath.JsonPath;
import com.shopsphere.inventory.client.ProductClient;
import com.shopsphere.inventory.client.ProductInfo;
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
import org.testcontainers.mysql.MySQLContainer;

import javax.crypto.SecretKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Base class for API tests: starts a MySQL Testcontainer, mocks product-service
 * and empties the tables before each test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
public abstract class ApiTestSupport {

    private static final String TEST_SECRET =
            "dGVzdC1vbmx5LXNlY3JldC1rZXktZm9yLXNob3BzcGhlcmUtdW5pdC10ZXN0cy0xMjM0NTY3ODkw";
    private static final SecretKey KEY = Keys.hmacShaKeyFor(Decoders.BASE64.decode(TEST_SECRET));
    private static final SecretKey SERVICE_KEY = Keys.hmacShaKeyFor(Decoders.BASE64.decode(
            "c2VydmljZS10ZXN0LW9ubHktc2VjcmV0LWZvci1zaG9wc3BoZXJlLXRlc3RzLTEyMzQ1Njc4OTA="));

    @ServiceConnection
    protected static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4");

    static {
        MYSQL.start();
    }

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @MockitoBean
    protected ProductClient productClient;

    @BeforeEach
    void resetState() {
        jdbcTemplate.update("DELETE FROM stock_reservation_items");
        jdbcTemplate.update("DELETE FROM stock_reservations");
        jdbcTemplate.update("DELETE FROM stock_movements");
        jdbcTemplate.update("DELETE FROM inventory_items");
        when(productClient.getProduct(anyString()))
                .thenAnswer(invocation -> {
                    String id = invocation.getArgument(0);
                    return new ProductInfo(id, "SKU-" + id.toUpperCase(), "Product " + id, "ACTIVE");
                });
    }

    protected static String token(String userId, String... roles) {
        return Jwts.builder()
                .issuer("shopsphere")
                .subject(userId)
                .claim("type", "ACCESS")
                .claim("email", "test@example.com")
                .claim("roles", List.of(roles))
                .issuedAt(new Date())
                .expiration(Date.from(Instant.now().plusSeconds(600)))
                .signWith(KEY)
                .compact();
    }

    protected static String serviceToken() {
        return Jwts.builder()
                .issuer("shopsphere")
                .subject("order-service")
                .claim("type", "SERVICE")
                .claim("roles", List.of("ROLE_SERVICE"))
                .issuedAt(new Date())
                .expiration(Date.from(Instant.now().plusSeconds(300)))
                .signWith(SERVICE_KEY)
                .compact();
    }

    protected static String adminToken() {
        return token(UUID.randomUUID().toString(), "ROLE_ADMIN", "ROLE_CUSTOMER");
    }

    protected static String managerToken() {
        return token(UUID.randomUUID().toString(), "ROLE_MANAGER", "ROLE_CUSTOMER");
    }

    protected static String customerToken() {
        return token(UUID.randomUUID().toString(), "ROLE_CUSTOMER");
    }

    protected static <T extends MockHttpServletRequestBuilder> T bearer(T request, String token) {
        request.header("Authorization", "Bearer " + token);
        return request;
    }

    protected ResultActions postJson(String url, String token, String json) throws Exception {
        MockHttpServletRequestBuilder request = post(url).contentType(MediaType.APPLICATION_JSON).content(json);
        return mockMvc.perform(token == null ? request : bearer(request, token));
    }

    protected static String read(ResultActions result, String jsonPath) throws Exception {
        return String.valueOf((Object) JsonPath.read(result.andReturn().getResponse().getContentAsString(), jsonPath));
    }

    protected void createStock(String productId, int quantity) throws Exception {
        postJson("/api/admin/inventory", adminToken(),
                "{\"productId\":\"%s\",\"initialQuantity\":%d}".formatted(productId, quantity))
                .andExpect(status().isCreated());
    }

    protected ResultActions reserve(String orderId, String itemsJson) throws Exception {
        return postJson("/internal/inventory/reservations", serviceToken(),
                "{\"orderId\":\"%s\",\"items\":%s}".formatted(orderId, itemsJson));
    }
}
