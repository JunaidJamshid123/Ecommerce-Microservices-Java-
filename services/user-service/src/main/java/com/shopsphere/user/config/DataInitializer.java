package com.shopsphere.user.config;

import com.shopsphere.user.entity.Role;
import com.shopsphere.user.entity.User;
import com.shopsphere.user.enums.RoleName;
import com.shopsphere.user.repository.RoleRepository;
import com.shopsphere.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.Locale;

/** Runs at startup: seeds the roles and creates the first admin if its credentials are configured. */
@Slf4j
@Component
@RequiredArgsConstructor
public class DataInitializer implements ApplicationRunner {

    private final RoleRepository roleRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AdminBootstrapProperties adminProperties;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        seedRoles();
        createInitialAdmin();
    }

    private void seedRoles() {
        Arrays.stream(RoleName.values())
                .map(RoleName::name)
                .filter(name -> roleRepository.findByName(name).isEmpty())
                .forEach(name -> {
                    roleRepository.save(new Role(name));
                    log.info("Created role {}", name);
                });
    }

    private void createInitialAdmin() {
        if (!adminProperties.isConfigured()) {
            return;
        }
        String email = adminProperties.email().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmail(email)) {
            return;
        }

        User admin = new User();
        admin.setFirstName("Admin");
        admin.setLastName("User");
        admin.setEmail(email);
        admin.setPassword(passwordEncoder.encode(adminProperties.password()));
        admin.setEmailVerified(true);
        admin.addRole(requireRole(RoleName.ROLE_ADMIN));
        admin.addRole(requireRole(RoleName.ROLE_CUSTOMER));
        userRepository.save(admin);
        log.info("Created initial admin account {}", email);
    }

    private Role requireRole(RoleName name) {
        return roleRepository.findByName(name.name())
                .orElseThrow(() -> new IllegalStateException("Role not seeded: " + name));
    }
}
