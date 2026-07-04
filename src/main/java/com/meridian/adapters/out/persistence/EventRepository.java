package com.meridian.adapters.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface EventRepository extends JpaRepository<EventEntity, Long> {

    List<EventEntity> findByAggregateIdOrderBySeqAsc(UUID aggregateId);

    @Query("select e from EventEntity e where e.aggregateId = :id and e.seq > :afterSeq order by e.seq asc")
    List<EventEntity> findNewerThan(@Param("id") UUID aggregateId, @Param("afterSeq") long afterSeq);

    @Query("select coalesce(max(e.seq), 0) from EventEntity e where e.aggregateId = :id")
    long currentVersion(@Param("id") UUID aggregateId);
}
