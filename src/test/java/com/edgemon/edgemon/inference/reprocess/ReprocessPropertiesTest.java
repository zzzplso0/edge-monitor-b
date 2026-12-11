package com.edgemon.edgemon.inference.reprocess;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class ReprocessPropertiesTest {

    private final ReprocessProperties properties = new ReprocessProperties(
            Duration.ofSeconds(10), Duration.ofSeconds(5), 100, 5, Duration.ofSeconds(10), Duration.ofMinutes(5));

    @ParameterizedTest(name = "실패 {0}회 → {1}초 대기")
    @DisplayName("실패할 때마다 대기 시간이 2배씩 늘어나고, 5분을 넘지 않는다")
    @CsvSource({
            "1, 10",
            "2, 20",
            "3, 40",
            "4, 80",
            "5, 160",
            "6, 300",
            "7, 300",
            "100, 300"
    })
    void givenFailedCount_whenBackoffFor_thenDoublesUpToMaxDelay(int failedCount, long expectedSeconds) {
        assertThat(properties.backoffFor(failedCount)).isEqualTo(Duration.ofSeconds(expectedSeconds));
    }
}
