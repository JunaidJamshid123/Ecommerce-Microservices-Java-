package com.shopsphere.inventory.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Enables Spring scheduling for the reservation expiry job. */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
