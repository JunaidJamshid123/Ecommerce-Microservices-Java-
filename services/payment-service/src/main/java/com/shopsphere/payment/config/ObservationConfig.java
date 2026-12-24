package com.shopsphere.payment.config;

import io.micrometer.observation.ObservationPredicate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.observation.ClientRequestObservationContext;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.scheduling.support.ScheduledTaskObservationContext;

/** Keeps traces about real traffic: skips Eureka calls, /actuator requests and the once-a-second outbox poll. */
@Configuration
public class ObservationConfig {

    private static final String EUREKA_PATH = "/eureka/";
    private static final String ACTUATOR_PATH = "/actuator";
    private static final String OUTBOX_PUBLISHER = "OutboxPublisher";

    @Bean
    public ObservationPredicate ignoreInfrastructureCalls() {
        return (name, context) -> {
            if (context instanceof ClientRequestObservationContext client && client.getCarrier() != null) {
                return !client.getCarrier().getURI().getPath().startsWith(EUREKA_PATH);
            }
            if (context instanceof ServerRequestObservationContext server) {
                return !server.getCarrier().getRequestURI().startsWith(ACTUATOR_PATH);
            }
            if (context instanceof ScheduledTaskObservationContext task) {
                return !task.getTargetClass().getSimpleName().equals(OUTBOX_PUBLISHER);
            }
            return true;
        };
    }
}
