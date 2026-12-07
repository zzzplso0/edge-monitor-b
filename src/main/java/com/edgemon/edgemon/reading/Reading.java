package com.edgemon.edgemon.reading;

import com.edgemon.edgemon.device.Device;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.time.Instant;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "tb_readings")
@Entity
public class Reading {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @Column(name = "seq", nullable = false)
    private Long seq;

    @Column(name = "measured_at", nullable = false)
    private Instant measuredAt;

    @Column(name = "vibration", nullable = false)
    private Double vibration;

    @Column(name = "current_value", nullable = false)
    private Double currentValue;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ReadingStatus status;

    @Column(name = "retry_count", nullable = false)
    private int retryCount;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    @Column(name = "next_retry_at", nullable = false)
    private Instant nextRetryAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "device_id", nullable = false)
    private Device device;

    public Reading(Long seq, Instant measuredAt, Double vibration, Double currentValue, Instant receivedAt, Duration firstRetryDelay, Device device) {
        this.seq = seq;
        this.measuredAt = measuredAt;
        this.vibration = vibration;
        this.currentValue = currentValue;
        this.status = ReadingStatus.PENDING;
        this.receivedAt = receivedAt;
        this.retryCount = 0;
        this.nextRetryAt = receivedAt.plus(firstRetryDelay);
        this.device = device;
    }
}
