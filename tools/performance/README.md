# Performance tests (k6)

Load/latency tests for the synchronous `POST /api/v1/evaluations` path and the
read API the operator UI polls. Kafka ingestion throughput is covered separately
by the mock producer (`tools/mock-producer`) + DB drain measurement — k6 has no
native Kafka support without a custom xk6 binary.

## Prerequisites

- A running stack: `docker compose up -d --wait` (Postgres + Kafka), then the app:
  `mvn spring-boot:run -Dspring-boot.run.profiles=local` (see root README quickstart).
- k6: `brew install k6`, or just use Docker (`grafana/k6` image, handled by `run.sh`).

## Run

```bash
cd tools/performance
./run.sh evaluations.js smoke   # 2 VUs, ~25s — sanity + baseline
./run.sh evaluations.js load    # ramp to 50 VUs, ~2m10s
./run.sh evaluations.js stress  # ramp to 200 VUs — find the knee
./run.sh flags-read.js load     # read path under light concurrent write load
```

Native k6 also works directly:

```bash
SCENARIO=load k6 run evaluations.js
BASE_URL=http://localhost:11080 SCENARIO=smoke k6 run flags-read.js
```

Env vars: `BASE_URL` (default `http://localhost:11080`; `run.sh` on Docker defaults
to `http://host.docker.internal:11080`), `SCENARIO` (`smoke|load|stress`, per-script).

## What it exercises

- `evaluations.js` — POST evaluations with unique `externalId`s from a pool of 20
  customers (so history/velocity paths run): 70% benign, 20% large-amount
  (amount-threshold), 10% blocklisted-country. Checks status 200 + a decision.
- `flags-read.js` — `GET /flags?limit=25&includeShadow=true`, `GET /flags/{id}`
  (direct by-id lookup), `GET /rules` (asserts ≥8 rules). This mirrors the UI.

Thresholds (both scripts): error rate < 1%, checks > 99%, `p(95)` latency < 100 ms,
`p(99)` < 300 ms. These are HTTP-path budgets (engine-only p99 target in the guide
is < 50 ms; DB + HTTP overhead sits on top). Tune per environment — record the
machine/JVM/DB placement alongside any results you quote.

## Baselines measured during development (dev VM, Docker Postgres/Kafka)

- Engine-only (Prometheus timer): avg ≈ 2.6 ms, max ≈ 26 ms per evaluation.
- Kafka ingestion burst drain: ~650–700 evaluations/s after switching the listener
  ack mode from `MANUAL_IMMEDIATE` to `MANUAL` (see `config/KafkaConfig`).
- `evaluations.js smoke` (2 VUs): ~161 req/s, p95 ≈ 16 ms, p99 ≈ 22 ms, 0% errors.
- `evaluations.js load` (25 VUs): ~186 req/s sync evaluations, p95 ≈ 185 ms,
  p99 ≈ 232 ms, 0% errors. At 50 VUs the dev VM saturates (Hikari pool queueing,
  p95 ≈ 224 ms and JVM thread-starvation stalls) — hence the 25-VU cap; on
  beefier hardware the knee will be elsewhere.
- `flags-read.js smoke`: `/flags` and `/flags/{id}` are 2–12 ms; `/rules` costs
  ~110 ms because hit-stats run full-window (30d) aggregates whose cost grows
  with table size (measured at ~84k evaluations; V4 adds an `evaluated_at`
  index, but a window covering most rows still seq-scans). Watch this endpoint
  as data grows — caching or partitioning (ADR 0003) is the scaling path.
- k6 numbers depend on co-located Postgres on the same VM — treat them as
  regression signals, not capacity guarantees.

### 2026-12-13 containerised run (app in Docker, `app:11080` on the compose network)

- With the old app settings (768 MiB limit, `MaxRAMPercentage=75`) the container was
  **OOM-killed seconds into load** — heap cap leaves too little room for
  metaspace/threads/direct buffers. Compose now uses mem 1280m, heap 55%, explicit
  `-XX:+UseG1GC` (the 2-CPU cap otherwise selects Serial GC). Peak RSS ~996 MiB.
- `evaluations.js load` (25 VUs, 2m10s): **9,502 requests, 73 req/s, 0% errors**;
  HTTP avg 290 ms, p95 760 ms, p99 1.18 s (latency thresholds crossed). Engine-only
  timer (Prometheus) averaged ~37 ms under load. This is slower than the host-jar
  baseline above — dataset growth (106k transactions; ~9.7k per k6 customer feeding
  history loads) and the 2-CPU/1-CPU container caps for app/Postgres on this VM
  dominate; re-measure on target-sized infra before quoting capacity.
- `evaluations.js smoke` (2 VUs): 44 req/s, avg 38 ms, p95 63 ms, 0% errors.
- `flags-read.js smoke`: 0% errors, median 6 ms; p95 261 ms driven by `/rules`
  full-window aggregates (known, see above).

### 2026-12-13 steady run (`evaluations.js steady`, 10 VUs for 5m)

- **11,258 requests, 37.5 req/s, 0% errors**; HTTP avg 241 ms, p95 625 ms, p99 1.11 s
  (latency thresholds crossed). Engine timer averaged ~76 ms/evaluation over the run
  (delta of `fraud_evaluation_duration_seconds_sum/count`) — the 20-customer pool
  self-poisons velocity windows as the test runs (nearly every late request is
  REVIEW/BLOCK, hence flagged), so later iterations carry heavier histories.
- Peak app RSS ~998 MiB (limit 1280 MiB), no OOM.
- **Outbox drain bottleneck found**: with ~100% of evaluations flagged, the backlog
  grew to 9,048 pending (oldest 267 s) during the run and drained at only ~30/s
  afterwards. `OutboxRelay` publishes serially (`publish()` blocks on the Kafka
  future per row), capping drain below the flagged-ingest rate. Fix direction:
  parallelise batch publishing (virtual threads) preserving per-customer ordering
  as far as needed, or pipeline sends and mark published from callbacks. Until then,
  the `fraud_outbox_pending`/`oldest_age` alerts are the guardrail.
  **Fixed (same day)**: `OutboxRelay` now publishes each batch in parallel across
  customers (virtual threads, grouped by `customerId` so per-customer order is
  preserved, semaphore-capped by `fraud.outbox.publish-parallelism`, default 24;
  batch 200). Verified live with a 3,000-event all-flagged Kafka burst: ingest
  ~750/s, backlog peaked at 2,200 (oldest ~15 s) and drained in ~15 s
  (≈150 flags/s, ~5× the serial relay), ending at pending=0.

### 2026-12-13 two-instance steady run (10 VUs × 2 instances, 5 min)

Second app instance on :11081 sharing DB + consumer group (partitions 3+3).
Inst1: 5,532 req, 18.4 req/s, avg 491 ms, p95 990 ms, 0% errors.
Inst2: 5,483 req, 18.3 req/s, avg 495 ms, p95 1.02 s, 0% errors.
Combined 11,015 req ≈ 36.7 req/s — **no aggregate gain** over the single-instance
steady run (37.5 req/s): shared-DB/history contention is the bottleneck on this VM.
No lost writes (132,477 transactions). Outbox backlog peaked 5,540 (oldest 150 s)
during the run because both relays published the same rows (systematic duplicates at
N=2, since fixed by atomic claiming — see INTEGRATION_GUIDE §6) and drained
to 0 shortly after. Instance 2 removed
after the test; single-instance stack restored.
