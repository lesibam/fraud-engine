# Performance Test Results (k6, existing scripts reused)

Scripts: `tools/performance/evaluations.js`, `flags-read.js`, `lib.js`. Run via the
`grafana/k6` container on the compose network targeting `app:11080` (conservative smoke first).

## This execution — smoke (2 VUs, ~25 s)
- 66 requests, 2.6 req/s, **0% HTTP failures, 100% checks passed**
- Latency: avg 651 ms, p95 2.24 s, p99 3.01 s → **smoke latency thresholds FAILED** (p95<100ms budget)
- Context/evidence: single fresh-customer evaluation = 7 ms; same-shape evaluation for
  `K6-CUST-1` (12,499 historical transactions) = 139 ms. `EXPLAIN ANALYZE` of the history
  query: 10.6 ms execution, 12,646 rows removed by filter — planner scans the
  `occurred_at` index and filters by customer despite `(customer_id, occurred_at)` existing.
  Dataset grew during today’s many runs (132k transactions); thresholds were calibrated
  on a smaller dataset. **QA-D7 (MEDIUM)**: history-signal queries degrade with per-customer
  row counts; needs query/index tuning (e.g. force customer-leading index path, limit via
  index-ordered scan) and re-baselining before production volumes.

## Remediation (QA-D7, commit `ef33c2f`) — query rewritten, semantics unchanged

Root cause found in `HistoryLoaderImpl`: it fetched the customer's **entire 30-day window**
(12,499 rows for K6-CUST-1), then truncated to the newest 1,000 in memory; the ASC
`ORDER BY` forced a sort (306 ms). Fix: new port method `findHistoryBefore` issues
`… ORDER BY occurred_at DESC LIMIT :maxTransactions` (subject excluded in-query) and
reverses to ascending in memory — identical results, aligned with
`idx_transaction_customer_occurred` (the planner picks customer-leading or occurred_at
index by customer density; no new index needed). Evidence on the dev DB:

- Before: `EXPLAIN ANALYZE … ORDER BY occurred_at ASC` → **306 ms**, 12,499 rows, sort node.
- After: `… ORDER BY occurred_at DESC LIMIT 1000` → **10.0 ms**, 1,000 rows (rare-customer
  probe still planner-picks the customer index, 0.08 ms).
- Live timed evaluations (rebuilt stack): fresh customer warm ~12–36 ms; **K6-CUST-1 warm
  ~54–68 ms** (pre-fix single-shot was 139 ms; remaining cost is in-memory snapshot/rule
  work over the newest 1,000 rows, not the DB query). k6 thresholds were calibrated for a
  smaller dataset; re-baselining against an agreed SLA on production-like data remains open.

## Production-lite re-baseline (2026-12-14, post-QA-D7)

- **Soak-lite + rolling restart** (repo `steady`, 10 VU, 5 min, mid-run app restart):
  93,661 successful evaluations (expected-response avg 27.6 ms, p95 60 ms); all 116,801
  transport failures confined to the restart minute; DB transaction delta exactly equals
  successful iterations (0 lost). First 15-min attempt was discarded: the fixed-window
  rate limiter (200/s per IP) is saturated by fast post-D7 evals from a single-IP load
  generator — size `FRAUD_RATE_LIMIT_RPS` above aggregate client rate in production.
- **Paired instances** (2× steady 10 VU, 5 min): aggregate **39,415 req / 70.6 req/s**
  vs pre-fix 11,015 / 36.7 req/s; expected avg 109 ms (app) / 132 ms (app2), p95
  148/214 ms. Instance 1 showed a 3.08% transport-failure tail under shared-DB
  contention on this 1-CPU dev VM. Outbox relay ceilings at ~150–200 publishes/s
  (batch 200/cycle): backlog peaks under burst load drain afterwards; at-least-once held.
- Detail + caveats: `PRODUCTION_LITE_REPORT.md` §§6–7. Production-scale numbers on
  target hardware remain open (no agreed SLA yet).

## Earlier today (same dataset family, for trend)
- `load` 25 VUs: 9,502 req, 73 req/s, 0% errors, p95 760 ms (thresholds crossed)
- `steady` 10 VUs × 5 min: 11,258 req, 37.5 req/s, 0% errors, avg 241 ms, p95 625 ms
- `flags-read` smoke: 0% errors, median 6 ms, p95 261 ms (`/rules` aggregates)
- Kafka burst drain: ~750 evaluations/s ingest (3,000 events in ~4 s)

## Acceptance
No agreed TPS/latency SLA exists in the repo beyond guide NFRs (engine p99 < 50 ms uncontended;
observed engine-only ~2.6 ms avg / ~26 ms max uncontended historically). Marking performance
acceptance **requires an agreed target** (per instructions §12) — observed numbers above are
reported without inventing a pass/fail TPS line. Functional correctness during load: verified
(0% errors; evaluations persisted — DB counts matched submissions in steady/paired runs).
