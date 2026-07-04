# Meridian — Architecture

## 1. The hexagon

Dependencies point **inward**. The domain compiles with nothing but the JDK
(plus inert Jackson annotations — ADR-004); Spring, JPA and Kafka live only in
adapters. `ArchitectureTest` fails the build on any violation.

```
                        ┌───────────────────────────────┐
        driving side    │            DOMAIN             │    driven side
                        │                               │
  REST controllers ───► │  Account (decide / evolve)    │ ◄─── JpaEventStore
  (adapters/in/rest)    │  AccountEvent  (sealed)       │      Kafka / in-proc bus
                        │  AccountCommand(sealed)       │      Redis / in-memory
        application ──► │  Money, TransferState         │      FX HTTP client
        services        │  ports/* (interfaces)         │
                        └───────────────────────────────┘
```

The **standalone/production profile swap** is the architecture's proof of life:
Kafka ⇄ Spring event bus, Redis ⇄ ConcurrentHashMap, Postgres ⇄ H2 — same
ports, same application layer, same tests.

## 2. The write path (one command, end to end)

```
POST /accounts/{id}/withdrawals
  │ 1  filters: correlation-id → api-key → rate-limit
  │ 2  AccountCommandService.execute()
  │      load(id)      ── snapshot + newer events, folded ──► Account v41
  │      decide(cmd)   ── business rules ──► [MoneyWithdrawn]   (may throw 422)
  │      evolve(...)   ──► Account v42
  │ 3  JpaEventStore.append(expectedVersion=41)     ┐
  │      INSERT events(seq=42)  ◄─ UNIQUE(agg,seq)  │ ONE database
  │      INSERT outbox row                          │ transaction
  │      snapshot if 42 % N == 0                    ┘
  │ 4  conflict? → reload, re-decide, retry (≤3) → else 409
  ▼
201 with the post-command state
```

**Optimistic concurrency** needs no lock manager: the unique constraint on
`(aggregate_id, seq)` *is* the arbiter. Losers reload and re-decide, so business
rules always evaluate against fresh state.

## 3. The publication path (outbox → consumers)

```
outbox (published_at IS NULL)
   │  OutboxRelay, every 500ms, in id order (preserves per-aggregate order)
   │  publish → EventPublisher port
   │     production:  Kafka, key = aggregateId  → per-account partition ordering
   │     standalone:  Spring ApplicationEvent (@Async listener)
   │  mark published_at   ← AFTER publish ⇒ at-least-once
   ▼
ProjectionDispatcher (idempotent: lastSeq watermark per view row)
   ├─ account_balance_view
   ├─ transaction_view
   └─ SSE TransactionFeed
```

Guarantee ledger:

| Property | Mechanism |
|---|---|
| No lost events | outbox row committed with the event, relay retries forever |
| No dual-write divergence | event + outbox in one transaction |
| Per-aggregate ordering | relay id order; Kafka partition key = aggregateId |
| Duplicate delivery | expected (at-least-once) — absorbed by watermark check |
| Read staleness | bounded by relay poll interval; `?consistency=strong` opts out |

## 4. The transfer saga

Two aggregates ⇒ two consistency boundaries ⇒ no ACID envelope. The
orchestrator runs a persisted state machine; every transition commits
(`REQUIRES_NEW`) *before* the next action:

```
PENDING ──withdraw(src) ok──► DEBITED ──deposit(dst) ok──► COMPLETED
   │                             │
   │ rejected (insufficient…)    │ rejected (dst closed…)
   ▼                             ▼
 FAILED                    COMPENSATING ──deposit(src) refund──► COMPENSATED
```

Crash between steps? The transfer sits in DEBITED/COMPENSATING;
`recoverStuckTransfers()` (scheduled) re-drives it through the *same* `step()`
code path used live — recovery is not a second implementation that can drift.

## 5. Failure-mode walkthroughs

- **Kafka down**: commands still succeed (events + outbox commit); backlog
  grows; `OutboxHealthIndicator` flips DOWN past 10k; relay drains on recovery.
  Nothing lost, staleness visible.
- **Crash after publish, before `published_at` stamp**: event re-published on
  restart → projections skip it via watermark. This is *why* at-least-once +
  idempotency is the contract.
- **Two concurrent withdrawals racing the last ₹100**: both load v41; one
  appends seq 42; the other's insert violates the unique constraint, reloads
  v42, re-decides — and now correctly fails with InsufficientFunds.
- **FX provider flapping**: retry absorbs blips; past 50% window failures the
  breaker opens (fail-fast 10s); statement degrades to `live:false` rates
  instead of stalling on virtual-thread timeouts.

## 6. Rebuilding the read side

Views are disposable: `TRUNCATE account_balance_view, transaction_view`, reset
consumer offsets (or re-relay), replay. The event store is the only data that
matters — everything else is a cache of it.
