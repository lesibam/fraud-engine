# API Test Results

Discovered surface (from controllers): `/api/v1` evaluations, flags, customers risk-summary,
rules (+admin PUT), replay, stats/rule-hits, `/api/v1/fraud/**` (outcomes, analyst-summary,
rules/performance, ml/feature-export), `/api/v1/admin/ai-config`, `/auth/config`, `/api/v1` info,
actuator health/info/metrics/prometheus. OpenAPI contract: `contracts/openapi.yaml`.

| ID | Scenario | Expected | Actual | Verdict |
|---|---|---|---|---|
| VAL-01 | missing externalId | 400 RFC9457 | 400, field errors listed | PASS |
| VAL-02 | negative amount | 400 | 400 (pattern) | PASS |
| VAL-03 | zero amount | evaluated (Money allows ≥0) | 200 | PASS |
| VAL-04 | 999,999,999.99 ZAR | evaluated, amount-threshold fires | 200, fires | PASS |
| VAL-05 | amount scale 9dp `10.123456789` | 400 (column is numeric(19,4)) | **500** `ArithmeticException: Rounding necessary` at `Money.<init>` — **QA-D1 MEDIUM** | FAIL (observed) → **FIXED** `9d8dfc2`: 400 "amount must have at most 4 decimal places" (live-verified) |
| VAL-06 | malformed JSON | 400 | 400 | PASS |
| VAL-07 | JSON body, `Content-Type: text/plain` | 415 | **500** `HttpMediaTypeNotSupportedException` unhandled — **QA-D3 LOW** | FAIL (observed) → **FIXED** `a78c1f0`: 415 problem+json (live-verified) |
| VAL-08 | unexpected extra field | ignored or 400 | 200 (ignored) | OBSERVED |
| VAL-09 | currency `ZZZZ` | 400 | 400 | PASS |
| VAL-10 | MCC `123` | 400 | 400 | PASS |
| VAL-11 | channel `PIGEON` | 400 | 400 | PASS |
| VAL-12 | occurredAt `not-a-date` | 400 | 400 | PASS |
| VAL-13 | transactionId `not-a-uuid` | 400 | 400 | PASS |
| VAL-14 | future occurredAt (2030) | accepted (event-time design) | 200 ALLOW | OBSERVED |
| API-01 | GET nonexistent evaluation | 404 problem+json + correlationId | 404 ✓ (correlationId nested under `properties` in Jackson 3 serialization) | PASS |
| API-02 | invalid flags cursor | 400 (documented in handler) | **500** — `InvalidDataAccessApiUsageException` wraps the IllegalArgument, handler misses it — **QA-D2 MEDIUM** | FAIL → **FIXED** `a78c1f0`: cause-chain unwrap → 400 `errors[cursor]` (MockMvc test + live-verified) |
| API-03 | DELETE /api/v1/evaluations | 405 | **500** `HttpRequestMethodNotSupportedException` unhandled — **QA-D4 LOW** | FAIL → **FIXED** `a78c1f0`: 405 + `Allow` header (live-verified) |
| API-04 | keyset pagination limit=2 + cursor | disjoint pages | disjoint, cursor works | PASS |
| API-05 | flags `decision=BLOCK` filter | only BLOCK returned | all returned flags `transactionDecision=BLOCK` | PASS |
| API-06 | `X-Correlation-Id` request header | echoed in response | echoed (`qa-corr-1`) | PASS |

Error bodies: RFC 9457 shape throughout; no stack traces/SQL/framework internals in any sampled
error body (SEC-03 PASS). `correlationId` appears under `properties` (Spring ProblemDetail +
Jackson 3) rather than top-level — clients must read `properties.correlationId` (LOW doc note).
