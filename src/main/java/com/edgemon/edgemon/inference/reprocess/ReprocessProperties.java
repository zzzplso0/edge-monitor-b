package com.edgemon.edgemon.inference.reprocess;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("edgemon.reprocess")
public record ReprocessProperties(
        Duration firstRetryDelay,
        Duration interval,
        int batchSize,
        int maxRetries,
        Duration baseDelay,
        Duration maxDelay
) {
    public Duration backoffFor(int failedCount) {
        Duration delay = baseDelay;

        for (int i=1; i<failedCount; i++) {
            delay = delay.multipliedBy(2);

            if (delay.compareTo(maxDelay) >= 0) return maxDelay;
        }

        return delay;
    }
}
