package com.meridian.adapters.out.persistence;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/**
 * Rehydration fast-path: instead of folding the whole stream, load the latest
 * snapshot and fold only events with seq > snapshot.seq. Written every
 * `meridian.snapshot-every` events. Snapshots are a pure optimisation —
 * deleting this table loses nothing but speed.
 */
@Entity
@Table(name = "snapshots")
public class SnapshotEntity {

    @Id
    @Column(name = "aggregate_id")
    private UUID aggregateId;

    @Column(nullable = false)
    private long seq;

    @Column(nullable = false)
    private String state;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected SnapshotEntity() {}

    public SnapshotEntity(UUID aggregateId, long seq, String state, Instant createdAt) {
        this.aggregateId = aggregateId;
        this.seq = seq;
        this.state = state;
        this.createdAt = createdAt;
    }

    public UUID getAggregateId() { return aggregateId; }
    public long getSeq() { return seq; }
    public String getState() { return state; }
    public Instant getCreatedAt() { return createdAt; }

    public void update(long seq, String state, Instant at) {
        this.seq = seq;
        this.state = state;
        this.createdAt = at;
    }
}
