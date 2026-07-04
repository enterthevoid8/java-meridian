package com.meridian;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Full-system tests against the REAL wiring — event store, outbox relay,
 * async projections, saga orchestration, idempotency — with zero external
 * infrastructure, because the standalone profile swaps Kafka/Redis adapters
 * for in-process equivalents behind the same ports.
 *
 * <p>Note the {@code await(...)} helper: projections are genuinely
 * asynchronous even in standalone mode (deliberately — see
 * InProcessEventListener), so eventual-consistency assertions must poll.
 * Tests that "pass" only because the read model is secretly synchronous
 * would be lying about production behaviour.</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
class StandaloneEndToEndTest {

    private static final String JSON = "application/json";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    // ── The golden path ─────────────────────────────────────────────────

    @Test
    void openDepositTransfer_fullLifecycle() throws Exception {
        UUID alice = openAccount("USD", "100.00");
        UUID bob = openAccount("USD", "10.00");

        // deposit → strong read reflects it immediately
        postJson("/api/v1/accounts/" + alice + "/deposits",
                "{\"amount\": 50.00, \"reference\": \"salary\"}", null, 200);
        assertEquals(0, strongBalance(alice).compareTo(new BigDecimal("150.00")));

        // transfer 30 USD alice → bob; orchestrator drives to COMPLETED synchronously
        JsonNode transfer = postJson("/api/v1/transfers",
                """
                {"fromAccountId": "%s", "toAccountId": "%s", "amount": 30.00, "currency": "USD"}
                """.formatted(alice, bob), null, 201);
        assertEquals("COMPLETED", transfer.get("state").asText());

        assertEquals(0, strongBalance(alice).compareTo(new BigDecimal("120.00")));
        assertEquals(0, strongBalance(bob).compareTo(new BigDecimal("40.00")));

        // the projected (eventual) view converges to the same numbers
        await("balance view convergence", () -> {
            try {
                JsonNode view = getJson("/api/v1/accounts/" + alice + "?consistency=eventual");
                return view.get("balance").decimalValue().compareTo(new BigDecimal("120.00")) == 0;
            } catch (Exception e) {
                return false; // view row may not exist yet
            }
        });

        // transaction history projection contains the saga's debit leg
        await("transaction projection", () -> {
            try {
                JsonNode txs = getJson("/api/v1/accounts/" + alice + "/transactions");
                for (JsonNode tx : txs) {
                    if ("WITHDRAWAL".equals(tx.get("kind").asText())
                            && tx.get("reference").asText().endsWith("-DEBIT")) {
                        return true;
                    }
                }
                return false;
            } catch (Exception e) {
                return false;
            }
        });
    }

    // ── Saga compensation: the money comes back ─────────────────────────

    @Test
    void transferToClosedAccount_compensatesTheDebit() throws Exception {
        UUID alice = openAccount("USD", "100.00");
        UUID ghost = openAccount("USD", "0.00");
        postJson("/api/v1/accounts/" + ghost + "/close", "{}", null, 200);

        JsonNode transfer = postJson("/api/v1/transfers",
                """
                {"fromAccountId": "%s", "toAccountId": "%s", "amount": 25.00, "currency": "USD"}
                """.formatted(alice, ghost), null, 201);

        assertEquals("COMPENSATED", transfer.get("state").asText());
        assertTrue(transfer.get("lastError").asText().contains("credit rejected"));

        // debit + refund cancel out — not a cent lost
        assertEquals(0, strongBalance(alice).compareTo(new BigDecimal("100.00")));

        // and the event stream shows the full forensic trail: debit THEN refund
        JsonNode events = getJson("/api/v1/accounts/" + alice + "/events");
        assertEquals("MoneyWithdrawn", events.get(1).get("event").get("kind").asText());
        assertEquals("MoneyDeposited", events.get(2).get("event").get("kind").asText());
    }

    @Test
    void insufficientFunds_failsCleanlyWithoutMovingMoney() throws Exception {
        UUID poor = openAccount("USD", "5.00");
        UUID rich = openAccount("USD", "0.00");

        JsonNode transfer = postJson("/api/v1/transfers",
                """
                {"fromAccountId": "%s", "toAccountId": "%s", "amount": 999.00, "currency": "USD"}
                """.formatted(poor, rich), null, 201);

        assertEquals("FAILED", transfer.get("state").asText());
        assertEquals(0, strongBalance(poor).compareTo(new BigDecimal("5.00")));
        assertEquals(0, strongBalance(rich).compareTo(new BigDecimal("0.00")));
    }

    // ── Business rules at the HTTP edge ─────────────────────────────────

    @Test
    void overdraftReturns422_notMovingMoney() throws Exception {
        UUID id = openAccount("USD", "10.00");
        postJson("/api/v1/accounts/" + id + "/withdrawals",
                "{\"amount\": 99.00}", null, 422);
        assertEquals(0, strongBalance(id).compareTo(new BigDecimal("10.00")));
    }

    @Test
    void unknownAccountReturns404() throws Exception {
        mvc.perform(get("/api/v1/accounts/" + UUID.randomUUID() + "?consistency=strong"))
                .andExpect(result -> assertEquals(404, result.getResponse().getStatus()));
    }

    // ── Idempotency: retries are safe ───────────────────────────────────

    @Test
    void idempotencyKey_replaysStoredResponseInsteadOfDoubleExecuting() throws Exception {
        String key = "idem-" + UUID.randomUUID();
        String body = "{\"currency\": \"USD\", \"initialDeposit\": 42.00}";

        JsonNode first = postJson("/api/v1/accounts", body, key, 201);
        JsonNode replay = postJson("/api/v1/accounts", body, key, 201);

        // identical response — same account id, no second account created
        assertEquals(first.get("id").asText(), replay.get("id").asText());
    }

    // ── Helpers ──────────────────────────────────────────────────────────

    private UUID openAccount(String currency, String initialDeposit) throws Exception {
        JsonNode created = postJson("/api/v1/accounts",
                "{\"currency\": \"%s\", \"initialDeposit\": %s}".formatted(currency, initialDeposit),
                null, 201);
        return UUID.fromString(created.get("id").asText());
    }

    private BigDecimal strongBalance(UUID id) throws Exception {
        return getJson("/api/v1/accounts/" + id + "?consistency=strong").get("balance").decimalValue();
    }

    private JsonNode postJson(String uri, String body, String idempotencyKey, int expectedStatus) throws Exception {
        var request = post(uri).contentType(JSON).content(body);
        if (idempotencyKey != null) {
            request = request.header("Idempotency-Key", idempotencyKey);
        }
        MvcResult result = mvc.perform(request).andReturn();
        assertEquals(expectedStatus, result.getResponse().getStatus(),
                "unexpected status for POST " + uri + ": " + result.getResponse().getContentAsString());
        String content = result.getResponse().getContentAsString();
        return content.isBlank() ? com.fasterxml.jackson.databind.node.NullNode.getInstance() : json.readTree(content);
    }

    private JsonNode getJson(String uri) throws Exception {
        MvcResult result = mvc.perform(get(uri)).andReturn();
        assertEquals(200, result.getResponse().getStatus());
        return json.readTree(result.getResponse().getContentAsString());
    }

    /** Poll until the condition holds — eventual consistency, honestly tested. */
    private static void await(String what, Supplier<Boolean> condition) throws InterruptedException {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(10));
        while (Instant.now().isBefore(deadline)) {
            if (Boolean.TRUE.equals(condition.get())) {
                return;
            }
            Thread.sleep(100);
        }
        fail("Timed out awaiting: " + what);
    }
}
