import http from 'k6/http';
import { check } from 'k6';
import exec from 'k6/execution';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';

// 장비 그룹이 STEP_SECONDS마다 합류한다. 기본은 누적 10 → 20 → 40 → 60대. 장비당 1건/초.
// 실행할 때 바꾸기: -e GROUPS=10,10,20,20 -e STEP_SECONDS=120 (장비 합계는 시드 1000대 이하)
const GROUPS = (__ENV.GROUPS || '10,10,20,20').split(',').map(Number);
const STEP_SECONDS = Number(__ENV.STEP_SECONDS || 120);

function groupScenarios() {
  const scenarios = {};
  let offset = 0;
  GROUPS.forEach((count, i) => {
    scenarios[`group_${i + 1}`] = {
      executor: 'constant-arrival-rate', // 열린 모델: 서버가 느려도 초당 count건을 보낸다.
      rate: count,
      timeUnit: '1s',
      startTime: `${i * STEP_SECONDS}s`,                    // 그룹마다 합류 시각을 늦춘다.
      duration: `${(GROUPS.length - i) * STEP_SECONDS}s`,   // 모든 그룹이 같은 시각에 끝난다.
      preAllocatedVUs: Math.ceil(count / 2), // 동시 요청 수 ≈ 초당 요청 × 응답 시간(타임아웃 0.5초)
      maxVUs: count,                         // 응답이 1초를 넘으면 VU가 모자라 dropped_iterations가 생긴다.
      env: { OFFSET: `${offset}`, COUNT: `${count}` }, // 이 그룹이 맡을 장비 번호 범위
    };
    offset += count;
  });
  return scenarios;
}

export const options = {
  scenarios: groupScenarios(),
  summaryTrendStats: ['avg', 'min', 'med', 'max', 'p(90)', 'p(95)', 'p(99)'], // 요약에 p99도 표시
  thresholds: {
    http_req_failed: ['rate<0.01'],                                  // 실패율 1% 미만
    'http_req_duration{name:readings}': ['p(95)<500', 'p(99)<500'], // 꼬리 지연까지 추론 타임아웃(0.5초) 안에 응답
    dropped_iterations: ['count==0'],                  // 정해진 시각에 못 보낸 요청이 없어야 함
  },
};

// 테스트 시작 시각(ms)을 seq 시작값으로 쓴다. 다시 실행해도 seq가 겹치지 않는다.
export function setup() {
  return { baseSeq: Date.now() };
}

// 정상 범위 안의 값만 보낸다. 이상 판정 알림이 섞이지 않게 하려는 것.
function around(mean, spread) {
  return Number((mean + (Math.random() - 0.5) * spread).toFixed(3));
}

export default function (data) {
  const offset = Number(__ENV.OFFSET);
  const count = Number(__ENV.COUNT);
  const i = exec.scenario.iterationInTest; // 이 그룹에서 몇 번째 요청인지 (VU 전체에서 유일)

  const no = String(offset + (i % count) + 1).padStart(4, '0'); // 그룹 안 장비를 차례로 돌아가며 선택
  const body = {
    seq: data.baseSeq + Math.floor(i / count), // 장비별 전송 횟수 = 1씩 증가
    measuredAt: new Date().toISOString(),
    vibration: around(1.0, 0.2),
    current: around(4.0, 0.3),
  };

  const res = http.post(`${BASE_URL}/api/devices/k6-${no}/readings`, JSON.stringify(body), {
    headers: { 'Content-Type': 'application/json', 'X-API-KEY': `k6-key-${no}` },
    tags: { name: 'readings' }, // URL이 장비마다 달라도 지표는 하나로 묶는다.
  });
  check(res, { 'status is 200': (r) => r.status === 200 });
}
