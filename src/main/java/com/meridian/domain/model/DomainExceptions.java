package com.meridian.domain.model;

import java.util.UUID;

/**
 * Domain exceptions, grouped. Each maps to a precise HTTP status at the REST
 * edge (see GlobalExceptionHandler) — the domain itself knows nothing of HTTP.
 */
public final class DomainExceptions {

    private DomainExceptions() {}

    /** Base type so callers can catch "any business rule violation" (→ 422). */
    public abstract static class BusinessRuleViolation extends RuntimeException {
        protected BusinessRuleViolation(String message) { super(message); }
    }

    public static final class AccountNotFound extends RuntimeException {
        public AccountNotFound(UUID id) { super("Account not found: " + id); }
    }

    public static final class AccountAlreadyExists extends BusinessRuleViolation {
        public AccountAlreadyExists(UUID id) { super("Account already exists: " + id); }
    }

    public static final class AccountNotOpen extends BusinessRuleViolation {
        public AccountNotOpen(UUID id, AccountStatus status) {
            super("Account %s is %s, expected OPEN".formatted(id, status));
        }
    }

    public static final class InsufficientFunds extends BusinessRuleViolation {
        public InsufficientFunds(UUID id, Money balance, Money requested) {
            super("Insufficient funds on %s: balance %s, requested %s".formatted(id, balance, requested));
        }
    }

    public static final class InvalidAmount extends BusinessRuleViolation {
        public InvalidAmount(String message) { super(message); }
    }

    /**
     * Optimistic-concurrency conflict: another writer appended events to the
     * same aggregate between our load and our append. The command service
     * retries a bounded number of times; if it still fails, the API returns 409.
     */
    public static final class ConcurrencyConflict extends RuntimeException {
        public ConcurrencyConflict(UUID aggregateId, long expectedVersion) {
            super("Concurrent modification of aggregate %s (expected version %d)"
                    .formatted(aggregateId, expectedVersion));
        }
    }
}
