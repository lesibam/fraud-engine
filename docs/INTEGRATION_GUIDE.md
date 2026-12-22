# Bank-Wide Integration Guide

How another bank system integrates with `fraud-engine` — as a producer, a consumer, or an API client. Contracts: [`contracts/openapi.yaml`](../contracts/openapi.yaml) · [`contracts/asyncapi.yaml`](../contracts/asyncapi.yaml) · [`tools/upstream/transaction-event.v1.schema.json`](../tools/upstream/transaction-event.v1.schema.json).

---

## 1. Pick Your Integration Lane

| Lane | You Publish / Call | Engine Does | You Must |
|------|-------------------|-------------|----------|
| **A. Stream In** | `fraud.transactions.categorized.v1`, keyed by `customerId` | Evaluate, persist, emit flags | Schema v1; unique `eventId`; amount as decimal **string**; event-time `occurredAt` (UTC) |
| **B. Stream Out** | Consume `fraud.flags.raised.v1` | — | **Dedupe on `evaluationId`** (`ce-id`/`idempotency-key` header); at-least-once |
| **C. Sync REST** | `POST /api/v1/evaluations` | Evaluate now, return decision + evidence | Stable `transactionId`/`externalId` for idempotent retries |
| **D. Feedback** | `POST /api/v1/fraud/evaluations/{id}/outcome` | Store ground truth (ML labels, rule performance) | Append-only; record when known (chargeback/confirmed-fraud/cleared) |
| **E. Admin** | `PUT /api/v1/rules/{id}`, `PUT /api/v1/admin/ai-config`, `POST /api/v1/replay` | Config mutation, replay | `fraud:admin` scope |
| **F. ML Export** | `GET /api/v1/fraud/ml/feature-export` | Batch labeled features | `fraud:read` scope; time-windowed |

```mermaid
flowchart LR
    subgraph BANK["Bank Systems"]
        CAT["Categorization Service"]
        PAY["Payment Channels"]
        CASE["Case Management / Downstream Consumers"]
        OPS["Operator UI Users"]
        ML["ML Training Pipeline"]
    end
    subgraph ENGINE["fraud-engine"]
        CONS["Kafka Consumer<br/>customerId-keyed"]
        API["REST /api/v1"]
        RELAY["Outbox Relay"]
        DB[("PostgreSQL<br/>evaluations · flags · outbox")]
    end
    CAT -->|"fraud.transactions.categorized.v1"| CONS
    PAY -->|"POST /evaluations"| API
    OPS --> API
    ML -->|"GET /ml/feature-export"| API
    CONS --> DB
    API --> DB
    DB --> RELAY -->|"fraud.flags.raised.v1<br/>dedupe on evaluationId"| CASE
```

---

## 2. Identity & Authorisation (Service-to-Service)

Use OAuth2 `client_credentials` against the bank Keycloak realm (`fraud`). Least-privilege scopes:

| Scope | Grant To | Allows |
|-------|----------|--------|
| `fraud:read` | Dashboards, case tooling, metrics scrapers | GET evaluations/flags/rules, `/actuator/prometheus` |
| `fraud:write` | Payment channels, outcome recorders | POST evaluations, outcomes, analyst summaries |
| `fraud:admin` | Fraud ops admins only | Rule toggles, AI-config, replay |

**Browser/operator access** uses the PKCE public client (`fraud-ui`); authorities always come from realm roles server-side — a client cannot self-grant scopes by requesting them.

### Token Validation
- Algorithm: RS256
- JWKS endpoint: `https://keycloak.bank.internal/realms/fraud/protocol/openid-connect/certs`
- Claims validated: `exp`, `aud` (`fraud-engine`), `scope` (mapped to `SCOPE_fraud:*`), `realm_access.roles` (prefixed `fraud:*` → `SCOPE_fraud:*`)

---

## 3. Correlation (Joining Bank Logs ↔ Engine Logs)

Send `X-Correlation-Id: <your-id>` (REST) or a `correlationId` Kafka header (≤128 chars), and W3C `traceparent` if you have it. The engine echoes the id in:
- Response headers
- `problem+json.correlationId`
- Structured logs (MDC)
- Outbound flag headers (CloudEvents `ce-*`)

If absent, the engine generates one — read it from the response/outbound headers.

```bash
# REST example
curl -X POST localhost:11080/api/v1/evaluations \
  -H "X-Correlation-Id: pay-20261222-abc123" \
  -H "Authorization: Bearer <token>" \
  -d '{"externalId":"TXN-001",...}'

# Response headers include:
# X-Correlation-Id: pay-20261222-abc123
```

---

## 4. Versioning & Evolution

- **Additive-only within v1**: New optional fields/headers; never repurpose or remove.
- **Breaking changes**: New major topic (`…v2`) / `/api/v2`, ≥ 2 minor releases of overlap, deprecation header (`Sunset`).
- `schemaVersion` stays `1` until v2.
- **Invalid payloads** land in `fraud.transactions.categorized.v1.dlt` — monitor it; a non-empty DLT means a producer contract breach.
- **Replay** (`POST /api/v1/replay`, admin) re-evaluates history deterministically for backfills.

---

## 5. Lane A: Stream In — Kafka Producer Integration

### Topic: `fraud.transactions.categorized.v1`
- **Partitions**: 6 (keyed by `customerId` — load-bearing, keeps one customer's events ordered)
- **Key**: `customerId` (string)
- **Schema**: [`tools/upstream/transaction-event.v1.schema.json`](../tools/upstream/transaction-event.v1.schema.json)

### Required Fields
| Field | Type | Constraints |
|-------|------|-------------|
| `eventId` | UUID | Producer's idempotency key; redelivery processed exactly once |
| `schemaVersion` | int | Must be `1` |
| `transaction` | object | See schema — `amount` is decimal **string**, `occurredAt` is event time (UTC) |

### Producer Checklist
- [ ] Generate unique `eventId` per transaction (UUIDv4 or v7)
- [ ] Serialize `amount` as string (never JSON number)
- [ ] Set `occurredAt` to transaction event time (UTC), not processing time
- [ ] Use `customerId` as Kafka key (ensures per-customer ordering)
- [ ] Handle `acks=all` — wait for broker ack before considering sent
- [ ] Monitor DLT topic for contract violations

### Example Payload
```json
{
  "eventId": "01a29daf-d28c-768a-bfae-ec5d812e99c5",
  "schemaVersion": 1,
  "transaction": {
    "transactionId": "01a29daf-d1fd-7b83-b5bc-03d721d16d1b",
    "externalId": "TXN-20261222-001",
    "customerId": "CUST-12345",
    "amount": "30000.00",
    "currency": "ZAR",
    "merchantId": "MERCH-999",
    "merchantCategoryCode": "5812",
    "country": "ZA",
    "channel": "CARD_NOT_PRESENT",
    "deviceId": "DEV-ABC123",
    "category": "ENTERTAINMENT",
    "occurredAt": "2026-12-22T13:00:00Z"
  }
}
```

### Duplicate Handling
- Duplicate `eventId` → claim fails on `processed_event` PK → offset committed, no evaluation
- Safe to retry with same `eventId`

---

## 6. Lane B: Stream Out — Kafka Consumer Integration

### Topic: `fraud.flags.raised.v1`
- **Partitions**: 6 (keyed by `evaluationId`)
- **Key**: `evaluationId` (string)
- **Schema**: `contracts/flag-event.v1.schema.json`

### Payload
```json
{
  "evaluationId": "01a29daf-d28c-768a-bfae-ec5d812e99c5",
  "transactionId": "01a29daf-d1fd-7b83-b5bc-03d721d16d1b",
  "customerId": "CUST-12345",
  "flags": [
    {
      "ruleId": "amount-threshold",
      "ruleVersion": 1,
      "severity": "HIGH",
      "score": 35,
      "reason": "Amount 30000.0000 ZAR exceeds the ZAR threshold of 25000.",
      "evidence": {"amount":"30000.0000","threshold":"25000","currency":"ZAR"},
      "shadow": false
    }
  ],
  "decision": "BLOCK",
  "totalScore": 95,
  "rulesetVersion": "c36a9e1d881f9444",
  "evaluatedAt": "2026-12-22T12:17:55.340Z",
  "correlationId": "pay-20261222-abc123"
}
```

### Consumer Checklist
- [ ] **Dedupe on `evaluationId`** — at-least-once delivery (outbox relay can re-publish after crash)
- [ ] Use `ce-id` / `idempotency-key` header for deduplication
- [ ] Process flags idempotently — same flag may arrive twice
- [ ] Commit offset only after successful downstream write
- [ ] Handle `ce-specversion: 1.0`, `ce-type: fraud.flag.raised.v1` CloudEvents headers

---

## 7. Lane C: Sync REST — Payment Channel Integration

### Endpoint
```
POST https://fraud-engine.bank.internal/api/v1/evaluations
Authorization: Bearer <JWT> (scope: fraud:write)
Content-Type: application/json
X-Correlation-Id: <your-id>
```

### Request
```json
{
  "externalId": "TXN-20261222-001",
  "customerId": "CUST-12345",
  "amount": "30000.00",
  "currency": "ZAR",
  "merchantId": "MERCH-999",
  "merchantCategoryCode": "5812",
  "country": "ZA",
  "channel": "CARD_NOT_PRESENT",
  "category": "ENTERTAINMENT",
  "occurredAt": "2026-12-22T13:00:00Z"
}
```

> `transactionId` optional (UUIDv7 generated if absent). `amount` as string. `occurredAt` in UTC.

### Response (200)
```json
{
  "evaluationId": "01a29daf-d28c-768a-bfae-ec5d812e99c5",
  "transactionId": "01a29daf-d1fd-7b83-b5bc-03d721d16d1b",
  "customerId": "CUST-12345",
  "rulesetVersion": "c36a9e1d881f9444",
  "decision": "BLOCK",
  "totalScore": 95,
  "flags": [...],
  "outcome": "EVALUATED"
}
```

### Error Responses
| Status | Condition | Action |
|--------|-----------|--------|
| 200 | `outcome: ALREADY_PROCESSED` | Duplicate `externalId` — safe to retry, use existing evaluation |
| 400 | Validation error | Fix payload, retry |
| 401 | Missing/invalid JWT | Re-authenticate |
| 403 | Insufficient scope | Request `fraud:write` |
| 429 | Rate limited | Back off, respect `Retry-After` |

### Idempotency
- Client provides `transactionId` (UUIDv7 preferred) — duplicate → returns existing evaluation
- Or client omits `transactionId` but reuses `externalId` — same effect

---

## 8. Lane D: Feedback — Outcome Recording

### Endpoint
```
POST /api/v1/fraud/evaluations/{evaluationId}/outcome
Authorization: Bearer <JWT> (scope: fraud:write)
```

### Request
```json
{
  "outcome": "CONFIRMED_FRAUD",
  "reason": "Chargeback received",
  "source": "CHARGEBACK"
}
```

### Outcome Values
| Value | Creates Labeled Ref | Description |
|-------|---------------------|-------------|
| `CONFIRMED_FRAUD` | Yes | Chargeback, investigation confirmed |
| `LEGITIMATE` | Yes | Customer confirmed genuine |
| `FALSE_POSITIVE` | No | Rule fired but transaction genuine |
| `CHARGEBACK_REVERSED` | No | Chargeback overturned |

### Why It Matters
- `CONFIRMED_FRAUD` / `LEGITIMATE` → creates `labeled_evaluation_ref` → feeds ML feature export
- `FALSE_POSITIVE` → improves rule precision metrics
- All outcomes → rule performance attribution (`GET /fraud/rules/performance`)

---

## 9. Lane E: Admin — Rule & AI Config

| Action | Endpoint | Scope |
|--------|----------|-------|
| List rules + hit stats | `GET /api/v1/rules` | `fraud:read` |
| Update rule (enable/mode/params) | `PUT /api/v1/rules/{ruleId}` | `fraud:admin` |
| Replay window | `POST /api/v1/replay` | `fraud:admin` |
| Get AI config | `GET /api/v1/admin/ai-config` | `fraud:admin` |
| Update AI config | `PUT /api/v1/admin/ai-config` | `fraud:admin` |

### Rule Update Example
```bash
curl -X PUT localhost:11080/api/v1/rules/amount-threshold \
  -H "Authorization: Bearer <admin-token>" \
  -H "Content-Type: application/json" \
  -d '{
    "enabled": true,
    "mode": "ACTIVE",
    "params": {
      "thresholds": {"ZAR": 25000, "USD": 1500, "EUR": 1400},
      "default": 1500
    }
  }'
```
- Config propagation ≤ 30s across all instances (registry poll)
- Every change audited in `rule_definition_audit` (actor, timestamp, diff)

---

## 10. Lane F: ML Export — Feature Vectors

### Endpoint
```
GET /api/v1/fraud/ml/feature-export?from=2026-11-01T00:00:00Z&to=2026-12-01T00:00:00Z&limit=1000
Authorization: Bearer <JWT> (scope: fraud:read)
```

### Response
```json
[
  {
    "evaluationId": "01a29daf-d28c-768a-bfae-ec5d812e99c5",
    "transactionId": "01a29daf-d1fd-7b83-b5bc-03d721d16d1b",
    "decision": "BLOCK",
    "outcome": "CONFIRMED_FRAUD",
    "totalScore": 95,
    "flagCount": 2,
    "features": {
      "amountZScore": 3.2,
      "velocityCount24h": 8,
      "merchantNovelty": 1.0,
      "locationDeviationKm": 12500,
      "hourDeviation": 6,
      "ruleScore": 95,
      "ruleCount": 2
    },
    "evaluatedAt": "2026-12-22T12:17:55.340Z"
  }
]
```

### Features Included (fraud-features-v1)
| Feature | Description |
|---------|-------------|
| `amountZScore` | Transaction amount vs customer median (σ) |
| `velocityCount24h` | Transaction count in last 24h |
| `merchantNovelty` | 1.0 = first time with merchant |
| `locationDeviationKm` | Distance from last known location |
| `hourDeviation` | Hours from habitual transacting hours |
| `ruleScore` | Total rule score (0-100) |
| `ruleCount` | Number of fired rules |

---

## 11. Failure Semantics

| Failure | Engine Behaviour | Caller Action |
|---------|------------------|---------------|
| Duplicate `eventId` (Kafka) / `transactionId` (REST) | Exactly-once evaluation (DB PK); REST returns `ALREADY_PROCESSED` | Safe to retry |
| Malformed payload | DLT + WARN, partition not stalled | Fix producer; DLT messages can be republished after correction |
| DB/broker outage | Records unacked, retried with backoff → DLT after exhaustion | None (engine recovers); alert fires |
| Outbox publish failure | Retried next poll; duplicates possible after crash | Dedupe on `evaluationId` |
| Rule throws | Recorded `Errored`, fail-open per config; other rules still score | None; error rate alerted |

---

## 12. Scaling to N Instances (Verified at N=2)

The app tier is stateless: instances share the DB primary and one Kafka consumer group (`fraud-engine`). Partitions split across instances (6 partitions → 3+3 at N=2; scale-out beyond partition count is idle). Per-customer ordering preserved because a customer's partition is consumed by exactly one instance. Rule/AI config propagates to every instance within the 30s poller interval (verified: a rule disabled via instance 1 stopped firing on instance 2 after ≤35s; each instance serves its current snapshot meanwhile, so decisions can differ by ruleset version for <30s after a change — evaluations record the version).

---

## 13. Onboarding Checklist

1. **Register service** in the bank catalogue (harvest `GET /api/v1` info doc).
2. **Create Keycloak client** (`client_credentials`) with least scope from §2.
3. **(Streaming)** Agree partition count & keying (`customerId` — never round-robin); point producers at the JSON schema; load into schema registry if required.
4. **Send `correlationId`/`traceparent`**; confirm your id appears in engine logs (Loki query in `docs/RUNBOOK.md`).
5. **Wire dashboards/alerts** from `tools/monitoring/` (or point Prometheus at `/actuator/prometheus`).
6. **Load-test** with `tools/performance` (k6) against a staging instance before production cut-over.

---

## 14. Useful Links

| Resource | Location |
|----------|----------|
| OpenAPI Spec | `contracts/openapi.yaml` |
| AsyncAPI Spec | `contracts/asyncapi.yaml` |
| Transaction Event Schema | `tools/upstream/transaction-event.v1.schema.json` |
| Flag Event Schema | `contracts/flag-event.v1.schema.json` |
| Architecture Docs | `api-documentation.html` |
| ADRs | `docs/adr/` |
| Rules Guide | `docs/rules-guide.md` |
| Runbook | `docs/RUNBOOK.md` |
| Observability Plan | `docs/OBSERVABILITY_AND_INTEGRATION_PLAN.md` |

---

## 15. Support

- **Integration issues**: #fraud-engine-integration (Slack) or GitHub Issues
- **Schema questions**: #data-contracts (Slack)
- **Production incidents**: PagerDuty `fraud-engine-oncall`
- **Documentation**: `api-documentation.html` (standalone, offline)