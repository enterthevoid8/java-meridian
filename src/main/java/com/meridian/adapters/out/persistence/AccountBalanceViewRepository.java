package com.meridian.adapters.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface AccountBalanceViewRepository extends JpaRepository<AccountBalanceViewEntity, UUID> {
}
