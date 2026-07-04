package com.meridian.adapters.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface TransferRepository extends JpaRepository<TransferEntity, UUID> {

    @Query("""
           select t from TransferEntity t
           where t.state in ('DEBITED', 'COMPENSATING', 'PENDING')
             and t.updatedAt < :cutoff
           order by t.updatedAt asc
           """)
    List<TransferEntity> findStuck(@Param("cutoff") Instant cutoff);
}
