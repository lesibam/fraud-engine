# Reliability & Resilience Results

| ID | Scenario | Result | Evidence |
|---|---|---|---|
| REL-01 | Application restart | PASS | `docker restart -t 30 fraud-engine-app-1`: graceful shutdown logged (Hikari shutdown completed, EMF closing), back UP in ~10 s; pre-restart evaluation still GET 200 with same id/decision after restart; outbox pending 0 |
| REL-02 | Graceful shutdown | PASS | Same restart: Spring lifecycle shutdown hooks completed within timeout; no partial writes (DB-01 counts) |
| REL-03 | Readiness/liveness probes | PASS | `/actuator/health` UP with components db/diskSpace/outbox/ssl/ping; readiness group = readinessState+db+outbox; liveness = livenessState (Boot probe groups configured) |
| REL-04 | Duplicate processing during recovery | PASS (by design+test) | Kafka manual ack + DB claim ⇒ redelivery after crash dedupes (poison e2e duplicate redelivery = 1 evaluation); outbox at-least-once with atomic claiming + lease reclaim verified live earlier today |
| REL-05 | DB connection interruption / recovery | **BLOCKED** — killing/pausing the shared dev Postgres mid-assessment judged unsafe under QA rules §14 ("do not deliberately terminate shared infrastructure"). Required env: isolated QA stack where DB fault injection is approved | BLOCKED |
| REL-06 | Python service unavailability | PASS (by architecture) | Python is **not** a runtime service: ML scoring is in-JVM ONNX (`OnnxModelScorer`), Python (`tools/ml`) is offline training only. Scorer absent ⇒ fail-open logged at startup, decisions rules-only (AI-01/02). LLM analyst absent ⇒ 503 on demand, engine unaffected (tested earlier today) |
| REL-07 | External dependency timeout (Kafka producer) | PASS (evidence from code+tests) | Outbox publish bounded 10 s future.get; failures increment `fraud_outbox_publish_failures`, rows remain pending and retry |
| REL-08 | Connection pool exhaustion behaviour | OBSERVED | Hikari max 10 (env-tunable). Under 25-VU load, requests queue on the pool (latency ↑, **0 errors, no failures** in all load runs) — graceful degradation, but see QA-D7 perf finding |
| REL-09 | Kafka consumer stall on poison | PASS | Poison e2e: invalid → DLT + ack (no stall); infra errors → bounded retries → DLT recoverer |

Docker/deployment (inspected + exercised): layered Dockerfile builds; container runs as
non-root `fraud` (uid 1001, verified `id`); loopback-only host ports in 10000–19999;
healthchecks present on postgres/kafka/keycloak/app; secrets via env with dev defaults;
persistent volumes pgdata/kafka logs/app_logs (restart-safe, REL-01). Keycloak healthcheck
definition is broken (no curl in image → always "unhealthy") — QA-D10 LOW.
