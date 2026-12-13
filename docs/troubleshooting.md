# Troubleshooting

<!-- 항목 형식
## 제목
- 증상:
- 원인:
- 해결:
-->

## 부하 중 서킷이 열리면 수신 API가 간헐적으로 500
- **증상:**
  - 장비 수 증가 부하에서 서킷이 열리자 수신 요청 0.05%(23.6만 건 중 139건)가 500(`UndeclaredThrowableException`).
  - 요청을 하나씩 보내는 테스트에서는 재현되지 않음.
- **원인:**
  - `InferenceClient.fallback`이 `private`. Resilience4j는 private fallback을 호출할 때마다 접근을 열었다가 다시 닫는데, 이 `Method` 객체를 모든 스레드가 함께 쓴다. 동시 호출에서 한 스레드가 닫은 직후 다른 스레드가 호출하면 `IllegalAccessException` → 500.
    - Resilience4j의 알려진 버그([#878](https://github.com/resilience4j/resilience4j/issues/878)). 2.4.0(최신)에도 수정 없음.
- **해결:**
  - fallback을 `public`으로 변경(접근을 열고 닫지 않음). 서킷을 연 상태에서 동시 호출하는 회귀 테스트 추가(`InferenceClientTest`).
