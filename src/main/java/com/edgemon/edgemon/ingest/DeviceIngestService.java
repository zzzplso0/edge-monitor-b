package com.edgemon.edgemon.ingest;

import com.edgemon.edgemon.device.Device;
import com.edgemon.edgemon.device.DeviceRepository;
import com.edgemon.edgemon.inference.InferenceService;
import com.edgemon.edgemon.inference.reprocess.ReprocessProperties;
import com.edgemon.edgemon.monitor.DeviceStatusRecorder;
import com.edgemon.edgemon.reading.Reading;
import com.edgemon.edgemon.reading.ReadingRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Slf4j
@Service
public class DeviceIngestService {

    private static final String DUPLICATE_READING_CONSTRAINT = "uq_readings_device_id_seq";

    private final DeviceRepository deviceRepository;
    private final ReadingRepository readingRepository;
    private final ReprocessProperties reprocessProperties;
    private final InferenceService inferenceService;
    private final DeviceStatusRecorder deviceStatusRecorder;

    private final Counter receivedCounter;
    private final Counter duplicateCounter;

    public DeviceIngestService(DeviceRepository deviceRepository, ReadingRepository readingRepository,
                               ReprocessProperties reprocessProperties, InferenceService inferenceService,
                               DeviceStatusRecorder deviceStatusRecorder, MeterRegistry meterRegistry)
    {
        this.deviceRepository = deviceRepository;
        this.readingRepository = readingRepository;
        this.reprocessProperties = reprocessProperties;
        this.inferenceService = inferenceService;
        this.deviceStatusRecorder = deviceStatusRecorder;
        this.receivedCounter = Counter.builder("readings.received")
                .description("Readings accepted by the ingest API, including duplicates")
                .register(meterRegistry);
        this.duplicateCounter = Counter.builder("readings.duplicate")
                .description("Readings ignored because (device, seq) was already stored")
                .register(meterRegistry);
    }

    public boolean ingest(Long deviceId, ReadingRequest readingRequest) {
        receivedCounter.increment();
        Instant now = Instant.now();
        deviceStatusRecorder.recordSeen(deviceId, now);

        Device device = deviceRepository.getReferenceById(deviceId);
        Reading reading = new Reading(readingRequest.seq(), readingRequest.measuredAt(), readingRequest.vibration(),
                readingRequest.current(), now, reprocessProperties.firstRetryDelay(), device);

        try {
            readingRepository.save(reading);
        } catch (DataIntegrityViolationException e) {
            if (isDuplicateReading(e)) {
                duplicateCounter.increment();
                log.debug("Duplicate reading ignored: deviceId={}, seq={}", deviceId, reading.getSeq());
                return true;
            }
            throw e;
        }

        inferenceService.inferAndRecord(reading);
        return false;
    }

    private boolean isDuplicateReading(DataIntegrityViolationException e) {
        return e.getCause() instanceof ConstraintViolationException cve
                && cve.getConstraintName() != null
                && cve.getConstraintName().endsWith(DUPLICATE_READING_CONSTRAINT);
    }
}
