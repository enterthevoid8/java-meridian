package com.meridian.domain.ports;

import com.meridian.domain.account.Account;
import com.meridian.domain.account.AccountEvent;
import com.meridian.domain.model.DomainExceptions.ConcurrencyConflict;

import java.util.List;
import java.util.UUID;

/**
 * Port: the append-only event store — the system of record.
 *
 * The write side of CQRS talks ONLY to this interface. The JPA adapter behind
 * it also writes the transactional outbox and periodic snapshots, but those
 * are implementation details invisible to the domain.
 */
public interface AccountEventStore {

    /**
     * Append new events with optimistic concurrency.
     *
     * @param expectedVersion the aggregate version the caller loaded; if
     *                        another writer got there first, the store's
     *                        UNIQUE(aggregate_id, seq) constraint fires and
     *                        this throws {@link ConcurrencyConflict}.
     * @param newState        the aggregate state AFTER applying {@code events};
     *                        used for periodic snapshotting.
     * @return the new aggregate version
     */
    long append(UUID aggregateId, long expectedVersion, List<AccountEvent> events,
                Account newState, String correlationId) throws ConcurrencyConflict;

    /** Rehydrate current state: snapshot fast-path + newer events, folded. */
    Account load(UUID aggregateId);

    /** Full stream (for the strong-consistency read path and debugging). */
    List<EventEnvelope> history(UUID aggregateId);
}
