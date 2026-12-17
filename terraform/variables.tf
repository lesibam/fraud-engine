variable "environment" {
  type        = string
  default     = "dev"
  description = "Environment name (dev/staging/prod) — used in resource names/tags."
  validation {
    condition     = contains(["dev", "staging", "prod"], var.environment)
    error_message = "environment must be dev, staging or prod."
  }
}

variable "aws_region" {
  type    = string
  default = "eu-west-1"
}

variable "vpc_cidr" {
  type    = string
  default = "10.42.0.0/16"
}

variable "availability_zones" {
  type    = list(string)
  default = ["eu-west-1a", "eu-west-1b"]
}

variable "enable_nat" {
  type        = bool
  default     = false
  description = "Single NAT gateway for private-subnet egress (cost vs isolation trade-off)."
}

variable "db_password" {
  type        = string
  sensitive   = true
  description = "Postgres master password. Supply via TF_VAR_db_password or a secrets manager — never commit."
  validation {
    condition     = length(var.db_password) >= 16
    error_message = "db_password must be at least 16 characters."
  }
}

variable "db_instance_class" {
  type    = string
  default = "db.t4g.medium"
}

variable "db_allocated_storage" {
  type    = number
  default = 20
}

variable "db_backup_retention_days" {
  type    = number
  default = 7
}

variable "db_deletion_protection" {
  type    = bool
  default = false
}

variable "kafka_broker_count" {
  type        = number
  default     = 2
  description = "MSK brokers (prod: 3 across AZs). Replication factor for app topics must be <= this."
  validation {
    condition     = var.kafka_broker_count >= 2
    error_message = "MSK requires at least 2 brokers."
  }
}

variable "kafka_instance_class" {
  type    = string
  default = "kafka.t3.small"
}

variable "ecr_image_tag_mutability" {
  type    = string
  default = "IMMUTABLE"
  validation {
    condition     = contains(["IMMUTABLE", "MUTABLE"], var.ecr_image_tag_mutability)
    error_message = "ecr_image_tag_mutability must be IMMUTABLE or MUTABLE."
  }
}

variable "eks_oidc_provider_url" {
  type        = string
  default     = ""
  description = "Existing EKS cluster OIDC issuer URL (empty = skip IRSA role)."
}

variable "eks_oidc_provider_arn" {
  type        = string
  default     = ""
  description = "Existing EKS OIDC provider ARN (required when eks_oidc_provider_url set)."
}
