# Production Readiness Assessment

## Decision: **READY WITH CONDITIONS**

No CRITICAL or HIGH defects confirmed. Core fraud correctness, persistence integrity,
idempotency, poison-pill handling, and observability all verified with executed evidence
this session (see QA_EXECUTION_SUMMARY for totals: 188 Java tests, 17 Playwright,
48 scripted QA checks — 37 pass / 2 fail / 9 observed — plus DB, security, reliability
and k6 executions). The conditions below are remediation items, not blockers to a
controlled production rollout on target infrastructure — but each must close before
declaring full READY:

1. **Fix wrong-status defects (QA-D1..D4)** — amount scale >4dp → 500 (validate in DTO/Money
   → 400), invalid cursor → 400 (map `InvalidDataAccessApiUsageException` cause or validate
   cursor in web layer), wrong Content-Type → 415, unsupported method → 405. Small, contained
   changes in `ApiExceptionHandler`/validation.
2. **Performance at volume (QA-D7)** — history-signal queries degrade ~20× on customers with
   ~12k transactions; k6 smoke latency thresholds fail on the grown dev dataset. Tune
   (index-aligned query, planner hint-free rewrite, or history pre-aggregation), then agree
   and meet a written TPS/latency SLA on production-like data/hardware. Paired-instance gain
   is DB-bound until this lands.
3. **Re-validate secure mode live in the target environment** (G-1): Keycloak realm, PKCE UI
   flow, service-client scopes, actuator gating — plus fix the Keycloak healthcheck (QA-D10).
4. **Dependency CVE scanning in CI** (G-2) before first prod deploy.
5. **Production configuration hardening**: override all dev-default secrets
   (`DB_PASSWORD`, `KEYCLOAK_ADMIN_PASSWORD`, `GRAFANA_ADMIN_PASSWORD`), real TLS at ingress,
   managed HA Postgres with PITR, 3-broker Kafka RF≥3, bank-central Prometheus/Loki/Alertmanager
   receivers (per OBSERVABILITY_AND_INTEGRATION_PLAN §5), retention sign-off (365 d default).

## Confirmed defects (severity per §18)
- QA-D1 MEDIUM — amount with scale >4 → HTTP 500 (`ArithmeticException` at `Money.<init>`) instead of 400.
- QA-D2 MEDIUM — invalid pagination cursor → HTTP 500 instead of documented 400.
- QA-D7 MEDIUM — history-heavy evaluation latency degradation (perf; see PERFORMANCE report).
- QA-D3 LOW — wrong Content-Type → 500 instead of 415. QA-D4 LOW — DELETE on collection → 500 instead of 405.
- QA-D5 LOW — `/favicon.ico` → 500 (log noise). QA-D6 LOW — UI static response lacks security headers.
- QA-D8 LOW — `/actuator/info` empty (no build-info). QA-D9 LOW — customerId (Kafka key) printed in DLT WARN log (ADR 0006 tension); numeric amounts coerced (contract leniency).
- QA-D10 LOW — Keycloak container healthcheck unsatisfiable (no curl in image) → permanently "unhealthy".

## Explicitly NOT claimed
- Secure-profile live auth (G-1), DB-outage recovery (G-4), real-model ML quality (G-5/G-6),
  production-volume performance (G-7/G-9), soak behaviour (G-10): untested in this environment.
  Passing unit/IT suites alone does not establish these.
