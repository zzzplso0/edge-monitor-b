package com.edgemon.edgemon.inference;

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

    @Transactional
    public boolean record(Long readingId, InferenceResponse inferenceResponse) {
        int updated = readingRepository.changeStatus(readingId, ReadingStatus.PENDING, ReadingStatus.DONE);

        if (updated == 0) {
            log.debug("Reading is not PENDING, skip recording: readingId={}", readingId);
            return false;
        }

        Reading reading = readingRepository.getReferenceById(readingId);

        predictionRepository.save(new Prediction(
                inferenceResponse.isAnomaly(), inferenceResponse.score(), inferenceResponse.modelVersion(), reading));

        return true;
    }
}
