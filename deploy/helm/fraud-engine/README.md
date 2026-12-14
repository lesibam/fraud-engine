# fraud-engine Helm chart

Production-shaped install of the fraud rule engine. Defaults assume **external**
managed PostgreSQL + Kafka (point `config.db.url` / `config.kafkaBootstrapServers`
at them) and an externally-created Secret. In-chart Postgres/Kafka exist only for
dev/smoke (`postgresql.enabled` / `kafka.enabled`).

```bash
# production-shaped (external data services, real secret)
kubectl create secret generic fraud-engine-secret -n fraud-engine \
  --from-literal=DB_PASSWORD=...         # from your secret store
helm install fraud-engine ./deploy/helm/fraud-engine \
  --set config.db.url=jdbc:postgresql://<pg-host>:5432/fraud \
  --set config.kafkaBootstrapServers=<kafka-bootstrap>:9093 \
  --set config.springProfilesActive=secure \
  --set ingress.enabled=true --set ingress.hosts[0].host=fraud.example.internal

# smoke test on kind with in-chart data services
kind load docker-image fraud-engine:dev --name fraud-lite
helm install fraud-engine ./deploy/helm/fraud-engine \
  -f deploy/helm/values-dev.yaml \
  --set secret.dbPassword="$(grep '^DB_PASSWORD=' .env.production-lite | cut -d= -f2-)"
```

Key values: `image.repository/tag`, `replicaCount` (≤ Kafka partitions for consumer
parallelism), `resources` (limits must match `config.javaToolOptions` heap %),
`config.springProfilesActive` (`secure` in prod), `secret.create` (dev only),
`ingress.*`, `autoscaling.*`, `networkPolicy.enabled`.
Full runbook: `docs/K8S.md`.
