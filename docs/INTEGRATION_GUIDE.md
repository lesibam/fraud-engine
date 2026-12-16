# Bank-wide integration guide

How another bank system integrates with `fraud-engine` — as a producer, a consumer,
or an API client. Contracts: [`contracts/openapi.yaml`](../contracts/openapi.yaml) ·
[`contracts/asyncapi.yaml`](../contracts/asyncapi.yaml) ·
[`tools/upstream/transaction-event.v1.schema.json`](../tools/upstream/transaction-event.v1.schema.json).

## 1. Pick your lane

| Lane | You publish/call | Engine does | You must |
|---|---|---|---|
| **A. Stream in** | `fraud.transactions.categorized.v1`, keyed by `customerId` | evaluate, persist, emit flags | schemaVersion 1; unique `eventId`; amount as decimal **string**; event-time `occurredAt` (UTC) |
| **B. Stream out** | consume `fraud.flags.raised.v1` | — | **dedupe on `evaluationId`** (`ce-id`/`idempotency-key` header); at-least-once |
| **C. Sync API** | `POST /api/v1/evaluations` | evaluate now, return decision + evidence | stable `transactionId`/`externalId` for idempotent retries |
| **D. Feedback** | `POST /api/v1/fraud/evaluations/{id}/outcome` | store ground truth (ML labels, rule performance) | append-only; record when known (chargeback/confirmed-fraud/cleared) |

```mermaid
flowchart LR
    subgraph BANK["Bank systems"]
        CAT["Categorization service"]
        PAY["Payment channels"]
        CASE["Case management / downstream consumers"]
        OPS["Operator UI users"]
    end
    subgraph ENGINE["fraud-engine"]
        CONS["Kafka consumer<br/>customerId-keyed"]
        API["REST /api/v1"]
        RELAY["Outbox relay"]
        DB[("PostgreSQL<br/>evaluations · flags · outbox")]
    end
    CAT -->|"fraud.transactions.categorized.v1"| CONS
    PAY -->|"POST /evaluations"| API
    OPS --> API
    CONS --> DB
    API --> DB
    DB --> RELAY -->|"fraud.flags.raised.v1<br/>dedupe on evaluationId"| CASE
```

## 2. Identity & authorisation (service-to-service)

Use OAuth2 `client_credentials` against the bank Keycloak realm (`fraud`). Least-privilege scopes:

| Scope | Grant to | Allows |
|---|---|---|
| `fraud:read` | dashboards, case tooling, metrics scrapers | GET evaluations/flags/rules, `/actuator/prometheus` |
| `fraud:write` | payment channels, outcome recorders | POST evaluations, outcomes, analyst summaries |
| `fraud:admin` | fraud ops admins only | rule toggles, AI-config, replay |

Browser/operator access uses the PKCE public client (`fraud-ui`); authorities always come
from realm roles server-side — a client cannot self-grant scopes by requesting them.

## 3. Correlation (joining bank logs ↔ engine logs)

Send `X-Correlation-Id: <your-id>` (REST) or a `correlationId` Kafka header (≤128 chars),
and W3C `traceparent` if you have it. The engine echoes the id in response headers,
`problem+json.correlationId`, structured logs (MDC), and outbound flag headers.
If absent, the engine generates one — read it from the response/outbound headers.

## 4. Versioning & evolution

- Additive-only within v1 (new optional fields/headers; never repurpose or remove).
- Breaking: new major topic (`…v2`) / `/api/v2`, ≥ 2 minor releases of overlap, deprecation header.
- `schemaVersion` stays `1` until v2. Invalid payloads land in
  `fraud.transactions.categorized.v1.dlt` — monitor it; a non-empty DLT means a producer contract breach.
- Replay (`POST /api/v1/replay`, admin) re-evaluates history deterministically for backfills.

## 5. Failure semantics

| Failure | Engine behaviour | Caller action |
|---|---|---|
| Duplicate `eventId` (Kafka) / `transactionId` (REST) | exactly-once evaluation (DB PK); REST returns `ALREADY_PROCESSED` | safe to retry |
| Malformed payload | DLT + WARN, partition not stalled | fix producer; DLT messages can be republished after correction |
| DB/broker outage | records unacked, retried with backoff → DLT after exhaustion | none (engine recovers); alert fires |
| Outbox publish failure | retried next poll; duplicates possible after crash | dedupe on `evaluationId` |
| Rule throws | recorded `Errored`, fail-open per config; other rules still score | none; error rate alerted |

## 6. Scaling to N instances (verified 2026-12-13 with 2 instances)

The app tier is stateless: instances share the DB primary and one Kafka consumer group
(`fraud-engine`). Partitions split across instances (6 partitions → 3+3 at N=2; scale-out
beyond partition count is idle). Per-customer ordering is preserved because a customer's
partition is consumed by exactly one instance. Rule/AI config propagates to every instance
within the 30 s poller interval (verified: a rule disabled via instance 1 stopped firing
on instance 2 after ≤35 s; each instance serves its current snapshot meanwhile, so decisions
can differ by ruleset version for <30 s after a change — evaluations record the version).

Second instance locally (same image/network as the Compose `app`):

```bash
docker run -d --name fraud-engine-app2 --network fraud-engine_default \
  -p 127.0.0.1:11081:11080 --memory=1280m --cpus=2 \
  -e SPRING_PROFILES_ACTIVE=local,docker \
  -e DB_URL=jdbc:postgresql://postgres:5432/fraud -e DB_PASSWORD=fraud \
  -e KAFKA_BOOTSTRAP_SERVERS=kafka:19094 \
  -e JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=55.0 -XX:+UseG1GC" \
  fraud-engine:dev
```

Verified consistency behaviour at N=2:

| Check | Result |
|---|---|
| Kafka duplicate `eventId` redelivery | exactly 1 evaluation (DB PK claim is global) |
| REST duplicate `transactionId` across instances | exactly 1 stored evaluation; **wart (pre-existing, also single-instance)**: duplicate POST returns a fresh phantom evaluationId in the response — `GET /evaluations/{id}` returns the real one |
| Rule toggle propagation | converged ≤35 s on both instances |
| **Outbox flag publishing** | **fixed via atomic claiming** (V8): relays claim rows with a single `UPDATE … FOR UPDATE SKIP LOCKED … RETURNING` + `claimed_at` lease (2 min, reclaimable after a crash). Verified live at N=2: same 50-flag burst → **50 messages / 50 distinct, 0 duplicates** (was 100/50). Consumers should still dedupe on `evaluationId` (contract §1B) for the crash-after-publish-before-mark window |
| Paired steady load (10 VUs ×2, 5 min) | 11,015 requests, **0% errors**, no lost writes; aggregate ~37 req/s ≈ single-instance steady (37.5 req/s) on this dev VM — bottleneck is the shared 1-CPU Postgres/history load, not the app tier. Latency doubled (avg ~493 ms vs 241 ms) as both instances contend for the same DB |

## 7. Onboarding checklist

1. Register service in the bank catalogue (harvest `GET /api/v1` info doc).
2. Create Keycloak client (client_credentials) with the least scope from §2.
3. (Streaming) agree partition count & keying (`customerId` — never round-robin); point
   producers at the JSON schema; load it into the schema registry if the bank requires it.
4. Send `correlationId`/`traceparent`; confirm your id appears in engine logs (Loki query in `docs/RUNBOOK.md`).
5. Wire dashboards/alerts from `tools/monitoring/` (or point your Prometheus at `/actuator/prometheus`).
6. Load-test with `tools/performance` (k6) against a staging instance before production cut-over.
