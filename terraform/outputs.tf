output "db_endpoint" {
  description = "RDS Postgres endpoint (host:port) — use in Helm config.db.url"
  value       = module.postgres.endpoint
}

output "db_jdbc_url" {
  description = "Ready-to-use JDBC URL for the Helm chart (config.db.url)"
  value       = "jdbc:postgresql://${module.postgres.endpoint}/fraud"
}

output "kafka_bootstrap_brokers" {
  description = "MSK bootstrap brokers — use as Helm config.kafkaBootstrapServers"
  value       = module.kafka.bootstrap_brokers
}

output "ecr_repository_url" {
  description = "ECR repository URL — use as Helm image.repository"
  value       = module.ecr.repository_url
}

output "fraud_engine_role_arn" {
  description = "IRSA role ARN (empty when EKS OIDC not configured)"
  value       = module.iam.role_arn
}

output "vpc_id" {
  value = module.network.vpc_id
}
