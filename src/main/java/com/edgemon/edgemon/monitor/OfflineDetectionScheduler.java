package com.edgemon.edgemon.monitor;

import com.edgemon.edgemon.device.DeviceRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

@Slf4j
@RequiredArgsConstructor
@Component
public class OfflineDetectionScheduler {

    private final DeviceRepository deviceRepository;
    private final DeviceStatusRecorder deviceStatusRecorder;
    private final OfflineProperties offlineProperties;

    @Scheduled(initialDelayString = "${edgemon.offline.timeout}", fixedDelayString = "${edgemon.offline.check-interval}")
    public void detect() {
        Instant threshold = Instant.now().minus(offlineProperties.timeout());
        List<Long> candidates = deviceRepository.findOfflineCandidates(threshold);

        for (Long deviceId: candidates) {
            try {
                deviceStatusRecorder.markOffline(deviceId, threshold);
            } catch (RuntimeException e) {
                log.error("Failed to mark device offline: deviceId={}", deviceId, e);
            }
        }
    }
}
