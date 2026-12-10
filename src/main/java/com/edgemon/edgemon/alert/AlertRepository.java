package com.edgemon.edgemon.alert;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface AlertRepository extends JpaRepository<Alert, Long> {

    @Query("""
           SELECT a
           FROM Alert a
           JOIN FETCH a.device d
           WHERE (:beforeId IS NULL OR a.id < :beforeId)
              AND (:type IS NULL OR a.type = :type)
              AND (:deviceCode IS NULL OR d.deviceCode = :deviceCode)
           ORDER BY a.id DESC
    """)
    List<Alert> search(@Param("beforeId") Long beforeId, @Param("type") AlertType type,
                       @Param("deviceCode") String deviceCode, Limit limit);
}
