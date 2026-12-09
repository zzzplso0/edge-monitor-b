package com.edgemon.edgemon.reading;

import com.edgemon.edgemon.TestcontainersConfiguration;
import com.edgemon.edgemon.device.ApiKeyHasher;
import com.edgemon.edgemon.device.Device;
import com.edgemon.edgemon.device.DeviceRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Limit;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
class ReadingRepositoryTest {

    private static final Duration FIRST_RETRY_DELAY = Duration.ofSeconds(10);

    @Autowired
    private ReadingRepository readingRepository;

    @Autowired
    private DeviceRepository deviceRepository;

    private Device device;
    private Instant now;
    private long nextSeq;

    @BeforeEach
    void setUp() {
        device = deviceRepository.save(new Device("repository-device", ApiKeyHasher.hash("test-key")));
        now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        nextSeq = 1;
    }

    @AfterEach
    void tearDown() {
        readingRepository.deleteAll();
        deviceRepository.deleteAll();
    }

    @Test
    @DisplayName("재시도 시각이 지난 PENDING만, 오래 기다린 순서로 조회한다")
    void givenMixedReadings_whenFindRetryTargets_thenOnlyDuePendingInOrder() {
        Long dueRecently = saveReadingWithNextRetryAt(now.minusSeconds(30));
        Long dueLongAgo = saveReadingWithNextRetryAt(now.minusSeconds(60));
        saveReadingWithNextRetryAt(now.plusSeconds(60));
        Long done = saveReadingWithNextRetryAt(now.minusSeconds(90));
        readingRepository.changeStatus(done, ReadingStatus.PENDING, ReadingStatus.DONE);
        Long failed = saveReadingWithNextRetryAt(now.minusSeconds(90));
        readingRepository.changeStatus(failed, ReadingStatus.PENDING, ReadingStatus.FAILED);

        List<Reading> targets = readingRepository.findRetryTargets(now, Limit.of(100));

        assertThat(targets).extracting(Reading::getId).containsExactly(dueLongAgo, dueRecently);
    }

    @Test
    @DisplayName("재시도 시각이 정확히 지금인 PENDING도 대상이다")
    void givenNextRetryAtEqualsNow_whenFindRetryTargets_thenIncluded() {
        Long dueNow = saveReadingWithNextRetryAt(now);

        List<Reading> targets = readingRepository.findRetryTargets(now, Limit.of(100));

        assertThat(targets).extracting(Reading::getId).containsExactly(dueNow);
    }

    @Test
    @DisplayName("조회 개수는 Limit만큼으로 제한되고, 오래 기다린 것부터 가져온다")
    void givenMoreTargetsThanLimit_whenFindRetryTargets_thenOldestFirstUpToLimit() {
        Long oldest = saveReadingWithNextRetryAt(now.minusSeconds(30));
        Long middle = saveReadingWithNextRetryAt(now.minusSeconds(20));
        saveReadingWithNextRetryAt(now.minusSeconds(10));

        List<Reading> targets = readingRepository.findRetryTargets(now, Limit.of(2));

        assertThat(targets).extracting(Reading::getId).containsExactly(oldest, middle);
    }

    @Test
    @DisplayName("재시도를 예약하면 재시도 횟수가 1 늘고 다음 재시도 시각이 바뀐다")
    void givenPendingReading_whenScheduleRetry_thenIncrementsRetryCountAndMovesNextRetryAt() {
        Long id = saveReadingWithNextRetryAt(now.minusSeconds(10));
        Instant nextRetryAt = now.plusSeconds(20);

        int updated = readingRepository.scheduleRetry(id, 0, nextRetryAt);

        assertThat(updated).isEqualTo(1);
        Reading reading = readingRepository.findById(id).orElseThrow();
        assertThat(reading.getRetryCount()).isEqualTo(1);
        assertThat(reading.getNextRetryAt()).isEqualTo(nextRetryAt);
    }

    @Test
    @DisplayName("읽었을 때와 재시도 횟수가 다르면 예약하지 않는다")
    void givenStaleRetryCount_whenScheduleRetry_thenNotUpdated() {
        Long id = saveReadingWithNextRetryAt(now.minusSeconds(10));
        readingRepository.scheduleRetry(id, 0, now.plusSeconds(20));

        int updated = readingRepository.scheduleRetry(id, 0, now.plusSeconds(40));

        assertThat(updated).isZero();
        Reading reading = readingRepository.findById(id).orElseThrow();
        assertThat(reading.getRetryCount()).isEqualTo(1);
        assertThat(reading.getNextRetryAt()).isEqualTo(now.plusSeconds(20));
    }

    @Test
    @DisplayName("PENDING이 아니면 재시도를 예약하지 않는다")
    void givenDoneReading_whenScheduleRetry_thenNotUpdated() {
        Long id = saveReadingWithNextRetryAt(now.minusSeconds(10));
        readingRepository.changeStatus(id, ReadingStatus.PENDING, ReadingStatus.DONE);

        int updated = readingRepository.scheduleRetry(id, 0, now.plusSeconds(20));

        assertThat(updated).isZero();
        assertThat(readingRepository.findById(id).orElseThrow().getRetryCount()).isZero();
    }

    @Test
    @DisplayName("같은 측정값의 재시도를 동시에 예약해도 재시도 횟수는 한 번만 오른다")
    void givenSameSnapshotConcurrently_whenScheduleRetry_thenIncrementedOnce() throws Exception {
        Long id = saveReadingWithNextRetryAt(now.minusSeconds(10));
        int threadCount = 5;
        CountDownLatch startGate = new CountDownLatch(1);

        List<Future<Integer>> futures = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(threadCount)) {
            for (int i = 0; i < threadCount; i++) {
                futures.add(executor.submit(() -> {
                    startGate.await();
                    return readingRepository.scheduleRetry(id, 0, now.plusSeconds(20));
                }));
            }
            startGate.countDown();
        }

        int succeeded = 0;
        for (Future<Integer> future : futures) {
            succeeded += future.get();
        }
        assertThat(succeeded).isEqualTo(1);
        assertThat(readingRepository.findById(id).orElseThrow().getRetryCount()).isEqualTo(1);
    }

    private Long saveReadingWithNextRetryAt(Instant nextRetryAt) {
        Instant receivedAt = nextRetryAt.minus(FIRST_RETRY_DELAY);
        Reading reading = new Reading(nextSeq++, receivedAt, 1.0, 4.0, receivedAt, FIRST_RETRY_DELAY, device);
        return readingRepository.save(reading).getId();
    }
}
