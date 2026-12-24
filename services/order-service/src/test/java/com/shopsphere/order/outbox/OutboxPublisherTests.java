package com.shopsphere.order.outbox;

import com.shopsphere.order.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The outbox publisher against a real RabbitMQ: events arrive on the exchange with id and type, then count as published. */
class OutboxPublisherTests extends ApiTestSupport {

    @ServiceConnection
    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:4.1-management-alpine");

    static {
        RABBIT.start();
    }

    @Autowired
    private OutboxPublisher publisher;

    @Autowired
    private OutboxRepository outboxRepository;

    @Autowired
    private RabbitTemplate rabbitTemplate;

    @Autowired
    private AmqpAdmin amqpAdmin;

    @Test
    void publishesPendingEventsAndMarksThemSent() throws Exception {
        Queue probe = amqpAdmin.declareQueue();
        amqpAdmin.declareBinding(BindingBuilder.bind(probe)
                .to(new TopicExchange(OutboxConfig.EXCHANGE, true, false)).with("order.#"));

        String token = customerToken("u1");
        setCartItem(token, "p1", 1);
        String orderId = read(checkout(token).andExpect(status().isCreated()), "$.id");

        assertEquals(1, publisher.publishPending());
        assertEquals(0, publisher.publishPending());

        Message message = rabbitTemplate.receive(probe.getName(), 5000);
        assertNotNull(message);
        List<OutboxEvent> events = outboxRepository.findByAggregateIdOrderByCreatedAt(orderId);
        assertEquals(events.getFirst().getId().toString(), message.getMessageProperties().getMessageId());
        assertEquals("OrderPlaced", message.getMessageProperties().getType());
        assertEquals("order.placed", message.getMessageProperties().getReceivedRoutingKey());
        assertTrue(new String(message.getBody(), StandardCharsets.UTF_8).contains("\"eventType\":\"OrderPlaced\""));
        assertNotNull(events.getFirst().getPublishedAt());
        assertEquals(1, events.getFirst().getAttempts());
    }
}
