# Architecture
현장 장비가 보내는 센서 데이터를 저장하고, 모델 서버(inference)로 이상 여부를 판정하는 백엔드.  
**무엇이 어떻게 연결되어 있고, 장애가 나면 무엇이 막아 주는지**를 설명한다.

## 구성 요소
<img width="1381" height="455" alt="edgemon-architecture" src="https://github.com/user-attachments/assets/0d3936bb-fa08-4433-9113-52026d1a8b44" />

| 구성 요소   | 역할                                                          | 기술                                           |
|-------------|---------------------------------------------------------------|------------------------------------------------|
| fake-device | 장비 흉내. 1초마다 측정값 전송, 실패 시 같은 seq로 재전송     | Python, asyncio, httpx                         |
| app         | 인증, 수신, 저장, 중복 제거, 추론 호출, PENDING 재처리        | Java 21, Spring Boot 4, JPA                    |
| inference   | 진동·전류로 이상 여부 판정                                    | Python, FastAPI, scikit-learn(IsolationForest) |
| MySQL       | 장비, 측정값, 판정 결과, 알림 저장                            | MySQL 8.4, Flyway                              |
| Redis       | 관리자 Refresh 토큰 jti, 로그아웃 블랙리스트(TTL로 자동 만료) | Redis 7.4                                      |
| 대시보드    | 관리자 로그인, 장비 상태, 실시간 알림(STOMP)                  | 정적 HTML/JS, nginx                            |
| 관측        | 메트릭 수집과 대시보드                                        | Micrometer, Prometheus, Grafana                |
| k6          | 부하 시나리오(장비 수 증가, 모델 지연, 중복·재연결 폭주)      | k6 (compose `k6` 프로필)                       |

## 설계 원칙
| # | 원칙                                    | 코드                                                           |
|---|-----------------------------------------|----------------------------------------------------------------|
| 1 | 저장이 먼저, 판단은 나중                | `PENDING`으로 저장한 뒤 모델 서버를 호출                       |
| 2 | 장비는 재전송, 서버는 중복 제거         | `UNIQUE(device_id, seq)` 위반을 중복으로 보고 200 응답         |
| 3 | 모델 서버 장애가 수신을 막지 않는다     | 추론은 트랜잭션 밖에서 호출, 실패해도 `PENDING` 유지 후 재처리 |
| 4 | 수신 방식과 처리 로직을 분리한다        | 처리는 `DeviceIngestService`, 인증은 HTTP 보안 필터            |
| 5 | 모델 교체가 백엔드에 영향을 주지 않는다 | 응답의 `modelVersion`을 판정 결과와 함께 저장                  |

## 데이터 흐름
### 측정값 상태
<img width="552" height="225" alt="스크린샷 2026-12-09 17 25 57" src="https://github.com/user-attachments/assets/e79a07f2-583d-48f2-8436-76c1d187be5f" />

모든 상태 전환은 조건부 UPDATE(`WHERE status = 'PENDING' ...`)로 한다. 바꾸는 순간에 현재 상태를 확인하므로, 두 곳에서 동시에 처리해도 한쪽만 반영된다.

### 수신 경로 (요청 하나)
```
POST /api/devices/dev-001/readings   (X-API-KEY, body: seq, measuredAt, vibration, current)
 │
 ├─ 1. 인증·검증: 실패하면 401 / 400
 ├─ 2. 장비 상태 갱신                                      [트랜잭션 1]
 │      ├─ ONLINE이면 last_seen_at만 갱신 (대부분 여기서 끝)
 │      └─ OFFLINE이었으면 ONLINE + last_seen_at 갱신 + DEVICE_ONLINE 알림
 ├─ 3. 측정값 저장: PENDING, next_retry_at = 수신 + 10초    [트랜잭션 2]
 │      └─ UNIQUE(device_id, seq) 위반 → 200 {duplicate: true} (추론하지 않음)
 ├─ 4. 모델 서버 호출                                       [트랜잭션 없음, 최대 약 1초]
 │      ├─ 성공 → 상태 DONE으로 변경 + 판정 결과 저장       [트랜잭션 3]
 │      └─ 실패 → PENDING 유지
 └─ 5. 200 {duplicate: false}
```

트랜잭션을 작업마다 나눈 이유:
- 같은 트랜잭션에서 중복(UNIQUE 위반) 예외를 잡으면 트랜잭션이 rollback-only가 되어 커밋할 때 500이 난다.
- 모델 서버를 기다리는 동안 DB 커넥션과 락을 붙잡지 않는다.
- `last_seen_at` 갱신과 측정값 저장은 같이 성공할 필요가 없다. 중복 요청이어도 장비가 연락한 것은 사실이므로 `last_seen_at`은 남는다.

### 재처리 경로 (스케줄러)
```
5초마다 (이전 실행이 끝나고 5초 뒤)
 │
 ├─ 1. PENDING이면서 next_retry_at <= 지금인 측정값을 오래된 순으로 최대 100건 조회
 │      (인덱스 (status, next_retry_at) 사용)
 └─ 2. 한 건씩 수신 경로와 같은 InferenceService로 재판정
        ├─ 성공 / 이미 처리됨 → 끝
        └─ 실패
             ├─ 실패 횟수 < 5 → retry_count + 1, next_retry_at = 지금 + 대기 시간
             └─ 실패 횟수 = 5 → FAILED + INFERENCE_FAILED 알림 (한 트랜잭션)
```
대기 시간은 실패할 때마다 두 배가 된다(10초, 20초, 40초, 80초, 상한 5분). 모델 서버가 계속 죽어 있으면 수신 후 약 2분 40초 뒤에 FAILED가 된다.
한 건에서 예외가 나도 같은 배치의 나머지는 계속 처리한다.

### 오프라인 감지 경로 (스케줄러)
```
서버 시작 60초 후부터, 이전 실행이 끝나고 10초마다
 │
 ├─ 1. ONLINE이면서 last_seen_at < 지금 - 60초인 장비 id 조회
 └─ 2. 장비마다 조건부 UPDATE (같은 조건을 다시 확인)              [장비마다 트랜잭션]
        ├─ 1건 변경 → OFFLINE + DEVICE_OFFLINE 알림
        └─ 0건 → 조회한 뒤 데이터가 도착했거나 이미 OFFLINE. 아무것도 하지 않음
```
- HTTP 장비는 연결이 요청마다 끝나서 "끊긴 순간"을 알 수 없다. 1초마다 오는 측정값 자체를 하트비트로 보고, 서버 시각 기준 마지막 수신 시각으로 판단한다([ADR 0005](decisions/0005-device-offline-detection.md)).
- 끊긴 뒤 알림까지 최대 약 70초(타임아웃 60초 + 검사 주기 10초)가 걸린다.
- 첫 검사를 타임아웃만큼 늦추는 이유: 서버가 내려가 있던 동안에는 모든 장비의 last_seen_at이 오래되어, 시작하자마자 검사하면 전 장비가 OFFLINE으로 오탐된다.
- ONLINE 복귀는 수신 경로 2단계에서 처리한다. 전환은 양쪽 모두 조건부 UPDATE라 동시에 일어나도 알림이 한 번만 생긴다.

## 장애 대응
| 장애                                           | 무엇이 막아 주나                                                       | 결과                                                          | 확인                                                                        |
|------------------------------------------------|------------------------------------------------------------------------|---------------------------------------------------------------|-----------------------------------------------------------------------------|
| 모델 서버 다운·지연                            | 타임아웃 500ms, 서킷브레이커(4xx 제외), 재시도 5회 + 지수 백오프       | 장비는 200, PENDING → 복구 후 DONE. 장기 장애면 FAILED + 알림 | `InferenceClientTest`, `PendingReprocessSchedulerTest`, k6 모델 지연        |
| 장비가 응답을 못 받음, 같은 seq 동시 요청      | 장비는 같은 seq로 재전송, 서버는 UNIQUE로 중복 제거                    | 한 건만 저장, 유실 없음                                       | `DeviceIngestTest`, k6 중복 폭주                                            |
| 요청 경로와 스케줄러가 같은 측정값을 동시 처리 | 조건부 UPDATE를 INSERT보다 먼저 실행                                   | 판정 결과·알림이 한 건만 저장, 데드락 없음                    | `PredictionRecorderTest`, `ReadingFailureRecorderTest`                      |
| 백엔드 다운                                    | 장비가 버퍼(최대 300건)에 쌓았다가 재전송                              | 복구 후 순서대로 전송, 유실 없음                              | 수동 확인                                                                   |
| DB 다운                                        | HikariCP 커넥션 타임아웃 3초                                           | 3초 안에 500 → 장비가 재전송                                  | 수동 확인                                                                   |
| 장비 끊김(네트워크·전원)                       | 마지막 수신 후 60초 지나면 OFFLINE + 알림, 다시 수신하면 ONLINE + 알림 | 장비는 버퍼에 쌓았다가 재전송해 유실 없음                     | `OfflineDetectionSchedulerTest`, `DeviceStatusRecorderTest`, k6 재연결 폭주 |
| Redis 다운                                     | Redis 명령 타임아웃 500ms, 인증 관련 Redis 오류는 503(fail-closed)     | 관리자 기능만 503, 장비 수신은 Redis를 쓰지 않아 영향 없음    | `RedisOutageTest`, README Redis 장애 재현                                   |
| 장비 재시작                                    | 마지막 seq를 파일(컨테이너에서는 볼륨)에 저장                          | seq가 겹치지 않음                                             | 수동 확인                                                                   |

### 알려진 한계
- **백엔드를 여러 대 띄우는 경우**: 상태 전환은 조건부 UPDATE라 중복 처리는 막히지만, 스케줄러들이 같은 대상을 함께 조회해 모델 서버를 중복 호출할 수 있다. 확장할 때 `SELECT ... FOR UPDATE SKIP LOCKED`로 대상을 나누는 것을 검토한다.
- **재처리 속도**: 스케줄러가 100건 처리 후 5초를 쉬어 초당 약 16건만 처리한다. 장애 뒤 쌓인 `PENDING`을 비우는 데 수 분\~수 시간이 걸리고, 그동안 정상 장비의 판정도 밀린다. 적체 시 쉬지 않고 이어서 처리하는 방식을 검토한다.
- **모델 서버 처리량**: inference가 uvicorn 프로세스 1개라 초당 약 75건(약 1.2코어)에서 막힌다.
- **알림 몰림**: 연결이 깜빡이면 끊김·복귀 알림이 그때마다 쌓인다. 50대가 함께 끊기면 장비마다 한 번씩이지만 50건이 동시에 생긴다(재연결 폭주에서 확인, 반복 깜빡임은 측정하지 않음). 일정 시간 안의 알림을 묶는 방식을 검토한다.
- **WebSocket은 연결할 때 한 번만 인증한다**: STOMP CONNECT에서 Access 토큰을 검증하므로, 연결 중에 토큰이 만료되거나 다른 곳에서 로그아웃해도 이미 열린 연결은 유지된다. 대시보드는 로그아웃할 때 연결을 직접 끊고, 다시 연결할 때는 새 토큰으로 검증받는다.
- **Redis 재시작 시 블랙리스트 유실**: Redis를 영속화 없이 쓰므로, 재시작하면 로그아웃한 Access가 남은 만료 시간(최대 1시간) 동안 다시 통한다([ADR 0002](decisions/0002-admin-jwt-blacklist.md)).
- **서킷브레이커는 호출 개수 기준 창(최근 10회)이다**: 장비가 많아지면 10회가 매우 짧은 시간이 되어 일시적 오류에도 열릴 수 있다. 시간 기준 창은 아직 비교하지 않았다.

## 관측 지표
`/actuator/prometheus`로 내보낸다. (Prometheus가 5초마다 수집, Grafana(:3001)로 확인.)

| 지표                                 | 종류    | 의미                                                                                                                             |
|--------------------------------------|---------|----------------------------------------------------------------------------------------------------------------------------------|
| `readings_received_total`            | Counter | 수신 API가 받은 측정값 수 (중복 포함)                                                                                            |
| `readings_duplicate_total`           | Counter | 중복으로 처리된 수. received 대비 비율이 재전송 비율이다                                                                         |
| `inference_latency_seconds{outcome}` | Timer   | 모델 서버 호출 시간. `success`/`failure`로 나뉜다. 실패가 500ms 근처면 타임아웃, 0 근처면 서킷 차단이다                          |
| `inference_pending_backlog`          | Gauge   | 지금 PENDING인 측정값 수. 장애 중 오르고 복구 후 0으로 내려간다                                                                  |
| `alerts_total{type}`                 | Counter | 커밋된 알림 수. 유형(`ANOMALY`, `INFERENCE_FAILED`, `DEVICE_OFFLINE`, `DEVICE_ONLINE`)별로 나뉘고, 시작할 때 모두 0으로 등록된다 |
| `devices_online`                     | Gauge   | 지금 ONLINE인 장비 수. 수집할 때마다 DB에서 센다                                                                                 |
| `http_server_requests_seconds`       | Timer   | 수신 API 응답 시간. 히스토그램을 켜 p95/p99를 계산한다                                                                           |
| `resilience4j_circuitbreaker_state`  | Gauge   | 서킷 상태(`closed`/`open`/`half_open` 등). 현재 상태만 1                                                                         |
| `tomcat_threads_busy_threads`        | Gauge   | 바쁜 Tomcat 스레드 수. 가상 스레드를 켜면 -1                                                                                     |
