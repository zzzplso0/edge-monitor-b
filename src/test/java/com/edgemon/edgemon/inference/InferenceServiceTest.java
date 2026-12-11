package com.edgemon.edgemon.inference;

import com.edgemon.edgemon.TestcontainersConfiguration;
import com.edgemon.edgemon.alert.AlertRepository;
import com.edgemon.edgemon.device.ApiKeyHasher;
import com.edgemon.edgemon.device.Device;
import com.edgemon.edgemon.device.DeviceRepository;
import com.edgemon.edgemon.reading.Reading;
import com.edgemon.edgemon.reading.ReadingRepository;
import com.edgemon.edgemon.reading.ReadingStatus;
import com.github.tomakehurst.wiremock.WireMockServer;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Duration;
import java.time.Instant;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class InferenceServiceTest {

    private static final String PREDICT_PATH = "/predict";

    private static final WireMockServer modelServer = new WireMockServer(options().dynamicPort());

    static {
        modelServer.start();
    }

    @DynamicPropertySource
    static void inferenceProperties(DynamicPropertyRegistry registry) {
        registry.add("edgemon.inference.base-url", modelServer::baseUrl);
    }

    @AfterAll
    static void stopModelServer() {
        modelServer.stop();
    }

    @Autowired
    private InferenceService inferenceService;

    @Autowired
    private DeviceRepository deviceRepository;

    @Autowired
    private ReadingRepository readingRepository;

    @Autowired
    private PredictionRepository predictionRepository;

    @Autowired
    private AlertRepository alertRepository;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    private Reading reading;

    @BeforeEach
    void setUp() {
        modelServer.resetAll();
        circuitBreakerRegistry.circuitBreaker("inference").reset();
        Device device = deviceRepository.save(new Device("service-device", ApiKeyHasher.hash("test-key")));
        Instant now = Instant.now();
        reading = readingRepository.save(new Reading(1L, now, 1.0, 4.0, now, Duration.ofSeconds(10), device));
    }

    @AfterEach
    void tearDown() {
        alertRepository.deleteAll();
        predictionRepository.deleteAll();
        readingRepository.deleteAll();
        deviceRepository.deleteAll();
    }

    @Test
    @DisplayName("모델 서버가 정상이면 RECORDED이고 측정값은 DONE이 된다")
    void givenModelServerOk_whenInferAndRecord_thenRecorded() {
        stubModelServerOk();

        InferenceOutcome outcome = inferenceService.inferAndRecord(reading);

        assertThat(outcome).isEqualTo(InferenceOutcome.RECORDED);
        assertThat(statusOfReading()).isEqualTo(ReadingStatus.DONE);
    }

    @Test
    @DisplayName("이미 처리된 측정값이면 SKIPPED이고 판정 결과를 다시 저장하지 않는다")
    void givenAlreadyRecorded_whenInferAndRecord_thenSkipped() {
        stubModelServerOk();
        inferenceService.inferAndRecord(reading);

        InferenceOutcome outcome = inferenceService.inferAndRecord(reading);

        assertThat(outcome).isEqualTo(InferenceOutcome.SKIPPED);
        assertThat(predictionRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("모델 서버가 실패하면 예외를 던지지 않고 FAILED를 반환하며 측정값은 PENDING으로 남는다")
    void givenModelServerError_whenInferAndRecord_thenFailedWithoutException() {
        modelServer.stubFor(post(urlEqualTo(PREDICT_PATH)).willReturn(aResponse().withStatus(500)));

        InferenceOutcome outcome = inferenceService.inferAndRecord(reading);

        assertThat(outcome).isEqualTo(InferenceOutcome.FAILED);
        assertThat(statusOfReading()).isEqualTo(ReadingStatus.PENDING);
        assertThat(predictionRepository.count()).isZero();
    }

    @Test
    @DisplayName("모델 응답에 필드가 빠져 기록에 실패해도 예외를 던지지 않고 FAILED를 반환한다")
    void givenIncompleteResponse_whenInferAndRecord_thenFailedWithoutException() {
        modelServer.stubFor(post(urlEqualTo(PREDICT_PATH))
                .willReturn(okJson("""
                        {"isAnomaly": false, "modelVersion": "iforest-v1"}
                        """)));

        InferenceOutcome outcome = inferenceService.inferAndRecord(reading);

        assertThat(outcome).isEqualTo(InferenceOutcome.FAILED);
        assertThat(statusOfReading()).isEqualTo(ReadingStatus.PENDING);
    }

    private void stubModelServerOk() {
        modelServer.stubFor(post(urlEqualTo(PREDICT_PATH))
                .willReturn(okJson("""
                        {"isAnomaly": true, "score": 0.02, "modelVersion": "iforest-v1"}
                        """)));
    }

    private ReadingStatus statusOfReading() {
        return readingRepository.findById(reading.getId()).orElseThrow().getStatus();
    }
}
