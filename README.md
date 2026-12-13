# Edge-monitor
현장 장비가 보내는 센서 데이터를 받아 저장하고, 모델 서버로 이상 여부를 판정해 실시간으로 알리는 백엔드.  
장비가 끊기고, 같은 데이터를 여러 번 보내고, 모델 서버가 느려지거나 죽어도 데이터를 잃지 않고 수신을 멈추지 않도록 설계.

<br/>

## 📌 프로젝트 개요
- **기간:** 2026.12.05 ~ 2026.12.14 (1인)
- **목표:** 불안정한 현장 환경(장비 끊김, 중복 전송, 모델 서버 장애)에 대응하는 백엔드 설계와 그 근거를 측정하여 시연.

**주요 기능**
- 장비 측정값 수신: API Key 인증, `(device, seq)` 중복 제거
- 이상 판정: 모델 서버(FastAPI) 동기 호출, 실패 시 `PENDING` 저장 후 재처리
- 장애 대응: 타임아웃·서킷브레이커, 재처리 스케줄러(지수 백오프, 한도 초과 시 `FAILED` + 알림)
- 장비 상태 감지: 60초 무응답이면 `OFFLINE`, 다시 수신하면 `ONLINE` + 알림
- 실시간 알림: WebSocket(STOMP) 대시보드
- 관리자 인증: JWT + Refresh 로테이션, 로그아웃 블랙리스트(Redis)
- 관측·부하 테스트: Prometheus·Grafana, k6 시나리오 4개

**기술 스택**
- **backend:** Java 21, Spring Boot 4, Spring Data JPA, MySQL 8.4, Flyway, Spring Security(API Key, JWT), Redis, WebSocket(STOMP), Resilience4j
- **inference:** Python, FastAPI, scikit-learn(IsolationForest)
- **fake-device:** Python, asyncio, httpx
- **관측·부하:** Micrometer, Prometheus, Grafana, k6
- **테스트:** JUnit 5, Testcontainers(MySQL), WireMock

<br/>

## 🎬 시연
<img width="1280" height="706" alt="장애, 복구" src="https://github.com/user-attachments/assets/f25f81ee-a545-4146-816a-1a0cf0a6e8e6" />

- 장애·복구: 모델 서버를 멈추면 서킷이 열리고 PENDING이 쌓이지만 수신은 계속된다. 다시 켜면 쌓인 측정값이 자동으로 처리된다.

<img width="1280" height="706" alt="실시간 알림" src="https://github.com/user-attachments/assets/2d3dd0d2-e685-4d77-bc85-da3dedec1349" />

- 실시간 알림: fake-device를 anomaly 모드로 바꾸면 이상 판정 알림이 대시보드에 바로 뜬다.

<br/>

## 🏗️ 구조 ([architecture.md](docs/architecture.md))
<img width="1844" height="697" alt="edgemon_erd" src="https://github.com/user-attachments/assets/4f94012c-3a14-486c-a3ad-811fa589f1b7" />

<img width="1381" height="455" alt="edgemon-architecture" src="https://github.com/user-attachments/assets/0d3936bb-fa08-4433-9113-52026d1a8b44" />

1. 장비가 측정값을 보내면 인증 후 `tb_readings`에 `PENDING`으로 먼저 저장한다. 같은 `(device, seq)`는 중복으로 보고 200으로 응답한다.
2. 같은 요청 안에서 모델 서버를 호출해 성공하면 판정 결과를 저장하고 `DONE`으로 바꾼다.
3. 실패하면 `PENDING`으로 남기고, 스케줄러가 재처리한다. 한도를 넘으면 `FAILED` + 알림.
4. 이상 판정, 장비 끊김(60초 무응답)·복귀는 알림으로 저장하고 대시보드에 바로 보낸다.

<br/>

## 📊 핵심 결과 ([performance.md](docs/performance.md))
모든 구성요소를 Mac 한 대에서 실행한 측정이다. 절대 수치보다 동작과 비교에 의미가 있다.

| 상황                    | 조건                           | 결과                                                                                |
|-------------------------|--------------------------------|-------------------------------------------------------------------------------------|
| 모델 서버 지연·타임아웃 | 40대, 지연 0 → 300 → 600 → 0ms | 수신 실패 0. 600ms에서는 서킷이 열려 p95 17ms, 판정은 `PENDING`으로 미뤘다가 재처리 |
| 같은 측정값 동시 재전송 | 20대×5번 동시(초당 100건)      | 모두 200, 저장은 `(device, seq)`당 정확히 1건                                       |
| 동시 끊김 후 재연결     | 50대, 90초 끊김                | 15,000건 실패·유실 0, 버퍼 4,500건 재전송 약 3.8초. 알림은 장비마다 한 번씩         |
| 장비 수 증가            | 10 → 100대                     | 60대까지 p95 59\~64ms. 70\~80대에서 꺾임, 병목은 모델 서버(약 1.2코어)              |
| 스레드 모델 비교        | 지연 300ms, Tomcat 10          | 가상 스레드 p95 3.36s → 451ms. 기본 설정에서는 효과가 없어 보류                     |

부하 테스트 중 서킷이 열린 상태의 동시 호출에서 간헐적으로 500에러가 발생했다. [troubleshooting.md](docs/troubleshooting.md)에서 해결했다.

<br/>

## 🧭 설계 원칙과 결정
| 원칙                                    | 방법                                          |
|-----------------------------------------|-----------------------------------------------|
| 저장이 먼저, 판단은 나중                | `PENDING`으로 저장한 뒤 추론                  |
| 장비는 재전송, 서버는 중복 제거         | `UNIQUE(device_id, seq)`, 중복도 200          |
| 모델 서버 장애가 수신을 막지 않는다     | 타임아웃 500ms, 서킷브레이커, 재처리 스케줄러 |
| 수신 방식과 처리 로직 분리              | 모든 수신부가 `DeviceIngestService`를 호출    |
| 모델 교체가 백엔드에 영향을 주지 않는다 | 판정 결과에 `modelVersion` 저장               |

### 📝 결정 기록(ADR)
- [0001 장비 API Key](docs/decisions/0001-device-api-key.md)
- [0002 관리자 JWT + Redis 블랙리스트](docs/decisions/0002-admin-jwt-blacklist.md)
- [0003 Resilience4j 직접 사용](docs/decisions/0003-resilience4j-direct.md)
- [0004 요청 경로 재시도 없이 PENDING 재처리](docs/decisions/0004-no-retry-in-request-path.md)
- [0005 오프라인 감지](docs/decisions/0005-device-offline-detection.md)
- [0006 플랫폼 스레드 유지](docs/decisions/0006-keep-platform-threads.md)

## 🚀 실행
```bash
# 준비: DB 계정, 관리자 계정(ADMIN_USERNAME·ADMIN_PASSWORD), JWT 서명 키를 채운다.
cp .env.example .env
openssl rand -base64 32 # 출력값을 JWT_SECRET에 삽입.

# 전체 실행: MySQL, Redis, 모델 서버, 백엔드, fake-device(normal), 대시보드, Prometheus, Grafana.
# fake-device는 시드 장비 dev-001·dev-002로 1초마다 전송.
docker compose --profile full up -d --build
docker compose logs -f fake-device

# 대시보드: http://localhost:3000
# Grafana:  http://localhost:3001
# Prometheus: http://localhost:9090/targets

# 재현 1) 전송 실패·재전송.
FAKE_DEVICE_MODE=flaky docker compose --profile full up -d fake-device

# 재현 2) 모델 서버 장애.
docker compose stop inference
docker compose start inference

# 재현 3) 이상 값.
FAKE_DEVICE_MODE=anomaly docker compose --profile full up -d fake-device

# 재현 4) 장비 끊김.
FAKE_DEVICE_MODE=offline docker compose --profile full up -d fake-device

# 재현 5) Redis 장애.
docker compose stop redis
docker compose start redis

# 종료.
docker compose --profile full down
```

<br/>

## 💥 장애 시나리오
| 시나리오         | 재현 방법                                                          | 기대 결과                                                                                                           |
|------------------|--------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------|
| 정상 수신        | fake-device `normal`                                               | `tb_readings` 저장 → 추론 → `tb_predictions` 저장, `DONE`                                                           |
| 전송 실패·재전송 | fake-device `flaky`                                                | 같은 seq 재전송은 200, `tb_readings`에는 한 건만 저장. 유실 없음                                                    |
| 모델 서버 장애   | `normal` 실행 중 `docker compose stop inference` → 잠시 후 `start` | 장애 중에도 수신은 200, `PENDING` 누적 → 복구 후 스케줄러가 `DONE`으로 처리. 재시도 한도 초과 시 `FAILED` + 알림    |
| 이상 값          | fake-device `anomaly`                                              | 이상 판정 → `tb_alerts` 저장 → WebSocket `/topic/alerts` 알림                                                       |
| 장비 끊김        | fake-device `offline`                                              | 1분 무응답 후 `OFFLINE` + 알림, 재개 시 `ONLINE` + 복귀 알림. 끊긴 동안 측정값은 버퍼에서 재전송되어 유실 없음      |
| Redis 장애       | `docker compose stop redis` → 잠시 후 `start`                      | 관리자 로그인·재발급·로그아웃·관리 API는 401이 아니라 503(토큰을 버리지 않게), 장비 수신은 200. 복구 후 자동 정상화 |

<br/>

## 📈 부하 테스트 (k6)
`full` 프로필로 전체를 띄운 뒤 실행한다. (k6 대시보드: http://localhost:5665)
```bash
docker compose run --rm --service-ports k6 run /scripts/device-growth.js     # 장비 수 증가
docker compose run --rm --service-ports k6 run /scripts/model-latency.js     # 모델 지연 0 → 300 → 600 → 0ms
docker compose run --rm --service-ports k6 run /scripts/duplicate-storm.js   # 같은 (device, seq) 동시 재전송
docker compose run --rm --service-ports k6 run /scripts/reconnect-storm.js   # 장비 N대 동시 끊김 → 동시 복귀
```

<br/>

## 📚 문서
| 문서                                          | 내용                                           |
|-----------------------------------------------|------------------------------------------------|
| [architecture.md](docs/architecture.md)       | 설계 원칙, 데이터 흐름, 장애 대응, 알려진 한계 |
| [decisions/](docs/decisions/)                 | 설계 결정 기록(ADR)                            |
| [performance.md](docs/performance.md)         | k6 측정 결과와 해석, 측정 환경                 |
| [troubleshooting.md](docs/troubleshooting.md) | 막혔다가 해결한 문제: 증상, 원인, 해결         |
