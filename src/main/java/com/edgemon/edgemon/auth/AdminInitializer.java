package com.edgemon.edgemon.auth;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Slf4j
@RequiredArgsConstructor
@Component
public class AdminInitializer implements CommandLineRunner {

    private final AdminRepository adminRepository;
    private final AdminProperties adminProperties;
    private final PasswordEncoder passwordEncoder;

    @Override
    public void run(String... args) throws Exception {
        String username = adminProperties.username();

        if (adminRepository.existsByUsername(username)) {
            log.info("Admin already exists, skip creating: username={}", username);
            return;
        }

        try {
            adminRepository.saveAndFlush(new Admin(username, passwordEncoder.encode(adminProperties.password())));
            log.info("Admin created: username={}", username);
        } catch (DataIntegrityViolationException e) {
            log.info("Admin was created by another instance: username={}", username);
        }
    }
}
