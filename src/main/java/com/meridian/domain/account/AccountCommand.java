package com.meridian.domain.account;

import java.util.UUID;

/**
 * Commands are <em>intents</em> — requests that may be rejected. Contrast with
 * {@link AccountEvent}s, which are facts that already happened.
 *
 * <p>The command/event asymmetry is the core of event sourcing:
 * {@code decide(command) -> events} can throw; {@code evolve(event) -> state}
 * never can.</p>
 */
public sealed interface AccountCommand {

    record OpenAccount(UUID accountId, String currency, long initialMinor) implements AccountCommand {}

    record Deposit(UUID accountId, long amountMinor, String reference) implements AccountCommand {}

    record Withdraw(UUID accountId, long amountMinor, String reference) implements AccountCommand {}

    record CloseAccount(UUID accountId) implements AccountCommand {}
}
