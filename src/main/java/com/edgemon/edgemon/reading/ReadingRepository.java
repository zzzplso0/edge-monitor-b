package com.edgemon.edgemon.reading;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public interface ReadingRepository extends JpaRepository<Reading, Long> {

    @Transactional
    @Modifying
    @Query("UPDATE Reading r SET r.status = :to WHERE r.id = :id AND r.status = :from")
    int changeStatus(@Param("id") Long id, @Param("from") ReadingStatus from, @Param("to") ReadingStatus to);
}
