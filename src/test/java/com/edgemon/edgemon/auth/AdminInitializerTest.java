package com.edgemon.edgemon.auth;

import com.edgemon.edgemon.TestcontainersConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

// 관리자 값은 application-test.yaml(test-admin / test-admin-password)
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class AdminInitializerTest {

    private static final String USERNAME = "test-admin";
    private static final String PASSWORD = "test-admin-password";

    @Autowired
    private AdminInitializer adminInitializer;

    @Autowired
    private AdminRepository adminRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    @DisplayName("앱이 시작하면 설정의 관리자를 만들고, 비밀번호는 BCrypt 해시로만 저장한다")
    void givenAdminProperties_whenStartup_thenCreatesAdminWithHashedPassword() {
        Admin admin = adminRepository.findByUsername(USERNAME).orElseThrow();

        assertThat(admin.getPasswordHash()).isNotEqualTo(PASSWORD).startsWith("$2");
        assertThat(passwordEncoder.matches(PASSWORD, admin.getPasswordHash())).isTrue();
    }

    @Test
    @DisplayName("다시 실행해도 관리자는 한 명이고 기존 비밀번호 해시는 바뀌지 않는다")
    void givenExistingAdmin_whenRunAgain_thenKeepsSingleAdminAndHash() throws Exception {
        String hashBefore = adminRepository.findByUsername(USERNAME).orElseThrow().getPasswordHash();

        adminInitializer.run();

        assertThat(adminRepository.findAll()).filteredOn(admin -> admin.getUsername().equals(USERNAME)).hasSize(1);
        assertThat(adminRepository.findByUsername(USERNAME).orElseThrow().getPasswordHash()).isEqualTo(hashBefore);
    }

    @Test
    @DisplayName("관리자 아이디나 비밀번호 설정이 비어 있으면 앱이 시작하지 않는다")
    void givenBlankAdminProperties_whenStartup_thenFailsToStart() {
        new ApplicationContextRunner()
                .withUserConfiguration(AdminPropertiesOnly.class)
                .withPropertyValues("edgemon.admin.username=", "edgemon.admin.password=secret")
                .run(context -> assertThat(context).hasFailed()
                        .getFailure().rootCause().hasMessageContaining("username"));

        new ApplicationContextRunner()
                .withUserConfiguration(AdminPropertiesOnly.class)
                .withPropertyValues("edgemon.admin.username=admin")
                .run(context -> assertThat(context).hasFailed());
    }

    // 설정 바인딩·검증만 확인하려고 AdminProperties만 등록하는 작은 컨텍스트
    @EnableConfigurationProperties(AdminProperties.class)
    static class AdminPropertiesOnly {
    }
}
