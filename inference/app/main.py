import os
import time
from contextlib import asynccontextmanager

from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, ConfigDict, Field
from pydantic.alias_generators import to_camel

from app.model import AnomalyModel


# 이름 규칙 맞추기. (snake_case, camelCase)
class CamelModel(BaseModel):
    model_config = ConfigDict(alias_generator=to_camel, populate_by_name=True)

# 입력 검증.
class PredictRequest(CamelModel):
    vibration: float = Field(ge=0) # 0 이상만 허용. (= @valid)
    current: float = Field(ge=0)

# 응답.
class PredictResponse(CamelModel):
    is_anomaly: bool
    score: float
    model_version: str

# 장애 주입: 응답 지연. 테스트 환경에서만 켠다.
class DelayRequest(CamelModel):
    delay_ms: int = Field(ge=0, le=10_000)

model: AnomalyModel | None = None
FAULT_INJECTION_ENABLED = os.getenv("FAULT_INJECTION_ENABLED", "false") == "true"
delay_seconds = 0.0

# 모델을 시작할 때 한 번만 로드.
# 서버가 시작될 때 한 번 읽어서 model 변수에 두고, 이후 요청은 메모리의 모델을 사용.
@asynccontextmanager
async def lifespan(app: FastAPI):
    global model
    model = AnomalyModel()
    yield # yield 앞은 시작 시, 뒤는 종료 시 실행되는 코드.

app = FastAPI(lifespan=lifespan)

@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "ok"}

# async def: 이벤트 루프에서 바로 실행.
# def: 별도 스레드에서 실행. (scikit-learn 예측은 CPU를 쓰는 동기 작업)
@app.post("/predict", response_model=PredictResponse)
def predict(request: PredictRequest) -> PredictResponse:
    if delay_seconds > 0:
        time.sleep(delay_seconds)
    is_anomaly, score = model.predict(request.vibration, request.current)

    return PredictResponse(is_anomaly=is_anomaly, score=score, model_version=model.version)

# 실행 중에 지연을 바꾼다. 재시작하면 서버가 잠깐 죽어 "느림"과 "다운"이 섞이기 때문.
@app.put("/fault/delay")
def set_delay(request: DelayRequest) -> dict[str, int]:
    if not FAULT_INJECTION_ENABLED:
        raise HTTPException(status_code=404)
    global delay_seconds
    delay_seconds = request.delay_ms / 1000
    return {"delayMs": request.delay_ms}
