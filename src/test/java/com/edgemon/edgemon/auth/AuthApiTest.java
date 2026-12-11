package com.edgemon.edgemon.auth;

import com.edgemon.edgemon.TestcontainersConfiguration;
import com.edgemon.edgemon.common.security.jwt.JwtProperties;
import com.edgemon.edgemon.device.DeviceRepository;
import com.jayway.jsonpath.JsonPath;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.emptyString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 관리자 계정은 application-test.yaml(test-admin / test-admin-password), AdminInitializer가 시작할 때 만든다.
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class AuthApiTest {

    private static final String USERNAME = "test-admin";
    private static final String PASSWORD = "test-admin-password";
    private static final String ADMIN_API = "/api/admin/devices";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtProperties jwtProperties;

    @Autowired
    private DeviceRepository deviceRepository;

    @AfterEach
    void tearDown() {
        deviceRepository.deleteAll();
    }

    // ---- 로그인 ----

    @Test
    @DisplayName("아이디와 비밀번호가 맞으면 Bearer 액세스 토큰과 만료까지 남은 초를 돌려준다")
    void givenValidCredentials_whenLogin_thenReturnsAccessToken() throws Exception {
        login(USERNAME, PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value(not(emptyString())))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(3600));
    }

    @Test
    @DisplayName("비밀번호가 틀려도, 없는 아이디여도 똑같이 본문 없는 401이다")
    void givenWrongPasswordOrUnknownUser_whenLogin_thenSameUnauthorized() throws Exception {
        String wrongPassword = login(USERNAME, "wrong-password")
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
        String unknownUser = login("nobody", PASSWORD)
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();

        assertThat(wrongPassword).isEqualTo(unknownUser);
    }

    @Test
    @DisplayName("아이디나 비밀번호가 비어 있으면 400이다")
    void givenBlankOrMissingField_whenLogin_thenBadRequest() throws Exception {
        login("", PASSWORD).andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\": \"" + USERNAME + "\"}"))
                .andExpect(status().isBadRequest());
    }

    // ---- 토큰으로 관리 API 호출 ----

    @Test
    @DisplayName("로그인으로 받은 토큰으로 관리 API를 부를 수 있다")
    void givenIssuedToken_whenCallAdminApi_thenOk() throws Exception {
        mockMvc.perform(get(ADMIN_API).header(HttpHeaders.AUTHORIZATION, "Bearer " + issueToken()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("서명을 바꾼 토큰은 401이고, 요청은 컨트롤러까지 가지 않는다")
    void givenTamperedToken_whenRegisterDevice_thenUnauthorizedAndNothingSaved() throws Exception {
        String token = issueToken();
        String tampered = token.substring(0, token.length() - 2) + (token.endsWith("AA") ? "BB" : "AA");

        mockMvc.perform(post(ADMIN_API)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tampered)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deviceCode\": \"tampered-dev\"}"))
                .andExpect(status().isUnauthorized());

        assertThat(deviceRepository.findByDeviceCode("tampered-dev")).isEmpty();
    }

    @Test
    @DisplayName("만료된 토큰은 401이다")
    void givenExpiredToken_whenCallAdminApi_thenUnauthorized() throws Exception {
        Instant past = Instant.now().minusSeconds(7200);
        String expired = Jwts.builder()
                .subject(USERNAME).id(UUID.randomUUID().toString()).claim("type", "access")
                .issuedAt(Date.from(past)).expiration(Date.from(past.plusSeconds(3600)))
                .signWith(testKey()).compact();

        callAdminApi("Bearer " + expired).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("서명 알고리즘을 none으로 바꾼 서명 없는 토큰은 401이다")
    void givenAlgNoneToken_whenCallAdminApi_thenUnauthorized() throws Exception {
        long exp = Instant.now().plusSeconds(3600).getEpochSecond();
        String header = base64Url("{\"alg\":\"none\"}");
        String payload = base64Url("{\"sub\":\"" + USERNAME + "\",\"type\":\"access\",\"exp\":" + exp + "}");

        callAdminApi("Bearer " + header + "." + payload + ".").andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("다른 키로 서명한 토큰은 401이다")
    void givenTokenSignedWithOtherKey_whenCallAdminApi_thenUnauthorized() throws Exception {
        String forged = Jwts.builder()
                .subject(USERNAME).id(UUID.randomUUID().toString()).claim("type", "access")
                .expiration(Date.from(Instant.now().plusSeconds(3600)))
                .signWith(Jwts.SIG.HS256.key().build()).compact();

        callAdminApi("Bearer " + forged).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("type이 access가 아닌 토큰은 401이다")
    void givenNonAccessTypeToken_whenCallAdminApi_thenUnauthorized() throws Exception {
        String refreshLike = Jwts.builder()
                .subject(USERNAME).id(UUID.randomUUID().toString()).claim("type", "refresh")
                .expiration(Date.from(Instant.now().plusSeconds(3600)))
                .signWith(testKey()).compact();

        callAdminApi("Bearer " + refreshLike).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Bearer 뒤에 토큰이 없거나 형식이 깨졌으면 401이다")
    void givenEmptyOrMalformedBearer_whenCallAdminApi_thenUnauthorized() throws Exception {
        callAdminApi("Bearer ").andExpect(status().isUnauthorized());
        callAdminApi("Bearer not-a-jwt").andExpect(status().isUnauthorized());
        callAdminApi("Basic dGVzdDp0ZXN0").andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("관리자 토큰으로 장비 수신 API를 부르면 403이다")
    void givenAdminToken_whenCallDeviceIngestApi_thenForbidden() throws Exception {
        mockMvc.perform(post("/api/devices/dev-001/readings")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + issueToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"seq": 1, "measuredAt": "2026-12-10T10:00:00Z", "vibration": 1.0, "current": 4.0}
                                """))
                .andExpect(status().isForbidden());
    }

    private ResultActions login(String username, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\": \"" + username + "\", \"password\": \"" + password + "\"}"));
    }

    private String issueToken() throws Exception {
        String body = login(USERNAME, PASSWORD).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }

    private ResultActions callAdminApi(String authorization) throws Exception {
        return mockMvc.perform(get(ADMIN_API).header(HttpHeaders.AUTHORIZATION, authorization));
    }

    private SecretKey testKey() {
        return Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtProperties.secret()));
    }

    private static String base64Url(String json) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }
}
