package com.edgemon.edgemon.ingest;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.time.Instant;

public record ReadingRequest(
        @NotNull @PositiveOrZero Long seq,
        @NotNull Instant measuredAt,
        @NotNull Double vibration,
        @NotNull Double current
) {
}
