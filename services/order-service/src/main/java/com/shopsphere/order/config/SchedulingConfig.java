package com.shopsphere.order.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Enables Spring scheduling for the pending-order expiry job. */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
