# ADR 0003 — Retention and partitioning (future scaling path)

## Context
`transaction`, `evaluation` and `fraud_flag` grow without bound. `processed_event` only needs to
cover the Kafka retention window for idempotency.

## Decision
Implemented now (operational retention, `RetentionCleanup`, nightly):
- `processed_event` rows older than 7 days pruned.
- Published `flag_outbox` rows older than 7 days pruned (unpublished never pruned).
- `transaction` rows older than `fraud.engine.retention.transaction-days` (default 365,
  0 disables) deleted in bounded batches; evaluations/flags/errors cascade. Replay is
  therefore limited to the retention window.

Partitioning deferred — with a concrete reason discovered during implementation:
Postgres requires unique indexes on partitioned tables to include the partition key.
Monthly `RANGE` partitioning would force `UNIQUE(external_id, occurred_at)` and
`UNIQUE(transaction_id, ruleset_version, evaluated_at)`, breaking the ON CONFLICT
idempotency targets this schema relies on (several are load-bearing for replay dedupe).
`HASH` partitioning by the id columns satisfies the constraint rule but provides no
time-based pruning or query pruning. Adopting partitioning requires redesigning those
keys first; retention + indexing is the interim strategy. When tables outgrow retention
deletes (lock/bloat pressure), revisit with a keys-first redesign.

## Consequences
Growth is bounded operationally today. Full-window aggregates (hit stats) slow as tables
grow within the retention window; the `evaluated_at` index helps selective windows but a
30-day window over a large table still seq-scans. Partitioning remains the documented
scaling path once the key redesign is undertaken.
