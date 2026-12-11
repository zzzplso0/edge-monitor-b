package com.edgemon.edgemon.alert;

import com.edgemon.edgemon.common.jpa.BaseEntity;
import com.edgemon.edgemon.device.Device;
import com.edgemon.edgemon.reading.Reading;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "tb_alerts")
@Entity
public class Alert extends BaseEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 30)
    private AlertType type;

    @Column(name = "message", nullable = false, length = 255)
    private String message;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "device_id", nullable = false)
    private Device device;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reading_id")
    private Reading reading;

    public Alert(AlertType type, String message, Device device, Reading reading) {
        this.type = type;
        this.message = message;
        this.device = device;
        this.reading = reading;
    }
}
