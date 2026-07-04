# MERIDIAN

**An event-sourced core banking platform — built as a maximal showcase of production Java architecture.**

Java 21 · Spring Boot 3.5 · Event Sourcing · CQRS · Saga · Transactional Outbox · Kafka · Redis · Resilience4j · Hexagonal Architecture · ArchUnit

---

## Why this project exists

Most reference projects demo one pattern in isolation. Real systems are hard because the patterns *interact*: event sourcing forces CQRS, CQRS forces eventual consistency, eventual consistency forces idempotent projections, multi-aggregate operations force sagas, and reliable publishing forces the outbox. Meridian implements the whole chain, end to end, with every link explained in the code.

Banking is the domain because it makes the constraints non-negotiable: money cannot be lost, history cannot be rewritten, and retries cannot double-charge.

| Concept | Where to look |
|---|---|
| **Event Sourcing** (pure `decide`/`evolve` aggregate) | `domain/account/Account.java` |
| **Sealed types + exhaustive pattern matching** | `AccountEvent.java` → `ProjectionDispatcher.java` |
| **Optimistic concurrency** via `UNIQUE(aggregate_id, seq)` | `JpaEventStore.append()` + retry loop in `AccountCommandService` |
| **Snapshotting** (rehydration fast-path) | `JpaEventStore.load()` |
| **Transactional Outbox** (no dual writes) | `JpaEventStore.append()` + `OutboxRelay` |
| **CQRS read models** + idempotent projections | `ProjectionDispatcher`, `account_balance_view` |
| **Dual consistency reads** (strong vs eventual) | `AccountQueryService`, `GET /accounts/{id}?consistency=` |
| **Saga with compensation + crash recovery** | `TransferOrchestrator` |
| **Kafka** (partition-keyed ordering) ↔ in-process bus | `adapters/out/messaging/` |
| **Redis Lua token-bucket rate limiting** | `lua/rate_limiter.lua`, `RedisRateLimiter` |
| **Idempotency keys** (Stripe-style retry safety) | `IdempotencyStore`, `AccountController.idempotent()` |
| **Resilience4j** circuit breaker + retry + fallback | `ExternalFxRateAdapter` |
| **Java 21 virtual threads** (per-request fan-out) | `StatementService` |
| **Hexagonal architecture, enforced by tests** | `domain/ports/`, `ArchitectureTest` |
| **SSE live event stream** | `TransactionFeed`, `GET /api/v1/feed` |
| **Observability**: Prometheus, correlation IDs, custom health | `observability/`, `WebFilterConfig` |

No Lombok. No MapStruct. Every line is explicit.

---

## Run it

### Standalone — zero infrastructure (default)

```bash
mvn spring-boot:run
```

H2 in-memory, in-process event bus, in-memory idempotency/rate-limit adapters — the *same* domain, application layer, outbox relay and projections as production, with only the outermost adapters swapped. That swap is the hexagonal architecture demonstrating itself.

- Swagger UI → http://localhost:8080/swagger-ui.html
- H2 console → http://localhost:8080/h2-console (JDBC URL `jdbc:h2:mem:meridian`)

### Production topology — Postgres + Kafka + Redis + Prometheus

```bash
docker compose up --build      # or: make up
```

- API → http://localhost:8080 · Prometheus → http://localhost:9090

### Tests — no infrastructure needed

```bash
mvn test                       # or: make test
```

Three layers: pure aggregate tests (no Spring, no mocks), ArchUnit rules (the architecture is *tested*, not documented), and full end-to-end tests through the real async pipeline — including saga compensation and idempotent replays.

---

## Five-minute tour

```bash
# 1. Open two accounts
ALICE=$(curl -s -X POST localhost:8080/api/v1/accounts -H 'Content-Type: application/json' \
  -d '{"currency":"USD","initialDeposit":100.00}' | python3 -c "import sys,json;print(json.load(sys.stdin)['id'])")
BOB=$(curl -s -X POST localhost:8080/api/v1/accounts -H 'Content-Type: application/json' \
  -d '{"currency":"USD","initialDeposit":10.00}' | python3 -c "import sys,json;print(json.load(sys.stdin)['id'])")

# 2. Transfer — a saga, driven to COMPLETED
curl -s -X POST localhost:8080/api/v1/transfers -H 'Content-Type: application/json' \
  -d "{\"fromAccountId\":\"$ALICE\",\"toAccountId\":\"$BOB\",\"amount\":30.00,\"currency\":\"USD\"}"

# 3. Compensation — close Bob, transfer again, watch the money come back
curl -s -X POST localhost:8080/api/v1/accounts/$BOB/close -H 'Content-Type: application/json' -d '{}'
curl -s -X POST localhost:8080/api/v1/transfers -H 'Content-Type: application/json' \
  -d "{\"fromAccountId\":\"$ALICE\",\"toAccountId\":\"$BOB\",\"amount\":25.00,\"currency\":\"USD\"}"
# → "state":"COMPENSATED" — and Alice's balance is untouched:
curl -s "localhost:8080/api/v1/accounts/$ALICE?consistency=strong"

# 4. The forensic trail: every fact, in order, forever
curl -s localhost:8080/api/v1/accounts/$ALICE/events
```

The `api-requests.http` file has the full clickable walkthrough, including idempotency-key replay and the SSE live feed.

---

## Architecture at a glance

```
                 ┌────────────────────────── HTTP ──────────────────────────┐
                 │  correlation-id → api-key → rate-limit (Redis Lua)       │
                 └──────────────────────────┬────────────────────────────---┘
   WRITE SIDE                               │                     READ SIDE
                                            ▼
  AccountCommandService          TransferOrchestrator          AccountQueryService
   load → decide → append          saga: debit→credit            eventual: views
        │      (retry on conflict)   with compensation           strong:  replay
        ▼                                                              ▲
  ┌─ one DB transaction ─────────┐                                     │
  │ events (UNIQUE agg,seq)      │      OutboxRelay      Kafka /   Projection
  │ outbox rows                  │ ───► (at-least-once) ─ in-proc ─► Dispatcher ──► views
  │ snapshot every N             │                          bus       (idempotent)   + SSE
  └──────────────────────────────┘
```

Full diagrams, consistency-guarantee table, and failure-mode walkthroughs: **[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)**.
Every contentious decision, argued both ways: **[docs/DECISIONS.md](docs/DECISIONS.md)**.

---

## API surface

| Method | Path | Notes |
|---|---|---|
| POST | `/api/v1/accounts` | `Idempotency-Key` supported |
| GET | `/api/v1/accounts/{id}?consistency=strong\|eventual` | pick your trade-off |
| POST | `/api/v1/accounts/{id}/deposits` · `/withdrawals` · `/close` | 422 on rule violations |
| GET | `/api/v1/accounts/{id}/transactions` | projected read model |
| GET | `/api/v1/accounts/{id}/events` | the raw immutable stream |
| GET | `/api/v1/accounts/{id}/statement` | virtual-thread fan-out |
| POST | `/api/v1/transfers` | saga; returns final state + `lastError` |
| GET | `/api/v1/transfers/{id}` | saga state inspection |
| GET | `/api/v1/fx/quote?base=&target=` | circuit-broken external call |
| GET | `/api/v1/feed` | SSE live event stream |
| GET | `/actuator/health` · `/actuator/prometheus` | outbox backlog, breaker state |

## Project layout

```
src/main/java/com/meridian/
├── domain/            pure core — model, aggregate, sealed events/commands, ports
├── application/       command service, saga orchestrator, projections, queries
├── adapters/
│   ├── in/rest/       controllers, DTOs, exception mapping
│   └── out/           persistence (event store/outbox/views), messaging
│                      (kafka ⇄ in-process), redis ⇄ inmemory, fx
├── config/            filters, kafka topics, openapi, clock
└── observability/     custom health indicators
```
