# Database Test Results (PostgreSQL 17, dev instance `fraud`, 132,615 transactions at test time)

Schema derived from Flyway V1–V8 (`src/main/resources/db/migration/`). All checks read-only.

| ID | Check | Evidence | Verdict |
|---|---|---|---|
| DB-01 | Transaction+evaluation atomic persistence | `transactions_without_evaluation = 0`, `orphan_evaluations = 0`, `orphan_flags = 0` over full dataset | PASS |
| DB-02 | Unique `external_id` | 0 duplicate groups; constraint `uq_transaction_external_id` | PASS |
| DB-03 | Unique `(transaction_id, ruleset_version)` | 0 duplicate groups; `uq_evaluation_tx_ruleset` | PASS |
| DB-04 | FK integrity | `evaluation_transaction_id_fkey … ON DELETE CASCADE`; orphans 0 | PASS |
| DB-05 | NOT NULL / CHECK constraints | evaluation cols NOT NULL; `total_score 0..100` CHECK; `amount >= 0` CHECK | PASS |
| DB-06 | Decimal precision | column `numeric(19,4)`; `10.1234` stored exactly; scale>4 rejected by app with 500 (QA-D1) instead of clean 400 | PASS with defect QA-D1 |
| DB-07 | Indexes | PKs + `(customer_id, occurred_at DESC)`, `(occurred_at DESC)`, `(customer_id, evaluated_at)`, `(decision, evaluated_at)`, flag `(created_at,id)` keyset, `(evaluation_id)`, `(rule_id, created_at)` | PASS (planner caveat in PERFORMANCE) |
| DB-08 | Duplicate handling | duplicate external/transaction produce no second rows (IDEM tests + DB counts) | PASS |
| DB-09 | Concurrent writes | 20 concurrent distinct REST submissions → 20 evaluations (IDEM-03); 10 concurrent duplicates → 1 evaluation (IDEM-02) | PASS |
| DB-10 | Rollback/atomicity | single-tx decorator (claim+txn+eval+outbox): no partial rows observed in 132k dataset (DB-01) | PASS |
| DB-11 | Connection failure / recovery | **BLOCKED** — pausing/killing the dev Postgres mid-test judged unsafe per QA rules (§14); Hikari pool + health indicator inspected instead (pool 10, health reports DB DOWN path untested live) | BLOCKED |

Restart persistence is covered in RELIABILITY_TEST_RESULTS (evaluations intact after app restart).
