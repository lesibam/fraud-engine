# Kubernetes deployment

Manifests live in `deploy/k8s/` (kustomize):

- `base/` — the production shape: app Deployment (2 replicas, rolling updates,
  probes, non-root, read-only rootfs, HPA 2–6, PDB, Ingress example, NetworkPolicy-ready
  labels) + ConfigMap for non-secret env. **Expects managed/external PostgreSQL and Kafka**
  reachable at the DNS names in the ConfigMap (`postgres:5432`, `kafka:9092`) — override
  per environment. The real Secret is **never** committed (`secret.example.yaml` shows the
  `kubectl create secret` command; keys must match the env vars the app consumes).
- `overlays/dev-data/` — smoke-test overlay adding single-instance in-cluster Postgres
  (StatefulSet, local-path PVC, scram auth) and single-node KRaft Kafka (RF=1) plus the
  topic-init Job. **Not for production data** — mirrors Compose semantics for local parity.

## Topology

```mermaid
flowchart TB
    ING["Ingress · TLS<br/>fraud.example.internal"]
    subgraph NS["namespace: fraud-engine"]
        SVC["Service :11080"]
        A1["App replica"]
        A2["App replica"]
        PG[("PostgreSQL<br/>managed HA in prod")]
        KF["Kafka<br/>transactions / flags / DLT"]
        KC["Keycloak<br/>(secure profile)"]
    end
    subgraph OBS["namespace: observability"]
        PROM["Prometheus"]
        ALLOY["Alloy DaemonSet"]
        LOKI[("Loki")]
        GRAF["Grafana"]
        AM["Alertmanager"]
    end
    ING --> SVC --> A1 & A2
    A1 --> PG & KF & KC
    A2 --> PG & KF & KC
    PROM -->|"scrape /actuator/prometheus"| SVC
    A1 & A2 -.->|"pod logs (JSON)"| ALLOY
    ALLOY --> LOKI
    GRAF --> PROM & LOKI
    PROM --> AM
```

## Smoke-tested (kind, 2026-12-14)

```bash
kind create cluster --name fraud-lite
kind load docker-image fraud-engine:dev --name fraud-lite   # or your registry image
kubectl create namespace fraud-engine
kubectl -n fraud-engine create secret generic fraud-engine-secret \
  --from-literal=DB_PASSWORD=...                              # from your secret store / .env file
kubectl apply -k deploy/k8s/overlays/dev-data
kubectl -n fraud-engine rollout status deployment/fraud-engine
kubectl -n fraud-engine port-forward svc/fraud-engine 11080:11080
curl localhost:11080/actuator/health
```

Verified live: rollout succeeds (postgres ready, kafka-init Job completes, app Ready),
health UP against in-cluster Postgres, a flagged transaction evaluates and persists.
Kind teardown: `kind delete cluster --name fraud-lite`.

Gotchas found during the smoke test (already fixed in these manifests):
- Tomcat needs a writable `/tmp` with `readOnlyRootFilesystem: true` → `emptyDir` tmp volume.
- Kafka Service must also expose port **9093** (KRaft controller RPC; quorum voters use `kafka:9093`).
- On a 2-CPU kind node, smoke-sized requests are required (dev overlay patches app to 250m/768Mi).

## Helm chart (`deploy/helm/fraud-engine`)

```bash
# Production-shaped: external managed Postgres/Kafka + externally-created Secret
helm install fraud-engine deploy/helm/fraud-engine -n fraud-engine --create-namespace \
  --set config.db.url=jdbc:postgresql://<pg-host>:5432/fraud \
  --set config.kafkaBootstrapServers=<kafka>:9093 \
  --set config.springProfilesActive=secure \
  --set image.repository=<registry>/fraud-engine --set image.tag=<release>

# Smoke test on kind (in-chart dev Postgres/Kafka, 1 replica):
kind load docker-image fraud-engine:dev --name fraud-lite
helm install fraud-engine deploy/helm/fraud-engine -n fraud-engine --create-namespace \
  -f deploy/helm/values-dev.yaml --set secret.dbPassword=...
```

Chart defaults are the production shape (external data services, `secret.create=false`,
values JSON-schema validated). `values-dev.yaml` enables the in-chart dev Postgres/Kafka
and disables the HPA (dev only). Gotchas found in smoke testing:
- `image.tag: ""` falls back to the chart `appVersion` (`1.0.0-SNAPSHOT`) — set `image.tag`
  explicitly to whatever you built/pushed (`dev` for kind-loaded local images).
- With the HPA enabled, Helm owns `spec.replicas` in the template while the HPA owns the
  scale subresource: subsequent `helm upgrade`s can conflict — use `--force-conflicts`
  (server-side apply) or let the HPA own replicas via your GitOps tooling.
- Same manifest gotchas as kustomize: writable `/tmp` emptyDir (Tomcat), Kafka Service
  must expose 9093 for KRaft controller RPC.

Verified 2026-12-14: `helm lint` + renders clean (default & dev values); kind install →
rollout → health UP → flagged transaction BLOCK with rows in the in-cluster Postgres
(18 rule definitions incl. declarative seeds).

## Gap-closure status (2026-12-16)

| Item | Status |
|---|---|
| Observability stack (`deploy/k8s/observability/`) | ✅ kind-verified: Prometheus targets UP, Loki ingests pod logs via Alloy (WARN stream with parsed level/logger labels), Grafana provisioned (datasources + 14-panel dashboard) |
| NetworkPolicy | ✅ live-verified: app→Postgres allowed, app→Prometheus:9090 blocked, ingress only from `ingress-nginx` ns (k6 pod outside it timed out; inside it worked) |
| HPA | ✅ scaled 1→3 at 366% CPU under in-cluster k6 load (extra pods Pending: single tiny node saturated — scheduling bound, not HPA) |
| Secure profile in-cluster | ✅ live-verified: in-cluster Keycloak (prod mode) + realm provisioned; anon 401 (API + prometheus), reader 200/403, writer 200/403, admin 200. Gotchas: use `KC_HOSTNAME`+`KC_HOSTNAME_PORT` (KC_HOSTNAME_URL port is ignored in KC26), NetworkPolicy egress must allow the IdP port (8080 in-cluster / 443 external), dev Keycloak H2 data resets on restart (prod: external DB) |
| Topology spread + quotas | ✅ in base + chart (ScheduleAnyway; LimitRange/ResourceQuota in namespace.yaml) |
| GitOps | Example Argo CD Application in `deploy/gitops/` (not installed anywhere) |
| Image publishing / registry | ❌ by policy: repo CI does not publish images; set `image.repository/tag` to your registry |
| Managed HA Postgres/Kafka, real ingress+TLS, Velero backups, target-env secure re-validation | ❌ infra-side TODOs (see Production notes) |

Single-IP load note (measured): behind an ingress, per-IP rate limiting keys on the
proxy unless forwarded headers are honoured — the chart/app now set
`server.forward-headers-strategy: framework`; only enable when ingress is the sole
entry path (NetworkPolicy enforces that shape in the chart).

## IaC (Terraform)

`terraform/` provisions the data layer the chart expects on AWS: VPC, RDS PostgreSQL 17
(Multi-AZ, encrypted, PITR retention), MSK Kafka (2 brokers dev / 3 prod), ECR (scan-on-push),
and an optional IRSA role for the chart's service account. The EKS cluster itself is
bring-your-own. Flow: `terraform output` → Helm values (`db_jdbc_url`,
`kafka_bootstrap_brokers`, `ecr_repository_url`). Validated with
`fmt`/`init -backend=false`/`validate` (also in the manual `terraform-check.yml`
workflow); **no `apply` has been run against a real account from this repo** — see
`terraform/README.md` for usage, cost notes and documented TODOs (TLS/SASL for MSK,
`rds.force_ssl`, remote-state backend, SG tightening).

## Production notes

- **Image**: build and push `fraud-engine:<tag>` from `./Dockerfile` with your CI
  (this repo's CI deliberately does not publish images), then set `image:` in
  `base/deployment.yaml` (or a prod overlay patch).
- **Replicas vs partitions**: app instances share one Kafka consumer group; useful
  consumer parallelism caps at the partition count (6). HPA max is 6 for that reason —
  REST-only scaling beyond that still works but doesn't add consumer capacity.
- **Config propagation**: rule/AI config changes reach all replicas within the 30 s
  poller interval; evaluations record the ruleset version they used.
- **Outbox**: multiple replicas relay disjoint batches via atomic row claiming
  (`claimed_at` lease, V8), so flag publishing does not duplicate across replicas
  (consumers should still dedupe on `evaluationId` for the crash window).
- **Probes**: readiness = readinessState+db+outbox; liveness = livenessState;
  startup probe fronts both. `terminationGracePeriodSeconds: 45` > the app's 30 s
  graceful-shutdown budget.
- **Resources**: limits match the measured JVM settings (`MaxRAMPercentage=55` +
  explicit G1GC — see `base/configmap.yaml` rationale). Raise `DB_POOL_MAX` only with
  Postgres `max_connections` headroom.
- **Secure profile**: set `SPRING_PROFILES_ACTIVE=secure` (+ issuer/JWK env from
  `application-secure.yaml`) in a prod overlay; create the Keycloak client/secret via
  your secret store. The containerised secure mode needs a consistent issuer hostname
  reachable from both browser and pods (see README production checklist).
- **Data services in prod**: use managed HA PostgreSQL (with the app's `DB_URL` env) and
  managed 3-broker Kafka RF≥3. Create the three topics (`fraud.transactions.categorized.v1`
  ×6 partitions keyed by customerId, `.dlt`, `fraud.flags.raised.v1`) in the cluster —
  auto-create is disabled in the app's producer/consumer config.
