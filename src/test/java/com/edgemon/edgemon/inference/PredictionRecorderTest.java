package com.edgemon.edgemon.inference;

import com.edgemon.edgemon.TestcontainersConfiguration;
import com.edgemon.edgemon.alert.Alert;
import com.edgemon.edgemon.alert.AlertRepository;
import com.edgemon.edgemon.alert.AlertType;
import com.edgemon.edgemon.device.ApiKeyHasher;
import com.edgemon.edgemon.device.Device;
import com.edgemon.edgemon.device.DeviceRepository;
import com.edgemon.edgemon.inference.client.InferenceResponse;
import com.edgemon.edgemon.reading.Reading;
import com.edgemon.edgemon.reading.ReadingRepository;
import com.edgemon.edgemon.reading.ReadingStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class PredictionRecorderTest {

    private static final InferenceResponse ANOMALY_RESPONSE = new InferenceResponse(true, 0.02, "iforest-v1");
    private static final InferenceResponse NORMAL_RESPONSE = new InferenceResponse(false, 0.31, "iforest-v1");

    @Autowired
    private PredictionRecorder predictionRecorder;

    @Autowired
    private DeviceRepository deviceRepository;

    @Autowired
    private ReadingRepository readingRepository;

    @Autowired
    private PredictionRepository predictionRepository;

    @Autowired
    private AlertRepository alertRepository;

    private Long deviceId;

    private Long readingId;

    @BeforeEach
    void setUp() {
        Device device = deviceRepository.save(new Device("recorder-device", ApiKeyHasher.hash("test-key")));
        deviceId = device.getId();
        Instant now = Instant.now();
        Reading reading = new Reading(1L, now, 3.0, 4.0, now, Duration.ofSeconds(10), device);
        readingId = readingRepository.save(reading).getId();
    }

    @AfterEach
    void tearDown() {
        alertRepository.deleteAll();
        predictionRepository.deleteAll();
        readingRepository.deleteAll();
        deviceRepository.deleteAll();
    }

    @Test
    @DisplayName("PENDING인 측정값이면 판정 결과를 저장하고 DONE으로 바꾼다")
    void givenPendingReading_whenRecord_thenSavesPredictionAndMarksDone() {
        boolean recorded = predictionRecorder.record(readingId, ANOMALY_RESPONSE);

        assertThat(recorded).isTrue();
        List<Prediction> predictions = predictionRepository.findAll();
        assertThat(predictions).hasSize(1);
        Prediction prediction = predictions.getFirst();
        assertThat(prediction.getIsAnomaly()).isTrue();
        assertThat(prediction.getScore()).isEqualTo(0.02);
        assertThat(prediction.getModelVersion()).isEqualTo("iforest-v1");
        assertThat(statusOf(readingId)).isEqualTo(ReadingStatus.DONE);
    }

    @Test
    @DisplayName("이미 DONE인 측정값이면 다시 저장하지 않고 건너뛴다")
    void givenDoneReading_whenRecord_thenSkips() {
        predictionRecorder.record(readingId, ANOMALY_RESPONSE);

        boolean recorded = predictionRecorder.record(readingId, ANOMALY_RESPONSE);

        assertThat(recorded).isFalse();
        assertThat(predictionRepository.count()).isEqualTo(1);
        assertThat(alertRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("판정 결과 저장이 실패하면 전체가 롤백되어 측정값은 PENDING으로 남는다")
    void givenNullFieldInResponse_whenRecord_thenRollsBackAndStaysPending() {
        InferenceResponse missingScore = new InferenceResponse(true, null, "iforest-v1");

        assertThatThrownBy(() -> predictionRecorder.record(readingId, missingScore))
                .isInstanceOf(RuntimeException.class);

        assertThat(predictionRepository.count()).isZero();
        assertThat(alertRepository.count()).isZero();
        assertThat(statusOf(readingId)).isEqualTo(ReadingStatus.PENDING);
    }

    @Test
    @DisplayName("같은 측정값을 동시에 기록해도 예외 없이 한 건만 저장되고 나머지는 건너뛴다")
    void givenSameReadingConcurrently_whenRecord_thenOnlyOneRecordedWithoutException() throws Exception {
        int threadCount = 5;
        CountDownLatch startGate = new CountDownLatch(1);

        List<Future<Boolean>> futures = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(threadCount)) {
            for (int i = 0; i < threadCount; i++) {
                futures.add(executor.submit(() -> {
                    startGate.await();
                    return predictionRecorder.record(readingId, ANOMALY_RESPONSE);
                }));
            }
            startGate.countDown();
        }

        int recorded = 0;
        int skipped = 0;
        for (Future<Boolean> future : futures) {
            if (future.get()) {
                recorded++;
            } else {
                skipped++;
            }
        }
        assertThat(recorded).isEqualTo(1);
        assertThat(skipped).isEqualTo(threadCount - 1);
        assertThat(predictionRepository.count()).isEqualTo(1);
        assertThat(alertRepository.count()).isEqualTo(1);
        assertThat(statusOf(readingId)).isEqualTo(ReadingStatus.DONE);
    }

    @Test
    @DisplayName("존재하지 않는 측정값이면 저장하지 않고 건너뛴다")
    void givenUnknownReading_whenRecord_thenSkips() {
        boolean recorded = predictionRecorder.record(-1L, ANOMALY_RESPONSE);

        assertThat(recorded).isFalse();
        assertThat(predictionRepository.count()).isZero();
    }

    @Test
    @DisplayName("이상 판정이면 해당 측정값과 장비를 가리키는 ANOMALY 알림을 한 건 저장한다")
    void givenAnomalyResponse_whenRecord_thenSavesAnomalyAlert() {
        predictionRecorder.record(readingId, ANOMALY_RESPONSE);

        List<Alert> alerts = alertRepository.findAll();
        assertThat(alerts).hasSize(1);
        Alert alert = alerts.getFirst();
        assertThat(alert.getType()).isEqualTo(AlertType.ANOMALY);
        assertThat(alert.getReading().getId()).isEqualTo(readingId);
        assertThat(alert.getDevice().getId()).isEqualTo(deviceId);
        assertThat(alert.getMessage()).contains("readingId=" + readingId, "seq=1");
    }

    @Test
    @DisplayName("정상 판정이면 판정 결과만 저장하고 알림은 저장하지 않는다")
    void givenNormalResponse_whenRecord_thenSavesPredictionWithoutAlert() {
        boolean recorded = predictionRecorder.record(readingId, NORMAL_RESPONSE);

        assertThat(recorded).isTrue();
        assertThat(predictionRepository.count()).isEqualTo(1);
        assertThat(alertRepository.count()).isZero();
    }

    private ReadingStatus statusOf(Long id) {
        return readingRepository.findById(id).orElseThrow().getStatus();
    }
}
