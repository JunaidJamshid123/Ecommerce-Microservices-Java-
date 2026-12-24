package com.shopsphere.product.config;

import com.shopsphere.product.security.AuthenticatedUser;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.AuditorAware;
import org.springframework.data.mongodb.config.EnableMongoAuditing;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

/** Enables MongoDB auditing and records the current user's id as createdBy/updatedBy. */
@Configuration
@EnableMongoAuditing(auditorAwareRef = "currentUserAuditor")
public class MongoConfig {

    @Bean
    public AuditorAware<String> currentUserAuditor() {
        return () -> {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user) {
                return Optional.of(user.id());
            }
            return Optional.empty();
        };
    }
}
