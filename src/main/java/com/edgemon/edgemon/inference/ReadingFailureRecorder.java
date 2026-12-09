package com.edgemon.edgemon.inference;

import com.edgemon.edgemon.alert.Alert;
import com.edgemon.edgemon.alert.AlertRepository;
import com.edgemon.edgemon.alert.AlertType;
import com.edgemon.edgemon.reading.Reading;
import com.edgemon.edgemon.reading.ReadingRepository;
import com.edgemon.edgemon.reading.ReadingStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@RequiredArgsConstructor
@Component
public class ReadingFailureRecorder {

    private final ReadingRepository readingRepository;
    private final AlertRepository alertRepository;

    @Transactional
    public boolean markFailed(Long readingId, int failedCount) {
        int updated = readingRepository.changeStatus(readingId, ReadingStatus.PENDING, ReadingStatus.FAILED);

        if (updated == 0) {
            log.debug("Reading is not PENDING, skip marking failed: readingId={}", readingId);
            return false;
        }

        Reading reading = readingRepository.findById(readingId).orElseThrow();
        String message = "Inference failed after %d retries: readingId=%d, seq=%d"
                .formatted(failedCount, readingId, reading.getSeq());

        alertRepository.save(new Alert(AlertType.INFERENCE_FAILED, message, reading.getDevice(), reading));

        return true;
    }
}
