package com.edgemon.edgemon.ingest;

import com.edgemon.edgemon.device.Device;
import com.edgemon.edgemon.device.DeviceRepository;
import com.edgemon.edgemon.inference.InferenceProperties;
import com.edgemon.edgemon.inference.InferenceService;
import com.edgemon.edgemon.reading.Reading;
import com.edgemon.edgemon.reading.ReadingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Slf4j
@RequiredArgsConstructor
@Service
public class DeviceIngestService {

    private static final String DUPLICATE_READING_CONSTRAINT = "uq_readings_device_id_seq";

    private final DeviceRepository deviceRepository;
    private final ReadingRepository readingRepository;
    private final InferenceProperties inferenceProperties;
    private final InferenceService inferenceService;

    public boolean ingest(Long deviceId, ReadingRequest readingRequest) {
        Instant now = Instant.now();
        deviceRepository.updateLastSeenAt(deviceId, now);

        Device device = deviceRepository.getReferenceById(deviceId);
        Reading reading = new Reading(readingRequest.seq(), readingRequest.measuredAt(), readingRequest.vibration(),
                readingRequest.current(), now, inferenceProperties.firstRetryDelay(), device);

        try {
            readingRepository.save(reading);
        } catch (DataIntegrityViolationException e) {
            if (isDuplicateReading(e)) {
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
