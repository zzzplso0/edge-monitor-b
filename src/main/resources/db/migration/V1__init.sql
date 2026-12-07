CREATE TABLE tb_devices (
    id              BIGINT          AUTO_INCREMENT PRIMARY KEY,
    device_code     VARCHAR(50)     NOT NULL,
    api_key_hash    CHAR(64)        NOT NULL,
    status          VARCHAR(20)     NOT NULL,
    last_seen_at    DATETIME(6),
    created_at      DATETIME(6)     NOT NULL,

    CONSTRAINT uq_devices_device_code       UNIQUE (device_code),
    CONSTRAINT chk_devices_status           CHECK (status IN ('ONLINE', 'OFFLINE'))
);

CREATE TABLE tb_readings (
    id              BIGINT          AUTO_INCREMENT PRIMARY KEY,
    seq             BIGINT          NOT NULL,
    measured_at     DATETIME(6)     NOT NULL,
    vibration       DOUBLE          NOT NULL,
    current_value   DOUBLE          NOT NULL,
    status          VARCHAR(20)     NOT NULL,
    retry_count     INT             NOT NULL DEFAULT 0,
    received_at     DATETIME(6)     NOT NULL,
    next_retry_at   DATETIME(6)     NOT NULL,

    device_id       BIGINT          NOT NULL,

    CONSTRAINT fk_readings_device_id        FOREIGN KEY (device_id) REFERENCES tb_devices (id),
    CONSTRAINT uq_readings_device_id_seq    UNIQUE (device_id, seq),
    CONSTRAINT chk_readings_status          CHECK (status IN ('PENDING', 'DONE', 'FAILED'))
);

CREATE TABLE tb_predictions (
    id              BIGINT          AUTO_INCREMENT PRIMARY KEY,
    is_anomaly      BOOLEAN         NOT NULL,
    score           DOUBLE          NOT NULL,
    model_version   VARCHAR(50)     NOT NULL,
    created_at      DATETIME(6)     NOT NULL,

    reading_id      BIGINT          NOT NULL,

    CONSTRAINT fk_predictions_reading_id    FOREIGN KEY (reading_id) REFERENCES tb_readings (id),
    CONSTRAINT uq_predictions_reading_id    UNIQUE (reading_id)
);

CREATE TABLE tb_alerts (
    id              BIGINT          AUTO_INCREMENT PRIMARY KEY,
    type            VARCHAR(30)     NOT NULL,
    message         VARCHAR(255)    NOT NULL,
    created_at      DATETIME(6)     NOT NULL,

    device_id       BIGINT          NOT NULL,
    reading_id      BIGINT,

    CONSTRAINT fk_alerts_device_id          FOREIGN KEY (device_id) REFERENCES tb_devices (id),
    CONSTRAINT fk_alerts_reading_id         FOREIGN KEY (reading_id) REFERENCES tb_readings (id),
    CONSTRAINT chk_alerts_type              CHECK (type IN ('INFERENCE_FAILED', 'ANOMALY', 'DEVICE_OFFLINE'))
);

CREATE INDEX idx_readings_status_next_retry_at ON tb_readings (status, next_retry_at);
