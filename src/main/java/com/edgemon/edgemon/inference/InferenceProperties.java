package com.edgemon.edgemon.inference;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("edgemon.inference")
public record InferenceProperties(
        Duration timeout,
        Duration firstRetryDelay
) {
}
