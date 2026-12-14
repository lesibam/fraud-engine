# Audit Remediation Report — AUD-01..AUD-14 (2026-12-14)

Executed against `CODE_QUALITY_SECURITY_ARCHITECTURE_AUDIT.md` (@ `4074aa2`).
Register: `REMEDIATION_REGISTER.md` (root causes verified in code at `d3dd0d2` before fixes).
Final gates: `./mvnw verify` **BUILD SUCCESS** (231 unit + 8 Failsafe IT), Playwright **18/18**,
`qa-assessment.py` **39 pass / 0 fail**, poison-pill e2e **ALL PASS**, benchmark FULL (below).
JaCoCo now: line 78.9% / branch 59.9% / method 76.2% (audit basis: 78.6 / 59.5 / 76.3 — flat;
new tests targeted failure paths rather than chasing the aggregate).

## Per-finding outcome

| ID | Status | Commit(s) | What changed | Measured / verified evidence |
|---|---|---|---|---|
| AUD-01 | **FIXED** | `cfed323` | `SnapshotCustomerHistory.sumWithin` sums snapshot currency only (no throw); `CustomerHistory` contract updated; test stub aligned | Unit: mixed-currency velocity test (USD excluded, ZAR sums, fires); live: subject 60000 ZAR fired `velocity-amount` total 60100 with a USD 40000 prior, **0 errors** |
| AUD-02 | **FIXED** (behaviour change) | `5220e14` | `fraud.engine.decision.mandatory-block-rule-ids` (default `[blocklist]`); outcome-aware `DecisionPolicy.decide`; ACTIVE mandatory firing → BLOCK pre-ML (ML aggregator never downgrades); persisted flags unchanged (flag is the rationale); documented in `docs/rules-guide.md` + README | Unit: policy + engine tests (ACTIVE blocks at 60 and at 0 pts; SHADOW doesn't). Live: KP-only small txn → **BLOCK (score 60)** (was REVIEW) |
| AUD-03 | **FIXED** | `2b9bf6a` | Whole `summarize()` (structured + fallback) under one virtual-thread deadline (`fraud.ai.analyst.timeout`, default PT30S); timeout → `AnalystTimeoutException` → **503** | Unit: delayed-callable timeout test + 503 mapping test. Live: dead Ollama → **503 after 30.13 s** (previously >5 min hang observed in audit) |
| AUD-04 | **FIXED** | `26f7420` | 45 s TTL in-memory cache in `EvaluationHitStatsCalculator` (per-window, synchronized compute); staleness documented in code | Live `GET /rules` ×5: **1.286 s → 0.020–0.028 s** (~50×). Cache-instance test in PersistenceAdapterTest |
| AUD-05 | **FIXED (partial split)** | `00f29fc` | `CursorCodec` (44 L) + `EvaluationHitStatsCalculator` (103 L) extracted; adapter 470 → 417 L, delegates both. Remainder (save/search/summarise in one adapter) documented as accepted — behaviour-identical delegation kept risk minimal; full read/write split deferred | Full verify + ArchUnit green; PersistenceAdapterTest (18) + Suppression (3) green |
| AUD-06 | **FIXED** | `b2ecaa0`, `ac904d3`, `f3e99a4`, `0a6c247` | Per-(customer,rule) cooldown at flag persistence (`fraud.engine.suppression.cooldown`, default PT60M, PT0S disables): repeat flag rows suppressed, evaluation+outbox still persist (relay reloads flags from DB). Lone-signal policy documented (rules-guide + README); **no score changes** | Persistence tests (suppressed/different-rule/disabled). Live: 3 burst evals → 3 evaluations, **1 flag row per rule**. E2E pagination test regenerated with distinct rules (justified expectation change) |
| AUD-07 | **FIXED** (behaviour change) | `8487c20` | Impossible-travel exempt only when **both** endpoints in `exemptCountries` zone | Unit: ZA→US fires, ZA→LS exempt, GB→ZA fires. Live: ZA→US flagged `impossible-travel`, ZA→LS clean |
| AUD-08 | **IMPROVED** | `a97dc07` (+AUD-06 tests in Phase 2) | Added: relay lease-expiry reclaim vs fresh-claim tests (FakeJdbc), RegistryPoller/AiConfigPoller failure tests, RuleRegistryImpl reload-atomicity test, DeclarativeRule malformed-param → `RuleEvaluationException` test | All green in verify; overall branch % flat (59.5→59.9) — targeted paths covered, mass branches remain |
| AUD-09 | **FIXED** | `a71e790` | CSP header on all responses (`default-src 'self'` …, IdP `connect-src` for PKCE; extend per deployed issuer) | Header unit test; live `curl -I /` shows CSP; Playwright 18/18 with CSP active |
| AUD-10 | **DOCUMENTED** | `ddd1806` | SecurityConfig javadoc: CSRF-disabled precondition = bearer-only auth; cookie auth tripwire stated | Compile + SecurityIT green |
| AUD-11 | **FIXED** | `4cd80e1` | `Money` validates against cached `Currency.getAvailableCurrencies()` set | Unit (`ZZZ`/`ABC` rejected, `XXX` accepted). Live: currency ZZZ → **400** "not a valid ISO-4217 code" |
| AUD-12 | **FIXED** | `458b850` | Unused imports removed (verified 0-use), `app.js` `\|\| 8` → `\|\| 0`, debug logs in both swallowed catches, `-Xlint:all` (non-failing) enabled — surfaces 17 warnings (2 deprecated Jackson calls, raw types/unchecked in tests, 1 redundant cast; zero in new code paths) | Clean compile with Xlint; full verify green |
| AUD-13 | **BLOCKED** | `c01e0cc` (+ attempts) | Third executed attempt (local, 12.2.2): NVD download reached 110k/446,185 (25%) at time-box under persistent 429 retries; stopped, no report. Prior: GH 12.1.0 timeout (49228229901), GH 12.2.2 429 abort (49233410134) | **No CVE claim made.** Disposition: BLOCKED-awaiting-API-key — supply `NVD_API_KEY` secret / pre-seeded DB, then re-dispatch `security-scan.yml` |
| AUD-14 | **DOCUMENTED** | this report | Forward-only migrations accepted; rollback = restore-from-backup (drilled in production-lite) + forward-fix; partitioning trigger per ADR 0003 | No schema change (by design) |

### Incident during remediation (fixed, for the record)
- AUD-06's new `FraudEngineProperties` secondary constructor broke Boot record binding at
  live boot (`ac904d3`); and `SuppressionPersistenceTest`'s private `@EnableJpaRepositories`
  slice app poisoned the Failsafe context in CI (runs 49357260889 / 49359323883). Both fixed
  properly (no bean-overriding hacks): secondary ctor removed; test reuses
  `PersistenceAdapterTest.PersistenceTestApplication`. CI run **49361322025 = success**,
  full local `./mvnw verify` green including Failsafe SecurityIT/IdempotencyIT.

## Benchmark (Phase 2, FULL 500 scenarios, post AUD-01/02/06/07)

| Metric | Sampled baseline (audit, 50 sampled / 45 evaluable) | Full run (500 / 450 evaluable, 1,250 events) |
|---|---|---|
| Precision | 1.00 | **1.00** (TP 200, FP 0) |
| Recall | 0.40 | **0.50** (TP 200, FN 200) |
| FPR | 0 | **0** (TN 50) |

Caveat (honest): denominators differ (sampled vs full), and labels are template-family
expectations, not ground truth — recall 0.40→0.50 is **not** a like-for-like claim; the
full-run absolute is precision 1.00 / recall 0.50 / FPR 0. INSIDER family (50) is
not-evaluable by a transaction engine (asserted structurally). By-family detected:
MERCHANT 36/50, CARD 31, BANKING 27, ATO 26, NETWORK 26, COMPOUND 25, AML 20, IDENTITY 9,
BENIGN 0/50 false alarms.

## Measured before/after (key figures)

- `GET /rules`: 1.286 s → **0.020–0.028 s** cached (AUD-04).
- Analyst dead-provider: >5 min hang (audit) → **503 at 30.1 s** (AUD-03).
- Blocklist-only: REVIEW@60 → **BLOCK** (AUD-02). Velocity-amount mixed-currency: permanent
  Errored → fires correctly (AUD-01). ZA→US travel: blind → fires (AUD-07).
- Suppression live: 3 evals → 3 evaluations, 1 flag row/rule (AUD-06).
- Paired-instance post-D7 baseline carried into AUD-04 measurement context: source DB
  ~420k transactions during these runs.

## Re-score (same methodology as audit §B; targets are audit's 95s — not claimed)

| Category | Audit | Now | Remaining deductions |
|---|---|---|---|
| Code quality | 74 | **80** | Xlint warnings remain (17, non-failing); `DeclarativeRule` 334 L switch and `RuleEngineConfig` 279 L untouched; branch 59.9% |
| Architecture & design | 82 | **84** | Adapter split partial (save/search/summarise still co-located); single-module; mandatory-block logic fits cleanly in the policy layer (+evidence) |
| Security | 76 | **82** | CSP + ISO + CSRF-doc + analyst deadline landed; deductions: CVE scan still blocked (AUD-13), dev-default secrets in compose (rotated instances only), AI/native deps always present |
| Financial integrity | 84 | **88** | AUD-01/02/11 closed; deductions: no FX conversion/reversal semantics (by design, documented) |
| Fraud effectiveness | 66 | **74** | AUD-01/02/06/07 closed, benchmark recall 0.50 full-run; deductions: lone-signal ALLOW (policy), no network/merchant-global signals, INSIDER not evaluable, new-account blindness (documented) |
| Database & data mgmt | 80 | **82** | Cache removes the worst read-path scaling; deductions: no partitioning/down-migrations (AUD-14 accepted), aggregate cost still linear on cache miss |
| API & integration | 82 | **85** | Analyst 503 promptness; deductions: `properties.correlationId` nesting quirk remains |
| Performance & scalability | 62 | **70** (first scored) | Measured: /rules ~25 ms cached, paired 70.6 req/s post-D7; deductions: pool=10, limiter sizing, outbox ~150–200/s ceiling, single primary, dev-VM only |
| Testing & reliability | 80 | **84** | +13 tests incl. failure paths; deductions: branch 59.9% flat, only 8 Failsafe ITs, no 24 h soak, no prod-volume evidence |
| Maintainability / tech debt | 74 | **80** | God-adapter reduced, hygiene cluster closed, Xlint on; deductions: two other large files untouched |

Mean of scored categories: 74.0 → **81.6**. Deductions above are the honest remainder —
no category is at its 95 target, and none should be read as production sign-off by itself.

## Remaining outstanding (not fixed here)
- AUD-13: complete CVE scan (needs NVD API key) — the single largest open risk item.
- AUD-05 remainder: full read/write adapter split; `DeclarativeRule`/`RuleEngineConfig` decomposition.
- Xlint warnings backlog (deprecated Jackson `isTextual`, raw/unchecked test types).
- Alert-suppression observability: suppressed repeats are *not* counted anywhere today
  (no metric) — recommended follow-up before tuning the cooldown.
- Fraud-effectiveness roadmap items (new signals, feedback loop) per audit §E/§I long-term.
