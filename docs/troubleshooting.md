# Troubleshooting

<!-- 항목 형식
## 제목
- 증상:
- 원인:
- 해결:
-->

## 부하 중 서킷이 열리면 수신 API가 간헐적으로 500
- 증상: k6 장비 수 증가 시나리오에서 모델 서버가 포화돼 서킷이 열리자, 수신 요청 약 0.05%(23.6만 건 중 139건)가 200 대신 500(`UndeclaredThrowableException`)으로 끝났다. 요청을 하나씩 보내는 기존 테스트에서는 재현되지 않았다.
- 원인: `InferenceClient.fallback`이 `private`이었다. Resilience4j `FallbackMethod.invoke`는 private fallback을 호출할 때 접근을 열고, `finally`에서 `setAccessible(false)`로 다시 닫는다. 이 `Method` 객체는 캐시(`FALLBACK_METHODS_CACHE`)에 하나만 있어 모든 스레드가 함께 쓴다. 그래서 한 스레드가 닫는 순간 이미 "열려 있다"고 판단한 다른 스레드가 `IllegalAccessException`을 맞고, 이 예외는 `InferenceException`이 아니라 `InferenceService`가 잡지 못해 500이 된다. 라이브러리의 알려진 버그(resilience4j#878, 2020년 보고)로, 2.4.0(최신)에도 수정이 없고 수정 PR(#2505)은 리뷰 대기 중이다.
- 해결: fallback을 `public`으로 바꿨다. public 메서드는 접근을 열고 닫는 단계를 거치지 않아 경쟁이 생기지 않는다(`package-private`, `protected`로는 해결되지 않는다). 서킷을 강제로 연 상태에서 32스레드 × 1,000회 동시 호출하는 회귀 테스트(`InferenceClientTest`)를 추가했다. private이면 실패하고 public이면 통과한다. Resilience4j에 수정이 배포되면 private으로 되돌릴 수 있는지 이 테스트로 확인한다.