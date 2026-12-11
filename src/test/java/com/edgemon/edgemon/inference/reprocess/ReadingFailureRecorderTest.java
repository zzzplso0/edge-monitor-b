package com.edgemon.edgemon.inference.reprocess;

import com.edgemon.edgemon.TestcontainersConfiguration;
import com.edgemon.edgemon.alert.Alert;
import com.edgemon.edgemon.alert.AlertRepository;
import com.edgemon.edgemon.alert.AlertType;
import com.edgemon.edgemon.device.ApiKeyHasher;
import com.edgemon.edgemon.device.Device;
import com.edgemon.edgemon.device.DeviceRepository;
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

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class ReadingFailureRecorderTest {

    @Autowired
    private ReadingFailureRecorder readingFailureRecorder;

    @Autowired
    private DeviceRepository deviceRepository;

    @Autowired
    private ReadingRepository readingRepository;

    @Autowired
    private AlertRepository alertRepository;

    private Long deviceId;
    private Long readingId;

    @BeforeEach
    void setUp() {
        Device device = deviceRepository.save(new Device("failure-device", ApiKeyHasher.hash("test-key")));
        deviceId = device.getId();
        Instant now = Instant.now();
        readingId = readingRepository.save(new Reading(7L, now, 1.0, 4.0, now, Duration.ofSeconds(10), device)).getId();
    }

    @AfterEach
    void tearDown() {
        alertRepository.deleteAll();
        readingRepository.deleteAll();
        deviceRepository.deleteAll();
    }

    @Test
    @DisplayName("PENDING이면 FAILED로 바꾸고 INFERENCE_FAILED 알림을 한 건 저장한다")
    void givenPendingReading_whenMarkFailed_thenFailedWithAlert() {
        boolean marked = readingFailureRecorder.markFailed(readingId, 5);

        assertThat(marked).isTrue();
        assertThat(statusOfReading()).isEqualTo(ReadingStatus.FAILED);

        List<Alert> alerts = alertRepository.findAll();
        assertThat(alerts).hasSize(1);
        Alert alert = alerts.getFirst();
        assertThat(alert.getType()).isEqualTo(AlertType.INFERENCE_FAILED);
        assertThat(alert.getMessage()).contains("after 5 retries", "seq=7");
        assertThat(alert.getDevice().getId()).isEqualTo(deviceId);
        assertThat(alert.getReading().getId()).isEqualTo(readingId);
    }

    @Test
    @DisplayName("이미 DONE이면 상태를 바꾸지 않고 알림도 저장하지 않는다")
    void givenDoneReading_whenMarkFailed_thenSkipsWithoutAlert() {
        readingRepository.changeStatus(readingId, ReadingStatus.PENDING, ReadingStatus.DONE);

        boolean marked = readingFailureRecorder.markFailed(readingId, 5);

        assertThat(marked).isFalse();
        assertThat(statusOfReading()).isEqualTo(ReadingStatus.DONE);
        assertThat(alertRepository.count()).isZero();
    }

    @Test
    @DisplayName("같은 측정값을 동시에 실패 확정해도 알림은 한 건만 저장된다")
    void givenSameReadingConcurrently_whenMarkFailed_thenOnlyOneAlert() throws Exception {
        int threadCount = 5;
        CountDownLatch startGate = new CountDownLatch(1);

        List<Future<Boolean>> futures = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(threadCount)) {
            for (int i = 0; i < threadCount; i++) {
                futures.add(executor.submit(() -> {
                    startGate.await();
                    return readingFailureRecorder.markFailed(readingId, 5);
                }));
            }
            startGate.countDown();
        }

        int marked = 0;
        for (Future<Boolean> future : futures) {
            if (future.get()) {
                marked++;
            }
        }
        assertThat(marked).isEqualTo(1);
        assertThat(alertRepository.count()).isEqualTo(1);
        assertThat(statusOfReading()).isEqualTo(ReadingStatus.FAILED);
    }

    @Test
    @DisplayName("존재하지 않는 측정값이면 알림 없이 건너뛴다")
    void givenUnknownReading_whenMarkFailed_thenSkips() {
        boolean marked = readingFailureRecorder.markFailed(-1L, 5);

        assertThat(marked).isFalse();
        assertThat(alertRepository.count()).isZero();
    }

    private ReadingStatus statusOfReading() {
        return readingRepository.findById(readingId).orElseThrow().getStatus();
    }
}
