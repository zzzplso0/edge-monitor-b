package com.edgemon.edgemon.inference.client;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("edgemon.inference")
public record InferenceProperties(
        String baseUrl,
        Duration connectTimeout,
        Duration readTimeout,
        Duration firstRetryDelay
) {
}
