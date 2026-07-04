package com.meridian.application;

import com.meridian.adapters.out.persistence.AccountBalanceViewEntity;
import com.meridian.adapters.out.persistence.TransactionViewEntity;
import com.meridian.domain.ports.FxRatePort;
import com.meridian.domain.ports.FxRatePort.FxQuote;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Account statement = three independent lookups (balance view, recent
 * transactions, live FX quote) that have no business being sequential.
 *
 * <p>This is the Java 21 virtual-thread showcase: we spin up one virtual
 * thread <em>per subtask, per request</em> — a pattern that would exhaust a
 * platform-thread pool instantly and is completely free with Loom. The
 * try-with-resources on the executor gives structured lifetime: no subtask
 * outlives the request that spawned it.</p>
 *
 * <p>Failure isolation is deliberate too: the FX leg calls an external
 * provider, so it gets its own timeout and degrades to {@code null} rather
 * than failing the whole statement. The FX adapter underneath additionally
 * has a Resilience4j circuit breaker — two independent layers of defence.</p>
 */
@Service
public class StatementService {

    private final AccountQueryService queries;
    private final FxRatePort fxRates;

    public StatementService(AccountQueryService queries, FxRatePort fxRates) {
        this.queries = queries;
        this.fxRates = fxRates;
    }

    public Statement generate(UUID accountId) {
        try (ExecutorService scope = Executors.newVirtualThreadPerTaskExecutor()) {

            Future<AccountBalanceViewEntity> balanceF =
                    scope.submit(() -> queries.eventualView(accountId));
            Future<List<TransactionViewEntity>> transactionsF =
                    scope.submit(() -> queries.recentTransactions(accountId, 20));

            // Kick off FX only after we know the currency? No — we optimistically
            // need the balance first for that. Fetch balance, then quote and
            // transactions still overlap. (Small dependency graph, made explicit.)
            AccountBalanceViewEntity balance = get(balanceF, 5);

            Future<FxQuote> fxF = scope.submit(() ->
                    "USD".equals(balance.getCurrency())
                            ? fxRates.quote("USD", "INR")
                            : fxRates.quote(balance.getCurrency(), "USD"));

            List<TransactionViewEntity> transactions = get(transactionsF, 5);
            FxQuote fx = getOrNull(fxF, 3); // degraded statement beats no statement

            return new Statement(balance, transactions, fx);
        }
    }

    private static <T> T get(Future<T> future, int seconds) {
        try {
            return future.get(seconds, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted assembling statement", e);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new IllegalStateException("Statement subtask timed out", e);
        } catch (java.util.concurrent.ExecutionException e) {
            if (e.getCause() instanceof RuntimeException re) {
                throw re; // preserve domain exceptions (e.g. AccountNotFound → 404)
            }
            throw new IllegalStateException(e.getCause());
        }
    }

    private static <T> T getOrNull(Future<T> future, int seconds) {
        try {
            return get(future, seconds);
        } catch (RuntimeException degraded) {
            return null;
        }
    }

    public record Statement(AccountBalanceViewEntity balance,
                            List<TransactionViewEntity> recentTransactions,
                            FxQuote fxQuote) {
    }
}
