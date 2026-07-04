package com.meridian.adapters.out.persistence;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface OutboxRepository extends JpaRepository<OutboxEntity, Long> {

    /**
     * Pending rows in insertion order. Ordering by id preserves per-aggregate
     * sequence order (events of one command are inserted together), which the
     * projections rely on.
     */
    @Query("select o from OutboxEntity o where o.publishedAt is null order by o.id asc")
    List<OutboxEntity> findPending(Pageable page);

    long countByPublishedAtIsNull();
}
