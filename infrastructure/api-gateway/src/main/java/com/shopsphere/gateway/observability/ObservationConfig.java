package com.shopsphere.gateway.observability;

import io.micrometer.observation.ObservationPredicate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.observation.ClientRequestObservationContext;
import org.springframework.http.server.reactive.observation.ServerRequestObservationContext;

/** Keeps traces about real traffic: skips Eureka heartbeats/registry polls and /actuator requests. */
@Configuration
public class ObservationConfig {

    private static final String EUREKA_PATH = "/eureka/";
    private static final String ACTUATOR_PATH = "/actuator";

    @Bean
    public ObservationPredicate ignoreInfrastructureCalls() {
        return (name, context) -> {
            if (context instanceof ClientRequestObservationContext client && client.getCarrier() != null) {
                return !client.getCarrier().getURI().getPath().startsWith(EUREKA_PATH);
            }
            if (context instanceof ServerRequestObservationContext server) {
                return !server.getCarrier().getPath().value().startsWith(ACTUATOR_PATH);
            }
            return true;
        };
    }
}
