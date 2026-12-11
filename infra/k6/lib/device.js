import http from 'k6/http';
import { check } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';

// 정상 범위 안의 값만 보낸다. 이상 판정 알림이 섞이지 않게 하려는 것.
function around(mean, spread) {
  return Number((mean + (Math.random() - 0.5) * spread).toFixed(3));
}

// 측정값 1건의 요청을 만든다. 장비 코드와 키는 시드 규칙(k6-0001 / k6-key-0001)을 따른다.
// http.batch로 같은 요청을 동시에 여러 번 보낼 수 있게 요청 자체를 돌려준다.
export function readingRequest(deviceNo, seq, tags = {}, measuredAt = new Date()) {
  const no = String(deviceNo).padStart(4, '0');
  const body = {
    seq,
    measuredAt: measuredAt.toISOString(),
    vibration: around(1.0, 0.2),
    current: around(4.0, 0.3),
  };

  return {
    method: 'POST',
    url: `${BASE_URL}/api/devices/k6-${no}/readings`,
    body: JSON.stringify(body),
    params: {
      headers: { 'Content-Type': 'application/json', 'X-API-KEY': `k6-key-${no}` },
      tags: { name: 'readings', ...tags }, // URL이 장비마다 달라도 지표는 하나로 묶는다.
    },
  };
}

// 장비 번호(1부터)로 측정값 1건을 보낸다.
export function sendReading(deviceNo, seq, tags = {}) {
  const req = readingRequest(deviceNo, seq, tags);
  const res = http.post(req.url, req.body, req.params);
  check(res, { 'status is 200': (r) => r.status === 200 });
  return res;
}
