package com.edgemon.edgemon.common.security;

import com.edgemon.edgemon.TestcontainersConfiguration;
import com.edgemon.edgemon.alert.AlertRepository;
import com.edgemon.edgemon.device.ApiKeyHasher;
import com.edgemon.edgemon.device.Device;
import com.edgemon.edgemon.device.DeviceRepository;
import com.edgemon.edgemon.reading.ReadingRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class DeviceApiKeyAuthenticationTest {

    private static final String API_KEY_HEADER = "X-API-KEY";
    private static final String DEVICE_A_KEY = "test-key-device-a";
    private static final String DEVICE_B_KEY = "test-key-device-b";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private DeviceRepository deviceRepository;

    @Autowired
    private AlertRepository alertRepository;

    @Autowired
    private ReadingRepository readingRepository;

    @BeforeEach
    void setUp() {
        deviceRepository.save(new Device("device-a", ApiKeyHasher.hash(DEVICE_A_KEY)));
        deviceRepository.save(new Device("device-b", ApiKeyHasher.hash(DEVICE_B_KEY)));
    }

    @AfterEach
    void tearDown() {
        alertRepository.deleteAll();
        readingRepository.deleteAll();
        deviceRepository.deleteAll();
    }

    @Test
    @DisplayName("API Key 헤더가 없으면 401")
    void givenNoApiKey_whenPostReading_thenUnauthorized() throws Exception {
        mockMvc.perform(post("/api/devices/device-a/readings"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("API Key가 틀리면 401")
    void givenWrongApiKey_whenPostReading_thenUnauthorized() throws Exception {
        mockMvc.perform(post("/api/devices/device-a/readings").header(API_KEY_HEADER, "wrong-key"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("다른 장비의 API Key로 요청하면 401")
    void givenOtherDeviceApiKey_whenPostReading_thenUnauthorized() throws Exception {
        mockMvc.perform(post("/api/devices/device-a/readings").header(API_KEY_HEADER, DEVICE_B_KEY))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("등록되지 않은 장비면 401")
    void givenUnknownDevice_whenPostReading_thenUnauthorized() throws Exception {
        mockMvc.perform(post("/api/devices/unknown/readings").header(API_KEY_HEADER, DEVICE_A_KEY))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("올바른 API Key면 200")
    void givenValidApiKey_whenPostReading_thenOk() throws Exception {
        mockMvc.perform(post("/api/devices/device-a/readings")
                        .header(API_KEY_HEADER, DEVICE_A_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"seq": 1, "measuredAt": "2026-12-08T10:00:00Z", "vibration": 0.31, "current": 4.2}
                                """))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("측정값 경로라도 POST가 아니면 401")
    void givenValidApiKey_whenGetReading_thenUnauthorized() throws Exception {
        mockMvc.perform(get("/api/devices/device-a/readings").header(API_KEY_HEADER, DEVICE_A_KEY))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("API Key를 넣어 다른 경로로 POST해도 500이 아니라 401")
    void givenValidApiKey_whenPostOtherPath_thenUnauthorized() throws Exception {
        mockMvc.perform(post("/api/other").header(API_KEY_HEADER, DEVICE_A_KEY))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("health는 인증 없이 200")
    void givenNoApiKey_whenGetHealth_thenOk() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("노출하지 않은 actuator 엔드포인트는 401")
    void givenNoApiKey_whenGetActuatorEnv_thenUnauthorized() throws Exception {
        mockMvc.perform(get("/actuator/env"))
                .andExpect(status().isUnauthorized());
    }
}
