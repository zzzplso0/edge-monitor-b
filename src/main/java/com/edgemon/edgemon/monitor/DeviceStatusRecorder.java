package com.edgemon.edgemon.monitor;

import com.edgemon.edgemon.alert.AlertService;
import com.edgemon.edgemon.alert.AlertType;
import com.edgemon.edgemon.device.Device;
import com.edgemon.edgemon.device.DeviceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@RequiredArgsConstructor
@Component
public class DeviceStatusRecorder {

    private final DeviceRepository deviceRepository;
    private final AlertService alertService;

    @Transactional
    public void recordSeen(Long deviceId, Instant now) {
        if (deviceRepository.touchIfOnline(deviceId, now) == 1) {
            return;
        }

        if (deviceRepository.markOnline(deviceId, now) == 1) {
            Device device = deviceRepository.findById(deviceId).orElseThrow();
            String message = "Device is back online: deviceCode=%s".formatted(device.getDeviceCode());

            alertService.create(AlertType.DEVICE_ONLINE, message, device, null);
        }
    }

    @Transactional
    public boolean markOffline(Long deviceId, Instant threshold) {
        if (deviceRepository.markOffline(deviceId, threshold) == 0) {
            return false;
        }

        Device device = deviceRepository.findById(deviceId).orElseThrow();
        String message = "Device went offline: deviceCode=%s, lastSeenAt=%s"
                .formatted(device.getDeviceCode(), device.getLastSeenAt());

        alertService.create(AlertType.DEVICE_OFFLINE, message, device, null);

        return true;
    }
}
