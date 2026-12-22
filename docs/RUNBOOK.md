# Fraud Engine — Operations Runbook

Quick-reference for on-call engineers. Covers common alerts, diagnostic queries, and remediation steps. For architecture context see `api-documentation.html` or `docs/INTEGRATION_GUIDE.md`.

---

## 1. Quick Health Checks

```bash
# App health
curl -s https://fraud-engine.bank.internal/actuator/health | jq .

# Liveness / readiness (K8s probes)
curl -s https://fraud-engine.bank.internal/actuator/health/liveness
curl -s https://fraud-engine.bank.internal/actuator/health/readiness

# Prometheus metrics
curl -s https://fraud-engine.bank.internal/actuator/prometheus | grep fraud_

# DB connectivity
kubectl exec -n fraud-engine deploy/fraud-engine -- \
  pg_isready -h fraud-engine-postgres -p 5432 -U fraud

# Kafka connectivity
kubectl exec -n fraud-engine deploy/fraud-engine -- \
  kafka-broker-api-versions --bootstrap-server fraud-engine-kafka:9092
```

---

## 2. Common Alerts & Responses

### 2.1 High Evaluation Latency (P99 > 400ms)

**Alert**: `fraud_evaluation_duration_seconds{quantile="0.99"} > 0.4`

**Diagnosis**:
```bash
# Check current P50/P99
curl -s https://fraud-engine.bank.internal/actuator/prometheus | \
  grep 'fraud_evaluation_duration_seconds_summary' | head -5

# Check DB load
kubectl exec -n fraud-engine deploy/fraud-engine-postgres-0 -- \
  psql -U fraud -d fraud -c "SELECT pid, state, query_start, query FROM pg_stat_activity WHERE state = 'active';"

# Check history loading time (usually the bottleneck)
kubectl logs -n fraud-engine deploy/fraud-engine --tail=100 | \
  grep -i "history.load\|durationMillis"
```

**Remediation**:
| Cause | Action |
|-------|--------|
| History loading slow | Check Redis cache hit rate; verify cache invalidation on rule changes |
| DB CPU high | Add read replica; route history queries to replica |
| Rule count increased | Review SHADOW rules; disable unused |
| GC pressure | Check JVM heap; increase `-XX:MaxRAMPercentage` |

---

### 2.2 Kafka Consumer Lag Growing

**Alert**: `kafka_consumergroup_lag{topic="fraud.transactions.categorized.v1"} > 1000`

**Diagnosis**:
```bash
# Check consumer group status
kubectl exec -n fraud-engine kafka-0 -- \
  kafka-consumer-groups.sh --bootstrap-server localhost:9092 \
  --group fraud-engine --describe

# Check app logs for errors
kubectl logs -n fraud-engine deploy/fraud-engine --tail=200 | \
  grep -i "error\|exception\|dlt\|pause"
```

**Remediation**:
| Cause | Action |
|-------|--------|
| App pods crashed | `kubectl get pods -n fraud-engine`; check restart counts |
| DB unavailable | Check PostgreSQL status; failover if needed |
| Rule evaluation throwing | Check logs for `Errored` rule outcomes; fix rule |
| Partition count = 6, instances > 6 | Scale down to ≤6 or increase partitions |

---

### 2.3 DLT Depth > 0

**Alert**: `kafka_topic_partition_current_offset{topic="fraud.transactions.categorized.v1.dlt"} > 0`

**Diagnosis**:
```bash
# Inspect DLT messages
kubectl exec -n fraud-engine kafka-0 -- \
  kafka-console-consumer.sh --bootstrap-server localhost:9092 \
  --topic fraud.transactions.categorized.v1.dlt --from-beginning --max-messages 5 \
  --property print.key=true --property print.headers=true
```

**Remediation**:
| Header | Meaning | Action |
|--------|---------|--------|
| `error` | JSON parse error | Fix producer schema; republish corrected |
| `schemaVersion` != 1 | Version mismatch | Coordinate with producer team |
| Missing required field | Contract violation | Fix producer; republish |

**Republish after fix**:
```bash
# Replay from DLT (careful: preserves original eventId)
kubectl exec -n fraud-engine kafka-0 -- \
  kafka-console-consumer.sh --bootstrap-server localhost:9092 \
  --topic fraud.transactions.categorized.v1.dlt --from-beginning \
  | jq -c '. | del(.headers)' \
  | kafka-console-producer.sh --bootstrap-server localhost:9092 \
    --topic fraud.transactions.categorized.v1 \
    --property parse.key=true --property key.separator=:
```

---

### 2.4 High Rule Error Rate

**Alert**: `rate(fraud_rule_evaluations_total{outcome="errored"}[5m]) > 0.01`

**Diagnosis**:
```bash
# Which rules are erroring?
curl -s https://fraud-engine.bank.internal/actuator/prometheus | \
  grep 'fraud_rule_evaluations_total{outcome="errored"' | \
  sort -k2 -nr

# Check rule config
kubectl exec -n fraud-engine deploy/fraud-engine-postgres-0 -- \
  psql -U fraud -d fraud -c "SELECT rule_id, params FROM rule_definition WHERE enabled AND mode='ACTIVE';"
```

**Remediation**:
| Error Type | Action |
|------------|--------|
| `RuleEvaluationException: missing rule parameter` | Fix `params` in `rule_definition`; check JSONB types |
| `NumberFormatException` | Normalize `params` values (Integer/BigDecimal/String → BigDecimal) |
| Custom rule throwing | Check rule code; deploy fix; restart |

---

### 2.5 Outbox Backlog Growing

**Alert**: `fraud_outbox_unpublished_count > 100` (or `fraud_outbox_age_seconds_max > 60`)

**Diagnosis**:
```bash
# Check outbox table
kubectl exec -n fraud-engine deploy/fraud-engine-postgres-0 -- \
  psql -U fraud -d fraud -c "
    SELECT count(*) as unpublished, max(extract(epoch from now()-created_at)) as max_age_sec
    FROM flag_outbox WHERE published_at IS NULL;
  "

# Check relay logs
kubectl logs -n fraud-engine deploy/fraud-engine --tail=50 | \
  grep -i "outbox\|relay\|publish"
```

**Remediation**:
| Cause | Action |
|-------|--------|
| Kafka broker down | Check Kafka status; restart broker if needed |
| Relay crashed | `kubectl logs` for relay errors; restart app pod |
| High flag volume | Increase relay poll frequency (default 1s); batch publish |

---

### 2.6 Rule Config Propagation Delay > 30s

**Alert**: Ruleset version gauge differs across instances for > 30s

**Diagnosis**:
```bash
# Check versions per instance
kubectl exec -n fraud-engine deploy/fraud-engine -- \
  curl -s localhost:11080/actuator/prometheus | grep fraud_ruleset_version

# Check registry poll logs
kubectl logs -n fraud-engine deploy/fraud-engine --tail=100 | \
  grep -i "registry.*poll\|ruleset.*version"
```

**Remediation**:
| Cause | Action |
|-------|--------|
| DB poll failed | Check DB connectivity; restart app if stuck |
| Cache not invalidated | Verify Redis pub/sub for rule changes (Phase 2) |
| Instance didn't pick up change | Restart affected pod |

---

### 2.7 Pod OOM / Restart Loop

**Alert**: `kube_pod_container_status_restarts_total` increasing

**Diagnosis**:
```bash
# Check restart reason
kubectl describe pod -n fraud-engine <pod-name> | grep -A5 "Last State"

# Check memory
kubectl top pods -n fraud-engine

# Check JVM
kubectl exec -n fraud-engine <pod-name> -- \
  jcmd <pid> VM.native_memory summary 2>/dev/null || echo "jcmd not available"
```

**Remediation**:
| Cause | Action |
|-------|--------|
| Heap too small | Increase `-XX:MaxRAMPercentage` (default 55%) |
| Native memory leak | Check for off-heap (Netty, gRPC); upgrade libs |
| Too many threads | Check Kafka consumer threads; limit pool sizes |

---

## 3. Diagnostic Queries (Loki / LogQL)

```logql
# All errors in last 15m
{namespace="fraud-engine"} |= "ERROR" | json | level="ERROR"

# Specific correlation ID
{namespace="fraud-engine"} | json | correlationId="pay-20261222-abc123"

# Rule errors by ruleId
{namespace="fraud-engine"} | json | ruleId="amount-threshold" | level="WARN"

# Kafka consumer rebalances
{namespace="fraud-engine"} | json | message=~"(?i)rebalance"

# Outbox relay activity
{namespace="fraud-engine"} | json | logger=~".*OutboxRelay.*"

# Evaluation decisions breakdown
{namespace="fraud-engine"} | json | decision!="" | stats by decision (count)
```

---

## 4. Common Operational Tasks

### 4.1 Disable a Misbehaving Rule (Emergency)

```bash
# Via admin API (requires fraud:admin)
curl -X PUT https://fraud-engine.bank.internal/api/v1/rules/velocity-count \
  -H "Authorization: Bearer <admin-token>" \
  -H "Content-Type: application/json" \
  -d '{"enabled": false, "mode": "SHADOW"}'

# Or via DB (if API down)
kubectl exec -n fraud-engine deploy/fraud-engine-postgres-0 -- \
  psql -U fraud -d fraud -c "
    UPDATE rule_definition SET enabled=false, mode='SHADOW', updated_by='oncall-emergency'
    WHERE rule_id='velocity-count';
  "
```
> Propagates to all instances within 30s (registry poll).

---

### 4.2 Force Rule Config Reload

```bash
# Trigger immediate reload (restart registry bean)
kubectl exec -n fraud-engine deploy/fraud-engine -- \
  curl -X POST localhost:11080/actuator/refresh \
  -H "Authorization: Bearer <actuator-token>"
```

---

### 4.3 Manual DLT Replay

```bash
# 1. Inspect DLT
kubectl exec -n fraud-engine kafka-0 -- \
  kafka-console-consumer.sh --bootstrap-server localhost:9092 \
  --topic fraud.transactions.categorized.v1.dlt --from-beginning --max-messages 10

# 2. Fix producer / schema

# 3. Republish (preserves eventId for idempotency)
kubectl exec -n fraud-engine kafka-0 -- \
  kafka-console-consumer.sh --bootstrap-server localhost:9092 \
  --topic fraud.transactions.categorized.v1.dlt --from-beginning \
  | jq -c 'del(.headers)' \
  | kafka-console-producer.sh --bootstrap-server localhost:9092 \
    --topic fraud.transactions.categorized.v1 \
    --property parse.key=true --property key.separator=:
```

---

### 4.4 Enable/Disable AI Analyst (Runtime)

```bash
# Check current config
curl -s https://fraud-engine.bank.internal/api/v1/admin/ai-config \
  -H "Authorization: Bearer <admin-token>"

# Enable analyst
curl -X PUT https://fraud-engine.bank.internal/api/v1/admin/ai-config \
  -H "Authorization: Bearer <admin-token>" \
  -H "Content-Type: application/json" \
  -d '{"analystEnabled": true}'

# Disable (fail-open, no decisions affected)
curl -X PUT https://fraud-engine.bank.internal/api/v1/admin/ai-config \
  -H "Authorization: Bearer <admin-token>" \
  -H "Content-Type: application/json" \
  -d '{"analystEnabled": false}'
```

---

### 4.5 Trigger Historical Replay (Backfill)

```bash
# Dry-run first (no writes)
curl -X POST https://fraud-engine.bank.internal/api/v1/replay \
  -H "Authorization: Bearer <admin-token>" \
  -H "Content-Type: application/json" \
  -d '{"from":"2026-11-01T00:00:00Z","to":"2026-11-30T23:59:59Z","dryRun":true}'

# Real replay (admin only)
curl -X POST https://fraud-engine.bank.internal/api/v1/replay \
  -H "Authorization: Bearer <admin-token>" \
  -H "Content-Type: application/json" \
  -d '{"from":"2026-11-01T00:00:00Z","to":"2026-11-30T23:59:59Z","dryRun":false}'
```
> Same ruleset = no-op (unique constraint). New ruleset = new evaluations.

---

### 4.6 Scale App Instances

```bash
# Scale deployment (max 6 = partition count)
kubectl scale deploy fraud-engine -n fraud-engine --replicas=4

# Watch rollout
kubectl rollout status deploy/fraud-engine -n fraud-engine --timeout=5m

# Verify partition assignment
kubectl exec -n fraud-engine kafka-0 -- \
  kafka-consumer-groups.sh --bootstrap-server localhost:9092 \
  --group fraud-engine --describe
```

---

### 4.7 Database Failover (PostgreSQL)

```bash
# Check replica status
kubectl exec -n fraud-engine deploy/fraud-engine-postgres-0 -- \
  psql -U fraud -d fraud -c "
    SELECT application_name, state, sync_priority, sync_state
    FROM pg_stat_replication;
  "

# Promote replica (if using Patroni/Cloud SQL)
# Cloud SQL: gcloud sql instances promote-replica REPLICA_NAME
# Patroni: patronictl failover --candidate REPLICA_NAME

# Update app connection string (if not using VIP)
kubectl set env deploy/fraud-engine -n fraud-engine \
  DB_URL="jdbc:postgresql://NEW_PRIMARY:5432/fraud"
kubectl rollout restart deploy/fraud-engine -n fraud-engine
```

---

## 5. Key Metrics Reference

| Metric | Description | Healthy Range | Alert Threshold |
|--------|-------------|---------------|-----------------|
| `fraud_evaluation_duration_seconds{quantile="0.5"}` | P50 latency | < 0.2s | > 0.3s |
| `fraud_evaluation_duration_seconds{quantile="0.99"}` | P99 latency | < 0.4s | > 0.5s |
| `fraud_rule_evaluations_total{outcome="errored"}` | Rule error rate | < 0.1% | > 1% |
| `fraud_evaluation_decisions_total{decision="BLOCK"}` | Block rate | Domain-specific | Sudden spike |
| `kafka_consumergroup_lag` | Consumer lag | < 100 | > 1000 |
| `fraud_outbox_unpublished_count` | Outbox backlog | < 10 | > 100 |
| `fraud_outbox_age_seconds_max` | Oldest unpublished | < 10s | > 60s |
| `fraud_ruleset_version` | Config version | Converged | Diverged > 30s |
| `jvm_memory_used_bytes / jvm_memory_max_bytes` | Heap usage | < 70% | > 85% |
| `process_cpu_usage` | CPU usage | < 60% | > 80% |

---

## 6. Useful `kubectl` Aliases

```bash
# Add to ~/.bashrc or ~/.zshrc
alias k='kubectl -n fraud-engine'
alias kfe='kubectl exec -n fraud-engine deploy/fraud-engine --'
alias kpg='kubectl exec -n fraud-engine deploy/fraud-engine-postgres-0 --'
alias kfk='kubectl exec -n fraud-engine kafka-0 --'
alias klf='kubectl logs -n fraud-engine deploy/fraud-engine --tail=100 -f'
```

---

## 6. Escalation Contacts

| Severity | Contact | SLA |
|----------|---------|-----|
| SEV-1 (Production down, data loss) | #fraud-engine-oncall (PagerDuty) | 15 min |
| SEV-2 (Degraded, partial outage) | #fraud-engine-oncall (Slack) | 30 min |
| SEV-3 (Minor issue, workaround exists) | #fraud-engine-support (Slack) | 2 hours |
| SEV-4 (Question, non-urgent) | #fraud-engine-support (Slack) | Next business day |

---

## 7. Key File Locations

| Item | Location |
|------|----------|
| Application logs | `kubectl logs -n fraud-engine deploy/fraud-engine` |
| Postgres logs | `kubectl logs -n fraud-engine deploy/fraud-engine-postgres-0` |
| Kafka logs | `kubectl logs -n fraud-engine kafka-0` |
| Flyway migrations | `src/main/resources/db/migration/` |
| Declarative rules | `src/main/resources/declarative-rules.yaml` |
| ADRs | `docs/adr/` |
| Dockerfile | `Dockerfile` |
| Helm chart | `deploy/helm/fraud-engine/` |
| k6 scripts | `tools/performance/` |
| Playwright tests | `tools/e2e/` |

---

## 8. Version & Build Info

```bash
# App version
curl -s https://fraud-engine.bank.internal/actuator/info | jq .

# Build info
curl -s https://fraud-engine.bank.internal/actuator/info | jq '.build'

# Git commit
curl -s https://fraud-engine.bank.internal/actuator/info | jq '.git'
```

---

## 9. Related Documents

| Doc | Link |
|-----|------|
| Architecture & API Reference | `api-documentation.html` |
| Integration Guide | `docs/INTEGRATION_GUIDE.md` |
| Observability Plan | `docs/OBSERVABILITY_AND_INTEGRATION_PLAN.md` |
| ADRs | `docs/adr/` |
| Production Checklist | `README.md#production-readiness-checklist` |
| Known Limitations | `README.md#known-limitations` |
| Rules Guide | `docs/rules-guide.md` |