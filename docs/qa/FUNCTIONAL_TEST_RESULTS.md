# Functional Test Results

Method: `tools/e2e/qa-assessment.py` against live app (profile `local,docker`). Expectations
derived from `GET /api/v1/rules` params and domain rule code — not invented.

| ID | Scenario | Expected | Actual | Verdict |
|---|---|---|---|---|
| FUNC-01 | Benign fresh customer, 100 ZAR ZA | ALLOW, no flags | ALLOW, flags [] | PASS |
| FUNC-02a | amount-threshold 1499.99 USD (threshold 1500) | no fire | no fire | PASS |
| FUNC-02b | exactly 1500.00 USD | no fire (strictly greater) | no fire | PASS |
| FUNC-02c | 1500.01 USD | fires | fires | PASS |
| FUNC-03a | blocklist country KP | fires | fires | PASS |
| FUNC-03b | blocklist MCC 7995 | fires | fires | PASS |
| FUNC-04 | 7 txns in PT10M (maxCount 5) | velocity-count fires on 6th/7th | fires on 6th and 7th | PASS |
| FUNC-05 | 3×20000 ZAR in PT1H (max 50000) | velocity-amount on 3rd | fires | PASS |
| FUNC-06 | GB→US in 30m (< PT2H min travel) | impossible-travel | fires | PASS |
| FUNC-07 | 6000 ZAR first txn at new merchant (after seeded history) | new-merchant-high-value; 2nd same-merchant no fire | fires, then does not | PASS |
| FUNC-08 | 10×100 ZAR history, then 1000 (10× median > 8×) | spending-spike | fires | PASS |
| FUNC-09 | 3×24000 ZAR in PT24H (band <25000) | structuring on 3rd | fires (+velocity-amount) | PASS |
| FUNC-10 | KP + 30000 ZAR + new merchant (with history) | blocklist+amount-threshold+new-merchant, BLOCK | all three, BLOCK score 95 | PASS |
| FUNC-11 | blocklist disabled via PUT, KP txn | no blocklist flag | no flag (restored after) | PASS |
| FUNC-12 | blocklist SHADOW, KP small txn | flag persisted shadow=true, decision ALLOW | exactly that | PASS |
| FUNC-13 | rule exception isolation (live) | Errored recorded, decision fail-open | **BLOCKED live** (not injectable without code change); covered by unit tests (`RuleEngineTest` Errored outcomes) | BLOCKED (evidence: unit) |

Notes: first-ever transaction cannot fire new-merchant-high-value by design
(`history.isEmpty()` guard) — verified in code; test seeded history accordingly.
Assessment correctness: every evaluation returned persisted-rule evidence
(ruleId/version/severity/score/reason/evidence maps) with consistent decisions;
equivalent fresh-customer inputs produced identical decision+score+flags (AI-03 manual check).
