package com.edgemon.edgemon.auth;

import com.edgemon.edgemon.alert.AlertRepository;
import com.edgemon.edgemon.common.security.jwt.JwtProvider;
import com.edgemon.edgemon.device.DeviceRegistrationService;
import com.edgemon.edgemon.device.DeviceRepository;
import com.edgemon.edgemon.reading.ReadingRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

// Redis에 연결할 수 없을 때(fail-closed, ADR 0002): 관리자 기능은 503, 장비 수신은 계속된다.
// 공유 Redis 컨테이너를 멈추면 다른 테스트가 깨지므로, Redis 없이 닫힌 포트를 가리키는 별도 컨텍스트로 장애를 만든다.
@ActiveProfiles("test")
@Import(RedisOutageTest.MySqlOnly.class)
@SpringBootTest(properties = {
        "spring.data.redis.host=localhost",
        "spring.data.redis.port=1",
        "spring.data.redis.connect-timeout=200ms",
        "spring.data.redis.timeout=200ms"
})
@AutoConfigureMockMvc
class RedisOutageTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class MySqlOnly {
        @Bean
        @ServiceConnection
        MySQLContainer mysqlContainer() {
            return new MySQLContainer(DockerImageName.parse("mysql:8.4"));
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtProvider jwtProvider;

    @Autowired
    private DeviceRegistrationService deviceRegistrationService;

    @Autowired
    private DeviceRepository deviceRepository;

    @Autowired
    private AlertRepository alertRepository;

    @Autowired
    private ReadingRepository readingRepository;

    @AfterEach
    void tearDown() {
        alertRepository.deleteAll();     // 장비 수신이 만든 복귀 알림과 측정값을 장비보다 먼저 지운다
        readingRepository.deleteAll();
        deviceRepository.deleteAll();
    }

    @Test
    @DisplayName("Redis 장애 중 로그인은 503이다")
    void givenRedisDown_whenLogin_thenServiceUnavailable() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\": \"test-admin\", \"password\": \"test-admin-password\"}"))
                .andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(503);
    }

    @Test
    @DisplayName("Redis 장애 중 재발급은 503이다")
    void givenRedisDown_whenRefresh_thenServiceUnavailable() throws Exception {
        String refreshToken = jwtProvider.createRefreshToken("test-admin").token();

        int status = mockMvc.perform(post("/api/auth/refresh").cookie(new Cookie("refresh_token", refreshToken)))
                .andReturn().getResponse().getStatus();

        assertThat(status).isEqualTo(503);
    }

    @Test
    @DisplayName("Redis 장애 중 유효한 Access로 관리 API·로그아웃을 부르면 401이 아니라 503이고, 응답에 내부 정보가 없다")
    void givenRedisDown_whenCallWithValidAccess_thenServiceUnavailableWithoutDetails() throws Exception {
        String accessToken = jwtProvider.createAccessToken("test-admin").token();

        MockHttpServletResponse adminApi = mockMvc.perform(get("/api/admin/devices")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)).andReturn().getResponse();
        MockHttpServletResponse logout = mockMvc.perform(post("/api/auth/logout")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)).andReturn().getResponse();

        assertThat(adminApi.getStatus()).isEqualTo(503);
        assertThat(logout.getStatus()).isEqualTo(503);
        assertThat(adminApi.getErrorMessage()).isNull();
        assertThat(adminApi.getContentAsString()).doesNotContainIgnoringCase("redis");
    }

    @Test
    @DisplayName("Redis 장애 중에도 장비 데이터 수신은 200이다")
    void givenRedisDown_whenDevicePostsReading_thenAccepted() throws Exception {
        String apiKey = deviceRegistrationService.register("outage-dev");

        int status = mockMvc.perform(post("/api/devices/outage-dev/readings")
                        .header("X-API-KEY", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"seq": 1, "measuredAt": "2026-12-10T10:00:00Z", "vibration": 1.0, "current": 4.0}
                                """))
                .andReturn().getResponse().getStatus();

        assertThat(status).isEqualTo(200);
    }
}
