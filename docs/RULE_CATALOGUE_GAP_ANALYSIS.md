# Rule catalogue gap analysis (ChatGPT catalogue vs this engine)

Process: every catalogue family (TXN, ATO, ID, BEN, GEO, PAY, AML, BEH, MER, INT, COR,
ML features) was mapped against the engine as-is: 8 code rules, 2 declarative examples,
the 4 history signals (`RECENT_TRANSACTIONS`, `MERCHANT_HISTORY`, `BASELINE_STATS`,
`LAST_LOCATION`), the transaction schema (customer, merchant, MCC, country, channel,
device, category, amount/currency, occurredAt — event-time only, no balances, no
beneficiary graph, no auth/session events), and the `fraud-features-v1` vector (13 features).

## Already covered by code rules (8)

| Catalogue | Engine rule | Notes |
|---|---|---|
| TXN001 high-value | `amount-threshold` | Per-currency thresholds, strict > |
| TXN003/014 velocity | `velocity-count`, `velocity-amount` | Fixed windows, not customer-relative baselines |
| TXN010/BEN001-ish | `new-merchant-high-value` | Merchant-as-payee proxy; requires prior history |
| TXN002/BEH001 approx | `spending-spike` | Median-based (8×), not mean/stddev |
| GEO001/BEN002/PAY003 partial | `blocklist` | Country/MCC/merchant lists (params) |
| GEO003/ATO003 | `impossible-travel` | Country change < PT2H, exempt-country list |
| AML001 | `structuring` | Band below reporting threshold |

## Adopted now as declarative YAML rules (2026-12-14, seeded disabled/SHADOW, V10)

| Catalogue | New rule id | Expression |
|---|---|---|
| TXN005 unusual time | `unusual-transaction-time` | `habitualHour = false` with history |
| AML003/BEH006 dormant activity | `dormant-account-activity` | `minutesSincePrevious ≥ 14d` (bounded by 30d lookback) |
| GEO006 geographic velocity | `geographic-velocity` | ≥3 distinct countries in PT1H |
| PAY004 card testing (proxy) | `card-testing-indicator` | ≥5 priors in PT10M followed by ≤10 amount |
| TXN009 unusual channel | `unusual-channel` | `channelChanged` new fact |
| TXN013 duplicate (proxy) | `duplicate-transaction-indicator` | Same merchant+amount+currency within PT5M (new fact) |
| PAY001 CNP anomaly (proxy) | `card-not-present-anomaly` | `channel=CARD_NOT_PRESENT ∧ amountVsMedian ≥ 3` |
| TXN007 round amounts (partial) | `round-amount-high-value` | `amount mod 1000 = 0 ∧ amount ≥ 10000 ∧ recentCount(PT24H) ≥ 2` |

Plus the pre-existing declarative examples: `night-time-high-value` (TXN005-adjacent),
`high-value-new-merchant` (BEN001/TXN010 twin).

## Adopted Phase B1/B2-C (2026-12-17, seeded disabled/SHADOW, V11+V12)

Phase B1 adds the auth-events ingestion path the table below asked for
(`fraud.auth.attempts.v1` → `auth_attempt` → `AUTH_EVENTS` signal):

| Catalogue | New rule id | Expression |
|---|---|---|
| ATO004 failed logins | `multiple-failed-logins` | `failedAttemptCount(LOGIN_FAILED, PT10M) ≥ param` |
| PAY004 failed payments (real) | `failed-payment-burst` | `failedAttemptCount(PAYMENT_FAILED, PT10M) ≥ param ∧ amount ≤ param` |
| ATO005/COR001 (partial) | `password-reset-then-payment` | `authEventWithin(PASSWORD_RESET, PT30M) ∧ amount ≥ param` |
| ATO006 new device | `new-device-then-payment` | `authEventWithin(DEVICE_REGISTERED, PT15M) ∧ amount ≥ param` |
| BEN004 beneficiary added | `beneficiary-added-then-payment` | `authEventWithin(BENEFICIARY_ADDED, PT24H) ∧ ¬merchantKnown ∧ amount ≥ param` |

Phase B2/C adds cross-customer signals (`MERCHANT_GLOBAL_STATS`, `DEVICE_NETWORK`)
and profile facts:

| Catalogue | New rule id | Expression |
|---|---|---|
| MER001 (proxy) | `merchant-velocity-anomaly` | `merchantRecentCount(PT1H) ≥ param` across all customers |
| NETWORK device sharing | `shared-device-indicator` | `sharedDeviceCustomerCount(P7D) ≥ param` |
| GEO002 unusual country | `unusual-country-share` | `countryShare(P30D) < param ∧ historyCount ≥ param` |
| BEN009 (proxy) | `beneficiary-concentration` | `merchantConcentration(PT24H) ≥ param ∧ recentSum ≥ param` |

## Expressible with new facts/signals (not yet built — sized)

| Catalogue | Missing piece | Sizing |
|---|---|---|
| TXN006 frequency spike vs baseline, BEH002 count deviation, BEH007 profile change | Baseline **rate** facts (expected txns/day from history) | Small: 2 facts in `DeclarativeRule` + tests |
| TXN012 repeated failures, PAY005/PAY012 decline patterns, ATO004 failed logins | **Failed-attempt events** — **ADOPTED 2026-12-17**: `fraud.auth.attempts.v1` topic + `AUTH_EVENTS` signal (see Phase B1 table above); PAY005/PAY012 *decline-pattern* variants still need decline-reason detail in the auth event | Medium: new upstream topic + `FAILED_ATTEMPTS` signal — **done** |
| TXN010/BEN004/BEN005/BEN006 beneficiary age/change/dormancy | **Beneficiary registry** (first-seen/changed-at per payee) — merchant history is a partial proxy only | Medium: beneficiary signal + storage |
| BEN003/BEN007/BEN008/BEN009/BEN010, AML002/006/007/009/013, COR004/COR005 network/mule patterns | **Graph/network aggregates across customers** — history is strictly per-customer today | Large: new aggregation service/stream processor |
| MER001–MER010 merchant-side rules | **Merchant-centric history** (across all customers) — **PARTIALLY ADOPTED 2026-12-17**: `MERCHANT_GLOBAL_STATS` signal + `merchantRecentCount/Sum` facts (MER001 proxy shipped); MER002–010 need merchant-side baselines/aggregates beyond window counts | Medium: `MERCHANT_GLOBAL` signal backed by merchant-window aggregates — **done for MER001** |
| GEO002/005 unusual country/cross-border vs profile | Country **frequency profile** fact (share of history per country) — **ADOPTED 2026-12-17**: `countryShare` fact + `unusual-country-share` rule (GEO002); GEO005 cross-border amount profiling still open | Small: 1 fact (`countryShare`) — **done** |
| BEH003/BEH009, AML004/005/011/012 balance/cash-flow rules | **Balance & flow data** (balances, deposits/withdrawals direction) — transaction schema has no balance or direction | Large: schema enrichment upstream |
| ML017 balance depletion, ML008 account age, ML004 device trust, ML005/007/013/014 reputation/network scores | Enrichment data not in the transaction event | Medium–large: enrichment service at ingestion |

## Out of scope by design (different event sources / systems)

- **ATO001/002/005–012** (device/SIM/password-reset/session): identity & access events, not
  categorized transactions. Adoption path: a separate auth-events topic feeding the same
  engine with new signals — **PARTIALLY ADOPTED 2026-12-17**: `fraud.auth.attempts.v1`
  ingests LOGIN_*/PASSWORD_RESET/DEVICE_REGISTERED/SIM_CHANGED/etc. and ATO004/005/006
  shipped (see Phase B1 table); session/IP/geo auth detail (ATO001/002/007+) still needs
  richer auth-event fields upstream.
- **ID001–ID010** (identity documents, synthetic identity): KYC/onboarding systems.
- **INT001–INT010** (employee/insider): HR/IAM audit systems; segregation-of-duties is an
  IAM policy concern.
- **COR001–COR010 compound sequences**: need cross-event sequence correlation (auth→reset→pay)
  over an event store; single-transaction compounds are expressible today (see PAY001 proxy),
  true sequences are not.
- **AML014 sanctions / AML015 PEP**: list-screening services; engine-side, a sanctions hit
  should be a mandatory control independent of score (catalogue agrees) — our `blocklist`
  merchant list is the nearest mechanism, but a real sanctions feed is an upstream integration.

## ML features (catalogue §13 vs `fraud-features-v1`: 13 features)

Covered: amount deviation (ML001), velocity counts/sums (ML002), merchant novelty (ML007-proxy),
location/travel deviation (ML006), hour deviation (ML016), rule score/count (ML020).
Missing: volatility/stddev (ML003 — needs stddev fact), device trust/novelty beyond
`device_novelty` boolean (ML004 — present as novelty, no reputation score), IP reputation (ML005),
account age/inactivity in days (ML008/009 — inactivity approximated by `minutesSincePrevious`
in rules, not yet a feature), failed-auth ratio (ML010), historical fraud ratio (ML011 — needs
outcome-joined aggregates; outcome capture exists Stage 1), balance depletion (ML017),
profile-modification score (ML018), peer-group deviation (BEH010), sequence score (ML015).
Feature additions follow the schema-versioning rule: bump to `fraud-features-v2`, retrain.

## Rule-configuration structure (§1/§14/§17 of catalogue vs `rule_definition`)

Present: id, version, enabled, mode (ACTIVE/SHADOW), params (JSONB), updatedBy + audit trail,
per-rule severity/score (code/declarative), admin API with RBAC. Missing vs catalogue:
category, priority/order (evaluation is unordered set-union today — harmless as scores sum),
per-rule action (decision policy is global thresholds, not per-rule actions),
applicable-channel scoping, exclusions, cooldown/rate-limiting of alerts. All are additive
metadata/interpretation changes if the business wants them; none blocks detection today.
Scoring: engine uses capped sum (max 100) with REVIEW≥30/BLOCK≥70 — catalogue's weighted
formula + ML/network blend maps to the already-built Stage-5 aggregator (gated OFF, rules
keep block authority); weights require outcome-based calibration before ACTIVE use.

## Bottom line

The catalogue's transaction-centric core is largely covered or now adoptable via YAML.
The genuine gaps are **data**, not rule plumbing: auth/session events, failed attempts,
beneficiary/merchant/network aggregates, balances/flows, and identity/employee sources.
Each is an upstream ingestion + signal project, after which most catalogue rules become
declarative entries rather than new code — which is precisely the extensibility point.
