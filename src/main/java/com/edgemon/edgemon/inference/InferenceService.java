package com.edgemon.edgemon.inference;

import com.edgemon.edgemon.reading.Reading;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@RequiredArgsConstructor
@Service
public class InferenceService {

    private final InferenceClient inferenceClient;
    private final PredictionRecorder predictionRecorder;

    public InferenceOutcome inferAndRecord(Reading reading) {
        try {
            InferenceResponse response = inferenceClient.predict(reading.getVibration(), reading.getCurrentValue());
            boolean recorded = predictionRecorder.record(reading.getId(), response);

            return recorded ? InferenceOutcome.RECORDED : InferenceOutcome.SKIPPED;
        } catch (InferenceException e) {
            log.warn("Inference failed, reading stays PENDING: readingId={}, cause={}", reading.getId(), String.valueOf(e.getCause()));
            return InferenceOutcome.FAILED;
        } catch (RuntimeException e) {
            log.error("Unexpected error during inference: readingId={}", reading.getId(), e);
            return InferenceOutcome.FAILED;
        }
    }
}
