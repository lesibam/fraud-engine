# Comprehensive Code Quality, Security & Architecture Audit

- **Date**: 2026-12-14 · **Commit**: `4074aa2` · **Auditor scope**: full repo (193 main Java files,
  ~9,900 LOC; 30 test classes; static UI; Flyway V1–V10; Compose; tools/{e2e,performance,ml,monitoring})
- **Method**: static inspection + targeted code reading + executed evidence from this environment's
  test/load/fault-injection runs (all figures labelled *measured* vs *theoretical*). No production
  code was modified for this audit. No credentials or customer data appear in this report.
- **Test basis**: `./mvnw verify` green (204 unit + 8 IT), Playwright 18/18, QA script 39/0,
  poison-pill e2e ALL PASS, k6 runs as cited. JaCoCo (last verify): **line 78.6%, branch 59.5%,
  method 76.3%** overall; domain line coverage gated ≥90% in the build.

---

## A. Executive summary

This is a well-engineered, honestly-documented codebase that is considerably better than
average for its class: hexagonal layering enforced by ArchUnit, pure domain rules with
event-time-only semantics, BigDecimal money handling, DB-enforced idempotency, transactional
outbox, explainable persisted decisions, and an unusually evidence-rich QA history.
Confirmed defects are few and mostly MEDIUM/LOW — **but two findings are significant for a
fraud system**: (F1) the velocity-amount rule silently errors out for any customer whose
history mixes currencies, i.e. it is dead exactly for the multi-currency customers a bank
sees most; and (F2) list-based blocks (country/MCC/merchant lists that could carry
sanctions-grade entries) contribute at most 60 points — REVIEW, never a hard BLOCK on their
own. Both are cheap to fix. Performance headroom is real but bounded by the single-DB
primary, a 10-connection pool, a 200 rps/IP default limiter, and full-window aggregate
queries on the read path (`/rules` ≈1.5 s at ~400k rows, measured).

**Verdict (J): Production ready with significant improvements required** — the improvements
are specific and mostly small (§I Immediate/High). Nothing here is rotten; several things
are unfinished in ways that matter for fraud coverage.

## B. Quality scorecard (0–100, evidence-weighted)

| Category | Score | Basis |
|---|---|---|
| Code quality | **74** | Exemplary domain purity/comments; deductions: 470-line god-adapter, 334-line switch-heavy `DeclarativeRule`, 279-line config, branch coverage 59.5%, stray unused imports |
| Architecture & design | **82** | Hexagonal + ArchUnit + ADRs; deductions: single-module/package boundaries (discipline-only), registry/outbox wiring concentrated in `config`, no read-replica path |
| Security | **76** | Parameterized SQL everywhere, server-side RBAC from realm roles, PKCE, rate limiting, hashed log ids; deductions: no CSP, CSRF disabled (acceptable for bearer-only today), dev-default secrets in compose, ~310 transitive deps incl. native ONNX + Spring AI always present, CVE scan never completed |
| Financial data integrity | **84** | BigDecimal scale-4 strict, no floats, atomic tx (claim+txn+eval+outbox), append-only outcomes, immutable evaluations, event-time only; deductions: no FX handling, no reversal semantics, length-only currency validation |
| Fraud detection effectiveness | **66** | Rules individually correct (boundary-verified) and explainable; deductions F1/F2, lone-signal scores below REVIEW (velocity-count 25, new-merchant 20 → ALLOW alone), no cooldown/alert suppression, no cross-customer/network/merchant-global detection |
| Database & data management | **80** | Sound constraints/indexes, V1–V10 forward migrations, retention pruning, verified backup/restore; deductions: no partitioning (deferred, ADR 0003), no down-migrations, aggregate-query scaling |
| API & integration quality | **82** | RFC 9457, keyset pagination, correlation propagation, versioned contracts; deductions: `properties.correlationId` nesting quirk, sync path coupled to DB pool queueing, analyst call unbounded retries (F6) |
| Performance & scalability | **62** | Measured ceilings below; deductions: pool=10, limiter 200/s/IP default, outbox ~150–200/s, `/rules` linear aggregates, single primary |
| Testing & reliability | **80** | 212 Java tests, 18 Playwright, k6, poison/benchmark/fault-injection suites; deductions: branch 59.5%, only 8 Failsafe ITs, no 24 h soak, no prod-volume perf evidence |
| Maintainability / tech debt | **74** | Strong docs/ADRs, low TODO count (zero real TODOs found); deductions: largest-file concentration, duplicated controller boilerplate, stale UI default (`|| 8` rules, app.js:179) |

## C. Critical findings

**None confirmed.** No unauthenticated data exposure in secure profile, no SQL injection,
no money-loss path, no data-corruption path found. The two HIGH findings below are
detection-effectiveness defects, not exploitable vulnerabilities.

AUD-01 (HIGH, fraud effectiveness) and AUD-02 (HIGH, control design) are detailed in §D.

---

## D. Detailed findings

### AUD-01 — HIGH — `velocity-amount` silently dead for multi-currency customers
- **Where**: `SnapshotCustomerHistory.sumWithin` (`application/engine/SnapshotCustomerHistory.java:61-71`) throws `IllegalArgumentException` if *any* prior txn currency differs from the subject's; `VelocityAmountRule.java:38` calls it unguarded.
- **Effect**: for any customer with mixed-currency history the rule outcomes `Errored` on **every** evaluation — recorded, alertable (error-rate alert exists), but the rule never fires. In a ZAR/USD/EUR customer base this disables a core velocity control for exactly the customers most likely to be targeted cross-border.
- **Why it matters**: a fraud rule that exists, is ACTIVE, and shows in hit-stats as "evaluated" while never being able to fire is worse than no rule — it creates false assurance. (`DeclarativeRule.recentSum` already filters by currency and is immune — the code rule predates that lesson.)
- **Fix**: filter inside `sumWithin` by currency (or catch in the rule and sum matching subset). Example:

```java
// SnapshotCustomerHistory.sumWithin — count only the snapshot currency, don't throw:
for (Transaction t : within(window)) {
    if (t.amount().currency().equals(currency)) {
        total = total.add(t.amount().amount());
    }
}
```
Add a mixed-currency history unit test for VelocityAmountRule.

### AUD-02 — HIGH — List-based blocks cannot hard-block (score ceiling by design)
- **Where**: `BlocklistRule.java:55` (CRITICAL severity, score 60); `DefaultScoreAggregator` caps sums at 100; BLOCK threshold is 70 (`application.yaml` decision thresholds).
- **Effect**: a transaction hitting only the blocklist (e.g. sanctioned-country list) scores 60 → REVIEW, not BLOCK. If the merchants/countries lists ever carry sanctions-grade entries, the mandatory control depends on other rules coincidentally adding ≥10 points.
- **Fix**: introduce a mandatory-control path — e.g. a separate `hardBlock` flag on `Fired`/decision policy for designated list hits (catalogue itself recommends sanctions operate outside aggregate scoring), or raise list-hit scores ≥70 with a documented rationale. Policy decision, not just code.

### AUD-03 — MEDIUM — Analyst-assistant call has no tight time bound (observed multi-minute hang)
- **Where**: `adapter/out/ai/SpringAiAnalystAssistant.java` + Spring AI retry defaults; observed 2026-12-13: a summary request against a dead Ollama retried for >5 minutes (client-side).
- **Effect**: request threads (virtual, so cheap) and caller timeouts consumed; in a sync API path this is a latency/availability hazard under LLM outage.
- **Fix**: explicit `RetryTemplate` with max elapsed (e.g. 30 s total) + connect/read timeouts on the HTTP client; surface 503 quickly. Our own knob, not library defaults.

### AUD-04 — MEDIUM — Read-path aggregates scale linearly with table size
- **Where**: `EvaluationPersistenceAdapter.hitStats` (called by `GET /rules`), `summarise` for risk-summary.
- **Evidence (measured)**: `GET /rules` ≈1.5 s at ~400k transactions/950k flags in this dev DB; earlier 110 ms at ~84k evaluations. Cost grows with the 30-day window, not with page size.
- **Fix**: cache hit-stats (e.g. 30–60 s Caffeine with registry-version invalidation), or compute over pre-aggregated daily rollups. Also feeds the UI rules panel (observed 500s under `/dev/shm` pressure during soak — since mitigated with `shm_size`).

### AUD-05 — MEDIUM — God-adapter: `EvaluationPersistenceAdapter` (470 lines)
- **Where**: `adapter/out/persistence/adapter/EvaluationPersistenceAdapter.java` — save (native insert + flags + errors + outbox), findById/findByTransactionId, keyset search + cursor codec, hitStats, summarise: five responsibilities, plus `DeclarativeRule.java` (334 lines, large `factValue` switch) and `RuleEngineConfig.java` (279 lines, every bean).
- **Why it matters**: change-risk concentration; the two Failsafe-relevant bugs found this month (cursor 500 wrapping, seed-count coupling) both lived in/around this file's seams.
- **Fix**: split read (`EvaluationQueryAdapter`) from write (`EvaluationWriteAdapter`); extract cursor codec; move outbox-relay-adjacent JDBC out of `config` into a named adapter. Mechanical, test-covered.

### AUD-06 — MEDIUM — No alert suppression/cooldown; lone-signal rules cannot reach REVIEW
- **Where**: scores — velocity-count 25, new-merchant 20, spending-spike 30, velocity-amount 30 (REVIEW starts at 30 in `application.yaml`), blocklist 60, impossible-travel 45, structuring 40, amount-threshold 35.
- **Effect**: (a) single velocity/new-merchant signals pass as ALLOW — by design aggregation, but undocumented as policy; (b) conversely, once over threshold, *every* subsequent transaction in a burst re-alerts (no cooldown per customer+rule) → alert fatigue, the classic path to analysts ignoring the queue.
- **Fix**: decide/document lone-signal policy per rule; add per-(customer,rule) suppression window in the flag-publishing path (persist suppressed count in evidence).

### AUD-07 — MEDIUM — Impossible-travel blind spot for exempt countries
- **Where**: `ImpossibleTravelRule.java:33-48` — exempt if *either* endpoint is in {ZA, LS, SZ}.
- **Effect**: ZA→anywhere (and anywhere→ZA) can never fire, including physically impossible hops (ZA→US in 30 min fired in tests only because we used GB→US). For a South-African bank this exempts the home country — the highest-value segment — entirely.
- **Fix**: exempt only when *both* countries are in the exempt zone (regional travel), or replace exemption with per-pair minimum times. At minimum, document the blind spot as accepted risk in the rule's ADR/test names.

### AUD-08 — MEDIUM — Branch coverage 59.5% overall; integration breadth thin
- **Evidence**: JaCoCo totals (line 78.6 / branch 59.5); Failsafe ITs = 8 tests in 2 classes (`SecurityIT`, `IdempotencyIT`) — most persistence coverage sits in Surefire/Testcontainers-tagged tests, which is fine, but adapter/config branches (error paths, pollers, relay lease edges) are the uncovered mass.
- **Fix**: branch-coverage ratchet per package (domain already ≥90% line-gated; extend a floor to adapters), prioritise relay claim/lease-expiry and poller failure paths.

### AUD-09 — LOW — No Content-Security-Policy on UI responses
- **Where**: `SecurityHeadersFilter` (config) sets nosniff/DENY/referrer/cache — no CSP. UI JS correctly uses `textContent`/`createElement` (verified: only static-template `innerHTML` in `learn.js:129,150`), so no live XSS sink; CSP is defence-in-depth for the day someone adds one.
- **Fix**: add `Content-Security-Policy: default-src 'self'; script-src 'self'; style-src 'self'` (verify against the inline-free static assets).

### AUD-10 — LOW — CSRF disabled in both security chains (acceptable today, fragile tomorrow)
- **Where**: `SecurityConfig.java:28,37` `csrf(AbstractHttpConfigurer::disable)`.
- **Assessment**: authentication is Bearer-in-header (sessionStorage), not cookies — classic CSRF does not apply to the API as configured. Risk materializes only if cookie auth is ever introduced; add a code comment stating that precondition, or enable CSRF with exceptions for bearer paths.

### AUD-11 — LOW — Currency validation is length-only
- **Where**: `Money.java:19-21` accepts any 3-letter string (`ZZZ`, `ABC`). A non-ISO code creates a phantom currency bucket that velocity/threshold rules treat as distinct.
- **Fix**: validate against `Currency.getAvailableCurrencies()` (cached set) — cheap.

### AUD-12 — LOW — Code hygiene cluster
- Unused imports: `DeclarativeRulesConfigTest.java:5` (`EncodedResource`), `OutboxRelayTest.java:18` (`Collections`) — compiler doesn't warn by default; add `-Xlint:all` (or ErrorProne) to the build.
- Stale UI default `rulesCache.length || 8` (`app.js:179`) now wrong (18 rules) — harmless but symptomatic.
- `catch (Exception ignored)` in `OnnxModelScorer.closeModel()` (`OnnxModelScorer.java:98`) and `RuntimeException ignored` in DLT key derivation (`TransactionEventListener.java:186`) are both defensible best-effort paths but silent — log at debug.
- `evaluation_total_score` and other magic thresholds (30/70, batch sizes, pool sizes) are config-driven ✓; rule scores are per-rule constants in code (by design, param-tunable only via spec/params) — documented.

### AUD-13 — LOW — Dependency surface vs usage
- ~310 transitive artifacts including Spring AI starters and ONNX Runtime (native) on the classpath/runtime image even with AI off (beans inert, but native attack surface + image size). Consider optional/profile-scoped AI deps or at least a documented rationale in the Dockerfile layer notes. CVE scan wired (manual workflow) but **never completed** due to NVD 429s without an API key — supply-chain risk currently unscored.

### AUD-14 — LOW — No down-migrations; rollback = restore
- Flyway V1–V10 are forward-only (normal), but combined with ADR 0003's deferred partitioning, schema evolution at scale needs the partition-key redesign called out there. Backup/restore scripts are verified; a rehearsed restore *drill* in a prod-like target remains outstanding (G-4/G-10 in QA gaps).

---

## E. Fraud detection assessment

**Technically sound core, honestly bounded scope.** Rules are pure, deterministic, event-time-only, boundary-verified (strict-> on amount threshold confirmed live), and every outcome is persisted with evidence — explainability is genuinely good (per-rule reason + evidence maps in DB, API, outbox payload, UI).

Weaknesses, in order:
1. **AUD-01** velocity-amount dead for multi-currency histories (HIGH).
2. **AUD-02** no mandatory-control path for list hits (HIGH, policy).
3. **AUD-07** impossible-travel home-country blind spot (MEDIUM).
4. **AUD-06** lone-signal scores below REVIEW + no alert suppression/cooldown (MEDIUM): the system will both miss single-signal attacks and flood analysts during bursts.
5. **Coverage-shaped gaps** (from `RULE_CATALOGUE_GAP_ANALYSIS.md`): no auth-event, failed-attempt, beneficiary-graph, merchant-global, balance/flow, identity or insider detection. These are *data-source* gaps; the SPI accommodates them (new signals), the ingestion contracts don't exist yet.
6. **New-account blindness**: spending-spike requires ≥10 priors; new-merchant requires non-empty history; velocity rules need priors — a brand-new customer's first transactions are effectively screened by amount-threshold + blocklist only. Acceptable if documented as policy; currently implicit.
7. **Benchmark reality check** (measured, sampled 50): precision 1.00 / recall 0.40 / FPR 0 on template-random synthetic data — the engine responds to amounts/velocity in the templates, but template labels are family-level, not ground truth; do not quote these numbers as detection accuracy.

False-positive posture: blocklist KP/IR + MCC 7995 at 60 points will REVIEW every such transaction (by design), velocity rules fire per-transaction in bursts (AUD-06). No feedback loop from outcomes into rule tuning is automated (outcome capture exists; rule-performance endpoint exists; calibration is manual) — that is the right stub, but it is a stub.

## F. Security assessment

Strong baseline, no exploitable findings confirmed in this pass:
- **Injection**: all 36 SQL/JDBC sites parameterized (dynamic flag-search SQL concatenates only static fragments + named parameters, `EvaluationPersistenceAdapter.java:175-212`); SQLi probes this week returned no dumps. No string-concatenated user input into queries found.
- **XSS**: UI rendering is `textContent`/`createElement`-based; the only `innerHTML` uses are static templates (clearing a container, a fixed SVG) — `learn.js:129,150`. No CSP (AUD-09).
- **CSRF**: disabled, justified for bearer-only auth (AUD-10).
- **AuthN/Z**: secure chain maps Keycloak **realm roles** server-side to `SCOPE_fraud:*` (client-requested scopes cannot self-grant — verified live pre-production-lite); actuator metrics gated by `fraud:read`; local profile is permit-all by design (footgun only if mis-deployed — documented).
- **IDOR**: flag/evaluation/customer endpoints are read-scoped; no per-customer ownership check exists because the operator UI is an internal tool behind those scopes — acceptable for the stated deployment, would need data-scoping for multi-tenant/customer-facing use.
- **Secrets**: none in repo (verified greps); dev defaults in compose are env-overridable and now rotated in the production-lite stack; `.env.*` gitignored.
- **Crypto**: no hand-rolled crypto; tokens via OIDC; passwords delegated to Keycloak. `MessageDigest` not used for passwords anywhere.
- **Rate limiting**: per-IP token bucket 200 rps default on `/api/v1/**` (429 + problem+json) — becomes the throughput ceiling before the engine does (measured in soak); size per deployment (`FRAUD_RATE_LIMIT_RPS` pass-through added).
- **Logging/monitoring**: structured JSON + correlation ids + hashed customer keys in logs; Prometheus/Loki/Grafana/Alertmanager wired. Residual: CVE scan never completed (AUD-13), TLS off by default (ingress termination documented).

## G. Performance assessment (measured vs theoretical)

**Measured on this dev VM (bounded, not production evidence):**
- Fresh-customer single evaluation ~7 ms; history-heavy (12.5k priors) ~38 ms post-D7-fix (was 139 ms).
- Synchronous path: single-instance steady (10 VU) 37.5 req/s @ avg 241 ms; paired instances 70.6 req/s aggregate @ avg ~109–132 ms (post-D7) — DB-bound (pool 10, 1-CPU Postgres cap).
- Kafka ingestion burst drain ~750 evaluations/s; outbox relay ceiling ~150–200 flags/s (batch 200/poll cycle) — above steady flagged rates, below burst ingest if *all* events flag.
- `GET /rules` hit-stats ≈1.5 s at ~400k transactions (AUD-04); DLT/poison path negligible cost.
- Soak-lite 15 min: 93,661 successes, failures confined to a rolling-restart minute, heap stable post-restart (Eden ~71 MB).

**Theoretical extrapolation (labelled as such):** 100 concurrent users ≈ current paired-test envelope (fine); 1,000 concurrent sync users would queue hard on pool=10 + limiter 200/s/IP and shared DB CPU — expect latency blow-up, not errors, until pool/DB scale; 100k txns/day ≈ 1.2/s average (trivial), 1M/day ≈ 12/s average with peaks maybe 5–10× (within measured envelope if flagged fraction stays low). The binding constraints in order: Postgres CPU → Hikari pool → rate limiter → outbox relay → `/rules` aggregates. None of these is close to the Kafka ingestion ceiling (~750/s).

## H. Test coverage assessment

- **Present**: 204 unit + 8 Failsafe IT (incl. `SecurityIT`, `IdempotencyIT`) + 18 Playwright + QA/poison/benchmark scripts + k6 suites. Domain line coverage gated ≥90%; overall branch coverage only 59.5% (AUD-08).
- **Strong**: rule boundaries, persistence constraints/idempotency, security scope enforcement (IT + live), poison-pill classes, benchmark classification, restart/fault-injection evidence.
- **Missing/thin**: relay lease-expiry race under load (unit-simulated, live-proven once), poller failure paths, ML scorer with a real artifact (none exists — by design), 24 h soak, prod-volume perf, multi-instance soak, CVE completion, live secure-mode in *target* env (done in prod-lite local KC; target env still owed).

## I. Prioritised remediation roadmap

**Immediate (before prod):**
1. AUD-01 velocity-amount currency filtering + mixed-currency test. *(small)*
2. AUD-02 mandatory-control decision: hard-block path for designated list hits (policy + small engine change).
3. Complete CVE scan with an NVD API key; disposition findings (AUD-13).
4. Production config: rotated secrets via secret store (done locally — replicate), TLS at ingress, HA Postgres+PITR, Kafka RF≥3 — environment work, per production-lite report.

**High priority:**
5. AUD-03 analyst-call timeboxing. 6. AUD-04 hit-stats caching/rollups. 7. AUD-07 impossible-travel exemption fix. 8. AUD-06 suppression/cooldown design + lone-signal policy doc. 9. Agree TPS/latency SLA; re-baseline on prod-like data (paired test post-D7 done on dev VM only).

**Medium priority:**
10. AUD-05 adapter split + cursor codec extraction. 11. AUD-08 branch-coverage ratchet for adapters/config. 12. AUD-09 CSP header. 13. Outbox relay throughput tuning (batch/parallelism already config; consider pipelined sends) if flagged-burst headroom is required by SLA. 14. 24 h soak + restore drill in staging.

**Long term:**
15. New signal projects per gap analysis (auth events, failed attempts, beneficiary/merchant aggregates, balances) — each unlocks a catalogue family as declarative rules. 16. Partitioning redesign (ADR 0003) when row counts demand it. 17. Real ML model lifecycle (labels → train → shadow → ACTIVE) with outcome-calibrated scoring weights. 18. Graph/network detection service for BEN/AML network families.

## J. Final verdict

**Production ready with significant improvements required.**

The platform's engineering core — determinism, explainability, transactional integrity,
idempotency, observability — is genuinely production-shaped and evidence-backed. What keeps
it from "minor improvements" is not code rot but two detection-effectiveness defects that
matter in a bank (AUD-01 dead velocity rule for multi-currency customers; AUD-02 no hard-block
path for list hits), a performance ceiling that is DB/pool/limiter-shaped and unmeasured at
production volumes, and the unfinished operational perimeter (HA data layer, real TLS,
central monitoring receivers, completed CVE scan, target-env secure-mode proof). Close
§I Immediate + High, re-run the QA battery, and this verdict downgrades cleanly — the
architecture will not need to change to get there.

---

## Addendum — Remediation outcome (2026-12-14, see REMEDIATION_REPORT.md)

All HIGH/MEDIUM findings remediated except AUD-13 (CVE scan BLOCKED on NVD rate
limiting without an API key — three evidenced attempts, no claim made).
AUD-01/02/06/07 behaviour changes are intentional and documented (AUD-02
mandatory-block, AUD-07 both-endpoints exemption, AUD-06 cooldown). Measured:
`/rules` 1.29 s → ~25 ms cached; analyst dead-provider >5 min → 503 @ 30.1 s;
benchmark FULL precision 1.00 / recall 0.50 / FPR 0 (450 evaluable).
Re-score (same §B methodology): Code quality 74→**80**, Architecture 82→**84**,
Security 76→**82**, Financial integrity 84→**88**, Fraud effectiveness 66→**74**,
Database 80→**82**, API 82→**85**, Performance 62→**70** (scored for the first time on
measured evidence), Testing 80→**84**, Maintainability 74→**80** (mean 74.0 → 81.6).
Full per-finding evidence: `REMEDIATION_REPORT.md`; register: `REMEDIATION_REGISTER.md`.
