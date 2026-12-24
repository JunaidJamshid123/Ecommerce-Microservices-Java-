package com.shopsphere.payment.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Enables Spring scheduling for the payment reconciliation job. */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
