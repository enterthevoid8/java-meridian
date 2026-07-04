package com.meridian.adapters.in.rest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.meridian.adapters.in.rest.dto.Dtos.AccountResponse;
import com.meridian.adapters.in.rest.dto.Dtos.AmountRequest;
import com.meridian.adapters.in.rest.dto.Dtos.OpenAccountRequest;
import com.meridian.adapters.in.rest.dto.Dtos.StatementResponse;
import com.meridian.adapters.in.rest.dto.Dtos.TransactionResponse;
import com.meridian.application.AccountCommandService;
import com.meridian.application.AccountQueryService;
import com.meridian.application.StatementService;
import com.meridian.domain.account.Account;
import com.meridian.domain.account.AccountCommand;
import com.meridian.domain.model.Money;
import com.meridian.domain.ports.AccountEventStore;
import com.meridian.domain.ports.EventEnvelope;
import com.meridian.domain.ports.IdempotencyStore;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * The account command + query API.
 *
 * <p><strong>Idempotency:</strong> every mutating endpoint honours an optional
 * {@code Idempotency-Key} header. First call executes and caches its JSON
 * response; any replay of the same key returns the cached response with
 * {@code X-Idempotent-Replay: true} — the client can retry a timed-out POST
 * without fear of double-charging. This is table-stakes for payment APIs
 * (Stripe popularised the header) and trivial to build on the port.</p>
 */
@RestController
@RequestMapping("/api/v1/accounts")
@Tag(name = "Accounts", description = "Event-sourced account commands and CQRS queries")
public class AccountController {

    private static final Duration IDEMPOTENCY_TTL = Duration.ofHours(24);

    private final AccountCommandService commands;
    private final AccountQueryService queries;
    private final StatementService statements;
    private final AccountEventStore eventStore;
    private final IdempotencyStore idempotency;
    private final ObjectMapper objectMapper;

    public AccountController(AccountCommandService commands,
                             AccountQueryService queries,
                             StatementService statements,
                             AccountEventStore eventStore,
                             IdempotencyStore idempotency,
                             ObjectMapper objectMapper) {
        this.commands = commands;
        this.queries = queries;
        this.statements = statements;
        this.eventStore = eventStore;
        this.idempotency = idempotency;
        this.objectMapper = objectMapper;
    }

    // ── Commands ─────────────────────────────────────────────────────────

    @Operation(summary = "Open a new account (optionally with an initial deposit)")
    @PostMapping
    public ResponseEntity<String> open(@Valid @RequestBody OpenAccountRequest request,
                                       @RequestHeader(value = "Idempotency-Key", required = false) String idemKey) {
        return idempotent(idemKey, HttpStatus.CREATED, () -> {
            UUID id = UUID.randomUUID();
            Account account = commands.execute(id, new AccountCommand.OpenAccount(
                    id, request.currency().toUpperCase(), request.initialMinor()));
            return AccountResponse.from(account);
        });
    }

    @Operation(summary = "Deposit money")
    @PostMapping("/{id}/deposits")
    public ResponseEntity<String> deposit(@PathVariable UUID id,
                                          @Valid @RequestBody AmountRequest request,
                                          @RequestHeader(value = "Idempotency-Key", required = false) String idemKey) {
        return idempotent(idemKey, HttpStatus.OK, () -> {
            long minor = toMinor(id, request);
            Account account = commands.execute(id,
                    new AccountCommand.Deposit(id, minor, request.reference()));
            return AccountResponse.from(account);
        });
    }

    @Operation(summary = "Withdraw money (rejected with 422 on insufficient funds)")
    @PostMapping("/{id}/withdrawals")
    public ResponseEntity<String> withdraw(@PathVariable UUID id,
                                           @Valid @RequestBody AmountRequest request,
                                           @RequestHeader(value = "Idempotency-Key", required = false) String idemKey) {
        return idempotent(idemKey, HttpStatus.OK, () -> {
            long minor = toMinor(id, request);
            Account account = commands.execute(id,
                    new AccountCommand.Withdraw(id, minor, request.reference()));
            return AccountResponse.from(account);
        });
    }

    @Operation(summary = "Close the account")
    @PostMapping("/{id}/close")
    public ResponseEntity<String> close(@PathVariable UUID id,
                                        @RequestHeader(value = "Idempotency-Key", required = false) String idemKey) {
        return idempotent(idemKey, HttpStatus.OK,
                () -> AccountResponse.from(commands.execute(id, new AccountCommand.CloseAccount(id))));
    }

    // ── Queries ──────────────────────────────────────────────────────────

    @Operation(summary = "Read the account — pick your consistency",
               description = "eventual (default): projected view, O(1). strong: rehydrated from the event stream.")
    @GetMapping("/{id}")
    public AccountResponse get(@PathVariable UUID id,
                               @RequestParam(defaultValue = "eventual") String consistency) {
        return "strong".equalsIgnoreCase(consistency)
                ? AccountResponse.from(queries.strongView(id))
                : AccountResponse.from(queries.eventualView(id));
    }

    @Operation(summary = "Recent transactions (projected read model)")
    @GetMapping("/{id}/transactions")
    public List<TransactionResponse> transactions(@PathVariable UUID id,
                                                  @RequestParam(defaultValue = "20") int limit) {
        return queries.recentTransactions(id, Math.min(limit, 100)).stream()
                .map(TransactionResponse::from)
                .toList();
    }

    @Operation(summary = "Raw event stream — the account's full, immutable history")
    @GetMapping("/{id}/events")
    public List<EventEnvelope> events(@PathVariable UUID id) {
        return eventStore.history(id);
    }

    @Operation(summary = "Statement: balance + transactions + FX quote, assembled on parallel virtual threads")
    @GetMapping("/{id}/statement")
    public StatementResponse statement(@PathVariable UUID id) {
        return StatementResponse.from(statements.generate(id));
    }

    // ── Helpers ──────────────────────────────────────────────────────────

    /** Amounts arrive as decimals; convert using the account's own currency. */
    private long toMinor(UUID accountId, AmountRequest request) {
        Account account = eventStore.load(accountId);
        String currency = account.balance() != null ? account.balance().currency() : "USD";
        return Money.of(request.amount(), currency).minorUnits();
    }

    /**
     * The idempotency wrapper: claim-execute-store on first sight of a key,
     * replay the stored response on any repeat. No key → plain execution.
     */
    private ResponseEntity<String> idempotent(String idemKey, HttpStatus successStatus,
                                              Supplier<Object> action) {
        if (idemKey == null || idemKey.isBlank()) {
            return respond(successStatus, action.get(), false);
        }
        if (!idempotency.claim(idemKey, IDEMPOTENCY_TTL)) {
            String replay = idempotency.findResponse(idemKey);
            if (replay != null) {
                return ResponseEntity.status(successStatus)
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Idempotent-Replay", "true")
                        .body(replay);
            }
            // Claimed but no response yet: the original request is still running.
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body("{\"status\":409,\"message\":\"Request with this Idempotency-Key is still in progress\"}");
        }
        ResponseEntity<String> response = respond(successStatus, action.get(), false);
        idempotency.storeResponse(idemKey, response.getBody(), IDEMPOTENCY_TTL);
        return response;
    }

    private ResponseEntity<String> respond(HttpStatus status, Object body, boolean replay) {
        try {
            return ResponseEntity.status(status)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(objectMapper.writeValueAsString(body));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize response", e);
        }
    }
}
