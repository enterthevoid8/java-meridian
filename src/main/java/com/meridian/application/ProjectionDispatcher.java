package com.meridian.application;

import com.meridian.adapters.out.persistence.AccountBalanceViewEntity;
import com.meridian.adapters.out.persistence.AccountBalanceViewRepository;
import com.meridian.adapters.out.persistence.TransactionViewEntity;
import com.meridian.adapters.out.persistence.TransactionViewRepository;
import com.meridian.domain.account.AccountEvent;
import com.meridian.domain.ports.EventEnvelope;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The read side of CQRS: folds the event stream into query-optimized views.
 *
 * <p>Both transport adapters funnel here — the Kafka consumer (production)
 * and the in-process listener (standalone) — so projection logic exists
 * exactly once regardless of how events travel.</p>
 *
 * <p><strong>Idempotency:</strong> event delivery is at-least-once (the outbox
 * relay may re-publish after a crash; Kafka may redeliver on rebalance). Each
 * view row carries {@code lastSeq}, and any envelope at or below the watermark
 * is skipped. The transaction view gets the same property structurally from
 * its UNIQUE(account_id, seq) constraint.</p>
 *
 * <p><strong>Exhaustiveness:</strong> the switch below has no default branch
 * on purpose. Add a fifth {@link AccountEvent} and this file stops compiling —
 * the compiler, not a code review, guarantees projections stay complete.</p>
 */
@Service
public class ProjectionDispatcher {

    private static final Logger log = LoggerFactory.getLogger(ProjectionDispatcher.class);

    private final AccountBalanceViewRepository balances;
    private final TransactionViewRepository transactions;
    private final TransactionFeed feed;
    private final MeterRegistry metrics;

    public ProjectionDispatcher(AccountBalanceViewRepository balances,
                                TransactionViewRepository transactions,
                                TransactionFeed feed,
                                MeterRegistry metrics) {
        this.balances = balances;
        this.transactions = transactions;
        this.feed = feed;
        this.metrics = metrics;
    }

    @Transactional
    public void dispatch(EventEnvelope envelope) {
        AccountBalanceViewEntity view = balances.findById(envelope.aggregateId()).orElse(null);

        // Idempotency watermark: skip anything we've already folded in.
        if (view != null && view.getLastSeq() >= envelope.sequence()) {
            metrics.counter("meridian.projections", "outcome", "duplicate_skipped").increment();
            return;
        }

        switch (envelope.event()) {

            case AccountEvent.AccountOpened e -> {
                AccountBalanceViewEntity fresh = new AccountBalanceViewEntity(
                        e.accountId(), e.currency(), e.initialMinor(), "OPEN",
                        envelope.sequence(), e.occurredAt());
                balances.save(fresh);
                recordTransaction(envelope, "OPENED", e.initialMinor(), e.currency(), "initial deposit");
            }

            case AccountEvent.MoneyDeposited e -> {
                requireView(view, envelope);
                view.setBalanceMinor(view.getBalanceMinor() + e.amountMinor());
                view.setLastSeq(envelope.sequence());
                view.setUpdatedAt(e.occurredAt());
                recordTransaction(envelope, "DEPOSIT", e.amountMinor(), e.currency(), e.reference());
            }

            case AccountEvent.MoneyWithdrawn e -> {
                requireView(view, envelope);
                view.setBalanceMinor(view.getBalanceMinor() - e.amountMinor());
                view.setLastSeq(envelope.sequence());
                view.setUpdatedAt(e.occurredAt());
                recordTransaction(envelope, "WITHDRAWAL", e.amountMinor(), e.currency(), e.reference());
            }

            case AccountEvent.AccountClosed e -> {
                requireView(view, envelope);
                view.setStatus("CLOSED");
                view.setLastSeq(envelope.sequence());
                view.setUpdatedAt(e.occurredAt());
                recordTransaction(envelope, "CLOSED", 0, view.getCurrency(), null);
            }
        }

        metrics.counter("meridian.projections", "outcome", "applied").increment();
        feed.push(envelope); // live SSE stream for connected clients
    }

    private void recordTransaction(EventEnvelope env, String kind, long amountMinor,
                                   String currency, String reference) {
        // Structural idempotency: UNIQUE(account_id, seq) — an insert of an
        // already-projected event would violate it, but the watermark check
        // above prevents us from ever getting that far.
        transactions.save(new TransactionViewEntity(
                env.aggregateId(), env.sequence(), kind, amountMinor, currency,
                reference, env.event().occurredAt()));
    }

    private void requireView(AccountBalanceViewEntity view, EventEnvelope env) {
        if (view == null) {
            // Out-of-order delivery before AccountOpened was projected.
            // The outbox relay publishes in sequence order, so this signals a
            // real defect — fail loudly rather than corrupt the view.
            throw new IllegalStateException("Projection gap: no view for %s at seq %d"
                    .formatted(env.aggregateId(), env.sequence()));
        }
    }
}
