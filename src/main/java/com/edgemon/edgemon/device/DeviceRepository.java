package com.edgemon.edgemon.device;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

@Repository
public interface DeviceRepository extends JpaRepository<Device, Long> {

    Optional<Device> findByDeviceCode(String deviceCode);

    // 조회 없이 UPDATE 한 번으로 처리 (장비마다 1초에 한 번 호출되기 때문)
    // 영속성 컨텍스트를 거치지 않으므로, 같은 트랜잭션에서 이미 조회한 Device에는 반영되지 않음
    @Transactional // JPA는 데이터를 바꾸는 쿼리를 트랜잭션 밖에서 실행하지 못하게 막음
    @Modifying     // DDL 쿼리를 사용할 때
    @Query("UPDATE Device d SET d.lastSeenAt = :now WHERE d.id = :id")
    void updateLastSeenAt(@Param("id") Long id, @Param("now") Instant now);
}
