package com.edgemon.edgemon.inference;

import com.edgemon.edgemon.alert.AlertService;
import com.edgemon.edgemon.alert.AlertType;
import com.edgemon.edgemon.inference.client.InferenceResponse;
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
public class PredictionRecorder {

    private final ReadingRepository readingRepository;
    private final PredictionRepository predictionRepository;
    private final AlertService alertService;

    @Transactional
    public boolean record(Long readingId, InferenceResponse inferenceResponse) {
        int updated = readingRepository.changeStatus(readingId, ReadingStatus.PENDING, ReadingStatus.DONE);

        if (updated == 0) {
            log.debug("Reading is not PENDING, skip recording: readingId={}", readingId);
            return false;
        }

        Reading reading = readingRepository.findById(readingId).orElseThrow();

        predictionRepository.save(new Prediction(
                inferenceResponse.isAnomaly(), inferenceResponse.score(), inferenceResponse.modelVersion(), reading));

        if (inferenceResponse.isAnomaly()) {
            String message = "Anomaly detected: readingId=%d, seq=%d, score=%s"
                    .formatted(readingId, reading.getSeq(), inferenceResponse.score());

            alertService.create(AlertType.ANOMALY, message, reading.getDevice(), reading);
        }

        return true;
    }
}
