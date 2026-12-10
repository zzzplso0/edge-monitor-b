package com.edgemon.edgemon.admin;

import com.edgemon.edgemon.TestcontainersConfiguration;
import com.edgemon.edgemon.alert.Alert;
import com.edgemon.edgemon.alert.AlertRepository;
import com.edgemon.edgemon.alert.AlertType;
import com.edgemon.edgemon.device.ApiKeyHasher;
import com.edgemon.edgemon.device.Device;
import com.edgemon.edgemon.device.DeviceRegistrationService;
import com.edgemon.edgemon.device.DeviceRepository;
import com.edgemon.edgemon.device.DeviceStatus;
import com.edgemon.edgemon.reading.ReadingRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class AdminApiTest {

    @Autowired
    private MockMvc mockMvc;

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
        alertRepository.deleteAll();
        readingRepository.deleteAll();
        deviceRepository.deleteAll();
    }

    // ---- 접근 제어 ----

    @Test
    @DisplayName("인증 없이 관리 API를 부르면 401이다")
    void givenNoAuthentication_whenCallAdminApi_thenUnauthorized() throws Exception {
        mockMvc.perform(get("/api/admin/devices")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/admin/alerts")).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(roles = "DEVICE")
    @DisplayName("장비 권한으로 관리 API를 부르면 403이다")
    void givenDeviceRole_whenCallAdminApi_thenForbidden() throws Exception {
        mockMvc.perform(get("/api/admin/devices")).andExpect(status().isForbidden());
    }

    // ---- 장비 등록 ----

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("장비를 등록하면 201과 평문 키를 한 번 돌려주고, DB에는 키의 해시만 OFFLINE 상태로 저장한다")
    void givenNewDeviceCode_whenRegister_thenReturnsKeyAndStoresHashOnly() throws Exception {
        String body = register("dev-new")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.deviceCode").value("dev-new"))
                .andReturn().getResponse().getContentAsString();
        String apiKey = JsonPath.read(body, "$.apiKey");

        assertThat(apiKey).hasSize(43); // 32바이트 URL-safe Base64, 패딩 없음
        Device device = deviceRepository.findByDeviceCode("dev-new").orElseThrow();
        assertThat(device.getApiKeyHash()).isNotEqualTo(apiKey);
        assertThat(ApiKeyHasher.matches(apiKey, device.getApiKeyHash())).isTrue();
        assertThat(device.getStatus()).isEqualTo(DeviceStatus.OFFLINE);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("이미 있는 장비 코드로 등록하면 409이고 기존 키는 바뀌지 않는다")
    void givenExistingDeviceCode_whenRegister_thenConflict() throws Exception {
        register("dev-dup").andExpect(status().isCreated());
        String hashBefore = deviceRepository.findByDeviceCode("dev-dup").orElseThrow().getApiKeyHash();

        register("dev-dup").andExpect(status().isConflict());

        assertThat(deviceRepository.findByDeviceCode("dev-dup").orElseThrow().getApiKeyHash()).isEqualTo(hashBefore);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("장비 코드 형식이 틀리면 400이고 저장하지 않는다")
    void givenInvalidDeviceCode_whenRegister_thenBadRequest() throws Exception {
        register("Dev_001").andExpect(status().isBadRequest());
        register("ab").andExpect(status().isBadRequest());

        assertThat(deviceRepository.count()).isZero();
    }

    @Test
    @DisplayName("발급받은 키로 장비가 측정값을 보낼 수 있다")
    void givenIssuedKey_whenDevicePostsReading_thenAccepted() throws Exception {
        String apiKey = deviceRegistrationService.register("dev-issued");

        mockMvc.perform(post("/api/devices/dev-issued/readings")
                        .header("X-API-KEY", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"seq": 1, "measuredAt": "2026-12-10T10:00:00Z", "vibration": 1.0, "current": 4.0}
                                """))
                .andExpect(status().isOk());
    }

    // ---- 장비 조회 ----

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("장비 목록은 장비 코드 순으로 상태와 마지막 수신 시각을 보여 주고 키 해시는 내보내지 않는다")
    void givenDevices_whenList_thenSortedWithoutKeyHash() throws Exception {
        deviceRegistrationService.register("dev-b");
        deviceRegistrationService.register("dev-a");

        mockMvc.perform(get("/api/admin/devices"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].deviceCode").value("dev-a"))
                .andExpect(jsonPath("$[1].deviceCode").value("dev-b"))
                .andExpect(jsonPath("$[0].status").value("OFFLINE"))
                .andExpect(jsonPath("$[0].lastSeenAt").value(nullValue()))
                .andExpect(jsonPath("$[0].apiKeyHash").doesNotExist());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("장비 상세는 있으면 200, 없으면 404다")
    void givenDeviceCode_whenGet_thenFoundOrNotFound() throws Exception {
        deviceRegistrationService.register("dev-one");

        mockMvc.perform(get("/api/admin/devices/dev-one"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deviceCode").value("dev-one"));
        mockMvc.perform(get("/api/admin/devices/dev-none")).andExpect(status().isNotFound());
    }

    // ---- 알림 조회 ----

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("알림은 최신순으로 size만큼 오고, nextBeforeId로 다음 페이지를 이어서 끝까지 볼 수 있다")
    void givenAlerts_whenPageWithCursor_thenNewestFirstWithoutGapsOrDuplicates() throws Exception {
        Device device = deviceRepository.save(new Device("alert-device", ApiKeyHasher.hash("k")));
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            ids.add(alertRepository.save(new Alert(AlertType.ANOMALY, "alert " + i, device, null)).getId());
        }

        mockMvc.perform(get("/api/admin/alerts").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.alerts", hasSize(2)))
                .andExpect(jsonPath("$.alerts[0].id").value(ids.get(4)))
                .andExpect(jsonPath("$.alerts[1].id").value(ids.get(3)))
                .andExpect(jsonPath("$.alerts[0].deviceCode").value("alert-device"))
                .andExpect(jsonPath("$.nextBeforeId").value(ids.get(3)));

        mockMvc.perform(get("/api/admin/alerts").param("size", "2").param("beforeId", ids.get(3).toString()))
                .andExpect(jsonPath("$.alerts[0].id").value(ids.get(2)))
                .andExpect(jsonPath("$.alerts[1].id").value(ids.get(1)))
                .andExpect(jsonPath("$.nextBeforeId").value(ids.get(1)));

        mockMvc.perform(get("/api/admin/alerts").param("size", "2").param("beforeId", ids.get(1).toString()))
                .andExpect(jsonPath("$.alerts", hasSize(1)))
                .andExpect(jsonPath("$.alerts[0].id").value(ids.get(0)))
                .andExpect(jsonPath("$.nextBeforeId").value(nullValue()));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("유형과 장비 코드로 알림을 거를 수 있다")
    void givenMixedAlerts_whenFilterByTypeAndDevice_thenOnlyMatching() throws Exception {
        Device first = deviceRepository.save(new Device("filter-1", ApiKeyHasher.hash("k")));
        Device second = deviceRepository.save(new Device("filter-2", ApiKeyHasher.hash("k")));
        alertRepository.save(new Alert(AlertType.ANOMALY, "a", first, null));
        alertRepository.save(new Alert(AlertType.DEVICE_OFFLINE, "b", second, null));
        alertRepository.save(new Alert(AlertType.ANOMALY, "c", second, null));

        mockMvc.perform(get("/api/admin/alerts").param("type", "ANOMALY"))
                .andExpect(jsonPath("$.alerts", hasSize(2)));
        mockMvc.perform(get("/api/admin/alerts").param("deviceCode", "filter-2"))
                .andExpect(jsonPath("$.alerts", hasSize(2)));
        mockMvc.perform(get("/api/admin/alerts").param("type", "ANOMALY").param("deviceCode", "filter-2"))
                .andExpect(jsonPath("$.alerts", hasSize(1)))
                .andExpect(jsonPath("$.alerts[0].message").value("c"));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("size가 1~100을 벗어나거나 없는 유형이면 400이다")
    void givenInvalidParams_whenListAlerts_thenBadRequest() throws Exception {
        mockMvc.perform(get("/api/admin/alerts").param("size", "0")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/admin/alerts").param("size", "101")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/admin/alerts").param("type", "NOPE")).andExpect(status().isBadRequest());
    }

    private ResultActions register(String deviceCode) throws Exception {
        return mockMvc.perform(post("/api/admin/devices")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"deviceCode\": \"" + deviceCode + "\"}"));
    }
}
