# Edgemon

## 장애 시나리오

| 시나리오         | 재현 방법                                                          | 기대 결과                                                                                                        | Phase |
|------------------|--------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------|-------|
| 정상 수신        | fake-device `normal`                                               | `tb_readings` 저장 → 추론 → `tb_predictions` 저장, `DONE`                                                        | 1     |
| 전송 실패·재전송 | fake-device `flaky`                                                | 같은 seq 재전송은 200, `tb_readings`에는 한 건만 저장. 유실 없음                                                 | 1     |
| 모델 서버 장애   | `normal` 실행 중 `docker compose stop inference` → 잠시 후 `start` | 장애 중에도 수신은 200, `PENDING` 누적 → 복구 후 스케줄러가 `DONE`으로 처리. 재시도 한도 초과 시 `FAILED` + 알림 | 1     |
| 이상 값          | fake-device `anomaly`                                              | 이상 판정 → `tb_alerts` 저장 → WebSocket `/topic/alerts` 알림                                                    | 2     |
| 장비 끊김        | fake-device `offline`                                              | 1분 무응답 후 `OFFLINE` + 알림, 재개 시 `ONLINE` 복귀                                                            | 2     |
