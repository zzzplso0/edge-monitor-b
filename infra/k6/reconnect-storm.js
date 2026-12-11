import http from 'k6/http';
import { check } from 'k6';
import exec from 'k6/execution';
import { Trend } from 'k6/metrics';
import { readingRequest, sendReading } from './lib/device.js';

// 장비 N대가 함께 끊겼다가 동시에 복귀하는 상황(현장 네트워크 장애 후 복구).
// 1) online: 장비마다 1건/초 전송 → ONLINE
// 2) 끊김: SILENT_SECONDS 동안 아무것도 보내지 않음 → 오프라인 판정(60초) 후 OFFLINE + 알림
// 3) 복귀: 장비마다 끊긴 동안 쌓인 측정값(SILENT_SECONDS건)을 한꺼번에 재전송하면서, 새 측정값도 1건/초 계속 전송
// 기대: 실패·유실 없음, 장비마다 OFFLINE/ONLINE 알림이 한 번씩만 생김.
const DEVICES = Number(__ENV.DEVICES || 50);       // 평소 부하는 장비 수 증가 시나리오의 한계점(70~80대)보다 낮게
const ONLINE_SECONDS = Number(__ENV.ONLINE_SECONDS || 90);
const SILENT_SECONDS = Number(__ENV.SILENT_SECONDS || 90); // 오프라인 판정(60초 + 검사 주기 10초)보다 길게
const RECOVER_SECONDS = Number(__ENV.RECOVER_SECONDS || 120);
const RECONNECT_AT = ONLINE_SECONDS + SILENT_SECONDS;

const flushDuration = new Trend('flush_duration', true); // 장비 한 대가 버퍼를 다 보내는 데 걸린 시간

const liveScenario = (startSeconds, durationSeconds, seqOffset) => ({
  executor: 'constant-arrival-rate', // 장비마다 1건/초
  rate: DEVICES,
  timeUnit: '1s',
  startTime: `${startSeconds}s`,
  duration: `${durationSeconds}s`,
  preAllocatedVUs: Math.ceil(DEVICES / 2),
  maxVUs: DEVICES * 2,
  exec: 'live',
  env: { SEQ_OFFSET: `${seqOffset}` },
});

export const options = {
  scenarios: {
    online: liveScenario(0, ONLINE_SECONDS, 0),
    resume: liveScenario(RECONNECT_AT, RECOVER_SECONDS, RECONNECT_AT), // 복귀 후 새 측정값
    flush: {
      executor: 'per-vu-iterations', // VU 하나 = 장비 한 대. 버퍼를 오래된 것부터 차례로 보낸다.
      vus: DEVICES,
      iterations: 1,
      startTime: `${RECONNECT_AT}s`,
      maxDuration: `${RECOVER_SECONDS}s`,
      exec: 'flush',
    },
  },
  summaryTrendStats: ['avg', 'min', 'med', 'max', 'p(90)', 'p(95)', 'p(99)'],
  thresholds: {
    http_req_failed: ['rate<0.01'],   // 재전송이 몰려도 실패(= 유실 위험)가 없어야 함
    dropped_iterations: ['count==0'], // 복귀 후 새 측정값도 제때 보냄
    // 단계별 응답 시간을 요약에 따로 보이게 하려는 항목. 항상 통과하는 조건이라 합격 기준은 아니다.
    'http_req_duration{stage:online}': ['p(99)>=0'],
    'http_req_duration{stage:flush}': ['p(99)>=0'],
    'http_req_duration{stage:resume}': ['p(99)>=0'],
  },
};

export function setup() {
  return { baseSeq: Date.now() };
}

// online·resume: 장비를 차례로 돌며 1건씩. seq는 단계 시작 위치(SEQ_OFFSET)부터 1씩 증가.
export function live(data) {
  const i = exec.scenario.iterationInTest;
  const seq = data.baseSeq + Number(__ENV.SEQ_OFFSET) + Math.floor(i / DEVICES);
  sendReading((i % DEVICES) + 1, seq, { stage: exec.scenario.name });
}

// 끊긴 동안 쌓인 측정값 재전송. seq는 online 단계 다음부터, 측정 시각은 끊긴 동안의 과거 시각.
export function flush(data) {
  const deviceNo = exec.scenario.iterationInTest + 1;
  const reconnectedAt = Date.now();
  const start = Date.now();

  for (let k = 0; k < SILENT_SECONDS; k++) {
    const req = readingRequest(
      deviceNo,
      data.baseSeq + ONLINE_SECONDS + k,
      { stage: 'flush' },
      new Date(reconnectedAt - (SILENT_SECONDS - k) * 1000),
    );
    const res = http.post(req.url, req.body, req.params);
    check(res, { 'status is 200': (r) => r.status === 200 });
  }
  flushDuration.add(Date.now() - start);
}
