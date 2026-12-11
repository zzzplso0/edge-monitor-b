# edgemon

## 1. 프로젝트 개요
현장 장비 데이터 수집·이상 탐지 백엔드.
가짜 장비가 보내는 센서 데이터를 Spring 서버가 받아 저장하고, Python 모델 서버로 이상 여부를 판정해 실시간으로 알린다.

**목적은 기능 수가 아니라 불안정한 환경 대응을 보여 주는 것이다.** 장비 끊김, 중복 전송, 모델 서버 장애를 어떻게 처리했는지, 각 기술을 왜 골랐는지가 핵심이다.
개발자는 이 프로젝트로 면접에서 설계와 코드를 직접 설명해야 한다.

**현재 단계: Phase 3 완료, Phase 4(선택)는 미정** (단계가 바뀌면 이 줄을 갱신한다)

- **Phase 1 (MVP):** 수신·중복 제거, 장비 API Key 인증, 추론 연동·장애 처리, PENDING 재처리, fake-device normal·flaky 모드(3절 참고)
- **Phase 2:** WebSocket 알림과 대시보드, 오프라인 감지, 관리 API + 관리자 JWT(Refresh 로테이션, 로그아웃 블랙리스트), fake-device anomaly·offline 모드
- **Phase 3:** Prometheus + Grafana, k6 시나리오(장비 수 증가, 모델 지연, 중복 폭주, 재연결 폭주), 플랫폼 스레드 → 가상 스레드 → 비동기 분리 비교
- **Phase 4 (선택):** MQTT 수신부, Spring AI 알림 설명문, 바이너리 TCP, Kafka(측정 근거가 있을 때만)

## 2. 빌드·테스트·실행 명령
```bash
docker compose up -d mysql                                               # 로컬 개발: DB만 실행
./gradlew bootRun                                                        # 백엔드 실행 (mysql, inference, redis 자동 시작)
./gradlew test                                                           # 테스트
docker compose --profile full up -d --build                              # 전체 실행 (app, fake-device, dashboard 포함)
FAKE_DEVICE_MODE=flaky docker compose --profile full up -d fake-device   # fake-device를 flaky 모드로 교체
docker compose stop inference                                            # 모델 서버 장애 재현
docker compose start inference                                           # 복구 → PENDING 재처리 확인
```
- `app`, `fake-device`, `dashboard`는 compose 프로필 `full`에만 속한다. `bootRun`(Spring Boot Docker Compose 연동)은 프로필 없는 서비스(mysql, inference, redis)만 올리므로 로컬 앱과 포트가 겹치지 않는다.
- fake-device의 seq 파일은 볼륨 `edgemon-fake-device-state`에 저장된다. DB 볼륨은 두고 이 볼륨만 지우면 seq가 1부터 다시 시작해 새 데이터가 중복으로 버려진다.

## 3. 구조와 새 코드 위치
모노레포 구조. 백엔드는 저장소 루트의 Gradle 프로젝트이고, 나머지 모듈은 최상위 폴더로 둔다.

```
edgemon/
├── src/            백엔드(Spring Boot 앱 1개). 도메인별 패키지
│   └── main/java/com/edgemon/edgemon/
│       ├── device/      장비 등록, API Key, 상태(ONLINE/OFFLINE)
│       ├── reading/     Reading 엔티티·Repository (ingest와 inference가 공유)
│       ├── ingest/      DeviceIngestService, 수신 컨트롤러
│       ├── inference/   추론 결과 저장(Prediction), 추론 흐름(InferenceService)
│       │   ├── client/      모델 서버 클라이언트, 타임아웃·서킷브레이커 설정
│       │   └── reprocess/   PENDING 재처리 스케줄러, FAILED 처리
│       ├── alert/       알림 저장, WebSocket 푸시
│       ├── monitor/     장비 상태 전환(ONLINE/OFFLINE) + 알림, 오프라인 감지 스케줄러
│       ├── admin/       관리 API
│       ├── auth/        관리자 계정, 로그인·재발급·로그아웃, Refresh 토큰 저장(Redis)
│       └── common/
│           ├── config/      스케줄링, WebSocket(STOMP) 설정
│           ├── jpa/         공통 엔티티(BaseEntity, created_at)와 JPA Auditing 설정
│           └── security/    SecurityConfig, 장비 API Key 필터
│               └── jwt/     관리자 토큰 발급·검증, JWT 필터, STOMP CONNECT 인증, 블랙리스트
├── inference/      FastAPI + scikit-learn(IsolationForest)
├── fake-device/    장비 시뮬레이터 (Python, asyncio + httpx)
├── dashboard/      정적 HTML/JS
├── infra/          nginx.conf, prometheus.yaml, grafana/, k6/
├── docs/           Diátaxis 기준 문서 (docs/README.md 참고)
├── build.gradle, Dockerfile
└── compose.yaml
```

**새 코드 위치**
- 새 수신 방식(MQTT/TCP 등)은 `ingest/`에 둔다.
- 보안 필터, 예외 처리, 설정은 `common/`에 둔다.
- 패키지 의존은 한 방향으로 둔다: `ingest → inference`, `ingest·inference → reading`, `inference → alert`, `ingest → monitor`, `monitor → device·alert`. `reading/`은 `ingest/`, `inference/`를 의존하지 않는다(`device/` 참조는 허용). `alert/`는 `inference/`를 의존하지 않는다. `inference/` 안에서는 `reprocess → inference → client` 방향만 허용한다. `device/`와 `alert/`는 서로 의존하지 않는다(상태 전환에 알림이 필요하면 `monitor/`에 둔다). `auth → common/security/jwt` 방향만 허용한다(필터가 쓰는 토큰 발급·검증·블랙리스트는 `common/security/jwt`에 둔다). `common/` 안에서는 `security → security/jwt` 방향만 허용한다.
- 계층별 하위 패키지(`entity/`, `repository/`, `service/`)는 만들지 않는다. 한 패키지에 기능이 둘 이상 섞이면 기능별 하위 패키지로 나눈다(예: `inference/client`, `inference/reprocess`).

### 설계 원칙
1. **저장이 먼저, 판단은 나중.** 수신하면 먼저 `tb_readings`에 `PENDING`으로 저장한다. 추론이 실패해도 원본은 남는다.
2. **장비는 재전송, 서버는 중복 제거.** `tb_readings`의 `UNIQUE(device_id, seq)`로 멱등성을 보장한다. 중복이면 에러가 아니라 200으로 응답한다.
3. **모델 서버 장애가 수신을 막지 않는다.** 추론 실패는 `PENDING` 유지 → 스케줄러 재처리 → 한도 초과 시 `FAILED` + 알림.
4. **수신 방식과 처리 로직을 분리한다.** 모든 수신부(HTTP, 나중에 MQTT/TCP)는 `DeviceIngestService`를 호출한다.
5. **모델 교체가 백엔드에 영향을 주지 않는다.** 추론 응답에 `modelVersion`을 포함하고 `tb_predictions`에 저장한다.

### 데이터 흐름
1. 장비가 `POST /api/devices/{deviceId}/readings` 전송 (`X-API-KEY` 헤더, body: `seq`, `measuredAt`, `vibration`, `current`)
2. 인증 → 검증 → `tb_devices.last_seen_at` 갱신 → `tb_readings` 저장(`PENDING`). 중복이면 200
3. 같은 요청 안에서 FastAPI `POST /predict`를 동기 호출 → 성공 시 `tb_predictions` 저장, `DONE`. 실패 시 `PENDING` 유지
4. 스케줄러가 `PENDING` 재처리, 재시도 한도 초과 시 `FAILED` + 알림
5. 이상 판정 시 `tb_alerts` 저장 + WebSocket `/topic/alerts` 푸시
6. 1분 이상 무응답 장비는 `OFFLINE` + 알림, 다시 수신하면 `ONLINE` + 복귀 알림

### fake-device 모드
장비 동작을 흉내 내는 테스트 도구. 서버의 특정 기능을 검증하는 용도이며, 코드는 작게(100~150줄) 유지한다.

| 모드    | 동작                                                                 | 검증 대상                                         |
|---------|----------------------------------------------------------------------|---------------------------------------------------|
| normal  | 정상 범위 값을 1초마다 전송                                          | 기본 수신·저장·추론 흐름                          |
| anomaly | 가끔(약 5%) 튀는 값을 섞어 전송                                      | 이상 판정 → tb_alerts 저장 → WebSocket 알림       |
| flaky   | 일정 확률(약 20%)로 전송 실패, 버퍼에 쌓았다가 같은 seq로 재전송     | `(device_id, seq)` 중복 제거, 유실 없음           |
| offline | 60초 전송 → 90초 끊김 반복. 끊긴 동안 버퍼에 쌓았다가 재개 시 재전송 | OFFLINE 전환·알림, 재개 시 ONLINE 복귀, 유실 없음 |

- 200 응답을 받아야 전송 완료로 처리한다. 5xx·연결 실패는 재전송하고, 4xx는 버리고 로그만 남긴다.
- 재시작해도 seq가 겹치지 않게 마지막 seq를 파일에 저장한다.
- 버퍼는 최대 크기를 두고, 넘치면 오래된 것부터 버리며 로그를 남긴다.
- 모드를 추가하거나 바꾸면 이 표와 README의 시나리오 표를 함께 갱신한다.

## 4. 기술 스택
- **backend:** Java 21, Spring Boot 4.x, Gradle(Groovy), Spring Data JPA, MySQL, Flyway, Actuator + Prometheus(Micrometer), Testcontainers, WireMock
  - Spring Security: Phase 1에서 장비 API Key 인증, Phase 2에서 관리자 JWT
  - Phase 2에서 추가: WebSocket(STOMP), Redis(Refresh 저장, JWT 블랙리스트)
  - 서킷브레이커: Resilience4j(`resilience4j-spring-boot4` 2.4.0). 요청 경로에서는 재시도하지 않고 PENDING 재처리 스케줄러로 일원화(ADR 0004)
- **inference:** Python, FastAPI, scikit-learn
- **fake-device:** Python, asyncio, httpx
- **infra:** Docker Compose, Redis(Phase 2), nginx, Prometheus, Grafana, k6

Spring Boot 4는 자동 설정이 모듈 단위로 나뉘어 3.x 예제와 스타터 이름·설정이 다를 수 있다. 예제를 참고할 때 버전을 먼저 확인한다.

## 5. 코드 규칙과 하지 말아야 할 것
### 협업 규칙 (가장 중요)
**핵심 영역: 개발자가 직접 구현한다.** Claude는 설명, 힌트, 리뷰만 한다. 개발자가 명시적으로 "구현해 줘"라고 요청할 때만 코드를 작성한다.
- 백엔드 `ingest/` 패키지: 수신, 검증, 저장, `(device_id, seq)` 중복 제거
- 백엔드 `inference/` 패키지: 모델 서버 클라이언트, 타임아웃·재시도·서킷브레이커, 폴백
- PENDING 재처리 스케줄러, 오프라인 감지
- 트랜잭션 경계, 동시성 관련 코드
- 관리자 JWT 발급·검증, Refresh 로테이션, 블랙리스트

**보조 영역: Claude가 구현해도 된다.** 개발자가 결과를 검토한다.
- `fake-device/`, 최상위 `inference/`(FastAPI 서버), `dashboard/`
- `compose.yaml`, nginx·Prometheus·Grafana 설정, `infra/k6/` 스크립트
- README 서식, 테스트 보일러플레이트

**공통**
- 코드를 제안할 때는 "왜 이렇게 하는지"를 짧게 함께 쓴다.
- 핵심 영역 코드를 리뷰할 때는 동시성, 트랜잭션 경계, 예외 처리, 실패 시나리오(네트워크·DB·모델 서버)를 우선 본다.
- 확실하지 않은 버전·API는 추측하지 말고 "확인 필요"라고 말한다.

### 코드 규칙
- 요청·응답 DTO는 `record`로 작성한다.
- Flyway 파일명은 `V{번호}__{설명}.sql`. 로컬 시드 데이터는 `db/seed`에 `R__{설명}.sql`로 둔다(local 프로파일에서만 적용).
- 테이블명은 `tb_` 접두사를 붙인다(예: `tb_readings`). 엔티티의 `@Table(name = ...)`도 같은 이름을 쓴다.
- 외부 호출(모델 서버)은 반드시 타임아웃을 설정한다.
- 비즈니스 지표는 Micrometer로 등록한다: `readings_received_total`, `readings_duplicate_total`, `inference_latency_seconds`, `inference_pending_backlog`, `alerts_total{type}`, `devices_online`.
- 가상 스레드를 켰을 때를 대비해 `synchronized` 대신 `ReentrantLock`을 쓴다.

### 테스트
- 실패 시나리오를 우선 테스트한다: 중복 seq, 동시 중복 요청, 모델 서버 타임아웃·5xx·다운, 재처리, 오프라인 감지.
- 모델 서버는 WireMock으로 흉내 내고, DB는 Testcontainers(MySQL)를 쓴다.
- 테스트의 DisplayName은 한글, 메서드명은 `given_when_then`의 형식을 지킨다.

### 하지 말아야 할 것
- 새 의존성을 추가하거나 설계 원칙을 바꾸기 전에 먼저 묻는다.
- 현재 Phase 범위를 벗어난 기능(Kafka, MQTT, 바이너리 TCP 등)은 제안만 하고 먼저 만들지 않는다.
- 필드 주입을 쓰지 않는다. 엔티티를 컨트롤러에서 직접 반환하지 않는다.
- 이미 적용된 Flyway 마이그레이션을 수정하지 않는다. 새 버전을 추가한다.
- 비밀값(DB 비밀번호, API Key, JWT 키)을 커밋하지 않는다. `.env`는 `.gitignore`에 두고 `.env.example`만 커밋한다.

## 6. 작업 흐름
- 브랜치: 기본 `main`, 개발 `develop`. 작업 브랜치는 `develop`에서 분기한다.
- 개발자가 설명하지 못하는 코드는 커밋하지 않는다.
- 기술을 고르거나 설계를 바꾸면 `docs/decisions/NNNN-제목.md`로 새 파일을 추가한다: 배경, 결정, 검토한 대안, 결과.
- 막혔다가 해결한 문제는 `docs/troubleshooting.md`에 기록한다: 증상, 원인, 해결.
- 측정 결과는 `docs/performance.md`에 측정 환경(로컬 사양, k6 실행 위치)과 함께 적는다. 측정하지 않은 수치는 쓰지 않는다.

### PR 작성
- `.github/PULL_REQUEST_TEMPLATE.md` 형식을 따른다.
- 한 눈에 읽히게 핵심만 쓴다. 변경 사항은 한 줄짜리 항목 6개 이내로, "무엇을 했는지"만 적는다.
- 설계 이유, 대안 비교, 상세 검증 수치는 PR에 쓰지 않는다. 필요하면 `docs/decisions/` 등 문서 링크로 대신한다.
- 참고 사항에는 리뷰어가 알아야 할 것(실행한 테스트, 주의할 점)만 1~2줄로 적는다.
