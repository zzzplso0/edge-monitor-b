import argparse
import asyncio
import logging
import os
import random
import time
from collections import deque
from datetime import timezone, datetime
from pathlib import Path

import httpx

log = logging.getLogger("fake-device")

# inference/train.py의 정상 분포와 같아야 함.
VIBRATION_MEAN, VIBRATION_STD = 1.0, 0.2 # mm/s
CURRENT_MEAN, CURRENT_STD = 4.0, 0.3     # A
FLAKY_FAILURE_RATE = 0.2

# 모델은 진동 약 2.0 mm/s부터 이상으로 판정. 경계(2.0)보다 넉넉히 큰 값을 써서,
# 전류가 정상 범위(2.5~5.5 A) 어디에 있든 항상 이상으로 판정되게 함.
ANOMALY_RATE = 0.05
ANOMALY_VIBRATION_RANGE = (2.5, 4.0) # mm/s
# offline 모드: 60초 전송 → 90초 네트워크 끊김 반복. 서버 타임아웃(60초)보다 길게 끊겨야 OFFLINE이 된다.
OFFLINE_SEND_SECONDS, OFFLINE_SILENT_SECONDS = 60, 90

# 재시작해도 seq가 겹치지 않게.
# seq를 발급할 때마다 바로 파일에 씀. 보내고 나서 쓰면, 보낸 직후 프로그램이 죽었을 때 재시작 후 같은 seq를 다른 측정값에 붙임.
class SeqStore:
    """마지막으로 발급한 seq를 파일에 저장해, 재시작해도 seq가 겹치지 않게 된다."""

    def __init__(self, path: Path) -> None:
        self._path = path
        self._last = int(path.read_text()) if path.exists() else 0

    def next(self) -> int:
        self._last += 1
        self._path.write_text(str(self._last))
        return self._last

class Device:
    def __init__(self, code: str, api_key: str, mode: str, state_dir: Path, buffer_size: int) -> None:
        self.code = code
        self.api_key = api_key
        self.mode = mode
        self.seq = SeqStore(state_dir / f"{code}.seq")
        self.buffer: deque[dict] = deque()
        self.buffer_size = buffer_size
        self.started = time.monotonic()
        self.silent = False

    # 측정값 생성.
    def new_reading(self) -> dict:
        reading = {
            "seq": self.seq.next(),
            "measuredAt": datetime.now(timezone.utc).isoformat().replace("+00:00", "Z"),
            "vibration": round(max(0.0, random.gauss(VIBRATION_MEAN, VIBRATION_STD)), 3),
            "current": round(max(0.0, random.gauss(CURRENT_MEAN, CURRENT_STD)), 3),
        }

        # anomaly 모드: 가끔 진동만 튀게 해서 이상 판정 → 알림 흐름을 확인.
        if self.mode == "anomaly" and random.random() < ANOMALY_RATE:
            reading["vibration"] = round(random.uniform(*ANOMALY_VIBRATION_RANGE), 3)
            log.info("[%s] seq=%d anomaly injected: vibration=%s", self.code, reading["seq"], reading["vibration"])

        return reading

    # 버퍼가 가득 차면 오래된 것부터 버림.
    def enqueue(self, reading: dict) -> None:
        if len(self.buffer) >= self.buffer_size:
            dropped = self.buffer.popleft()
            log.warning("[%s] buffer full, dropped seq=%d", self.code, dropped["seq"])

        self.buffer.append(reading)

    # 응답에 따라 "완료"인지 "재전송"인지 결정.
    async def send(self, client: httpx.AsyncClient, reading: dict) -> bool:
        """True면 전송 완료(버퍼에서 뺌), False면 다음 주기에 같은 seq로 재전송한다."""
        seq = reading["seq"]

        try:
            response = await client.post(f"/api/devices/{self.code}/readings", json=reading, headers={"X-API-KEY": self.api_key})
        except httpx.HTTPError as e:
            log.warning("[%s] seq=%d connection failed (%s), will resend", self.code, seq, type(e).__name__)
            return False

        status = response.status_code
        if status == 200:
            if self.mode == "flaky" and random.random() < FLAKY_FAILURE_RATE:
                log.info("[%s] seq=%d response lost (flaky), will resend", self.code, seq)
                return False
            if response.json().get("duplicate"):
                log.info("[%s] seq=%d accepted as duplicate", self.code, seq)
            return True
        if 400 <= status < 500:
            log.error("[%s] seq=%d rejected with %d, dropped: %s", self.code, seq, status, response.text)
            return True
        log.warning("[%s] seq=%d server error %d, will resend", self.code, seq, status)
        return False

    # offline 모드: 끊긴 동안에도 측정은 계속해 버퍼에 쌓고, 재개하면 한꺼번에 재전송한다.
    def is_silent(self) -> bool:
        elapsed = (time.monotonic() - self.started) % (OFFLINE_SEND_SECONDS + OFFLINE_SILENT_SECONDS)
        silent = self.mode == "offline" and elapsed >= OFFLINE_SEND_SECONDS
        if silent != self.silent:
            log.info("[%s] network %s", self.code, "down, buffering readings" if silent else f"up, resending {len(self.buffer)} buffered")
            self.silent = silent
        return silent

    # 여러 장비를 동시에.
    async def run(self, client: httpx.AsyncClient, interval: float) -> None:
        while True:
            self.enqueue(self.new_reading())

            while self.buffer and not self.is_silent():
                if not await self.send(client, self.buffer[0]):
                    break
                self.buffer.popleft()

            if len(self.buffer) > 1:
                log.info("[%s] %d readings waiting in buffer", self.code, len(self.buffer))

            await asyncio.sleep(interval)

def parse_devices(value: str) -> list[tuple[str, ...]]:
    """"dev-001:key1,dev-002:key2" → [("dev-001", "key1"), ("dev-002", "key2")]"""
    return [tuple(item.split(":", 1)) for item in value.split(",") if item]

# 여러 장비를 동시에.
async def main() -> None:
    parser = argparse.ArgumentParser(description="edgemon fake device")
    parser.add_argument("--base-url", default=os.getenv("BASE_URL", "http://localhost:8080"))
    parser.add_argument("--devices", default=os.getenv("DEVICES", "dev-001:local-key-dev-001"))
    parser.add_argument("--mode", choices=["normal", "anomaly", "flaky", "offline"], default=os.getenv("MODE", "normal"))
    parser.add_argument("--interval", type=float, default=float(os.getenv("INTERVAL", "1.0")))
    parser.add_argument("--buffer-size", type=int, default=int(os.getenv("BUFFER_SIZE", "300")))
    parser.add_argument("--state-dir", type=Path, default=Path(os.getenv("STATE_DIR", ".state")))
    args = parser.parse_args()

    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
    logging.getLogger("httpx").setLevel(logging.WARNING)
    args.state_dir.mkdir(parents=True, exist_ok=True)
    devices = [Device(code, key, args.mode, args.state_dir, args.buffer_size)
               for code, key in parse_devices(args.devices)]

    async with httpx.AsyncClient(base_url=args.base_url, timeout=5.0) as client:
        await asyncio.gather(*(device.run(client, args.interval) for device in devices))


if __name__ == "__main__":
    asyncio.run(main())