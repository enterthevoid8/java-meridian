package com.meridian.adapters.out.persistence;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/** CQRS read model: flat, query-friendly transaction history per account. */
@Entity
@Table(name = "transaction_view")
public class TransactionViewEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false)
    private UUID accountId;

    @Column(nullable = false)
    private long seq;

    @Column(nullable = false, length = 20)
    private String kind;

    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(length = 120)
    private String reference;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    protected TransactionViewEntity() {}

    public TransactionViewEntity(UUID accountId, long seq, String kind, long amountMinor,
                                 String currency, String reference, Instant occurredAt) {
        this.accountId = accountId;
        this.seq = seq;
        this.kind = kind;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.reference = reference;
        this.occurredAt = occurredAt;
    }

    public Long getId() { return id; }
    public UUID getAccountId() { return accountId; }
    public long getSeq() { return seq; }
    public String getKind() { return kind; }
    public long getAmountMinor() { return amountMinor; }
    public String getCurrency() { return currency; }
    public String getReference() { return reference; }
    public Instant getOccurredAt() { return occurredAt; }
}
