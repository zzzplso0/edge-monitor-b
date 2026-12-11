# Edge-monitor

## 실행
```bash
# 준비: DB 계정, 관리자 계정(ADMIN_USERNAME·ADMIN_PASSWORD), JWT 서명 키를 채운다
cp .env.example .env
openssl rand -base64 32   # 출력값을 JWT_SECRET에 넣는다

# 전체 실행: MySQL, Redis, 모델 서버, 백엔드, fake-device(normal), 대시보드
docker compose --profile full up -d --build
docker compose logs -f fake-device
# 대시보드: http://localhost:3000 (.env의 관리자 계정으로 로그인. 장비 상태, 최근 알림, 실시간 알림)

# 재현 1) 전송 실패·재전송: fake-device를 flaky 모드로 교체 (원래대로는 FAKE_DEVICE_MODE 없이 같은 명령)
FAKE_DEVICE_MODE=flaky docker compose --profile full up -d fake-device

# 재현 2) 모델 서버 장애: 멈춘 동안 측정값이 PENDING으로 쌓이고, 다시 켜면 스케줄러가 DONE으로 처리한다
docker compose stop inference
docker compose start inference

# 재현 3) 이상 값: 약 5% 확률로 튀는 진동 값을 섞어 보내고, 이상 판정마다 tb_alerts에 ANOMALY 알림이 쌓이고 대시보드에 바로 뜬다
FAKE_DEVICE_MODE=anomaly docker compose --profile full up -d fake-device

# 재현 4) 장비 끊김: 60초 전송 → 90초 끊김을 반복한다. 끊긴 지 약 1분 뒤 OFFLINE 알림, 재개하면 ONLINE 알림이 대시보드에 뜬다
FAKE_DEVICE_MODE=offline docker compose --profile full up -d fake-device

# 재현 5) Redis 장애: 멈춘 동안 관리자 로그인·재발급·로그아웃·관리 API는 503, 장비 수신은 계속된다
docker compose stop redis
docker compose start redis

# 종료: 데이터는 볼륨에 남는다
docker compose --profile full down
```

fake-device는 로컬 시드 장비 `dev-001`, `dev-002`로 1초마다 측정값을 보낸다. 각 재현의 기대 결과는 아래 표를 따른다.

## 장애 시나리오
| 시나리오         | 재현 방법                                                          | 기대 결과                                                                                                           | Phase |
|------------------|--------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------|-------|
| 정상 수신        | fake-device `normal`                                               | `tb_readings` 저장 → 추론 → `tb_predictions` 저장, `DONE`                                                           | 1     |
| 전송 실패·재전송 | fake-device `flaky`                                                | 같은 seq 재전송은 200, `tb_readings`에는 한 건만 저장. 유실 없음                                                    | 1     |
| 모델 서버 장애   | `normal` 실행 중 `docker compose stop inference` → 잠시 후 `start` | 장애 중에도 수신은 200, `PENDING` 누적 → 복구 후 스케줄러가 `DONE`으로 처리. 재시도 한도 초과 시 `FAILED` + 알림    | 1     |
| 이상 값          | fake-device `anomaly`                                              | 이상 판정 → `tb_alerts` 저장 → WebSocket `/topic/alerts` 알림                                                       | 2     |
| 장비 끊김        | fake-device `offline`                                              | 1분 무응답 후 `OFFLINE` + 알림, 재개 시 `ONLINE` + 복귀 알림. 끊긴 동안 측정값은 버퍼에서 재전송되어 유실 없음      | 2     |
| Redis 장애       | `docker compose stop redis` → 잠시 후 `start`                      | 관리자 로그인·재발급·로그아웃·관리 API는 401이 아니라 503(토큰을 버리지 않게), 장비 수신은 200. 복구 후 자동 정상화 | 2     |
