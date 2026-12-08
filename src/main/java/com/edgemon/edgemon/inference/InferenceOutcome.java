package com.edgemon.edgemon.inference;

public enum InferenceOutcome {
    RECORDED, // 판정 결과를 기록.
    SKIPPED,  // 이미 다른 쪽이 처리.
    FAILED    // 모델 서버 호출 등 실패.
}
