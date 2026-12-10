package com.hostlify.module.auth;

import com.hostlify.module.auth.entity.AuthUser;
import com.hostlify.module.auth.repository.AuthUserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Creates the first platform super admin on a fresh production database.
 * Set BOOTSTRAP_SUPERADMIN_EMAIL and BOOTSTRAP_SUPERADMIN_PASSWORD (min 10 chars) for the first start,
 * then remove them. Does nothing if the account already exists.
 */
@Component
public class SuperAdminBootstrap implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(SuperAdminBootstrap.class);

    private final AuthUserRepository users;
    private final PasswordEncoder encoder;

    @Value("${app.bootstrap.superadmin-email:}")
    private String email;
    @Value("${app.bootstrap.superadmin-password:}")
    private String password;
    @Value("${app.bootstrap.superadmin-mobile:}")
    private String mobile;

    public SuperAdminBootstrap(AuthUserRepository users, PasswordEncoder encoder) {
        this.users = users;
        this.encoder = encoder;
    }

    @Override
    public void run(String... args) {
        if (email == null || email.isBlank()) return;
        String e = email.trim().toLowerCase();
        if (users.existsByEmail(e)) {
            log.info("Super admin bootstrap: {} already exists; you can remove BOOTSTRAP_SUPERADMIN_* now", e);
            return;
        }
        if (password == null || password.length() < 10) {
            log.error("Super admin bootstrap skipped: BOOTSTRAP_SUPERADMIN_PASSWORD must be at least 10 characters");
            return;
        }
        AuthUser u = new AuthUser();
        u.setUuid(UUID.randomUUID().toString());
        u.setEmail(e);
        u.setMobile(mobile == null || mobile.isBlank() ? null : mobile.trim());
        u.setPasswordHash(encoder.encode(password));
        u.setRole("SUPER_ADMIN");
        u.setStatus("ACTIVE");
        users.save(u);
        log.warn("Super admin bootstrap: created {}. Remove BOOTSTRAP_SUPERADMIN_* from the environment now.", e);
    }
}
