-- Local profile only. Plaintext keys (for fake-device): dev-001 -> local-key-dev-001, dev-002 -> local-key-dev-002
-- api_key_hash = lowercase hex SHA-256 of the plaintext key
INSERT INTO tb_devices (device_code, api_key_hash, status, last_seen_at, created_at)
VALUES ('dev-001', '84b7a4889636d326e4459f96cf2977b4f97e52cf428cad9f5041e23d9f6427c2', 'OFFLINE', NULL, UTC_TIMESTAMP(6)),
       ('dev-002', 'c7f425cdfcf0b1d93adbd886f47885cacbd637b962130bc5301e7bd4a913c50e', 'OFFLINE', NULL, UTC_TIMESTAMP(6)) AS new
ON DUPLICATE KEY UPDATE api_key_hash = new.api_key_hash;
