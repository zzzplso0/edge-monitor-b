package com.edgemon.edgemon.monitor;

import com.edgemon.edgemon.device.DeviceRepository;
import com.edgemon.edgemon.device.DeviceStatus;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

@Component
public class DevicesOnlineMetrics {

    public DevicesOnlineMetrics(DeviceRepository deviceRepository, MeterRegistry meterRegistry) {
        Gauge.builder("devices.online", deviceRepository,
                repository -> repository.countByStatus(DeviceStatus.ONLINE))
                .description("Devices currently ONLINE")
                .strongReference(true)
                .register(meterRegistry);
    }
}
