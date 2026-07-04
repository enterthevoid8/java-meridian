package com.meridian.domain.account;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import java.time.Instant;
import java.util.UUID;

/**
 * Everything that can ever happen to an Account — the complete, closed
 * vocabulary of the event store.
 *
 * <p><strong>Sealed</strong> is doing real work here: projections and the
 * aggregate's {@code evolve()} use pattern-matching {@code switch} over this
 * interface <em>without a default branch</em>. Add a new event type and the
 * compiler forces every consumer to handle it — exhaustiveness as a design
 * tool, not a lint rule.</p>
 *
 * <p>Events are <strong>facts</strong>: immutable records, named in past
 * tense, never validated (validation happened before they were emitted) and
 * never deleted. The Jackson annotations give each fact a stable wire name so
 * the JSON in the event store survives refactors of Java class names.</p>
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "kind")
@JsonSubTypes({
        @JsonSubTypes.Type(value = AccountEvent.AccountOpened.class, name = "AccountOpened"),
        @JsonSubTypes.Type(value = AccountEvent.MoneyDeposited.class, name = "MoneyDeposited"),
        @JsonSubTypes.Type(value = AccountEvent.MoneyWithdrawn.class, name = "MoneyWithdrawn"),
        @JsonSubTypes.Type(value = AccountEvent.AccountClosed.class, name = "AccountClosed")
})
public sealed interface AccountEvent {

    UUID accountId();
    Instant occurredAt();

    record AccountOpened(UUID accountId, String currency, long initialMinor, Instant occurredAt)
            implements AccountEvent {}

    record MoneyDeposited(UUID accountId, long amountMinor, String currency, String reference, Instant occurredAt)
            implements AccountEvent {}

    record MoneyWithdrawn(UUID accountId, long amountMinor, String currency, String reference, Instant occurredAt)
            implements AccountEvent {}

    record AccountClosed(UUID accountId, Instant occurredAt)
            implements AccountEvent {}
}
