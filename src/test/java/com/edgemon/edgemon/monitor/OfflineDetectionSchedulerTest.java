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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// 테스트 설정에서 스케줄링을 꺼 두었으므로 detect()를 직접 호출한다. 타임아웃은 application.yaml의 60초.
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class OfflineDetectionSchedulerTest {

    @Autowired
    private OfflineDetectionScheduler offlineDetectionScheduler;

    @Autowired
    private DeviceStatusRecorder deviceStatusRecorder;

    @Autowired
    private DeviceRepository deviceRepository;

    @Autowired
    private AlertRepository alertRepository;

    @AfterEach
    void tearDown() {
        alertRepository.deleteAll();
        deviceRepository.deleteAll();
    }

    @Test
    @DisplayName("60초 넘게 데이터가 없는 ONLINE 장비는 OFFLINE이 되고 끊김 알림을 한 건 저장한다")
    void givenSilentOnlineDevice_whenDetect_thenMarksOfflineAndSavesOfflineAlert() {
        Long deviceId = onlineDeviceLastSeen("silent-device", Duration.ofMinutes(5));

        offlineDetectionScheduler.detect();

        assertThat(statusOf(deviceId)).isEqualTo(DeviceStatus.OFFLINE);
        List<Alert> alerts = alertRepository.findAll();
        assertThat(alerts).hasSize(1);
        Alert alert = alerts.getFirst();
        assertThat(alert.getType()).isEqualTo(AlertType.DEVICE_OFFLINE);
        assertThat(alert.getDevice().getId()).isEqualTo(deviceId);
        assertThat(alert.getReading()).isNull();
        assertThat(alert.getMessage()).contains("deviceCode=silent-device", "lastSeenAt=");
    }

    @Test
    @DisplayName("최근에 데이터를 보낸 장비는 ONLINE을 유지하고 알림을 저장하지 않는다")
    void givenRecentlySeenDevice_whenDetect_thenStaysOnline() {
        Long deviceId = onlineDeviceLastSeen("active-device", Duration.ofSeconds(5));

        offlineDetectionScheduler.detect();

        assertThat(statusOf(deviceId)).isEqualTo(DeviceStatus.ONLINE);
        assertThat(alertRepository.count()).isZero();
    }

    @Test
    @DisplayName("후보로 조회된 뒤 데이터가 도착하면 OFFLINE으로 바꾸지 않는다")
    void givenDataArrivesAfterCandidateLookup_whenMarkOffline_thenStaysOnline() {
        Long deviceId = onlineDeviceLastSeen("late-device", Duration.ofMinutes(5));
        Instant threshold = Instant.now().minus(Duration.ofSeconds(60));
        assertThat(deviceRepository.findOfflineCandidates(threshold)).containsExactly(deviceId); // 스케줄러가 후보로 조회한 시점

        deviceStatusRecorder.recordSeen(deviceId, Instant.now());                    // 그 사이 장비 데이터 도착
        boolean markedOffline = deviceStatusRecorder.markOffline(deviceId, threshold); // 스케줄러가 전환 시도

        assertThat(markedOffline).isFalse();
        assertThat(statusOf(deviceId)).isEqualTo(DeviceStatus.ONLINE);
        assertThat(alertRepository.count()).isZero();
    }

    @Test
    @DisplayName("이미 OFFLINE이 된 장비는 다음 검사에서 다시 알리지 않는다")
    void givenAlreadyOfflineDevice_whenDetectAgain_thenNoDuplicateAlert() {
        Long deviceId = onlineDeviceLastSeen("gone-device", Duration.ofMinutes(5));

        offlineDetectionScheduler.detect();
        offlineDetectionScheduler.detect();

        assertThat(statusOf(deviceId)).isEqualTo(DeviceStatus.OFFLINE);
        assertThat(alertRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("한 번도 데이터를 보내지 않은 장비는 검사 대상이 아니다")
    void givenNeverSeenDevice_whenDetect_thenNoAlert() {
        Long deviceId = deviceRepository.save(new Device("new-device", ApiKeyHasher.hash("test-key"))).getId();

        offlineDetectionScheduler.detect();

        assertThat(statusOf(deviceId)).isEqualTo(DeviceStatus.OFFLINE);
        assertThat(alertRepository.count()).isZero();
    }

    // ONLINE 상태이고 마지막 수신이 ago 전인 장비를 만든다. 준비 과정에서 생긴 복귀 알림은 지운다.
    private Long onlineDeviceLastSeen(String deviceCode, Duration ago) {
        Long deviceId = deviceRepository.save(new Device(deviceCode, ApiKeyHasher.hash("test-key"))).getId();
        deviceStatusRecorder.recordSeen(deviceId, Instant.now().minus(ago).truncatedTo(ChronoUnit.MICROS));
        alertRepository.deleteAll();
        return deviceId;
    }

    private DeviceStatus statusOf(Long deviceId) {
        return deviceRepository.findById(deviceId).orElseThrow().getStatus();
    }
}
