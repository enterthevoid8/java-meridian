package com.meridian;

import com.meridian.domain.account.Account;
import com.meridian.domain.account.AccountCommand;
import com.meridian.domain.account.AccountEvent;
import com.meridian.domain.model.AccountStatus;
import com.meridian.domain.model.DomainExceptions.*;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The payoff of pure functional event sourcing: full behavioural coverage of
 * the aggregate with NO Spring context, NO database, NO mocks. Every test is
 * the same shape — GIVEN a history of events, WHEN a command, THEN new events
 * (or a precise rejection).
 */
class AccountAggregateTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private final UUID id = UUID.randomUUID();

    // ── GIVEN / WHEN / THEN plumbing ────────────────────────────────────

    private Account given(AccountEvent... history) {
        return Account.rehydrate(id, List.of(history));
    }

    private AccountEvent opened(long initialMinor) {
        return new AccountEvent.AccountOpened(id, "USD", initialMinor, Instant.parse("2025-12-01T00:00:00Z"));
    }

    private AccountEvent deposited(long minor) {
        return new AccountEvent.MoneyDeposited(id, minor, "USD", "test", Instant.parse("2025-12-02T00:00:00Z"));
    }

    // ── Happy paths ─────────────────────────────────────────────────────

    @Test
    void openingProducesAccountOpened() {
        List<AccountEvent> events = given().decide(new AccountCommand.OpenAccount(id, "USD", 10_000), CLOCK);

        assertEquals(1, events.size());
        AccountEvent.AccountOpened e = assertInstanceOf(AccountEvent.AccountOpened.class, events.get(0));
        assertEquals(10_000, e.initialMinor());
    }

    @Test
    void withdrawWithinBalanceSucceeds() {
        Account account = given(opened(10_000));
        List<AccountEvent> events = account.decide(new AccountCommand.Withdraw(id, 4_000, "rent"), CLOCK);

        assertInstanceOf(AccountEvent.MoneyWithdrawn.class, events.get(0));
    }

    @Test
    void rehydrationFoldsHistoryIntoCorrectState() {
        Account account = given(opened(10_000), deposited(5_000), deposited(2_500));

        assertEquals(17_500, account.balance().minorUnits());
        assertEquals(AccountStatus.OPEN, account.status());
        assertEquals(3, account.version()); // version == events applied
    }

    @Test
    void exactBalanceWithdrawalIsAllowed() {
        Account account = given(opened(10_000));
        assertDoesNotThrow(() -> account.decide(new AccountCommand.Withdraw(id, 10_000, "all"), CLOCK));
    }

    // ── Business-rule rejections ────────────────────────────────────────

    @Test
    void cannotOpenTwice() {
        Account account = given(opened(0));
        assertThrows(AccountAlreadyExists.class,
                () -> account.decide(new AccountCommand.OpenAccount(id, "USD", 0), CLOCK));
    }

    @Test
    void overdraftIsRejectedWithPreciseError() {
        Account account = given(opened(1_000));
        InsufficientFunds error = assertThrows(InsufficientFunds.class,
                () -> account.decide(new AccountCommand.Withdraw(id, 1_001, "too much"), CLOCK));
        assertTrue(error.getMessage().contains("10.01"));
    }

    @Test
    void closedAccountRejectsAllMoneyMovement() {
        Account account = given(opened(1_000)).evolve(
                new AccountEvent.AccountClosed(id, Instant.parse("2025-12-03T00:00:00Z")));

        assertThrows(AccountNotOpen.class,
                () -> account.decide(new AccountCommand.Deposit(id, 100, "x"), CLOCK));
        assertThrows(AccountNotOpen.class,
                () -> account.decide(new AccountCommand.Withdraw(id, 100, "x"), CLOCK));
    }

    @Test
    void nonPositiveAmountsAreRejected() {
        Account account = given(opened(1_000));
        assertThrows(InvalidAmount.class,
                () -> account.decide(new AccountCommand.Deposit(id, 0, "x"), CLOCK));
        assertThrows(InvalidAmount.class,
                () -> account.decide(new AccountCommand.Withdraw(id, -5, "x"), CLOCK));
    }

    @Test
    void commandsOnNonexistentAccountAreRejected() {
        assertThrows(AccountNotOpen.class,
                () -> given().decide(new AccountCommand.Deposit(id, 100, "x"), CLOCK));
    }

    // ── Determinism: the property event sourcing depends on ────────────

    @Test
    void evolveIsDeterministic_sameHistorySameState() {
        List<AccountEvent> history = new ArrayList<>();
        history.add(opened(10_000));
        for (int i = 0; i < 100; i++) {
            history.add(deposited(7));
        }
        Account first = Account.rehydrate(id, history);
        Account second = Account.rehydrate(id, history);

        assertEquals(first, second); // records: structural equality for free
        assertEquals(10_700, first.balance().minorUnits());
    }
}
