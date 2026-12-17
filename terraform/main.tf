# Fraud Engine data layer + registry + IRSA.
# The Kubernetes cluster itself is assumed to exist (bring your own EKS) —
# this module provisions what the Helm chart consumes:
#   Postgres (RDS)  -> config.db.url
#   Kafka (MSK)     -> config.kafkaBootstrapServers
#   ECR repo        -> image.repository
#   IRSA role       -> serviceAccount in the chart (deploy/helm/fraud-engine)

module "network" {
  source = "./modules/network"

  name               = var.environment
  cidr_block         = var.vpc_cidr
  availability_zones = var.availability_zones
  enable_nat         = var.enable_nat
}

module "postgres" {
  source = "./modules/postgres"

  name                 = var.environment
  username             = "fraud"
  password             = var.db_password
  instance_class       = var.db_instance_class
  allocated_storage_gb = var.db_allocated_storage
  backup_retention     = var.db_backup_retention_days
  deletion_protection  = var.db_deletion_protection
  subnet_ids           = module.network.private_subnet_ids
  vpc_id               = module.network.vpc_id
  allowed_cidr         = var.vpc_cidr
}

module "kafka" {
  source = "./modules/kafka"

  name           = var.environment
  broker_count   = var.kafka_broker_count
  instance_class = var.kafka_instance_class
  subnet_ids     = module.network.private_subnet_ids
  vpc_id         = module.network.vpc_id
  allowed_cidr   = var.vpc_cidr
}

module "ecr" {
  source = "./modules/ecr"

  name               = "fraud-engine"
  tag_mutability     = var.ecr_image_tag_mutability
  scan_on_push       = true
  untagged_keep_days = 7
}

module "iam" {
  source = "./modules/iam"

  name              = var.environment
  oidc_provider_url = var.eks_oidc_provider_url
  oidc_provider_arn = var.eks_oidc_provider_arn
  namespace         = "fraud-engine"
  service_account   = "fraud-engine"
}
