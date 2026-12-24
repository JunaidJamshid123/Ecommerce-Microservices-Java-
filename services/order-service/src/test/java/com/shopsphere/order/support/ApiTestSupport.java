package com.shopsphere.order.support;

import com.jayway.jsonpath.JsonPath;
import com.shopsphere.order.client.AddressSnapshot;
import com.shopsphere.order.client.InventoryClient;
import com.shopsphere.order.client.ProductClient;
import com.shopsphere.order.client.ProductSnapshot;
import com.shopsphere.order.client.UserClient;
import com.shopsphere.order.exception.BadRequestException;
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
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Base class for API tests: starts a PostgreSQL Testcontainer, mocks product-, user- and inventory-service
 * and empties the tables before each test. Products are ACTIVE at 10.00 USD unless a test overrides them.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
public abstract class ApiTestSupport {

    private static final SecretKey KEY = Keys.hmacShaKeyFor(Decoders.BASE64.decode(
            "dGVzdC1vbmx5LXNlY3JldC1rZXktZm9yLXNob3BzcGhlcmUtdW5pdC10ZXN0cy0xMjM0NTY3ODkw"));

    private static final SecretKey SERVICE_KEY = Keys.hmacShaKeyFor(Decoders.BASE64.decode(
            "c2VydmljZS10ZXN0LW9ubHktc2VjcmV0LWZvci1zaG9wc3BoZXJlLXRlc3RzLTEyMzQ1Njc4OTA="));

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
    protected ProductClient productClient;

    @MockitoBean
    protected UserClient userClient;

    @MockitoBean
    protected InventoryClient inventoryClient;

    protected final Map<String, ProductSnapshot> products = new ConcurrentHashMap<>();

    @BeforeEach
    void resetState() {
        jdbcTemplate.update("DELETE FROM outbox_events");
        jdbcTemplate.update("DELETE FROM order_status_history");
        jdbcTemplate.update("DELETE FROM order_items");
        jdbcTemplate.update("DELETE FROM orders");
        jdbcTemplate.update("DELETE FROM cart_items");
        jdbcTemplate.update("DELETE FROM carts");
        products.clear();
        when(productClient.getActiveProduct(anyString())).thenAnswer(invocation -> {
            String id = invocation.getArgument(0);
            ProductSnapshot product = products.getOrDefault(id, product(id, "10.00", "USD", "ACTIVE"));
            if (!"ACTIVE".equals(product.status())) {
                throw new BadRequestException("Product " + id + " is not available.");
            }
            return product;
        });
        when(userClient.getAddress(any())).thenAnswer(invocation -> new AddressSnapshot(
                invocation.getArgument(0), "1 Main Street", "Lahore", "Punjab", "Pakistan", "54000"));
    }

    protected static ProductSnapshot product(String id, String price, String currency, String status) {
        return new ProductSnapshot(id, "SKU-" + id.toUpperCase(), "Product " + id, new BigDecimal(price), currency, status);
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

    protected static String serviceToken() {
        return Jwts.builder()
                .issuer("shopsphere")
                .subject("payment-service")
                .claim("type", "SERVICE")
                .claim("roles", List.of("ROLE_SERVICE"))
                .issuedAt(new Date())
                .expiration(Date.from(Instant.now().plusSeconds(300)))
                .signWith(SERVICE_KEY)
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

    protected ResultActions setCartItem(String token, String productId, int quantity) throws Exception {
        return mockMvc.perform(bearer(put("/api/cart/items/" + productId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"quantity\":" + quantity + "}"), token));
    }

    protected ResultActions checkout(String token) throws Exception {
        return postJson("/api/orders/checkout", token, "{\"addressId\":\"" + UUID.randomUUID() + "\"}");
    }

    protected static String read(ResultActions result, String jsonPath) throws Exception {
        return String.valueOf((Object) JsonPath.read(result.andReturn().getResponse().getContentAsString(), jsonPath));
    }
}
