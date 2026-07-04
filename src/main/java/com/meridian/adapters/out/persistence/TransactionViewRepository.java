package com.meridian.adapters.out.persistence;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface TransactionViewRepository extends JpaRepository<TransactionViewEntity, Long> {

    List<TransactionViewEntity> findByAccountIdOrderByOccurredAtDesc(UUID accountId, Pageable page);
}
