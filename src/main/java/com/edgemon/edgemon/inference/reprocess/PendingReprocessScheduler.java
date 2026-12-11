package com.edgemon.edgemon.inference.reprocess;

import com.edgemon.edgemon.inference.InferenceOutcome;
import com.edgemon.edgemon.inference.InferenceService;
import com.edgemon.edgemon.reading.Reading;
import com.edgemon.edgemon.reading.ReadingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

@Slf4j
@RequiredArgsConstructor
@Component
public class PendingReprocessScheduler {

    private final ReadingRepository readingRepository;
    private final InferenceService inferenceService;
    private final ReadingFailureRecorder readingFailureRecorder;
    private final ReprocessProperties reprocessProperties;

    @Scheduled(fixedDelayString = "${edgemon.reprocess.interval}")
    public void reprocess() {
        List<Reading> targets = readingRepository.findRetryTargets(Instant.now(), Limit.of(reprocessProperties.batchSize()));

        if (targets.isEmpty()) return;

        log.debug("Reprocessing PENDING readings: count={}", targets.size());

        for (Reading reading : targets) {
            try {
                reprocess(reading);
            } catch (RuntimeException e) {
                log.error("Failed to reprocess reading: readingId={}", reading.getId(), e);
            }
        }
    }

    private void reprocess(Reading reading) {
        InferenceOutcome outcome = inferenceService.inferAndRecord(reading);

        if (outcome != InferenceOutcome.FAILED) return;

        int failedCount = reading.getRetryCount() + 1;

        if (failedCount >= reprocessProperties.maxRetries()) {
            readingFailureRecorder.markFailed(reading.getId(), failedCount);
        } else {
            Instant nextRetryAt = Instant.now().plus(reprocessProperties.backoffFor(failedCount));

            readingRepository.scheduleRetry(reading.getId(), reading.getRetryCount(), nextRetryAt);
        }
    }
}
