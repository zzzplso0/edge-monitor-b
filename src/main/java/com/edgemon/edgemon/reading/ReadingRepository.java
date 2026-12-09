package com.edgemon.edgemon.reading;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Repository
public interface ReadingRepository extends JpaRepository<Reading, Long> {

    @Transactional
    @Modifying
    @Query("UPDATE Reading r SET r.status = :to WHERE r.id = :id AND r.status = :from")
    int changeStatus(@Param("id") Long id, @Param("from") ReadingStatus from, @Param("to") ReadingStatus to);

    @Query("""
           SELECT r
           FROM Reading r
           WHERE r.status = ReadingStatus.PENDING
              AND r.nextRetryAt <= :now
           ORDER BY r.nextRetryAt
    """)
    List<Reading> findRetryTargets(@Param("now") Instant now, Limit limit); // limit는 선언만 해도 LIMIT에 붙음.

    @Transactional
    @Modifying
    @Query("""
           UPDATE Reading r
           SET r.retryCount = r.retryCount + 1, r.nextRetryAt = :nextRetryAt
           WHERE r.id = :id
              AND r.status = ReadingStatus.PENDING
              AND r.retryCount = :currentRetryCount
    """)
    int scheduleRetry(@Param("id") Long id, @Param("currentRetryCount") int currentRetryCount, @Param("nextRetryAt") Instant nextRetryAt);

    long countByStatus(ReadingStatus status);
}
