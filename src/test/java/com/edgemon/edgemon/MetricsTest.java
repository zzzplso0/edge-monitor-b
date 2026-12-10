package com.edgemon.edgemon;

import com.edgemon.edgemon.alert.AlertRepository;
import com.edgemon.edgemon.device.ApiKeyHasher;
import com.edgemon.edgemon.device.Device;
import com.edgemon.edgemon.device.DeviceRepository;
import com.edgemon.edgemon.inference.PredictionRepository;
import com.edgemon.edgemon.ingest.DeviceIngestService;
import com.edgemon.edgemon.ingest.ReadingRequest;
import com.edgemon.edgemon.reading.ReadingRepository;
import com.edgemon.edgemon.reading.ReadingStatus;
import com.github.tomakehurst.wiremock.WireMockServer;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.MeterRegistry;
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
class MetricsTest {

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
    private MeterRegistry meterRegistry;

    @Autowired
    private DeviceIngestService deviceIngestService;

    @Autowired
    private DeviceRepository deviceRepository;

    @Autowired
    private AlertRepository alertRepository;

    @Autowired
    private ReadingRepository readingRepository;

    @Autowired
    private PredictionRepository predictionRepository;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    private Long deviceId;

    @BeforeEach
    void setUp() {
        modelServer.resetAll();
        circuitBreakerRegistry.circuitBreaker("inference").reset();
        deviceId = deviceRepository.save(new Device("metrics-device", ApiKeyHasher.hash("test-key"))).getId();
    }

    @AfterEach
    void tearDown() {
        alertRepository.deleteAll();
        predictionRepository.deleteAll();
        readingRepository.deleteAll();
        deviceRepository.deleteAll();
    }

    @Test
    @DisplayName("새 측정값을 받으면 수신 수가 1 늘고 중복 수는 그대로다")
    void givenNewReading_whenIngest_thenReceivedIncrements() {
        stubModelServerOk();
        double received = counter("readings.received");
        double duplicate = counter("readings.duplicate");

        deviceIngestService.ingest(deviceId, reading(1L));

        assertThat(counter("readings.received") - received).isEqualTo(1);
        assertThat(counter("readings.duplicate") - duplicate).isZero();
    }

    @Test
    @DisplayName("같은 seq를 다시 받으면 수신 수와 중복 수가 함께 1 는다")
    void givenDuplicateReading_whenIngest_thenReceivedAndDuplicateIncrement() {
        stubModelServerOk();
        deviceIngestService.ingest(deviceId, reading(1L));
        double received = counter("readings.received");
        double duplicate = counter("readings.duplicate");

        deviceIngestService.ingest(deviceId, reading(1L));

        assertThat(counter("readings.received") - received).isEqualTo(1);
        assertThat(counter("readings.duplicate") - duplicate).isEqualTo(1);
    }

    @Test
    @DisplayName("추론 성공과 실패는 outcome 태그로 나뉘어 지연 시간이 기록된다")
    void givenSuccessAndFailure_whenIngest_thenLatencyRecordedByOutcome() {
        long success = timerCount("success");
        long failure = timerCount("failure");

        stubModelServerOk();
        deviceIngestService.ingest(deviceId, reading(1L));
        modelServer.resetAll();
        modelServer.stubFor(post(urlEqualTo(PREDICT_PATH)).willReturn(aResponse().withStatus(500)));
        deviceIngestService.ingest(deviceId, reading(2L));

        assertThat(timerCount("success") - success).isEqualTo(1);
        assertThat(timerCount("failure") - failure).isEqualTo(1);
    }

    @Test
    @DisplayName("중복 측정값은 추론하지 않아 지연 시간이 기록되지 않는다")
    void givenDuplicateReading_whenIngest_thenNoLatencyRecorded() {
        stubModelServerOk();
        deviceIngestService.ingest(deviceId, reading(1L));
        long success = timerCount("success");

        deviceIngestService.ingest(deviceId, reading(1L));

        assertThat(timerCount("success") - success).isZero();
    }

    @Test
    @DisplayName("PENDING 적체 게이지는 지금 PENDING 상태인 측정값 수를 보여 준다")
    void givenPendingReadings_whenReadGauge_thenEqualsPendingCount() {
        modelServer.stubFor(post(urlEqualTo(PREDICT_PATH)).willReturn(aResponse().withStatus(500)));
        deviceIngestService.ingest(deviceId, reading(1L));
        deviceIngestService.ingest(deviceId, reading(2L));
        deviceIngestService.ingest(deviceId, reading(3L));

        double backlog = meterRegistry.get("inference.pending.backlog").gauge().value();

        assertThat(backlog).isEqualTo(readingRepository.countByStatus(ReadingStatus.PENDING));
        assertThat(backlog).isGreaterThanOrEqualTo(3);
    }

    private double counter(String name) {
        return meterRegistry.get(name).counter().count();
    }

    private long timerCount(String outcome) {
        return meterRegistry.get("inference.latency").tag("outcome", outcome).timer().count();
    }

    private ReadingRequest reading(long seq) {
        return new ReadingRequest(seq, Instant.parse("2026-12-09T10:00:00Z"), 1.0, 4.0);
    }

    private void stubModelServerOk() {
        modelServer.stubFor(post(urlEqualTo(PREDICT_PATH))
                .willReturn(okJson("""
                        {"isAnomaly": false, "score": -0.31, "modelVersion": "iforest-v1"}
                        """)));
    }
}
