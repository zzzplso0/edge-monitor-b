# Edge-monitor

## 실행
```bash
# 준비: DB 계정, 관리자 계정(ADMIN_USERNAME·ADMIN_PASSWORD), JWT 서명 키를 채운다
cp .env.example .env
openssl rand -base64 32   # 출력값을 JWT_SECRET에 넣는다

# 전체 실행: MySQL, Redis, 모델 서버, 백엔드, fake-device(normal), 대시보드, Prometheus, Grafana
docker compose --profile full up -d --build
docker compose logs -f fake-device
# 대시보드: http://localhost:3000 (.env의 관리자 계정으로 로그인. 장비 상태, 최근 알림, 실시간 알림)
# Grafana:  http://localhost:3001 (로컬 전용 익명 접속. edgemon 대시보드: 수신량, 응답 시간 p95/p99, PENDING, 서킷, 스레드·커넥션)
# Prometheus: http://localhost:9090/targets (edgemon-app이 UP인지)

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

## 부하 테스트 (k6)
`full` 프로필로 전체를 띄운 뒤 실행한다. k6는 compose 네트워크 안의 컨테이너에서 돌고, 로컬 시드 장비 `k6-0001`~`k6-1000`을 쓴다.
```bash
# 측정 전 k6 데이터 정리(장비는 남김)
docker exec -i edgemon-db sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" "$MYSQL_DATABASE"' < infra/k6/cleanup-k6-data.sql

# 시나리오 실행 (실행 중 k6 대시보드: http://localhost:5665, 리포트: infra/k6/results/)
docker compose run --rm --service-ports k6 run /scripts/device-growth.js     # 장비 수 증가 (-e GROUPS=10,10,20,20 -e STEP_SECONDS=120)
docker compose run --rm --service-ports k6 run /scripts/model-latency.js     # 모델 지연 0 → 300 → 600 → 0ms
docker compose run --rm --service-ports k6 run /scripts/duplicate-storm.js   # 같은 (device, seq) 동시 재전송
docker compose run --rm --service-ports k6 run /scripts/reconnect-storm.js   # 장비 N대 동시 끊김 → 동시 복귀

# 스레드 모델 비교 (실험용 설정. 끝나면 값 없이 같은 명령으로 되돌린다)
TOMCAT_THREADS_MAX=10 VIRTUAL_THREADS=true docker compose --profile full up -d app
```
측정 결과와 해석은 [docs/performance.md](docs/performance.md), 가상 스레드를 켜지 않은 이유는 [ADR 0006](docs/decisions/0006-keep-platform-threads.md)에 있다.

## 장애 시나리오
| 시나리오         | 재현 방법                                                          | 기대 결과                                                                                                           | Phase |
|------------------|--------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------|-------|
| 정상 수신        | fake-device `normal`                                               | `tb_readings` 저장 → 추론 → `tb_predictions` 저장, `DONE`                                                           | 1     |
| 전송 실패·재전송 | fake-device `flaky`                                                | 같은 seq 재전송은 200, `tb_readings`에는 한 건만 저장. 유실 없음                                                    | 1     |
| 모델 서버 장애   | `normal` 실행 중 `docker compose stop inference` → 잠시 후 `start` | 장애 중에도 수신은 200, `PENDING` 누적 → 복구 후 스케줄러가 `DONE`으로 처리. 재시도 한도 초과 시 `FAILED` + 알림    | 1     |
| 이상 값          | fake-device `anomaly`                                              | 이상 판정 → `tb_alerts` 저장 → WebSocket `/topic/alerts` 알림                                                       | 2     |
| 장비 끊김        | fake-device `offline`                                              | 1분 무응답 후 `OFFLINE` + 알림, 재개 시 `ONLINE` + 복귀 알림. 끊긴 동안 측정값은 버퍼에서 재전송되어 유실 없음      | 2     |
| Redis 장애       | `docker compose stop redis` → 잠시 후 `start`                      | 관리자 로그인·재발급·로그아웃·관리 API는 401이 아니라 503(토큰을 버리지 않게), 장비 수신은 200. 복구 후 자동 정상화 | 2     |
| 장비 수 증가     | k6 `device-growth.js`                                              | 한계점까지 실패 없이 수신. 넘으면 모델 서버 포화 → 서킷 열림, 수신은 200 + `PENDING`                                 | 3     |
| 모델 지연        | k6 `model-latency.js`                                              | 지연 중에도 수신 실패 0. 타임아웃보다 긴 지연은 서킷이 빠른 실패로 바꾸고, 회복 후 `PENDING` 재처리                   | 3     |
| 중복 폭주        | k6 `duplicate-storm.js`                                            | 같은 `(device, seq)`를 동시에 보내도 모두 200, 저장은 정확히 1건                                                     | 3     |
| 재연결 폭주      | k6 `reconnect-storm.js`                                            | 버퍼 재전송이 몰려도 실패·유실 없음, 장비마다 `OFFLINE`/`ONLINE` 알림 한 번씩                                         | 3     |
