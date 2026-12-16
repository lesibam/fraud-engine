# Production observability & bank-wide integration plan

Status: **implemented in this change** (each item marked ✅/🔌 where a bank-internal
system must still supply the endpoint). Owner: fraud-engine team. Review cadence: per release.

## 1. Gap audit (starting point)

| Area | Existed | Missing |
|---|---|---|
| Metrics | `fraud.rule.evaluations`, `fraud.evaluation.duration` (histogram), decisions, duplicates, model/analyst counters; 5 Prometheus alerts | Outbox backlog/age, DLT, Kafka ingest outcome, publish outcomes; dashboards; SLOs; Alertmanager config |
| Logging | Logstash JSON to console; PII rules (ADR 0006) | Correlation/trace propagation REST↔Kafka; file appender for shipping; no collector stack; correlationId in problems was random, unlinked to logs |
| Tracing | — | W3C `traceparent` propagation (REST in, Kafka in/out); full OTLP tracing is a bank-collector plug-in (§5) |
| Health | Boot db/disk/liveness/readiness probes | Outbox-aware readiness detail; explicit probe groups |
| Contracts (bank-wide reuse) | JSON schemas in `tools/upstream/`, Kafka topic conventions, RFC 9457 errors | OpenAPI + AsyncAPI specs as versioned artefacts; CloudEvents attributes on outbound flags; service discovery/info endpoint; integration guide (auth, idempotency, versioning/deprecation) |
| Ops | Backup/restore scripts, retention, CI | Runbook, SLO definitions, dashboard, alert→runbook links |

## 2. Principles

1. **Three signals, one correlation id.** Every REST call and Kafka record carries
   `correlationId` (and W3C `traceparent` when the caller sends one) into MDC; logs,
   metrics and problem responses in that request share it. Outbound flags propagate it.
2. **Logs are pointers, not copies** (ADR 0006): never log payloads/customer ids in plain
   text. Forensics use persisted evaluations via the API.
3. **Prometheus-native metrics, OTLP-ready.** No proprietary agent lock-in: `/actuator/prometheus`
   scrapes anywhere; logs ship as JSON files/stdout to the bank's collector (Loki demo stack here).
4. **Contracts are artefacts.** OpenAPI/AsyncAPI live in `contracts/`, versioned with the code;
   additive-only changes within a major version; deprecation ≥ 2 minor releases.
5. **Fail-open stays fail-open.** Observability never blocks the evaluation path (metrics port
   methods "must never throw"); health detail degrades, alerts fire, decisions continue.

## 3. SLOs (initial, tune after 30 days of production traffic)

| SLO | Target | Source metric |
|---|---|---|
| Engine availability (`/actuator/health` UP) | 99.95 % / 30 d | `probe_success{job="fraud-engine"}` |
| Evaluation p99 latency | < 50 ms (guide NFR) | `fraud_evaluation_duration_seconds_bucket` |
| Rule error rate | < 1 % of rule evaluations | `fraud_rule_evaluations_total{outcome="errored"}` |
| Outbox drain lag (oldest unpublished) | < 60 s | `fraud_outbox_oldest_age` |
| DLT arrivals that are *valid-schema* business rejects | 0 (all are contract breaches) | `fraud_kafka_dlt_total` |
| Kafka ingest success (processed+duplicate) | > 99.9 % of received | `fraud_kafka_events_total{outcome}` |

Error-budget burn alerts (fast 5 m / slow 1 h multi-window) are in
`tools/monitoring/prometheus-rules.yml`; wire them to Alertmanager routes in the bank's stack.

## 4. Implementation slices (this change)

### A. Correlation & remote-ready logging ✅
- `config/CorrelationFilter` (REST): honours inbound `X-Correlation-Id`/`traceparent`,
  generates UUID when absent, sets MDC `correlationId`+`traceId`, echoes both as response
  headers. `config/CorrelationContext` is the single MDC helper.
- Kafka inbound: listener extracts `correlationId`/`traceparent` (or CloudEvents
  `ce-id`) headers into MDC for the record's processing, restores afterwards.
- `ApiExceptionHandler` reuses the MDC correlationId in problem+json (links log ↔ response).
- Outbound flags: headers `correlationId`, `traceparent` (when present), plus CloudEvents
  attributes (`ce-specversion`, `ce-type`, `ce-source`, `ce-id`, `ce-time`) — additive only,
  existing `idempotency-key`/`event-type` headers unchanged. Because publishing is async via
  the outbox, ingress correlation is persisted on the outbox row (V7 `correlation_id`/`traceparent`)
  and restored by the relay — verified live: a Kafka record's `correlationId`+`traceparent`
  arrive intact on the outbound flag.
- Logging: JSON (Logstash) to console **and** rolling file (`LOG_FILE`, default
  `/app/logs/fraud-engine.json.log` in Docker) so a collector (Alloy/Fluent Bit/OTel
  collector filelog receiver) can tail & ship remotely without app changes. Levels env-tunable.

### B. Metrics & health ✅
- New meters (via `EvaluationMetricsPort`, never-throw): `fraud.kafka.events` (outcome tag),
  `fraud.kafka.dlt` (reason tag), `fraud.outbox.published`, `fraud.outbox.publish.failures`,
  gauges `fraud.outbox.pending` and `fraud.outbox.oldest_age` (seconds, updated each relay poll).
- `OutboxHealthIndicator` (`/actuator/health/outbox` detail: pending count, oldest age);
  readiness probe = `readinessState + db + outbox`, liveness = `livenessState`.
- Expanded alert rules: outbox backlog/age, DLT growth, ingest failure ratio, DB-pool saturation,
  5xx ratio, JVM OOM-ish (heap) guardrails, multi-window burn for p99 SLO.

### C. Monitoring stack (Compose `observability` profile) ✅
Prometheus (19090) scraping the app, Alertmanager (19093), Grafana (13000) with provisioned
datasources + `fraud-engine` dashboard, Loki (13100) + Alloy tailing the app's JSON log file
from the shared `app_logs` volume. All loopback-bound, lean memory limits, profile-gated so the
default dev stack is unchanged. Wire Grafana/Loki/Prometheus *hostnames* to the bank's central
instances in production — configs are portable (only scrape target + datasource URLs change).

```bash
docker compose --profile observability up -d prometheus grafana loki alloy alertmanager app
# Grafana http://localhost:13000  Prometheus http://localhost:19090  Loki http://localhost:13100
```

```mermaid
flowchart LR
    APP["fraud-engine pods<br/>JSON logs · /actuator/prometheus"]
    APP -->|"tail (file / pod logs)"| ALLOY["Alloy"]
    ALLOY --> LOKI[("Loki<br/>correlationId / traceId metadata")]
    APP -->|"scrape 15s"| PROM["Prometheus<br/>fraud_* metrics"]
    PROM -->|"12 alert rules"| AM["Alertmanager"]
    GRAF["Grafana<br/>Operations dashboard · Explore"] --> PROM & LOKI
```

### D. Bank-wide integration contracts ✅
- `contracts/openapi.yaml` — REST API (`/api/v1`), security schemes (OAuth2 client-credentials
  + PKCE browser flow, existing `fraud:read|write|admin` scopes), RFC 9457 errors, correlation headers.
- `contracts/asyncapi.yaml` — `fraud.transactions.categorized.v1` (in, keyed by customerId,
  `eventId` idempotency), `.dlt`, `fraud.flags.raised.v1` (out, CloudEvents headers,
  at-least-once → dedupe on `evaluationId`). Payloads reference the JSON schemas in `tools/upstream/`.
- `GET /api/v1` service-info document (name, version, contract links, health/metrics links)
  for service-catalogue harvesting.
- Integration rules: additive-only schema evolution per major; `schemaVersion` must stay `1`
  until a v2 topic; consumers dedupe by `evaluationId`/`eventId`; producers must send
  `correlationId`/`traceparent` headers; service accounts use `client_credentials` with the
  least scope (read ≪ write ≪ admin); REST writes are idempotent via `externalId`/`transactionId`.
- See `docs/INTEGRATION_GUIDE.md` for the consumer/producer onboarding checklist.

### E. Runbook ✅ (`docs/RUNBOOK.md`)
Alert→first-check→action table for every alert in `prometheus-rules.yml`, plus log/metric
queries (LogQL/PromQL) using `correlationId`.

## 5. Remaining bank-supplied plug-ins 🔌 (documented, env-only switches)

| Capability | Switch | Bank provides |
|---|---|---|
| Central Prometheus/Grafana/Loki | `PROMETHEUS_URL`, `GRAFANA_URL`, `LOKI_URL` (integration guide) | hosted instances; point scrape/dashboards there |
| OTLP tracing/logs export | future `management.otlp.*` (tracer bridge) — propagation already W3C-compatible | OTLP collector endpoint |
| Alert routing | `tools/monitoring/alertmanager.yml` routes (example PagerDuty/Slack/email hooks) | Alertmanager receivers / PagerDuty service |
| Service discovery | app is stateless; register `GET /api/v1` info doc in catalogue (Consul/K8s/… ) | bank's discovery |
| Kafka schema registry | JSON-schema files in `contracts/` are registry-ready | registry instance (topic config unchanged) |
| TLS/mTLS to bank systems | existing `SSL_*` app TLS or ingress termination | certs/ingress |

## 6. Verification

Unit tests for correlation filter/context, listener MDC + metrics hooks, outbox gauges,
publisher headers, outbox health indicator; `./mvnw verify` green; live: stack up with
`observability` profile, Prometheus targets UP, dashboard panels return series, a flagged
event appears in Loki with matching `correlationId` across REST log, Kafka headers and problem+json.
