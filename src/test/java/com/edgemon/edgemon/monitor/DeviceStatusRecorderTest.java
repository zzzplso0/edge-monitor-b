package com.edgemon.edgemon.monitor;

import com.edgemon.edgemon.TestcontainersConfiguration;
import com.edgemon.edgemon.alert.Alert;
import com.edgemon.edgemon.alert.AlertRepository;
import com.edgemon.edgemon.alert.AlertType;
import com.edgemon.edgemon.device.ApiKeyHasher;
import com.edgemon.edgemon.device.Device;
import com.edgemon.edgemon.device.DeviceRepository;
import com.edgemon.edgemon.device.DeviceStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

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
class DeviceStatusRecorderTest {

    // DATETIME(6)은 마이크로초까지 저장하므로 비교용 시각도 마이크로초 단위로 둔다.
    private static final Instant FIRST_SEEN = Instant.parse("2026-12-10T10:00:00.000001Z");
    private static final Instant LATER_SEEN = Instant.parse("2026-12-10T10:00:01.000001Z");

    @Autowired
    private DeviceStatusRecorder deviceStatusRecorder;

    @Autowired
    private DeviceRepository deviceRepository;

    @Autowired
    private AlertRepository alertRepository;

    private Long deviceId;

    @BeforeEach
    void setUp() {
        deviceId = deviceRepository.save(new Device("status-device", ApiKeyHasher.hash("test-key"))).getId();
    }

    @AfterEach
    void tearDown() {
        alertRepository.deleteAll();
        deviceRepository.deleteAll();
    }

    @Test
    @DisplayName("OFFLINE 장비가 데이터를 보내면 ONLINE으로 바뀌고 복귀 알림을 한 건 저장한다")
    void givenOfflineDevice_whenRecordSeen_thenMarksOnlineAndSavesOnlineAlert() {
        deviceStatusRecorder.recordSeen(deviceId, FIRST_SEEN);

        Device device = deviceRepository.findById(deviceId).orElseThrow();
        assertThat(device.getStatus()).isEqualTo(DeviceStatus.ONLINE);
        assertThat(device.getLastSeenAt()).isEqualTo(FIRST_SEEN);

        List<Alert> alerts = alertRepository.findAll();
        assertThat(alerts).hasSize(1);
        Alert alert = alerts.getFirst();
        assertThat(alert.getType()).isEqualTo(AlertType.DEVICE_ONLINE);
        assertThat(alert.getDevice().getId()).isEqualTo(deviceId);
        assertThat(alert.getReading()).isNull();
        assertThat(alert.getMessage()).contains("deviceCode=status-device");
    }

    @Test
    @DisplayName("이미 ONLINE인 장비는 마지막 수신 시각만 갱신하고 알림을 저장하지 않는다")
    void givenOnlineDevice_whenRecordSeen_thenUpdatesLastSeenWithoutAlert() {
        deviceStatusRecorder.recordSeen(deviceId, FIRST_SEEN);
        alertRepository.deleteAll();

        deviceStatusRecorder.recordSeen(deviceId, LATER_SEEN);

        Device device = deviceRepository.findById(deviceId).orElseThrow();
        assertThat(device.getStatus()).isEqualTo(DeviceStatus.ONLINE);
        assertThat(device.getLastSeenAt()).isEqualTo(LATER_SEEN);
        assertThat(alertRepository.count()).isZero();
    }

    @Test
    @DisplayName("OFFLINE 장비의 요청이 동시에 들어와도 ONLINE 전환과 복귀 알림은 한 번만 일어난다")
    void givenOfflineDeviceConcurrently_whenRecordSeen_thenOnlyOneOnlineAlert() throws Exception {
        int threadCount = 5;
        CountDownLatch startGate = new CountDownLatch(1);

        List<Future<?>> futures = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(threadCount)) {
            for (int i = 0; i < threadCount; i++) {
                futures.add(executor.submit(() -> {
                    startGate.await();
                    deviceStatusRecorder.recordSeen(deviceId, Instant.now());
                    return null;
                }));
            }
            startGate.countDown();
        }
        for (Future<?> future : futures) {
            future.get(); // 어느 스레드든 예외가 나면 여기서 실패
        }

        assertThat(deviceRepository.findById(deviceId).orElseThrow().getStatus()).isEqualTo(DeviceStatus.ONLINE);
        assertThat(alertRepository.count()).isEqualTo(1);
    }
}
