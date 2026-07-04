package com.meridian.application;

import com.meridian.domain.account.AccountCommand;
import com.meridian.domain.model.DomainExceptions.ConcurrencyConflict;
import com.meridian.domain.model.TransferState;
import com.meridian.domain.ports.TransferStore;
import com.meridian.domain.ports.TransferStore.TransferRecord;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Orchestration-based Saga for money transfers.
 *
 * <p>Why a saga at all? A transfer touches TWO aggregates (source and target
 * accounts). Event-sourced aggregates are separate consistency boundaries —
 * there is deliberately no cross-aggregate ACID transaction. So the transfer
 * becomes a sequence of local transactions with a compensating action:</p>
 *
 * <pre>
 *   1. persist PENDING
 *   2. withdraw(source)  → persist DEBITED        (local tx #1)
 *   3. deposit(target)   → persist COMPLETED      (local tx #2)
 *   compensation: if step 3 fails business rules → COMPENSATING →
 *                 deposit(source) refund → COMPENSATED
 * </pre>
 *
 * <p><strong>Crash safety:</strong> every state transition is persisted BEFORE
 * the next action runs. If the process dies between steps, the transfer sits
 * in DEBITED or COMPENSATING, and {@link #recoverStuckTransfers()} re-drives
 * it. The account commands are naturally idempotent per saga because each
 * saga step uses a unique reference ("TRF-&lt;id&gt;-CREDIT" etc.) — repeated
 * recovery of an already-applied step is detectable in the transaction view
 * and, more importantly, the state machine only re-executes the step that
 * hadn't yet transitioned.</p>
 */
@Service
public class TransferOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(TransferOrchestrator.class);

    private final TransferStore transfers;
    private final AccountCommandService accounts;
    private final Clock clock;
    private final MeterRegistry metrics;
    private final long stuckAfterSeconds;

    public TransferOrchestrator(TransferStore transfers,
                                AccountCommandService accounts,
                                Clock clock,
                                MeterRegistry metrics,
                                @Value("${meridian.transfer.stuck-after-seconds:30}") long stuckAfterSeconds) {
        this.transfers = transfers;
        this.accounts = accounts;
        this.clock = clock;
        this.metrics = metrics;
        this.stuckAfterSeconds = stuckAfterSeconds;
    }

    /** Entry point from the REST edge. Returns immediately-driven final/current state. */
    public TransferRecord initiate(UUID from, UUID to, long amountMinor, String currency) {
        UUID id = UUID.randomUUID();
        TransferRecord record = transfers.create(id, from, to, amountMinor, currency);
        log.info("Transfer {} initiated: {} -> {} ({} {})", id, from, to, amountMinor, currency);
        return drive(record);
    }

    /**
     * Advance the state machine as far as it can go. Called on initiation and
     * by the recovery scheduler — same code path for both, which is what makes
     * recovery trustworthy.
     */
    public TransferRecord drive(TransferRecord t) {
        TransferRecord current = t;
        // Budgeted loop: a happy-path saga needs 2 steps; the budget stops a
        // persistently-contended step from hot-looping here. Anything left
        // non-terminal is picked up by recoverStuckTransfers() later.
        for (int budget = 0; budget < 5 && !current.state().isTerminal(); budget++) {
            TransferRecord next = step(current);
            if (next.state() == current.state()) {
                break; // no progress (transient failure) — defer to recovery
            }
            current = next;
        }
        metrics.counter("meridian.transfers", "outcome", current.state().name()).increment();
        return current;
    }

    private TransferRecord step(TransferRecord t) {
        return switch (t.state()) {

            case PENDING -> {
                try {
                    accounts.execute(t.fromAccount(), new AccountCommand.Withdraw(
                            t.fromAccount(), t.amountMinor(), ref(t, "DEBIT")));
                    yield transfers.transition(t.id(), TransferState.DEBITED, null);
                } catch (ConcurrencyConflict e) {
                    // transient — leave PENDING, recovery will retry
                    log.warn("Transfer {} debit hit contention, will retry", t.id());
                    yield transfers.find(t.id()).orElse(t);
                } catch (RuntimeException businessRejection) {
                    // insufficient funds / closed account: nothing moved, terminal fail
                    yield transfers.transition(t.id(), TransferState.FAILED,
                            "debit rejected: " + businessRejection.getMessage());
                }
            }

            case DEBITED -> {
                try {
                    accounts.execute(t.toAccount(), new AccountCommand.Deposit(
                            t.toAccount(), t.amountMinor(), ref(t, "CREDIT")));
                    yield transfers.transition(t.id(), TransferState.COMPLETED, null);
                } catch (ConcurrencyConflict e) {
                    log.warn("Transfer {} credit hit contention, will retry", t.id());
                    yield transfers.find(t.id()).orElse(t);
                } catch (RuntimeException businessRejection) {
                    // money already left the source — MUST compensate
                    log.warn("Transfer {} credit rejected ({}), compensating",
                            t.id(), businessRejection.getMessage());
                    yield transfers.transition(t.id(), TransferState.COMPENSATING,
                            "credit rejected: " + businessRejection.getMessage());
                }
            }

            case COMPENSATING -> {
                try {
                    accounts.execute(t.fromAccount(), new AccountCommand.Deposit(
                            t.fromAccount(), t.amountMinor(), ref(t, "REFUND")));
                    yield transfers.transition(t.id(), TransferState.COMPENSATED, t.lastError());
                } catch (RuntimeException e) {
                    // refund failed (e.g. contention) — stay COMPENSATING; recovery retries.
                    // A refund can never be *business*-rejected into oblivion: the source
                    // account accepted a withdrawal moments ago, so it exists and was OPEN.
                    log.error("Transfer {} refund attempt failed, will retry: {}", t.id(), e.getMessage());
                    yield transfers.find(t.id()).orElse(t);
                }
            }

            // isTerminal() guards the loop; these are unreachable but the
            // switch must be exhaustive — and honesty beats a default branch.
            case COMPLETED, COMPENSATED, FAILED -> t;
        };
    }

    /**
     * Crash recovery: re-drive transfers stuck in a non-terminal state.
     * Runs on a virtual thread (spring.threads.virtual.enabled=true).
     */
    @Scheduled(fixedDelayString = "${meridian.transfer.recovery-interval-ms:15000}")
    public void recoverStuckTransfers() {
        Instant cutoff = Instant.now(clock).minus(Duration.ofSeconds(stuckAfterSeconds));
        List<TransferRecord> stuck = transfers.findStuck(cutoff);
        if (!stuck.isEmpty()) {
            log.info("Recovering {} stuck transfer(s)", stuck.size());
            stuck.forEach(this::drive);
        }
    }

    private static String ref(TransferRecord t, String leg) {
        return "TRF-" + t.id() + "-" + leg;
    }
}
