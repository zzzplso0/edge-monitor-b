-- 측정 전에 k6 장비(k6-%)의 측정값·추론 결과·알림을 지워 같은 상태에서 시작한다. 장비 자체(시드)는 남긴다.
-- 실행: docker exec -i edgemon-db sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" "$MYSQL_DATABASE"' < infra/k6/cleanup-k6-data.sql
START TRANSACTION;
DELETE p FROM tb_predictions p JOIN tb_readings r ON r.id = p.reading_id JOIN tb_devices d ON d.id = r.device_id WHERE d.device_code LIKE 'k6-%';
DELETE a FROM tb_alerts a JOIN tb_devices d ON d.id = a.device_id WHERE d.device_code LIKE 'k6-%';
DELETE r FROM tb_readings r JOIN tb_devices d ON d.id = r.device_id WHERE d.device_code LIKE 'k6-%';
COMMIT;
