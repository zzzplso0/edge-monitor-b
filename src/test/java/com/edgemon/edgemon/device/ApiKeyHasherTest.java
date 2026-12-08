package com.edgemon.edgemon.device;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ApiKeyHasherTest {

    private static final String SEED_KEY = "local-key-dev-001";
    private static final String SEED_HASH = "84b7a4889636d326e4459f96cf2977b4f97e52cf428cad9f5041e23d9f6427c2";

    @Test
    @DisplayName("시드 키를 해시하면 시드 파일의 해시와 같다")
    void givenSeedKey_whenHash_thenMatchesSeedHash() {
        assertThat(ApiKeyHasher.hash(SEED_KEY)).isEqualTo(SEED_HASH);
    }

    @Test
    @DisplayName("해시는 소문자 hex 64자다")
    void givenAnyKey_whenHash_thenLowercaseHex64() {
        assertThat(ApiKeyHasher.hash("any-key")).matches("[0-9a-f]{64}");
    }

    @Test
    @DisplayName("올바른 키는 저장된 해시와 일치한다")
    void givenCorrectKey_whenMatches_thenTrue() {
        assertThat(ApiKeyHasher.matches(SEED_KEY, SEED_HASH)).isTrue();
    }

    @Test
    @DisplayName("틀린 키는 저장된 해시와 일치하지 않는다")
    void givenWrongKey_whenMatches_thenFalse() {
        assertThat(ApiKeyHasher.matches("wrong-key", SEED_HASH)).isFalse();
    }
}
