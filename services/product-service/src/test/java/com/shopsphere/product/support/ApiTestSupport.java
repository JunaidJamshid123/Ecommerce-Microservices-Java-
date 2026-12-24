package com.shopsphere.product.support;

import com.jayway.jsonpath.JsonPath;
import com.shopsphere.product.entity.Category;
import com.shopsphere.product.entity.Product;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mongodb.MongoDBContainer;

import javax.crypto.SecretKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Base class for API tests: starts a MongoDB Testcontainer, clears it before each test
 * and creates signed tokens for test users.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
public abstract class ApiTestSupport {

    private static final String TEST_SECRET =
            "dGVzdC1vbmx5LXNlY3JldC1rZXktZm9yLXNob3BzcGhlcmUtdW5pdC10ZXN0cy0xMjM0NTY3ODkw";
    private static final SecretKey KEY = Keys.hmacShaKeyFor(Decoders.BASE64.decode(TEST_SECRET));

    @ServiceConnection
    protected static final MongoDBContainer MONGO = new MongoDBContainer("mongo:8.0");

    static {
        MONGO.start();
    }

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected MongoTemplate mongoTemplate;

    @BeforeEach
    void cleanDatabase() {
        mongoTemplate.remove(new org.springframework.data.mongodb.core.query.Query(), Product.class);
        mongoTemplate.remove(new org.springframework.data.mongodb.core.query.Query(), Category.class);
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
        return mockMvc.perform(bearer(post(url), token).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    protected static String read(ResultActions result, String jsonPath) throws Exception {
        Object value = JsonPath.read(result.andReturn().getResponse().getContentAsString(), jsonPath);
        return String.valueOf(value);
    }

    protected String createCategory(String name, String parentId) throws Exception {
        String parent = parentId == null ? "null" : "\"" + parentId + "\"";
        return read(postJson("/api/admin/categories", adminToken(),
                "{\"name\":\"%s\",\"parentId\":%s}".formatted(name, parent))
                .andExpect(status().isCreated()), "$.id");
    }

    protected String createProduct(String sku, String name, String brand, String categoryId,
                                   String price, String status, String... tags) throws Exception {
        String tagJson = tags.length == 0 ? "[]" : "[\"" + String.join("\",\"", tags) + "\"]";
        return read(postJson("/api/admin/products", adminToken(), """
                {"sku":"%s","name":"%s","brand":"%s","categoryId":"%s","price":%s,"status":"%s",
                 "description":"A fine %s","tags":%s,"attributes":{"Color":"Black","Weight":"1 kg"},
                 "images":["https://cdn.example.com/%s.jpg"]}
                """.formatted(sku, name, brand, categoryId, price, status, name, tagJson, sku))
                .andExpect(status().isCreated()), "$.id");
    }
}
