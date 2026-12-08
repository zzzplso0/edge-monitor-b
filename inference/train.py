import joblib
import numpy as np
from sklearn.ensemble import IsolationForest

MODEL_VERSION = "iforest-v1"
MODEL_PATH = "model.joblib"

VIBRATION_MEAN, VIBRATION_STD = 1.0, 0.2  # mm/s
CURRENT_MEAN, CURRENT_STD = 4.0, 0.3      # A
SAMPLE_COUNT = 5000
SEED = 42


def main() -> None:
    rng = np.random.default_rng(SEED)
    vibration = rng.normal(VIBRATION_MEAN, VIBRATION_STD, SAMPLE_COUNT)
    current = rng.normal(CURRENT_MEAN, CURRENT_STD, SAMPLE_COUNT)
    x = np.column_stack([vibration, current])

    model = IsolationForest(n_estimators=200, max_samples=1.0, contamination=0.001, random_state=SEED)
    model.fit(x)

    joblib.dump({"model": model, "version": MODEL_VERSION}, MODEL_PATH)

    print(f"saved {MODEL_PATH} ({MODEL_VERSION})")

if __name__ == "__main__":
    main()