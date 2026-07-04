package com.meridian.domain.ports;

import com.meridian.domain.model.TransferState;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Port: durable saga state for money transfers.
 *
 * The orchestrator persists every state transition BEFORE acting on it, so a
 * crash mid-saga leaves a resumable record instead of lost money. The recovery
 * scheduler queries {@link #findStuck} to re-drive interrupted sagas.
 */
public interface TransferStore {

    TransferRecord create(UUID id, UUID from, UUID to, long amountMinor, String currency);

    TransferRecord transition(UUID id, TransferState newState, String lastError);

    Optional<TransferRecord> find(UUID id);

    /** Non-terminal transfers untouched since {@code cutoff} — crash victims. */
    List<TransferRecord> findStuck(Instant cutoff);

    record TransferRecord(
            UUID id, UUID fromAccount, UUID toAccount,
            long amountMinor, String currency,
            TransferState state, String lastError,
            Instant createdAt, Instant updatedAt) {
    }
}
