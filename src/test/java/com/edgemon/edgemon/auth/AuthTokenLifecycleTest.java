package com.edgemon.edgemon.auth;

import com.edgemon.edgemon.TestcontainersConfiguration;
import com.edgemon.edgemon.common.security.jwt.JwtProvider;
import com.edgemon.edgemon.device.DeviceRepository;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

// Redis가 정상일 때 로그인 → 재발급(로테이션) → 로그아웃(블랙리스트) 흐름. 관리자는 application-test.yaml의 test-admin.
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class AuthTokenLifecycleTest {

    private static final String USERNAME = "test-admin";
    private static final String PASSWORD = "test-admin-password";
    private static final String REFRESH_COOKIE = "refresh_token";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private JwtProvider jwtProvider;

    @Autowired
    private DeviceRepository deviceRepository;

    @BeforeEach
    @AfterEach
    void clearRedis() {
        var keys = redisTemplate.keys("*");
        if (keys != null && !keys.isEmpty()) {
            redisTemplate.delete(keys);
        }
        deviceRepository.deleteAll();
    }

    // ---- 로그인 ----

    @Test
    @DisplayName("로그인하면 Access는 본문, Refresh는 HttpOnly·Secure·SameSite=Strict·/api/auth 경로 쿠키로 주고 Redis에 jti를 저장한다")
    void givenValidLogin_whenLogin_thenAccessInBodyAndRefreshInCookie() throws Exception {
        MockHttpServletResponse response = login();

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).doesNotContain("refresh");
        String setCookie = response.getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).startsWith(REFRESH_COOKIE + "=")
                .contains("HttpOnly", "Secure", "SameSite=Strict", "Path=/api/auth", "Max-Age=86400");

        String refreshJti = jwtProvider.parseRefreshToken(refreshCookieValue(response)).getId();
        assertThat(redisTemplate.opsForValue().get("refresh:" + USERNAME)).isEqualTo(refreshJti);
    }

    // ---- 재발급 ----

    @Test
    @DisplayName("Refresh 쿠키로 재발급하면 새 Access와 새 Refresh를 주고, 이전 Refresh는 다시 쓸 수 없다")
    void givenRefreshCookie_whenRefresh_thenRotatesAndOldRefreshRejected() throws Exception {
        String oldRefresh = refreshCookieValue(login());

        MockHttpServletResponse refreshed = refresh(oldRefresh);

        assertThat(refreshed.getStatus()).isEqualTo(200);
        String newRefresh = refreshCookieValue(refreshed);
        assertThat(newRefresh).isNotEqualTo(oldRefresh);
        assertThat((String) JsonPath.read(refreshed.getContentAsString(), "$.accessToken")).isNotBlank();
        assertThat(refresh(oldRefresh).getStatus()).isEqualTo(401);
        assertThat(refresh(newRefresh).getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("쿠키가 없거나, 비었거나, 깨졌거나, Access 토큰이면 재발급은 401이다")
    void givenMissingOrInvalidRefresh_whenRefresh_thenUnauthorized() throws Exception {
        String accessToken = accessToken(login());

        assertThat(mockMvc.perform(post("/api/auth/refresh")).andReturn().getResponse().getStatus()).isEqualTo(401);
        assertThat(refresh("").getStatus()).isEqualTo(401);
        assertThat(refresh("not-a-jwt").getStatus()).isEqualTo(401);
        assertThat(refresh(accessToken).getStatus()).isEqualTo(401);
    }

    @Test
    @DisplayName("같은 Refresh로 동시에 재발급해도 성공은 정확히 한 번이다")
    void givenSameRefreshConcurrently_whenRefresh_thenOnlyOneSucceeds() throws Exception {
        String refreshToken = refreshCookieValue(login());
        int threadCount = 5;
        CountDownLatch startGate = new CountDownLatch(1);

        List<Future<Integer>> futures = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(threadCount)) {
            for (int i = 0; i < threadCount; i++) {
                futures.add(executor.submit(() -> {
                    startGate.await();
                    return refresh(refreshToken).getStatus();
                }));
            }
            startGate.countDown();
        }

        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> future : futures) {
            statuses.add(future.get());
        }
        assertThat(statuses).filteredOn(status -> status == 200).hasSize(1);
        assertThat(statuses).filteredOn(status -> status == 401).hasSize(threadCount - 1);
    }

    // ---- 로그아웃 ----

    @Test
    @DisplayName("로그아웃하면 204와 함께 Refresh 쿠키를 지우고, 그 Access와 Refresh는 더 이상 쓸 수 없다")
    void givenLoggedIn_whenLogout_thenAccessAndRefreshRevoked() throws Exception {
        MockHttpServletResponse loggedIn = login();
        String accessToken = accessToken(loggedIn);
        String refreshToken = refreshCookieValue(loggedIn);

        MockHttpServletResponse loggedOut = mockMvc.perform(post("/api/auth/logout")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)).andReturn().getResponse();

        assertThat(loggedOut.getStatus()).isEqualTo(204);
        assertThat(loggedOut.getHeader(HttpHeaders.SET_COOKIE)).contains(REFRESH_COOKIE + "=", "Max-Age=0", "Path=/api/auth");
        assertThat(callAdminApi(accessToken)).isEqualTo(401);
        assertThat(refresh(refreshToken).getStatus()).isEqualTo(401);
        assertThat(redisTemplate.hasKey("refresh:" + USERNAME)).isFalse();
    }

    @Test
    @DisplayName("로그아웃한 Access로 장비 등록을 시도하면 401이고 장비는 저장되지 않는다")
    void givenLoggedOutAccess_whenRegisterDevice_thenUnauthorizedAndNothingSaved() throws Exception {
        String accessToken = accessToken(login());
        mockMvc.perform(post("/api/auth/logout").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken));

        int status = mockMvc.perform(post("/api/admin/devices")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deviceCode\": \"after-logout\"}"))
                .andReturn().getResponse().getStatus();

        assertThat(status).isEqualTo(401);
        assertThat(deviceRepository.findByDeviceCode("after-logout")).isEmpty();
    }

    @Test
    @DisplayName("블랙리스트는 Access가 만료될 때까지만 남는다(TTL이 남은 시간 이하)")
    void givenLogout_whenInspectBlacklist_thenTtlIsRemainingLifetime() throws Exception {
        String accessToken = accessToken(login());
        String jti = jwtProvider.parseAccessToken(accessToken).getId();

        mockMvc.perform(post("/api/auth/logout").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken));

        Long ttlSeconds = redisTemplate.getExpire("blacklist:" + jti);
        assertThat(ttlSeconds).isBetween(3500L, 3600L);
    }

    @Test
    @DisplayName("Access 토큰 없이 로그아웃하면 401이다")
    void givenNoAccessToken_whenLogout_thenUnauthorized() throws Exception {
        assertThat(mockMvc.perform(post("/api/auth/logout")).andReturn().getResponse().getStatus()).isEqualTo(401);
    }

    private MockHttpServletResponse login() throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\": \"" + USERNAME + "\", \"password\": \"" + PASSWORD + "\"}"))
                .andReturn().getResponse();
    }

    private MockHttpServletResponse refresh(String refreshToken) throws Exception {
        return mockMvc.perform(post("/api/auth/refresh").cookie(new Cookie(REFRESH_COOKIE, refreshToken)))
                .andReturn().getResponse();
    }

    private int callAdminApi(String accessToken) throws Exception {
        return mockMvc.perform(get("/api/admin/devices").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andReturn().getResponse().getStatus();
    }

    private static String accessToken(MockHttpServletResponse response) throws Exception {
        return JsonPath.read(response.getContentAsString(), "$.accessToken");
    }

    private static String refreshCookieValue(MockHttpServletResponse response) {
        return response.getCookie(REFRESH_COOKIE).getValue();
    }
}
