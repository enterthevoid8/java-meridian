package com.meridian.adapters.out.persistence;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/**
 * One row = one immutable fact. The UNIQUE(aggregate_id, seq) constraint
 * (created by Flyway) IS the optimistic-concurrency mechanism: two writers
 * appending seq N+1 to the same stream — exactly one insert survives.
 */
@Entity
@Table(name = "events")
public class EventEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "aggregate_id", nullable = false)
    private UUID aggregateId;

    @Column(nullable = false)
    private long seq;

    @Column(name = "event_type", nullable = false, length = 80)
    private String eventType;

    @Column(nullable = false)
    private String payload;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(name = "correlation_id", length = 64)
    private String correlationId;

    protected EventEntity() {} // JPA

    public EventEntity(UUID aggregateId, long seq, String eventType, String payload,
                       Instant occurredAt, String correlationId) {
        this.aggregateId = aggregateId;
        this.seq = seq;
        this.eventType = eventType;
        this.payload = payload;
        this.occurredAt = occurredAt;
        this.correlationId = correlationId;
    }

    public Long getId() { return id; }
    public UUID getAggregateId() { return aggregateId; }
    public long getSeq() { return seq; }
    public String getEventType() { return eventType; }
    public String getPayload() { return payload; }
    public Instant getOccurredAt() { return occurredAt; }
    public String getCorrelationId() { return correlationId; }
}
