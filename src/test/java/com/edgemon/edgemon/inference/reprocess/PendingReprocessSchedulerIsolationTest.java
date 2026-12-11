package com.edgemon.edgemon.inference.reprocess;

import com.edgemon.edgemon.TestcontainersConfiguration;
import com.edgemon.edgemon.alert.AlertRepository;
import com.edgemon.edgemon.device.ApiKeyHasher;
import com.edgemon.edgemon.device.Device;
import com.edgemon.edgemon.device.DeviceRepository;
import com.edgemon.edgemon.reading.Reading;
import com.edgemon.edgemon.reading.ReadingRepository;
import com.edgemon.edgemon.reading.ReadingStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;

/**
 * 한 건 처리 중 예외가 나도 같은 배치의 나머지는 처리되는지 확인한다.
 * 모델 서버 주소는 test 프로파일 기본값(연결 거부)이라 모든 추론이 FAILED가 된다.
 */
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class PendingReprocessSchedulerIsolationTest {

    @MockitoSpyBean
    private ReadingFailureRecorder readingFailureRecorder;

    @Autowired
    private PendingReprocessScheduler scheduler;

    @Autowired
    private DeviceRepository deviceRepository;

    @Autowired
    private ReadingRepository readingRepository;

    @Autowired
    private AlertRepository alertRepository;

    @AfterEach
    void tearDown() {
        alertRepository.deleteAll();
        readingRepository.deleteAll();
        deviceRepository.deleteAll();
    }

    @Test
    @DisplayName("한 건 처리 중 예외가 나도 같은 배치의 나머지 측정값은 처리된다")
    void givenOneReadingThrows_whenReprocess_thenOthersStillProcessed() {
        Device device = deviceRepository.save(new Device("isolation-device", ApiKeyHasher.hash("test-key")));
        Long broken = saveExhaustedReading(device, 1L, Duration.ofMinutes(20));
        Long healthy = saveExhaustedReading(device, 2L, Duration.ofMinutes(10));
        doThrow(new IllegalStateException("simulated DB failure"))
                .when(readingFailureRecorder).markFailed(eq(broken), anyInt());

        scheduler.reprocess();

        assertThat(statusOf(broken)).isEqualTo(ReadingStatus.PENDING);
        assertThat(statusOf(healthy)).isEqualTo(ReadingStatus.FAILED);
    }

    /** 재시도 횟수 4, 재시도 시각이 지난 PENDING. 오래된 것(ago가 큰 것)이 먼저 조회된다. */
    private Long saveExhaustedReading(Device device, long seq, Duration ago) {
        Instant receivedAt = Instant.now().minus(ago);
        Long id = readingRepository.save(
                new Reading(seq, receivedAt, 1.0, 4.0, receivedAt, Duration.ofSeconds(10), device)).getId();
        for (int count = 0; count < 4; count++) {
            readingRepository.scheduleRetry(id, count, receivedAt.plusSeconds(10));
        }
        return id;
    }

    private ReadingStatus statusOf(Long id) {
        return readingRepository.findById(id).orElseThrow().getStatus();
    }
}
