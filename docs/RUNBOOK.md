# Fraud engine runbook

First checks for every alert. Logs: Loki query `{service="fraud-engine"}` (compose stack) or
`docker logs` / platform log collector; add `| json | correlationId="<id>"` to follow one request.
Metrics: Grafana **Fraud Engine — Operations** dashboard. Never paste customer payloads into tickets (ADR 0006) — link evaluation ids instead.

## Alert: FraudEngineDown / Http5xxRatioHigh
1. `curl localhost:11080/actuator/health` — DB/outbox detail included. Check Postgres + Kafka health in Compose/platform.
2. Loki: `{service="fraud-engine"} |= "ERROR"` — common: DB unreachable, Flyway failure, port clash (11080).
3. Restart app only after DB/Kafka healthy; check `docker compose ps` / orchestrator events.

## Alert: RuleErrorRateHigh
1. DB: `SELECT rule_id, count(*) FROM rule_error WHERE created_at > now()-interval '1h' GROUP BY 1;`
2. Suspect rule = top row. Mitigate: `PUT /api/v1/rules/{ruleId}` set `SHADOW` or disabled (admin) — no redeploy. Check recent param changes (rule_definition_audit).

## Alert: EvaluationLatencyP99High / EvaluationLatencyBurnFast
1. Check DB pool saturation panel + Postgres slow queries; history load is per-evaluation.
2. Check CPU of app instance; scale replicas (stateless; Kafka concurrency ≤ partitions=6 per instance group).
3. Profile: `fraud_evaluation_duration_seconds` buckets by decision; p99 breach with low throughput = DB, with high throughput = CPU/GC.

## Alert: OutboxBacklogHigh / OutboxOldestAgeHigh
1. Kafka broker health + `fraud.flags.raised.v1` partition leaders.
2. Loki: `"outbox publish failed"` — broker auth/leader errors repeat here.
3. Backlog drains automatically (1s relay polls, batch 100). Do **not** mark rows published manually except the known orphan case relay already handles.

## Alert: DltArrivals / KafkaIngestFailureRatioHigh
1. Inspect `fraud.transactions.categorized.v1.dlt` (Kafka UI on :10089 locally): payload vs `tools/upstream/transaction-event.v1.schema.json` (schemaVersion, amount-as-string, enum channel/category).
2. Invalid-payload DLT = producer breach (fix producer, republish corrected records). Exhausted-retries DLT = engine-side infra failures during the window — check DB outages in that period.

## Alert: ModelFailureRateHigh
Fail-open: decisions are rules-only, correctly. Check model artifact path/version + ONNX load logs; rollback via `PUT /api/v1/admin/ai-config` (previous version).

## Alert: DuplicateDeliverySpike
Consumer-group churn (rebalances/restarts) or producer retries upstream. Engine dedupes via `processed_event` PK — no customer impact. Check consumer-group lag/rebalance logs.

## Alert: DbPoolSaturationHigh
Raise `DB_POOL_MAX` cautiously (Postgres `max_connections=50` locally), look for long transactions / lock waits (`pg_stat_activity`), and check retention/producer load.

## Useful queries
```logql
{service="fraud-engine"} | json | level="ERROR"
{service="fraud-engine"} | json | correlationId="9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d"
```
```promql
histogram_quantile(0.99, sum(rate(fraud_evaluation_duration_seconds_bucket[5m])) by (le))
sum(rate(fraud_rule_evaluations_total{outcome="errored"}[5m]))
fraud_outbox_pending; fraud_outbox_oldest_age
```
