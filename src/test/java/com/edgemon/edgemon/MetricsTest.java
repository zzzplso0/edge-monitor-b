package com.edgemon.edgemon;

import com.edgemon.edgemon.alert.AlertRepository;
import com.edgemon.edgemon.alert.AlertService;
import com.edgemon.edgemon.alert.AlertType;
import com.edgemon.edgemon.device.ApiKeyHasher;
import com.edgemon.edgemon.device.Device;
import com.edgemon.edgemon.device.DeviceRepository;
import com.edgemon.edgemon.device.DeviceStatus;
import com.edgemon.edgemon.inference.PredictionRepository;
import com.edgemon.edgemon.ingest.DeviceIngestService;
import com.edgemon.edgemon.ingest.ReadingRequest;
import com.edgemon.edgemon.monitor.DeviceStatusRecorder;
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
import org.springframework.transaction.support.TransactionTemplate;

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

    @Autowired
    private AlertService alertService;

    @Autowired
    private DeviceStatusRecorder deviceStatusRecorder;

    @Autowired
    private TransactionTemplate transactionTemplate;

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

    @Test
    @DisplayName("알림 카운터는 시작할 때 모든 유형이 등록되어 있다")
    void givenStartup_whenLookupAlertCounters_thenEveryTypeRegistered() {
        for (AlertType type : AlertType.values()) {
            assertThat(meterRegistry.find("alerts").tag("type", type.name()).counter()).isNotNull();
        }
    }

    @Test
    @DisplayName("알림이 커밋되면 해당 유형의 알림 수만 1 는다")
    void givenCommittedAlert_whenCount_thenOnlyThatTypeIncrements() {
        Device device = deviceRepository.findById(deviceId).orElseThrow();
        double anomalyBefore = alertCount(AlertType.ANOMALY);
        double offlineBefore = alertCount(AlertType.DEVICE_OFFLINE);

        transactionTemplate.executeWithoutResult(status ->
                alertService.create(AlertType.ANOMALY, "Anomaly detected", device, null));

        assertThat(alertCount(AlertType.ANOMALY)).isEqualTo(anomalyBefore + 1);
        assertThat(alertCount(AlertType.DEVICE_OFFLINE)).isEqualTo(offlineBefore);
    }

    @Test
    @DisplayName("알림이 롤백되면 알림 수가 늘지 않는다")
    void givenRolledBackAlert_whenCount_thenUnchanged() {
        Device device = deviceRepository.findById(deviceId).orElseThrow();
        double before = alertCount(AlertType.ANOMALY);

        transactionTemplate.executeWithoutResult(status -> {
            alertService.create(AlertType.ANOMALY, "Anomaly detected", device, null);
            status.setRollbackOnly();
        });

        assertThat(alertCount(AlertType.ANOMALY)).isEqualTo(before);
    }

    @Test
    @DisplayName("온라인 장비 게이지는 지금 ONLINE인 장비 수를 보여 준다")
    void givenDeviceComesOnline_whenReadGauge_thenEqualsOnlineCount() {
        double before = devicesOnline();

        deviceStatusRecorder.recordSeen(deviceId, Instant.now());

        assertThat(devicesOnline()).isEqualTo(before + 1);
        assertThat(devicesOnline()).isEqualTo(deviceRepository.countByStatus(DeviceStatus.ONLINE));
    }

    private double alertCount(AlertType type) {
        return meterRegistry.get("alerts").tag("type", type.name()).counter().count();
    }

    private double devicesOnline() {
        return meterRegistry.get("devices.online").gauge().value();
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
