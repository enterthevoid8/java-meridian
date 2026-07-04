package com.meridian.adapters.out.persistence;

import com.meridian.domain.account.Account;
import com.meridian.domain.account.AccountEvent;
import com.meridian.domain.model.DomainExceptions.ConcurrencyConflict;
import com.meridian.domain.ports.AccountEventStore;
import com.meridian.domain.ports.EventEnvelope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The event store adapter. One method carries the whole write-side contract:
 *
 * <p>{@link #append} performs, in a single database transaction:</p>
 * <ol>
 *   <li>insert event rows at seq = expectedVersion+1, +2, ... — if a
 *       concurrent writer claimed those sequence numbers first, the
 *       UNIQUE(aggregate_id, seq) constraint aborts the transaction and we
 *       translate it to {@link ConcurrencyConflict};</li>
 *   <li>insert matching <strong>outbox</strong> rows (the Transactional
 *       Outbox pattern — event persistence and publication intent commit or
 *       roll back together, eliminating dual-write inconsistency);</li>
 *   <li>refresh the aggregate <strong>snapshot</strong> every N events.</li>
 * </ol>
 *
 * <p>{@code REQUIRES_NEW}? No — deliberately {@code MANDATORY}-ish default
 * propagation: append joins the caller's transaction, so a saga step that
 * fails after appending rolls the events back too.</p>
 */
@Component
public class JpaEventStore implements AccountEventStore {

    private static final Logger log = LoggerFactory.getLogger(JpaEventStore.class);

    private final EventRepository events;
    private final SnapshotRepository snapshots;
    private final OutboxRepository outbox;
    private final EventSerializer serializer;
    private final Clock clock;
    private final int snapshotEvery;

    public JpaEventStore(EventRepository events,
                         SnapshotRepository snapshots,
                         OutboxRepository outbox,
                         EventSerializer serializer,
                         Clock clock,
                         @Value("${meridian.snapshot-every:50}") int snapshotEvery) {
        this.events = events;
        this.snapshots = snapshots;
        this.outbox = outbox;
        this.serializer = serializer;
        this.clock = clock;
        this.snapshotEvery = snapshotEvery;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public long append(UUID aggregateId, long expectedVersion, List<AccountEvent> newEvents,
                       Account newState, String correlationId) {
        long seq = expectedVersion;
        try {
            for (AccountEvent event : newEvents) {
                seq++;
                String eventJson = serializer.eventToJson(event);
                events.save(new EventEntity(
                        aggregateId, seq, event.getClass().getSimpleName(),
                        eventJson, event.occurredAt(), correlationId));

                EventEnvelope envelope = new EventEnvelope(
                        aggregateId, seq, event, event.occurredAt(), correlationId);
                outbox.save(new OutboxEntity(
                        aggregateId, seq, serializer.envelopeToJson(envelope), Instant.now(clock)));
            }
            // Force the INSERTs now so a unique-constraint violation surfaces
            // here (inside our try) rather than at commit time.
            events.flush();
        } catch (DataIntegrityViolationException raced) {
            throw new ConcurrencyConflict(aggregateId, expectedVersion);
        }

        maybeSnapshot(aggregateId, seq, newState);
        return seq;
    }

    @Override
    @Transactional(readOnly = true)
    public Account load(UUID aggregateId) {
        // Snapshot fast-path: fold only events newer than the snapshot.
        SnapshotEntity snapshot = snapshots.findById(aggregateId).orElse(null);

        Account base;
        List<EventEntity> newer;
        if (snapshot != null) {
            base = serializer.snapshotFromJson(snapshot.getState());
            newer = events.findNewerThan(aggregateId, snapshot.getSeq());
        } else {
            base = Account.empty(aggregateId);
            newer = events.findByAggregateIdOrderBySeqAsc(aggregateId);
        }

        Account state = base;
        for (EventEntity row : newer) {
            state = state.evolve(serializer.eventFromJson(row.getPayload()));
        }
        return state;
    }

    @Override
    @Transactional(readOnly = true)
    public List<EventEnvelope> history(UUID aggregateId) {
        List<EventEnvelope> result = new ArrayList<>();
        for (EventEntity row : events.findByAggregateIdOrderBySeqAsc(aggregateId)) {
            result.add(new EventEnvelope(
                    row.getAggregateId(), row.getSeq(),
                    serializer.eventFromJson(row.getPayload()),
                    row.getOccurredAt(), row.getCorrelationId()));
        }
        return result;
    }

    private void maybeSnapshot(UUID aggregateId, long version, Account state) {
        if (version % snapshotEvery != 0) {
            return;
        }
        String json = serializer.snapshotToJson(state);
        Instant now = Instant.now(clock);
        snapshots.findById(aggregateId).ifPresentOrElse(
                existing -> {
                    existing.update(version, json, now);
                    snapshots.save(existing);
                },
                () -> snapshots.save(new SnapshotEntity(aggregateId, version, json, now)));
        log.debug("Snapshot written for {} at seq {}", aggregateId, version);
    }
}
