package com.meridian.adapters.out.persistence;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/**
 * CQRS read model: current balance per account. Disposable — truncate the
 * table and replay the event stream to rebuild it. `lastSeq` is the
 * projection's idempotency watermark.
 */
@Entity
@Table(name = "account_balance_view")
public class AccountBalanceViewEntity {

    @Id
    @Column(name = "account_id")
    private UUID accountId;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "balance_minor", nullable = false)
    private long balanceMinor;

    @Column(nullable = false, length = 12)
    private String status;

    @Column(name = "last_seq", nullable = false)
    private long lastSeq;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AccountBalanceViewEntity() {}

    public AccountBalanceViewEntity(UUID accountId, String currency, long balanceMinor,
                                    String status, long lastSeq, Instant updatedAt) {
        this.accountId = accountId;
        this.currency = currency;
        this.balanceMinor = balanceMinor;
        this.status = status;
        this.lastSeq = lastSeq;
        this.updatedAt = updatedAt;
    }

    public UUID getAccountId() { return accountId; }
    public String getCurrency() { return currency; }
    public long getBalanceMinor() { return balanceMinor; }
    public String getStatus() { return status; }
    public long getLastSeq() { return lastSeq; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void setBalanceMinor(long balanceMinor) { this.balanceMinor = balanceMinor; }
    public void setStatus(String status) { this.status = status; }
    public void setLastSeq(long lastSeq) { this.lastSeq = lastSeq; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
