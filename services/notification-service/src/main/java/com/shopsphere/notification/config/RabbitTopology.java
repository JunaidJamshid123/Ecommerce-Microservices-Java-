package com.shopsphere.notification.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.FanoutExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Queues: notification.events (bound to order.#, payment.#, user.#) → on failure dead-lettered to notification.events.retry,
 * which waits retry-delay and sends the message back; after max-retries the listener moves it to notification.events.dlq.
 */
@Configuration
public class RabbitTopology {

    public static final String EXCHANGE = "shopsphere.events";
    public static final String UNROUTED = "shopsphere.events.unrouted";
    public static final String EVENTS_QUEUE = "notification.events";
    public static final String RETRY_QUEUE = "notification.events.retry";
    public static final String DEAD_LETTER_QUEUE = "notification.events.dlq";
    private static final String DEFAULT_EXCHANGE = "";

    @Bean
    public Declarables notificationTopology(NotificationProperties properties) {
        TopicExchange events = ExchangeBuilder.topicExchange(EXCHANGE).durable(true).alternate(UNROUTED).build();
        FanoutExchange unrouted = ExchangeBuilder.fanoutExchange(UNROUTED).durable(true).build();
        Queue unroutedQueue = QueueBuilder.durable(UNROUTED).build();
        Queue main = QueueBuilder.durable(EVENTS_QUEUE)
                .deadLetterExchange(DEFAULT_EXCHANGE).deadLetterRoutingKey(RETRY_QUEUE).build();
        Queue retry = QueueBuilder.durable(RETRY_QUEUE)
                .ttl((int) properties.retryDelay().toMillis())
                .deadLetterExchange(DEFAULT_EXCHANGE).deadLetterRoutingKey(EVENTS_QUEUE).build();
        Queue deadLetters = QueueBuilder.durable(DEAD_LETTER_QUEUE).build();
        return new Declarables(events, unrouted, unroutedQueue, main, retry, deadLetters,
                BindingBuilder.bind(unroutedQueue).to(unrouted),
                bind(main, events, "order.#"), bind(main, events, "payment.#"), bind(main, events, "user.#"));
    }

    private static Binding bind(Queue queue, TopicExchange exchange, String pattern) {
        return BindingBuilder.bind(queue).to(exchange).with(pattern);
    }
}
