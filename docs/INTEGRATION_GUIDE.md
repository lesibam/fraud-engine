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

## 6. Onboarding checklist

1. Register service in the bank catalogue (harvest `GET /api/v1` info doc).
2. Create Keycloak client (client_credentials) with the least scope from §2.
3. (Streaming) agree partition count & keying (`customerId` — never round-robin); point
   producers at the JSON schema; load it into the schema registry if the bank requires it.
4. Send `correlationId`/`traceparent`; confirm your id appears in engine logs (Loki query in `docs/RUNBOOK.md`).
5. Wire dashboards/alerts from `tools/monitoring/` (or point your Prometheus at `/actuator/prometheus`).
6. Load-test with `tools/performance` (k6) against a staging instance before production cut-over.
