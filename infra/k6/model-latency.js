import http from 'k6/http';
import { check, sleep } from 'k6';
import exec from 'k6/execution';
import { sendReading } from './lib/device.js';

const INFERENCE_URL = __ENV.INFERENCE_URL || 'http://localhost:8000';

// 장비 수는 고정하고 모델 서버 지연만 구간마다 바꾼다. 기본: 0 → 300 → 600 → 0ms, 구간당 2분.
// 600ms는 추론 read-timeout(500ms)보다 길어 모든 추론이 타임아웃 → 서킷 열림 → PENDING 적체를 만든다.
// 마지막 0ms 구간에서 서킷이 닫히고 PENDING이 줄어드는 회복 과정을 본다.
const DEVICES = Number(__ENV.DEVICES || 40); // 장비 수 증가 시나리오의 한계점(70~80대)보다 낮게 둔다.
const DELAYS_MS = (__ENV.DELAYS_MS || '0,300,600,0').split(',').map(Number);
const PHASE_SECONDS = Number(__ENV.PHASE_SECONDS || 120);
const TOTAL_SECONDS = DELAYS_MS.length * PHASE_SECONDS;

const phaseTag = (i) => `${i + 1}-${DELAYS_MS[i]}ms`;

export const options = {
  scenarios: {
    devices: {
      executor: 'constant-arrival-rate', // 열린 모델: 모델이 느려져도 장비는 1건/초씩 계속 보낸다.
      rate: DEVICES,
      timeUnit: '1s',
      duration: `${TOTAL_SECONDS}s`,
      preAllocatedVUs: Math.ceil(DEVICES / 2), // 동시 요청 수 ≈ 초당 요청 × 응답 시간(타임아웃 0.5초)
      maxVUs: DEVICES,
      exec: 'devices',
    },
    fault: {
      executor: 'per-vu-iterations', // VU 1개가 한 번만 돌며 구간마다 지연을 바꾼다.
      vus: 1,
      iterations: 1,
      maxDuration: `${TOTAL_SECONDS + 30}s`,
      exec: 'fault',
    },
  },
  summaryTrendStats: ['avg', 'min', 'med', 'max', 'p(90)', 'p(95)', 'p(99)'],
  thresholds: {
    http_req_failed: ['rate<0.01'],   // 모델이 느려도 수신은 실패하지 않아야 한다(설계 원칙 3).
    dropped_iterations: ['count==0'], // 정해진 시각에 못 보낸 요청이 없어야 함
    // 구간별 응답 시간을 요약에 따로 보이게 하려는 항목. 항상 통과하는 조건이라 합격 기준은 아니다.
    ...Object.fromEntries(DELAYS_MS.map((_, i) => [`http_req_duration{phase:${phaseTag(i)}}`, ['p(99)>=0']])),
  },
};

function setDelay(ms) {
  const res = http.put(`${INFERENCE_URL}/fault/delay`, JSON.stringify({ delayMs: ms }), {
    headers: { 'Content-Type': 'application/json' },
    tags: { name: 'fault' },
  });
  check(res, { 'delay set': (r) => r.status === 200 });
}

export function setup() {
  setDelay(0); // 이전 실행이 중간에 끊겨 지연이 남아 있을 수 있다.
  return { baseSeq: Date.now(), startedAt: Date.now() };
}

export function devices(data) {
  const i = exec.scenario.iterationInTest;
  const elapsed = (Date.now() - data.startedAt) / 1000;
  const phase = Math.min(Math.floor(elapsed / PHASE_SECONDS), DELAYS_MS.length - 1);

  sendReading(
    (i % DEVICES) + 1,
    data.baseSeq + Math.floor(i / DEVICES),
    { phase: phaseTag(phase) }, // 요청이 어느 지연 구간에서 나갔는지
  );
}

export function fault() {
  for (const ms of DELAYS_MS) {
    setDelay(ms);
    sleep(PHASE_SECONDS);
  }
}

// 중간에 멈춰도(Ctrl+C) 지연을 되돌린다.
export function teardown() {
  setDelay(0);
}
