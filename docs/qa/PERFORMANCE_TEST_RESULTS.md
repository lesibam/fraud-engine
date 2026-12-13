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
