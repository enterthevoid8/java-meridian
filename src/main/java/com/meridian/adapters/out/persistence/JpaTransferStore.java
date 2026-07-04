package com.meridian.adapters.out.persistence;

import com.meridian.domain.model.TransferState;
import com.meridian.domain.ports.TransferStore;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Saga persistence adapter. Note {@code REQUIRES_NEW} on {@link #transition}:
 * the saga's state record must commit <em>independently</em> of the account
 * command transactions around it — a saga IS a sequence of separate local
 * transactions, and gluing them into one would silently reintroduce the
 * distributed-transaction semantics the pattern exists to avoid.
 */
@Component
public class JpaTransferStore implements TransferStore {

    private final TransferRepository repository;
    private final Clock clock;

    public JpaTransferStore(TransferRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public TransferRecord create(UUID id, UUID from, UUID to, long amountMinor, String currency) {
        TransferEntity entity = new TransferEntity(
                id, from, to, amountMinor, currency, TransferState.PENDING.name(), Instant.now(clock));
        return toRecord(repository.save(entity));
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public TransferRecord transition(UUID id, TransferState newState, String lastError) {
        TransferEntity entity = repository.findById(id)
                .orElseThrow(() -> new IllegalStateException("Transfer vanished: " + id));
        entity.transition(newState.name(), lastError, Instant.now(clock));
        return toRecord(repository.save(entity));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<TransferRecord> find(UUID id) {
        return repository.findById(id).map(JpaTransferStore::toRecord);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TransferRecord> findStuck(Instant cutoff) {
        return repository.findStuck(cutoff).stream().map(JpaTransferStore::toRecord).toList();
    }

    private static TransferRecord toRecord(TransferEntity e) {
        return new TransferRecord(
                e.getId(), e.getFromAccount(), e.getToAccount(),
                e.getAmountMinor(), e.getCurrency(),
                TransferState.valueOf(e.getState()), e.getLastError(),
                e.getCreatedAt(), e.getUpdatedAt());
    }
}
