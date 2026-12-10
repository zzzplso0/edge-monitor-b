package com.edgemon.edgemon.monitor;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("edgemon.offline")
public record OfflineProperties(
        Duration timeout,
        Duration checkInterval
) {
}
