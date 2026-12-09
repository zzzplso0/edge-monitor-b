package com.edgemon.edgemon.alert;

import java.time.Instant;

public record AlertMessage(
        Long id,
        AlertType type,
        String message,
        String deviceCode,
        Long readingId,
        Instant createdAt
) {
    public static AlertMessage from(Alert alert) {
        Long readingId = alert.getReading() == null ? null : alert.getReading().getId();

        return new AlertMessage(alert.getId(), alert.getType(), alert.getMessage(),
                alert.getDevice().getDeviceCode(), readingId, alert.getCreatedAt());
    }
}
