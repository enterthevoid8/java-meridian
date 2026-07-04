package com.meridian.adapters.out.persistence;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/**
 * Transactional Outbox row. Inserted in the SAME database transaction as its
 * event — so "event stored" and "event scheduled for publication" cannot
 * diverge (the dual-write problem, solved). The OutboxRelay drains pending
 * rows to the EventPublisher port and stamps published_at.
 */
@Entity
@Table(name = "outbox")
public class OutboxEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "aggregate_id", nullable = false)
    private UUID aggregateId;

    @Column(nullable = false)
    private long seq;

    @Column(nullable = false)
    private String payload;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    protected OutboxEntity() {}

    public OutboxEntity(UUID aggregateId, long seq, String payload, Instant createdAt) {
        this.aggregateId = aggregateId;
        this.seq = seq;
        this.payload = payload;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public UUID getAggregateId() { return aggregateId; }
    public long getSeq() { return seq; }
    public String getPayload() { return payload; }
    public Instant getPublishedAt() { return publishedAt; }
    public void markPublished(Instant at) { this.publishedAt = at; }
}
