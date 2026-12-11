package com.edgemon.edgemon.inference.client;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@RequiredArgsConstructor
@Component
public class InferenceClient {

    private final RestClient restClient;

    @CircuitBreaker(name = "inference", fallbackMethod = "fallback")
    public InferenceResponse predict(double vibration, double current) {
        return restClient.post()
                .uri("/predict")
                .body(new InferenceRequest(vibration, current))
                .retrieve()
                .body(InferenceResponse.class);
    }

    // public: private이면 동시 호출에서 IllegalAccessException.
    public InferenceResponse fallback(double vibration, double current, Throwable cause) {
        throw new InferenceException("Inference call failed", cause);
    }
}
