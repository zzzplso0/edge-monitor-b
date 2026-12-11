package com.edgemon.edgemon.ingest;

import com.edgemon.edgemon.TestcontainersConfiguration;
import com.edgemon.edgemon.alert.AlertRepository;
import com.edgemon.edgemon.device.ApiKeyHasher;
import com.edgemon.edgemon.device.Device;
import com.edgemon.edgemon.device.DeviceRepository;
import com.edgemon.edgemon.inference.Prediction;
import com.edgemon.edgemon.inference.PredictionRepository;
import com.edgemon.edgemon.reading.Reading;
import com.edgemon.edgemon.reading.ReadingRepository;
import com.edgemon.edgemon.reading.ReadingStatus;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.AfterAll;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class DeviceIngestTest {

    private static final String API_KEY_HEADER = "X-API-KEY";
    private static final String DEVICE_CODE = "ingest-device";
    private static final String API_KEY = "test-key-ingest-device";
    private static final Instant MEASURED_AT = Instant.parse("2026-12-08T10:00:00Z");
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
    private MockMvc mockMvc;

    @Autowired
    private DeviceRepository deviceRepository;

    @Autowired
    private AlertRepository alertRepository;

    @Autowired
    private ReadingRepository readingRepository;

    @Autowired
    private PredictionRepository predictionRepository;

    @Autowired
    private DeviceIngestService deviceIngestService;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private Long deviceId;

    @BeforeEach
    void setUp() {
        modelServer.resetAll();
        circuitBreakerRegistry.circuitBreaker("inference").reset();
        deviceId = deviceRepository.save(new Device(DEVICE_CODE, ApiKeyHasher.hash(API_KEY))).getId();
    }

    @AfterEach
    void tearDown() {
        alertRepository.deleteAll();
        predictionRepository.deleteAll();
        readingRepository.deleteAll();
        deviceRepository.deleteAll();
    }

    @Test
    @DisplayName("모델 서버가 정상이면 200이고, 측정값은 DONE이 되며 판정 결과가 저장된다")
    void givenModelServerOk_whenPostReading_thenDoneWithPrediction() throws Exception {
        stubModelServerOk();

        postReading(1L)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(false));

        Reading reading = readingRepository.findAll().getFirst();
        assertThat(reading.getSeq()).isEqualTo(1L);
        assertThat(reading.getMeasuredAt()).isEqualTo(MEASURED_AT);
        assertThat(reading.getVibration()).isEqualTo(0.31);
        assertThat(reading.getCurrentValue()).isEqualTo(4.2);
        assertThat(reading.getStatus()).isEqualTo(ReadingStatus.DONE);

        List<Prediction> predictions = predictionRepository.findAll();
        assertThat(predictions).hasSize(1);
        assertThat(predictions.getFirst().getModelVersion()).isEqualTo("iforest-v1");
    }

    @Test
    @DisplayName("모델 서버가 500이어도 200이고, 측정값은 PENDING으로 남으며 첫 재시도 시각은 수신 시각 + 10초다")
    void givenModelServerError_whenPostReading_thenOkAndStaysPending() throws Exception {
        modelServer.stubFor(WireMock.post(urlEqualTo(PREDICT_PATH)).willReturn(aResponse().withStatus(500)));

        postReading(1L)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(false));

        Reading reading = readingRepository.findAll().getFirst();
        assertThat(reading.getStatus()).isEqualTo(ReadingStatus.PENDING);
        assertThat(reading.getRetryCount()).isZero();
        assertThat(reading.getNextRetryAt()).isEqualTo(reading.getReceivedAt().plus(Duration.ofSeconds(10)));
        assertThat(predictionRepository.count()).isZero();
    }

    @Test
    @DisplayName("모델 서버가 느려도 장비는 타임아웃 시간 안에 200을 받고, 측정값은 PENDING으로 남는다")
    void givenSlowModelServer_whenPostReading_thenOkWithinTimeoutAndStaysPending() throws Exception {
        modelServer.stubFor(WireMock.post(urlEqualTo(PREDICT_PATH))
                .willReturn(okJson(modelResponse()).withFixedDelay(1_500)));

        long start = System.nanoTime();
        postReading(1L).andExpect(status().isOk());
        long elapsedMillis = (System.nanoTime() - start) / 1_000_000;

        assertThat(elapsedMillis).isLessThan(1_000);
        assertThat(readingRepository.findAll().getFirst().getStatus()).isEqualTo(ReadingStatus.PENDING);
    }

    @Test
    @DisplayName("같은 seq를 두 번 보내면 둘 다 200이고, 두 번째는 중복으로 응답하며 모델 서버는 한 번만 호출된다")
    void givenSameSeqTwice_whenPostReading_thenSecondIsDuplicateAndInferredOnce() throws Exception {
        stubModelServerOk();

        postReading(1L)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(false));

        postReading(1L)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(true));

        assertThat(readingRepository.count()).isEqualTo(1);
        modelServer.verify(1, postRequestedFor(urlEqualTo(PREDICT_PATH)));
    }

    @Test
    @DisplayName("같은 seq를 동시에 보내도 예외 없이 한 건만 저장된다")
    void givenSameSeqConcurrently_whenIngest_thenOnlyOneSavedWithoutException() throws Exception {
        stubModelServerOk();
        int threadCount = 10;
        ReadingRequest request = new ReadingRequest(1L, MEASURED_AT, 0.31, 4.2);
        CountDownLatch startGate = new CountDownLatch(1);

        List<Future<Boolean>> futures = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(threadCount)) {
            for (int i = 0; i < threadCount; i++) {
                Callable<Boolean> task = () -> {
                    startGate.await();
                    return deviceIngestService.ingest(deviceId, request);
                };
                futures.add(executor.submit(task));
            }
            startGate.countDown();
        }

        int saved = 0;
        int duplicates = 0;
        for (Future<Boolean> future : futures) {
            if (future.get()) {
                duplicates++;
            } else {
                saved++;
            }
        }
        assertThat(saved).isEqualTo(1);
        assertThat(duplicates).isEqualTo(threadCount - 1);
        assertThat(readingRepository.count()).isEqualTo(1);
        assertThat(predictionRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("중복 요청이어도 장비의 마지막 수신 시각은 갱신된다")
    void givenDuplicateSeq_whenPostReading_thenLastSeenAtUpdated() throws Exception {
        stubModelServerOk();
        postReading(1L).andExpect(status().isOk());
        transactionTemplate.executeWithoutResult(status -> deviceRepository.touchIfOnline(deviceId, Instant.EPOCH));

        postReading(1L)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(true));

        Device device = deviceRepository.findById(deviceId).orElseThrow();
        assertThat(device.getLastSeenAt()).isAfter(Instant.EPOCH);
    }

    @Test
    @DisplayName("필수 필드가 빠지면 400이고 저장되지 않는다")
    void givenMissingField_whenPostReading_thenBadRequestAndNotSaved() throws Exception {
        mockMvc.perform(post("/api/devices/" + DEVICE_CODE + "/readings")
                        .header(API_KEY_HEADER, API_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"seq": 1, "measuredAt": "2026-12-08T10:00:00Z", "current": 4.2}
                                """))
                .andExpect(status().isBadRequest());

        assertThat(readingRepository.count()).isZero();
        modelServer.verify(0, postRequestedFor(urlEqualTo(PREDICT_PATH)));
    }

    @Test
    @DisplayName("seq가 음수면 400이다")
    void givenNegativeSeq_whenPostReading_thenBadRequest() throws Exception {
        postReading(-1L).andExpect(status().isBadRequest());

        assertThat(readingRepository.count()).isZero();
    }

    private void stubModelServerOk() {
        modelServer.stubFor(WireMock.post(urlEqualTo(PREDICT_PATH)).willReturn(okJson(modelResponse())));
    }

    private static String modelResponse() {
        return """
                {"isAnomaly": false, "score": -0.31, "modelVersion": "iforest-v1"}
                """;
    }

    private ResultActions postReading(Long seq) throws Exception {
        return mockMvc.perform(post("/api/devices/" + DEVICE_CODE + "/readings")
                .header(API_KEY_HEADER, API_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"seq": %d, "measuredAt": "2026-12-08T10:00:00Z", "vibration": 0.31, "current": 4.2}
                        """.formatted(seq)));
    }
}
