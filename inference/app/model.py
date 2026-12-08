import joblib
import numpy as np

MODEL_PATH = "model.joblib"

class AnomalyModel:
    def __init__(self, path: str = MODEL_PATH) -> None:
        saved = joblib.load(path)
        self._model = saved["model"]
        self.version = saved["version"]

    def predict(self, vibration: float, current: float) -> tuple[bool, float]:
        x = np.array([[vibration, current]])
        is_anomaly = bool(self._model.predict(x)[0] == -1)
        score = float(-self._model.decision_function(x)[0])

        return is_anomaly, score