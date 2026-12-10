package com.edgemon.edgemon.alert;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.EnumMap;
import java.util.Map;

@Component
public class AlertMetricsListener {

    private final Map<AlertType, Counter> counters = new EnumMap<>(AlertType.class);

    public AlertMetricsListener(MeterRegistry meterRegistry) {
        for (AlertType type: AlertType.values()) {
            counters.put(type, Counter.builder("alerts")
                    .description("Alerts committed, by type")
                    .tag("type", type.name())
                    .register(meterRegistry));
        }
    }

    @TransactionalEventListener(classes = AlertMessage.class)
    public void count(AlertMessage alertMessage) {
        counters.get(alertMessage.type()).increment();
    }
}
