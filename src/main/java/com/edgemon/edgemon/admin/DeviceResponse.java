package com.edgemon.edgemon.admin;

import com.edgemon.edgemon.device.Device;
import com.edgemon.edgemon.device.DeviceStatus;

import java.time.Instant;

// apiKeyHash는 내보내지 않는다.
public record DeviceResponse(String deviceCode, DeviceStatus status, Instant lastSeenAt, Instant createdAt) {

    public static DeviceResponse from(Device device) {
        return new DeviceResponse(device.getDeviceCode(), device.getStatus(), device.getLastSeenAt(), device.getCreatedAt());
    }
}
