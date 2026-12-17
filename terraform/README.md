# Terraform — fraud-engine data layer (AWS)

Provisions what the Helm chart consumes; the Kubernetes cluster itself is
bring-your-own (existing EKS). This is **starter IaC**: validate/plan is proven,
`apply` has **not** been run against a real account from this repo.

## Resources

| Module | Creates | Helm values wiring |
|---|---|---|
| `network` | VPC, 2 private + 2 public subnets, IGW, optional single NAT | — (place pods/MSK/RDS here) |
| `postgres` | RDS PostgreSQL 17 (Multi-AZ, gp3, encrypted, backup retention), SG, param group | `config.db.url` ← `db_jdbc_url` output |
| `kafka` | MSK cluster (2 brokers dev / 3 prod), KMS at-rest, broker config (auto-create off) | `config.kafkaBootstrapServers` ← `kafka_bootstrap_brokers` |
| `ecr` | Image repository (scan-on-push, lifecycle expiry) | `image.repository` ← `ecr_repository_url` |
| `iam` | IRSA role for the `fraud-engine` service account (only when OIDC inputs set) + least-privilege logs policy | `serviceAccount` annotations `eks.amazonaws.com/role-arn` |

## Usage

```bash
cd terraform
terraform init
export TF_VAR_db_password='...'          # from your secret store, never a file in git
terraform plan -var-file=environments/dev.tfvars.example
terraform apply -var-file=environments/dev.tfvars.example

# then wire the chart:
helm install fraud-engine ../deploy/helm/fraud-engine -n fraud-engine \
  --set config.db.url="jdbc:postgresql://$(terraform output -raw db_endpoint)/fraud" \
  --set config.kafkaBootstrapServers="$(terraform output -raw kafka_bootstrap_brokers)" \
  --set image.repository="$(terraform output -raw ecr_repository_url)" \
  --set image.tag="<release-tag>" \
  --set config.springProfilesActive=secure
```

Create the three app topics (6 partitions) + `fraud.auth.attempts.v1(.dlt)` on MSK
(see `modules/kafka/main.tf` comment) — auto-create is disabled in broker config.

## Known production TODOs (documented, not hidden)

- Remote state: replace the placeholder S3 backend in `providers.tf` (versioned,
  encrypted bucket + DynamoDB lock) before any shared use; commit the lock file.
- TLS: MSK is PLAINTEXT here (app-side TODO) and `rds.force_ssl=0` (JDBC URL has no
  `sslmode`); enable both together with certificate wiring in the chart values.
- Security groups are CIDR-scoped to the VPC — tighten to security-group references
  from your EKS node groups in a hardened deployment.
- EKS cluster, ingress controller, cert-manager, external-dns, Argo CD: platform-side,
  intentionally not in this module.
- Costs: MSK + Multi-AZ RDS run continuously — `terraform destroy` when done; dev
  button-ups live in `environments/dev.tfvars.example` (2 brokers, small instances).

## Validation status

`terraform fmt -check -recursive`, `terraform init -backend=false` and
`terraform validate` pass (see CI workflow `terraform-check.yml`, manual).
No `apply`/`plan` against a real account has been run from this repo.
