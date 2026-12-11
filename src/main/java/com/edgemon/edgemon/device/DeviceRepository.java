package com.edgemon.edgemon.device;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface DeviceRepository extends JpaRepository<Device, Long> {

    Optional<Device> findByDeviceCode(String deviceCode);

    long countByStatus(DeviceStatus deviceStatus);

    // 조회 없이 UPDATE 한 번으로 처리. (장비마다 1초에 한 번 호출되기 때문)
    // 영속성 컨텍스트를 거치지 않으므로, 같은 트랜잭션에서 이미 조회한 Device에는 반영되지 않음.

    // 이미 ONLINE이면 last_seen_at만 갱신하고 1을 반환.
    @Modifying
    @Query("UPDATE Device d SET d.lastSeenAt = :now WHERE d.id = :id AND d.status = DeviceStatus.ONLINE")
    int touchIfOnline(@Param("id") Long id, @Param("now") Instant now);

    // id만.
    @Query("""
        SELECT d.id
        FROM Device d
        WHERE d.status = DeviceStatus.ONLINE
            AND d.lastSeenAt < :threshold
    """)
    List<Long> findOfflineCandidates(@Param("threshold") Instant threshold);

    // OFFLINE일 때만 ONLINE으로 변경. (1이 나오면 "이번 요청이 복귀시킨 것.)
    @Modifying
    @Query("""
        UPDATE Device d
        SET d.status = DeviceStatus.ONLINE, d.lastSeenAt = :now
        WHERE d.id = :id
            AND d.status = DeviceStatus.OFFLINE
    """)
    int markOnline(@Param("id") Long id, @Param("now") Instant now);

    // 방금 살아난 장비를 OFFLINE으로 만드는 오탐이 생기지 않음.
    @Modifying
    @Query("""
        UPDATE Device d
        SET d.status = DeviceStatus.OFFLINE
        WHERE d.id = :id
            AND d.status = DeviceStatus.ONLINE
            AND d.lastSeenAt < :threshold
    """)
    int markOffline(@Param("id") Long id, @Param("threshold") Instant threshold);
}
