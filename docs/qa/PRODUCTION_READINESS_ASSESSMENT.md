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

## Remediation executed (follow-up session, 2026-12-13)

All confirmed defects QA-D1..D10 are **FIXED** (each committed + pushed separately, verified
live against a rebuilt stack; `tools/e2e/qa-assessment.py` now reports **39 pass / 0 fail**,
`tools/e2e/poison-pill-e2e.py` ALL PASS):

| Defect | Fix commit | Evidence |
|---|---|---|
| QA-D1 amount scale >4dp → 500 | `9d8dfc2` | `Money` throws `IllegalArgumentException("…at most 4 decimal places")` → REST 400 (live-verified for 9dp and 5dp); Kafka path wraps as `InvalidPayload` → DLT. `MoneyScaleTest`. |
| QA-D2 invalid cursor → 500 | `a78c1f0` | `ApiExceptionHandler` unwraps `DataAccessException` cause chain for cursor failures → 400 with `errors[cursor]`. MockMvc test + live 400. |
| QA-D3 wrong Content-Type → 500 | `a78c1f0` | `HttpMediaTypeNotSupportedException` → 415 problem+json (live-verified). |
| QA-D4 DELETE collection → 500 | `a78c1f0` | `HttpRequestMethodNotSupportedException` → 405 + `Allow` header (live-verified). |
| QA-D5 `/favicon.ico` → 500 | `a78c1f0` | `NoResourceFoundException` → clean 404 problem (live-verified). |
| QA-D6 static UI lacked headers | `e20cedb` | `SecurityHeadersFilter` (lowest precedence, `setHeader` overwrite) sets nosniff/DENY/`Referrer-Policy: no-referrer`/`Cache-Control: no-store` on **all** responses; live-verified on `/`, `/app.css`, `/api/v1/flags` (note: at re-check, `/` already carried Spring Security's nosniff/DENY/cache headers but no `Referrer-Policy` — the filter now guarantees the full set everywhere). |
| QA-D7 history latency ~20× | `ef33c2f` | New index-aligned `findHistoryBefore` (DESC + LIMIT newest-1000, subject excluded in-query, reversed to ASC in memory). EXPLAIN ANALYZE on dev DB (K6-CUST-1, 12,500 rows): window query 306 ms / 12,499 rows → DESC LIMIT 1000 **10 ms**. Warm live evaluations for K6-CUST-1: ~55–70 ms (was 139 ms single-shot pre-fix; remaining cost is in-memory snapshot/rule work over the newest 1,000). No rule thresholds/semantics changed; `./mvnw verify` green. |
| QA-D8 `/actuator/info` empty | `daaa2a1` | `build-info` goal on spring-boot-maven-plugin; live: `{"build":{"artifact":"fraud-engine","version":"1.0.0-SNAPSHOT",…}}`. |
| QA-D9 customerId in logs; numeric amount coerced | `2c672c7` | (a) `LogSafe.shortHash` (first 8 hex of SHA-256) in DLT WARN + flag-publish debug (live log shows `keyHash=69087a09`, no raw id). (b) `StrictAmountDeserializer` rejects non-string `amount` tokens → malformed → DLT; listener test + `poison-pill-e2e.py` updated and ALL PASS live. |
| QA-D10 Keycloak healthcheck unsatisfiable | `2c672c7` | Healthcheck now a bash `/dev/tcp` probe of management port 9000 `/health/ready` (image has bash, no curl/wget); container verified **healthy**. |

Gap closures: **G2** — manual-only OWASP dependency-check workflow
(`.github/workflows/security-scan.yml`, `workflow_dispatch`, SHA-pinned actions,
`contents: read`, never fails the build; plugin 12.1.0 pinned via `security-scan`
Maven profile, resolution verified locally) — commit `a6bb1f5`. **G8** — Playwright
html reporter (`open: 'never'`) + existing retain-on-failure traces — same commit.
OpenAPI contract updated with 400/405/415 responses (`contracts/openapi.yaml`).

Conditions 1, 2 (query-level fix; SLA agreement still required) and 4 (scan wired,
first manual run still to be executed by an operator) above are substantively
addressed; conditions 3 and 5 remain open (see Explicitly NOT claimed).

## Production-lite hardening (2026-12-14) — see PRODUCTION_LITE_REPORT.md

Executed live: secret rotation (dev defaults rejected everywhere), secure-mode
re-validation incl. browser PKCE, TLS chain proof, fault injection (broken rule /
DB pause / Kafka pause), soak-lite with rolling restart, paired-instance
re-baseline (70.6 req/s aggregate, ~1.9× pre-fix), backup/restore drill (counts
match). CVE scan executed three ways and **blocked by NVD rate limiting** — no
dependency-risk claim. Verdict: **READY for production-lite; still conditional
for full production** pending HA Postgres+PITR, Kafka RF≥3, real certs/ingress,
central monitoring, retention sign-off, an SLA-backed prod-hardware load test,
a completed CVE scan, and the real ML lifecycle.

## Explicitly NOT claimed
- Secure-profile live auth (G-1), DB-outage recovery (G-4), real-model ML quality (G-5/G-6),
  production-volume performance (G-7/G-9), soak behaviour (G-10): untested in this environment.
  Passing unit/IT suites alone does not establish these.
