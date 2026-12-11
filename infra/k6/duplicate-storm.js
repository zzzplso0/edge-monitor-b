import http from 'k6/http';
import { check } from 'k6';
import exec from 'k6/execution';
import { Counter, Trend } from 'k6/metrics';
import { readingRequest } from './lib/device.js';

// 장비가 같은 측정값을 동시에 여러 번 재전송하는 상황(재시도 폭주).
// 장비마다 1초에 새 측정값 1건을 만들고, 그 1건을 COPIES번 동시에 보낸다.
// 기대: 모든 요청이 200, 한 묶음에서 저장되는 건 정확히 1건(duplicate=false), 나머지는 duplicate=true.
const DEVICES = Number(__ENV.DEVICES || 20);
const COPIES = Number(__ENV.COPIES || 5);
const DURATION = __ENV.DURATION || '3m';

const idempotencyViolations = new Counter('idempotency_violations'); // 한 묶음에서 저장이 1건이 아닌 경우
const newReadingDuration = new Trend('reading_new_duration', true);  // 저장된 요청의 응답 시간
const duplicateReadingDuration = new Trend('reading_duplicate_duration', true); // 중복으로 버려진 요청의 응답 시간

export const options = {
  scenarios: {
    bursts: {
      executor: 'constant-arrival-rate', // 초당 DEVICES 묶음, 요청은 초당 DEVICES × COPIES건
      rate: DEVICES,
      timeUnit: '1s',
      duration: DURATION,
      preAllocatedVUs: Math.ceil(DEVICES / 2),
      maxVUs: DEVICES * 2,
    },
  },
  batchPerHost: COPIES, // http.batch 기본 동시 요청 수(6)보다 COPIES가 커도 한꺼번에 보낸다.
  summaryTrendStats: ['avg', 'min', 'med', 'max', 'p(90)', 'p(95)', 'p(99)'],
  thresholds: {
    http_req_failed: ['rate<0.01'],        // 중복이어도 에러가 아니라 200
    idempotency_violations: ['count==0'],  // (device, seq)당 저장은 정확히 1건
    dropped_iterations: ['count==0'],
  },
};

export function setup() {
  return { baseSeq: Date.now() };
}

export default function (data) {
  const i = exec.scenario.iterationInTest;
  const req = readingRequest((i % DEVICES) + 1, data.baseSeq + Math.floor(i / DEVICES));

  const responses = http.batch(Array.from({ length: COPIES }, () => req)); // 같은 (device, seq)를 동시에
  let stored = 0;
  for (const res of responses) {
    check(res, { 'status is 200': (r) => r.status === 200 });
    if (res.status !== 200) continue;
    if (res.json('duplicate')) {
      duplicateReadingDuration.add(res.timings.duration);
    } else {
      stored++;
      newReadingDuration.add(res.timings.duration);
    }
  }

  if (stored !== 1) {
    idempotencyViolations.add(1);
  }
}
