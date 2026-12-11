package com.edgemon.edgemon.inference.reprocess;

import com.edgemon.edgemon.reading.ReadingRepository;
import com.edgemon.edgemon.reading.ReadingStatus;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

@Component
public class PendingBacklogMetrics {

    public PendingBacklogMetrics(ReadingRepository readingRepository, MeterRegistry meterRegistry) {
        Gauge.builder("inference.pending.backlog", readingRepository,
                        repository -> repository.countByStatus(ReadingStatus.PENDING))
                .description("Readings waiting for inference (PENDING)")
                .strongReference(true)
                .register(meterRegistry);
    }
}
