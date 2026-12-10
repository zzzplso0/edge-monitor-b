package com.edgemon.edgemon.inference.reprocess;

import com.edgemon.edgemon.TestcontainersConfiguration;
import com.edgemon.edgemon.alert.Alert;
import com.edgemon.edgemon.alert.AlertRepository;
import com.edgemon.edgemon.alert.AlertType;
import com.edgemon.edgemon.device.ApiKeyHasher;
import com.edgemon.edgemon.device.Device;
import com.edgemon.edgemon.device.DeviceRepository;
import com.edgemon.edgemon.inference.PredictionRepository;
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
import java.time.temporal.ChronoUnit;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class PendingReprocessSchedulerTest {

    private static final String PREDICT_PATH = "/predict";
    private static final Duration FIRST_RETRY_DELAY = Duration.ofSeconds(10);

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
    private PendingReprocessScheduler scheduler;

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

    private Device device;
    private long nextSeq;

    @BeforeEach
    void setUp() {
        modelServer.resetAll();
        circuitBreakerRegistry.circuitBreaker("inference").reset();
        device = deviceRepository.save(new Device("scheduler-device", ApiKeyHasher.hash("test-key")));
        nextSeq = 1;
    }

    @AfterEach
    void tearDown() {
        alertRepository.deleteAll();
        predictionRepository.deleteAll();
        readingRepository.deleteAll();
        deviceRepository.deleteAll();
    }

    @Test
    @DisplayName("모델 서버가 복구되면 재시도 시각이 지난 PENDING을 DONE으로 처리한다")
    void givenModelServerRecovered_whenReprocess_thenDone() {
        Long id = saveDueReading(0);
        stubModelServerOk();

        scheduler.reprocess();

        assertThat(statusOf(id)).isEqualTo(ReadingStatus.DONE);
        assertThat(predictionRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("재시도가 실패하면 재시도 횟수가 1 늘고, 다음 재시도는 10초 뒤로 미뤄진다")
    void givenModelServerDown_whenReprocess_thenRetryScheduledWithBackoff() {
        Long id = saveDueReading(0);
        stubModelServerDown();

        Instant before = Instant.now().truncatedTo(ChronoUnit.MICROS);
        scheduler.reprocess();
        Instant after = Instant.now().plus(1, ChronoUnit.MICROS);

        Reading reading = readingRepository.findById(id).orElseThrow();
        assertThat(reading.getStatus()).isEqualTo(ReadingStatus.PENDING);
        assertThat(reading.getRetryCount()).isEqualTo(1);
        assertThat(reading.getNextRetryAt()).isBetween(before.plus(Duration.ofSeconds(10)), after.plus(Duration.ofSeconds(10)));
    }

    @Test
    @DisplayName("이미 4번 실패한 측정값이 또 실패하면 FAILED가 되고 INFERENCE_FAILED 알림이 저장된다")
    void givenLastRetryFails_whenReprocess_thenFailedWithAlert() {
        Long id = saveDueReading(4);
        stubModelServerDown();

        scheduler.reprocess();

        assertThat(statusOf(id)).isEqualTo(ReadingStatus.FAILED);
        List<Alert> alerts = alertRepository.findAll();
        assertThat(alerts).hasSize(1);
        assertThat(alerts.getFirst().getType()).isEqualTo(AlertType.INFERENCE_FAILED);
        assertThat(alerts.getFirst().getMessage()).contains("after 5 retries");
    }

    @Test
    @DisplayName("재시도 시각이 아직 안 된 측정값은 처리하지 않는다")
    void givenNotDueReading_whenReprocess_thenUntouched() {
        Instant receivedAt = Instant.now();
        Long id = readingRepository.save(newReading(receivedAt)).getId();
        stubModelServerOk();

        scheduler.reprocess();

        Reading reading = readingRepository.findById(id).orElseThrow();
        assertThat(reading.getStatus()).isEqualTo(ReadingStatus.PENDING);
        assertThat(reading.getRetryCount()).isZero();
        modelServer.verify(0, postRequestedFor(urlEqualTo(PREDICT_PATH)));
    }

    @Test
    @DisplayName("한 번에 여러 건을 처리하고, 결과가 서로 영향을 주지 않는다")
    void givenMixedOutcomes_whenReprocess_thenEachHandledIndependently() {
        Long willSucceed = saveDueReading(0, 1.0);
        Long willFail = saveDueReading(0, 9.9);
        Long willExhaust = saveDueReading(4, 9.9);
        stubModelServerOk();
        modelServer.stubFor(post(urlEqualTo(PREDICT_PATH))
                .withRequestBody(equalToJson("""
                        {"vibration": 9.9, "current": 4.0}
                        """))
                .willReturn(aResponse().withStatus(500)));

        scheduler.reprocess();

        assertThat(statusOf(willSucceed)).isEqualTo(ReadingStatus.DONE);
        Reading failed = readingRepository.findById(willFail).orElseThrow();
        assertThat(failed.getStatus()).isEqualTo(ReadingStatus.PENDING);
        assertThat(failed.getRetryCount()).isEqualTo(1);
        assertThat(statusOf(willExhaust)).isEqualTo(ReadingStatus.FAILED);
        assertThat(alertRepository.count()).isEqualTo(1);
    }

    private Long saveDueReading(int retryCount) {
        return saveDueReading(retryCount, 1.0);
    }

    /** 재시도 시각이 이미 지났고, 재시도 횟수가 retryCount인 PENDING 측정값을 만든다. */
    private Long saveDueReading(int retryCount, double vibration) {
        Instant receivedAt = Instant.now().minus(Duration.ofMinutes(10));
        Reading reading = new Reading(nextSeq++, receivedAt, vibration, 4.0, receivedAt, FIRST_RETRY_DELAY, device);
        Long id = readingRepository.save(reading).getId();
        for (int count = 0; count < retryCount; count++) {
            readingRepository.scheduleRetry(id, count, receivedAt.plus(FIRST_RETRY_DELAY));
        }
        return id;
    }

    private Reading newReading(Instant receivedAt) {
        return new Reading(nextSeq++, receivedAt, 1.0, 4.0, receivedAt, FIRST_RETRY_DELAY, device);
    }

    private void stubModelServerOk() {
        modelServer.stubFor(post(urlEqualTo(PREDICT_PATH))
                .willReturn(okJson("""
                        {"isAnomaly": false, "score": -0.31, "modelVersion": "iforest-v1"}
                        """)));
    }

    private void stubModelServerDown() {
        modelServer.stubFor(post(urlEqualTo(PREDICT_PATH)).willReturn(aResponse().withStatus(500)));
    }

    private ReadingStatus statusOf(Long id) {
        return readingRepository.findById(id).orElseThrow().getStatus();
    }
}
