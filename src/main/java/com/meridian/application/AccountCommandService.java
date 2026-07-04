package com.meridian.application;

import com.meridian.domain.account.Account;
import com.meridian.domain.account.AccountCommand;
import com.meridian.domain.account.AccountEvent;
import com.meridian.domain.model.DomainExceptions.ConcurrencyConflict;
import com.meridian.domain.ports.AccountEventStore;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

/**
 * The write side of CQRS, condensed to one loop:
 *
 * <pre>   load → decide → append(expectedVersion)</pre>
 *
 * <p>Concurrency model: no pessimistic locks anywhere. If two commands race on
 * the same account, both load version N; the first append wins, the second
 * hits the event store's UNIQUE(aggregate_id, seq) constraint and gets a
 * {@link ConcurrencyConflict}. We simply reload and re-decide — the business
 * rules re-run against fresh state, so a withdrawal that no longer fits the
 * balance correctly fails on retry. Bounded at {@value #MAX_RETRIES} attempts,
 * then the conflict surfaces to the API as 409.</p>
 */
@Service
public class AccountCommandService {

    private static final Logger log = LoggerFactory.getLogger(AccountCommandService.class);
    private static final int MAX_RETRIES = 3;

    private final AccountEventStore eventStore;
    private final Clock clock;
    private final MeterRegistry metrics;

    public AccountCommandService(AccountEventStore eventStore, Clock clock, MeterRegistry metrics) {
        this.eventStore = eventStore;
        this.clock = clock;
        this.metrics = metrics;
    }

    /**
     * Execute a command against an aggregate.
     *
     * @return the aggregate state AFTER the command's events were applied.
     */
    @Transactional
    public Account execute(UUID accountId, AccountCommand command) {
        ConcurrencyConflict lastConflict = null;

        for (int attempt = 1; attempt <= MAX_RETRIES; attempt++) {
            Account current = eventStore.load(accountId);
            List<AccountEvent> events = current.decide(command, clock);

            Account next = current;
            for (AccountEvent event : events) {
                next = next.evolve(event);
            }

            try {
                eventStore.append(accountId, current.version(), events, next, MDC.get("correlationId"));
                metrics.counter("meridian.commands", "type", command.getClass().getSimpleName(),
                        "outcome", "accepted").increment();
                return next;
            } catch (ConcurrencyConflict conflict) {
                lastConflict = conflict;
                metrics.counter("meridian.commands.conflicts").increment();
                log.warn("Optimistic conflict on {} (attempt {}/{}), retrying", accountId, attempt, MAX_RETRIES);
            }
        }
        throw lastConflict;
    }
}
