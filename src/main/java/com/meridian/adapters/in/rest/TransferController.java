package com.meridian.adapters.in.rest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.meridian.adapters.in.rest.dto.Dtos.TransferRequest;
import com.meridian.adapters.in.rest.dto.Dtos.TransferResponse;
import com.meridian.application.TransferOrchestrator;
import com.meridian.domain.ports.IdempotencyStore;
import com.meridian.domain.ports.TransferStore;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.UUID;

/**
 * Money movement between accounts — a saga, not a transaction.
 *
 * <p>The response tells the truth about distributed state: it carries the
 * saga's <em>current</em> state (usually already COMPLETED, since the
 * orchestrator drives synchronously) plus a lastError explaining any
 * compensation. Clients poll GET /transfers/{id} for transfers that landed
 * in a transient state under contention.</p>
 */
@RestController
@RequestMapping("/api/v1/transfers")
@Tag(name = "Transfers", description = "Saga-orchestrated transfers with automatic compensation")
public class TransferController {

    private static final Duration IDEMPOTENCY_TTL = Duration.ofHours(24);

    private final TransferOrchestrator orchestrator;
    private final TransferStore transfers;
    private final IdempotencyStore idempotency;
    private final ObjectMapper objectMapper;

    public TransferController(TransferOrchestrator orchestrator,
                              TransferStore transfers,
                              IdempotencyStore idempotency,
                              ObjectMapper objectMapper) {
        this.orchestrator = orchestrator;
        this.transfers = transfers;
        this.idempotency = idempotency;
        this.objectMapper = objectMapper;
    }

    @Operation(summary = "Initiate a transfer",
               description = """
                       Debits the source, credits the target. If the credit is rejected \
                       (e.g. target account closed), the debit is automatically compensated \
                       and the final state is COMPENSATED. Send an Idempotency-Key: \
                       double-submitting a transfer is the classic way to lose money.""")
    @PostMapping
    public ResponseEntity<String> initiate(@Valid @RequestBody TransferRequest request,
                                           @RequestHeader(value = "Idempotency-Key", required = false) String idemKey) {
        if (idemKey != null && !idemKey.isBlank()) {
            if (!idempotency.claim(idemKey, IDEMPOTENCY_TTL)) {
                String replay = idempotency.findResponse(idemKey);
                if (replay != null) {
                    return ResponseEntity.status(HttpStatus.CREATED)
                            .contentType(MediaType.APPLICATION_JSON)
                            .header("X-Idempotent-Replay", "true")
                            .body(replay);
                }
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"status\":409,\"message\":\"Transfer with this Idempotency-Key is still in progress\"}");
            }
        }

        TransferResponse response = TransferResponse.from(orchestrator.initiate(
                request.fromAccountId(), request.toAccountId(),
                request.amountMinor(), request.currency().toUpperCase()));

        String json = toJson(response);
        if (idemKey != null && !idemKey.isBlank()) {
            idempotency.storeResponse(idemKey, json, IDEMPOTENCY_TTL);
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .contentType(MediaType.APPLICATION_JSON)
                .body(json);
    }

    @Operation(summary = "Inspect a transfer's saga state")
    @GetMapping("/{id}")
    public TransferResponse get(@PathVariable UUID id) {
        return transfers.find(id)
                .map(TransferResponse::from)
                .orElseThrow(() -> new java.util.NoSuchElementException("Transfer not found: " + id));
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize response", e);
        }
    }
}
