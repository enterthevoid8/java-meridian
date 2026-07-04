package com.meridian.adapters.in.rest.dto;

import com.meridian.adapters.out.persistence.AccountBalanceViewEntity;
import com.meridian.adapters.out.persistence.TransactionViewEntity;
import com.meridian.application.StatementService;
import com.meridian.domain.account.Account;
import com.meridian.domain.model.Money;
import com.meridian.domain.ports.FxRatePort.FxQuote;
import com.meridian.domain.ports.TransferStore.TransferRecord;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The complete API vocabulary in one file, as nested records — a deliberate
 * choice: request/response shapes are cohesive, tiny, and best read together.
 *
 * <p>Money crosses the API as decimal strings ("100.50") + currency and is
 * converted to minor units at this edge — {@code BigDecimal} never enters the
 * domain, {@code long} minor units never leak out raw.</p>
 */
public final class Dtos {

    private Dtos() {}

    // ── Requests ─────────────────────────────────────────────────────────

    public record OpenAccountRequest(
            @NotBlank @Size(min = 3, max = 3) @Pattern(regexp = "[A-Za-z]{3}") String currency,
            @DecimalMin(value = "0.00") BigDecimal initialDeposit) {

        public long initialMinor() {
            BigDecimal amount = initialDeposit == null ? BigDecimal.ZERO : initialDeposit;
            return Money.of(amount, currency).minorUnits();
        }
    }

    public record AmountRequest(
            @NotNull @DecimalMin(value = "0.01") BigDecimal amount,
            @Size(max = 120) String reference) {
    }

    public record TransferRequest(
            @NotNull UUID fromAccountId,
            @NotNull UUID toAccountId,
            @NotNull @DecimalMin(value = "0.01") BigDecimal amount,
            @NotBlank @Size(min = 3, max = 3) String currency) {

        public long amountMinor() {
            return Money.of(amount, currency).minorUnits();
        }
    }

    // ── Responses ────────────────────────────────────────────────────────

    public record AccountResponse(
            UUID id, String currency, BigDecimal balance, String status,
            long version, String consistency) {

        /** Strong read: rehydrated aggregate. */
        public static AccountResponse from(Account account) {
            return new AccountResponse(
                    account.id(), account.balance().currency(), account.balance().toDecimal(),
                    account.status().name(), account.version(), "strong");
        }

        /** Eventual read: projected view. */
        public static AccountResponse from(AccountBalanceViewEntity view) {
            return new AccountResponse(
                    view.getAccountId(), view.getCurrency(),
                    new Money(view.getBalanceMinor(), view.getCurrency()).toDecimal(),
                    view.getStatus(), view.getLastSeq(), "eventual");
        }
    }

    public record TransactionResponse(
            long seq, String kind, BigDecimal amount, String currency,
            String reference, Instant occurredAt) {

        public static TransactionResponse from(TransactionViewEntity tx) {
            return new TransactionResponse(
                    tx.getSeq(), tx.getKind(),
                    new Money(tx.getAmountMinor(), tx.getCurrency()).toDecimal(),
                    tx.getCurrency(), tx.getReference(), tx.getOccurredAt());
        }
    }

    public record TransferResponse(
            UUID id, UUID fromAccountId, UUID toAccountId,
            BigDecimal amount, String currency,
            String state, String lastError,
            Instant createdAt, Instant updatedAt) {

        public static TransferResponse from(TransferRecord t) {
            return new TransferResponse(
                    t.id(), t.fromAccount(), t.toAccount(),
                    new Money(t.amountMinor(), t.currency()).toDecimal(), t.currency(),
                    t.state().name(), t.lastError(), t.createdAt(), t.updatedAt());
        }
    }

    public record StatementResponse(
            AccountResponse account,
            List<TransactionResponse> recentTransactions,
            FxQuote fxQuote) {

        public static StatementResponse from(StatementService.Statement statement) {
            return new StatementResponse(
                    AccountResponse.from(statement.balance()),
                    statement.recentTransactions().stream().map(TransactionResponse::from).toList(),
                    statement.fxQuote());
        }
    }
}
