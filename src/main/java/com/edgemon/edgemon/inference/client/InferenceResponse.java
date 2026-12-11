package com.edgemon.edgemon.inference.client;

public record InferenceResponse(
        Boolean isAnomaly,
        Double score,
        String modelVersion
) {
}
