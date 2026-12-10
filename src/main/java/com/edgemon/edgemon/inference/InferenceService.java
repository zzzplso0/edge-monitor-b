package com.edgemon.edgemon.inference;

import com.edgemon.edgemon.inference.client.InferenceClient;
import com.edgemon.edgemon.inference.client.InferenceException;
import com.edgemon.edgemon.inference.client.InferenceResponse;
import com.edgemon.edgemon.reading.Reading;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class InferenceService {

    private final InferenceClient inferenceClient;
    private final PredictionRecorder predictionRecorder;

    private final Timer successTimer;
    private final Timer failureTimer;

    public InferenceService(InferenceClient inferenceClient, PredictionRecorder predictionRecorder,
                            MeterRegistry meterRegistry) {
        this.inferenceClient = inferenceClient;
        this.predictionRecorder = predictionRecorder;
        this.successTimer = latencyTimer("success", meterRegistry);
        this.failureTimer = latencyTimer("failure", meterRegistry);
    }

    public InferenceOutcome inferAndRecord(Reading reading) {
        InferenceResponse response;
        Timer.Sample sample = Timer.start();

        try {
            response = inferenceClient.predict(reading.getVibration(), reading.getCurrentValue());
            sample.stop(successTimer);
        } catch (InferenceException e) {
            sample.stop(failureTimer);
            log.warn("Inference failed, reading stays PENDING: readingId={}, cause={}", reading.getId(), String.valueOf(e.getCause()));
            return InferenceOutcome.FAILED;
        }

        try {
            boolean recorded = predictionRecorder.record(reading.getId(), response);
            return recorded ? InferenceOutcome.RECORDED : InferenceOutcome.SKIPPED;
        } catch (RuntimeException e) {
            log.error("Unexpected error during inference: readingId={}", reading.getId(), e);
            return InferenceOutcome.FAILED;
        }
    }

    private static Timer latencyTimer(String outcome, MeterRegistry meterRegistry) {
        return Timer.builder("inference.latency")
                .description("Model server /predict call time")
                .tag("outcome", outcome)
                .publishPercentileHistogram()
                .register(meterRegistry);
    }
}
