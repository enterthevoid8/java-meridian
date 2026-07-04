package com.meridian.domain.account;

import com.meridian.domain.model.AccountStatus;
import com.meridian.domain.model.DomainExceptions.AccountAlreadyExists;
import com.meridian.domain.model.DomainExceptions.AccountNotOpen;
import com.meridian.domain.model.DomainExceptions.InsufficientFunds;
import com.meridian.domain.model.DomainExceptions.InvalidAmount;
import com.meridian.domain.model.Money;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The Account aggregate, written as a <strong>pure functional fold</strong>.
 *
 * <p>Two operations, strictly separated:</p>
 * <ul>
 *   <li>{@link #decide(AccountCommand, Clock)} — validates a command against
 *       current state and returns the events it produces. This is the ONLY
 *       place business rules live. It may throw; it never mutates.</li>
 *   <li>{@link #evolve(AccountEvent)} — applies a fact and returns the
 *       <em>next</em> state (this record is immutable). It never validates
 *       and never throws: events are history, and history is not negotiable.
 *       If evolve could reject an event, replaying the store could fail —
 *       which would mean the bank has records it cannot read.</li>
 * </ul>
 *
 * <p>Because both functions are pure, unit tests need no mocks and no Spring:
 * given events → when command → then events (see AccountAggregateTest).</p>
 *
 * <p>This record has ZERO framework imports — enforced by ArchitectureTest.</p>
 *
 * @param version last applied event sequence (0 = brand new). Used as the
 *                expected-version for optimistic concurrency on append.
 */
public record Account(UUID id, Money balance, AccountStatus status, long version) {

    public static Account empty(UUID id) {
        return new Account(id, null, AccountStatus.NONE, 0);
    }

    /** Left-fold history into current state. */
    public static Account rehydrate(UUID id, Iterable<AccountEvent> history) {
        Account state = empty(id);
        for (AccountEvent event : history) {
            state = state.evolve(event);
        }
        return state;
    }

    // ─────────────────────────────────────────────────────────────────────
    //  DECIDE — command → events (business rules; may reject)
    // ─────────────────────────────────────────────────────────────────────

    public List<AccountEvent> decide(AccountCommand command, Clock clock) {
        Instant now = Instant.now(clock);

        return switch (command) {

            case AccountCommand.OpenAccount c -> {
                if (status != AccountStatus.NONE) {
                    throw new AccountAlreadyExists(id);
                }
                if (c.initialMinor() < 0) {
                    throw new InvalidAmount("Initial deposit cannot be negative");
                }
                yield List.of(new AccountEvent.AccountOpened(id, c.currency(), c.initialMinor(), now));
            }

            case AccountCommand.Deposit c -> {
                requireOpen();
                requirePositive(c.amountMinor());
                yield List.of(new AccountEvent.MoneyDeposited(
                        id, c.amountMinor(), balance.currency(), c.reference(), now));
            }

            case AccountCommand.Withdraw c -> {
                requireOpen();
                requirePositive(c.amountMinor());
                Money requested = new Money(c.amountMinor(), balance.currency());
                if (!balance.covers(requested)) {
                    throw new InsufficientFunds(id, balance, requested);
                }
                yield List.of(new AccountEvent.MoneyWithdrawn(
                        id, c.amountMinor(), balance.currency(), c.reference(), now));
            }

            case AccountCommand.CloseAccount c -> {
                requireOpen();
                yield List.of(new AccountEvent.AccountClosed(id, now));
            }
        };
    }

    // ─────────────────────────────────────────────────────────────────────
    //  EVOLVE — event → next state (no validation; never throws)
    // ─────────────────────────────────────────────────────────────────────

    public Account evolve(AccountEvent event) {
        long nextVersion = version + 1;

        return switch (event) {

            case AccountEvent.AccountOpened e ->
                    new Account(id, new Money(e.initialMinor(), e.currency()), AccountStatus.OPEN, nextVersion);

            case AccountEvent.MoneyDeposited e ->
                    new Account(id, balance.plus(new Money(e.amountMinor(), e.currency())), status, nextVersion);

            case AccountEvent.MoneyWithdrawn e ->
                    new Account(id, balance.minus(new Money(e.amountMinor(), e.currency())), status, nextVersion);

            case AccountEvent.AccountClosed e ->
                    new Account(id, balance, AccountStatus.CLOSED, nextVersion);
        };
    }

    // ─────────────────────────────────────────────────────────────────────

    private void requireOpen() {
        if (status != AccountStatus.OPEN) {
            throw new AccountNotOpen(id, status);
        }
    }

    private static void requirePositive(long amountMinor) {
        if (amountMinor <= 0) {
            throw new InvalidAmount("Amount must be positive, got " + amountMinor);
        }
    }
}
