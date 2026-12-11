import http from 'k6/http';
import { check } from 'k6';

const INFERENCE_URL = __ENV.INFERENCE_URL || 'http://localhost:8000';

// 모델 서버 응답 지연을 바꾼다(FAULT_INJECTION_ENABLED일 때만 동작).
export function setDelay(ms) {
  const res = http.put(`${INFERENCE_URL}/fault/delay`, JSON.stringify({ delayMs: ms }), {
    headers: { 'Content-Type': 'application/json' },
    tags: { name: 'fault' },
  });
  check(res, { 'delay set': (r) => r.status === 200 });
}
