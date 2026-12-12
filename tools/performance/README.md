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
BASE_URL=http://localhost:10080 SCENARIO=smoke k6 run flags-read.js
```

Env vars: `BASE_URL` (default `http://localhost:10080`; `run.sh` on Docker defaults
to `http://host.docker.internal:10080`), `SCENARIO` (`smoke|load|stress`, per-script).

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
