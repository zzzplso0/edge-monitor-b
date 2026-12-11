-- Local profile only. k6 부하 테스트용 장비 1000대: k6-0001 ~ k6-1000, 평문 키 k6-key-0001 ~ k6-key-1000
-- api_key_hash = 평문 키의 SHA-256 hex (ApiKeyHasher와 같은 방식)
INSERT INTO tb_devices (device_code, api_key_hash, status, last_seen_at, created_at)
SELECT * FROM (
    WITH RECURSIVE n (i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < 1000)
    SELECT CONCAT('k6-', LPAD(i, 4, '0'))                AS device_code,
           SHA2(CONCAT('k6-key-', LPAD(i, 4, '0')), 256) AS api_key_hash,
           'OFFLINE'                                     AS status,
           NULL                                          AS last_seen_at,
           UTC_TIMESTAMP(6)                              AS created_at
    FROM n
) AS new
ON DUPLICATE KEY UPDATE api_key_hash = new.api_key_hash;
