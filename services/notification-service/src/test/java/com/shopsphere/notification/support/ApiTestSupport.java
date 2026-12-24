package com.shopsphere.notification.support;

import com.shopsphere.notification.config.RabbitTopology;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/** Base class: starts PostgreSQL and RabbitMQ Testcontainers, mocks the SMTP sender, empties table and queues before each test. */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
public abstract class ApiTestSupport {

    private static final SecretKey KEY = Keys.hmacShaKeyFor(Decoders.BASE64.decode(
            "dGVzdC1vbmx5LXNlY3JldC1rZXktZm9yLXNob3BzcGhlcmUtdW5pdC10ZXN0cy0xMjM0NTY3ODkw"));

    @ServiceConnection
    protected static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    @ServiceConnection
    protected static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:4.1-management-alpine");

    static {
        POSTGRES.start();
        RABBIT.start();
    }

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @Autowired
    protected RabbitTemplate rabbitTemplate;

    @Autowired
    protected AmqpAdmin amqpAdmin;

    @MockitoBean
    protected JavaMailSender mailSender;

    @BeforeEach
    void resetState() {
        amqpAdmin.purgeQueue(RabbitTopology.RETRY_QUEUE, false);
        amqpAdmin.purgeQueue(RabbitTopology.DEAD_LETTER_QUEUE, false);
        jdbcTemplate.update("DELETE FROM notifications");
    }

    /** Publishes an event envelope to the events exchange, as the outbox publishers do. */
    protected UUID publish(String eventType, String routingKey, String userId, String email, String dataJson) {
        UUID eventId = UUID.randomUUID();
        String json = """
                {"eventId":"%s","eventType":"%s","occurredAt":"%s","source":"test","userId":%s,"email":%s,"data":%s}"""
                .formatted(eventId, eventType, Instant.now(), quote(userId), quote(email), dataJson);
        publishRaw(routingKey, json, eventId.toString());
        return eventId;
    }

    protected void publishRaw(String routingKey, String body, String messageId) {
        Message message = MessageBuilder.withBody(body.getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setMessageId(messageId)
                .build();
        rabbitTemplate.send(RabbitTopology.EXCHANGE, routingKey, message);
    }

    private static String quote(String value) {
        return value == null ? "null" : "\"" + value + "\"";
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

    protected static <T extends MockHttpServletRequestBuilder> T bearer(T request, String token) {
        request.header("Authorization", "Bearer " + token);
        return request;
    }
}
