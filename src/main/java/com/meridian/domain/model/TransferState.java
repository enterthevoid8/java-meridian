package com.meridian.domain.model;

/**
 * Saga state machine for a money transfer (orchestration-based saga).
 *
 * <pre>
 *  PENDING ──debit ok──▶ DEBITED ──credit ok──▶ COMPLETED
 *     │                     │
 *     │ debit fails         │ credit fails
 *     ▼                     ▼
 *   FAILED            COMPENSATING ──refund ok──▶ COMPENSATED
 * </pre>
 *
 * DEBITED and COMPENSATING are the dangerous intermediate states: money has
 * left the source account but the saga isn't finished. A recovery scheduler
 * re-drives any transfer stuck in these states (crash-safety).
 */
public enum TransferState {
    PENDING, DEBITED, COMPLETED, COMPENSATING, COMPENSATED, FAILED;

    public boolean isTerminal() {
        return this == COMPLETED || this == COMPENSATED || this == FAILED;
    }
}
