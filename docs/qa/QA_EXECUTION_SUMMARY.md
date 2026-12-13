# QA Execution Summary — Fraud Rule Engine (production-readiness assessment)

- **Date**: 2026-12-13 (~18:20–19:00 SAST)
- **Commit under test**: `cea0378` (main)
- **Environment**: Docker Compose dev stack (Postgres 17, Kafka 4.0 KRaft, app container
  profile `local,docker`, loopback ports). **Not production.** No real customer data used;
  all QA data under `QA-*`/`CUST-POISON*` test customers.
- **Application version**: `1.0.0-SNAPSHOT` (Maven). `/actuator/info` returns `{}` (see LOW finding QA-D8).

## Totals (this execution)

| Suite | Executed | Passed | Failed | Blocked/Observed |
|---|---|---|---|---|
| Java unit (Surefire) | 180 | 180 | 0 | 0 skipped |
| Java integration (Failsafe/Testcontainers: incl. `SecurityIT`, `IdempotencyIT`) | 8 | 8 | 0 | 0 |
| Playwright (existing suite, tools/e2e) | 17 | 17 | 0 | 0 |
| QA assessment script (tools/e2e/qa-assessment.py) | 48 | 37 | 2 | 9 observed (3 are defects with wrong status codes) |
| k6 smoke (evaluations.js, conservative) | 1 run (66 req) | 0% errors, checks 100% | latency thresholds FAIL | — |
| Manual DB / security / reliability checks | 12 | 9 | 2 (findings) | 1 (DB interruption, not safely executable) |

**Grand total: 253 scripted checks executed — 242 passed, 2 failed (both HTTP-500-instead-of-4xx),
9 observed (3 further 500-defects among them).**

## Headline findings
- Core fraud correctness is strong: every seeded rule verified firing / not-firing / at-boundary
  against live-derived thresholds; disabled and SHADOW modes behave correctly; assessments are
  explainable and persisted atomically (0 orphan transactions/evaluations/flags in 132k+ rows).
- Idempotency holds sequentially, concurrently, and cross-instance (verified earlier today).
- **Defects found (no CRITICAL/HIGH):** 2 MEDIUM wrong-status defects asserted by script
  (invalid cursor 500, DELETE 500) + 2 MEDIUM/LOW observed 500s (amount scale >4dp, wrong
  Content-Type), 1 MEDIUM performance degradation (history-heavy customers ~20× slower;
  k6 smoke latency thresholds failed), several LOWs (favicon 500, missing UI security headers,
  empty /actuator/info, numeric-amount coercion, customerId in DLT warn log, Keycloak
  healthcheck cannot pass — no curl in image).
- Auth/secure profile: covered by `SecurityIT` + prior live Keycloak validation (README);
  **not re-executed live in this run** (running app is `local` profile by design) — evidence gap, see SECURITY_ASSESSMENT.

## Verdict
See PRODUCTION_READINESS_ASSESSMENT.md: **READY WITH CONDITIONS**.

## Evidence locations
- Java: `target/surefire-reports/`, `target/failsafe-reports/` (native, preserved locally; not committed)
- Playwright: console report in session log; `tools/e2e/test-results/` (empty on success; no HTML report configured by default)
- k6: session output (`/tmp/qa-k6-smoke.txt` during execution); numbers transcribed in PERFORMANCE_TEST_RESULTS.md
- QA script output: transcribed in FUNCTIONAL/API reports; rerun: `python3 tools/e2e/qa-assessment.py`
- Commands: `./mvnw verify` · `cd tools/e2e && npm test` · k6 via `tools/performance/run.sh` (see report) · `python3 tools/e2e/poison-pill-e2e.py` (previous run same day, ALL PASS)
