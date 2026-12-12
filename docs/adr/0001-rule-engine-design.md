# ADR 0001 — Rule engine design

## Context
Fraud rules must be deterministic and replayable: the same transaction + history + ruleset
version must always produce the same outcome, even for late/out-of-order events.

## Decision
- Rules are pure functions over an immutable `RuleContext` snapshot (transaction, resolved
  parameters, pre-loaded `CustomerHistory`). No I/O, clock, random, or logging inside a rule (D1).
- Rules declare `requiredSignals()`; the engine loads the union once per evaluation (D2).
- A throwing rule yields `Errored`, persisted and excluded from scoring; behaviour governed by
  the `on-rule-error` policy (`fail-open` default / `fail-closed`) (D3).
- All windows use event time (`Transaction.occurredAt`), never processing time (D5).
- `SHADOW` rules are evaluated and persisted but excluded from `total_score`, so new rules can
  be measured against live traffic before influencing decisions.
- Idempotency is enforced by the database (`processed_event` PK), never in memory (D4).

## Consequences
Replay is meaningful, rules are trivially unit-testable, and a bad rule deployment cannot stop
ingestion. Cost: history must be loaded up front (bounded by `max-lookback`/`max-transactions`),
and shadow-mode flags must be filtered out of scoring and default flag searches.
