package com.edgemon.edgemon.inference;

public record InferenceResponse(
        Boolean isAnomaly,
        Double score,
        String modelVersion
) {
}
