package com.shopsphere.payment.outbox;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.FanoutExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Declares the shared topic exchange shopsphere.events. Its alternate exchange keeps messages nobody is bound for
 * in the shopsphere.events.unrouted queue instead of dropping them.
 */
@Configuration
@EnableScheduling
public class OutboxConfig {

    public static final String EXCHANGE = "shopsphere.events";
    public static final String UNROUTED = "shopsphere.events.unrouted";

    @Bean
    public TopicExchange eventsExchange() {
        return ExchangeBuilder.topicExchange(EXCHANGE).durable(true).alternate(UNROUTED).build();
    }

    @Bean
    public FanoutExchange unroutedExchange() {
        return ExchangeBuilder.fanoutExchange(UNROUTED).durable(true).build();
    }

    @Bean
    public Queue unroutedQueue() {
        return QueueBuilder.durable(UNROUTED).build();
    }

    @Bean
    public Binding unroutedBinding() {
        return BindingBuilder.bind(unroutedQueue()).to(unroutedExchange());
    }
}
