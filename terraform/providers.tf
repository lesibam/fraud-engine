terraform {
  required_version = ">= 1.9.0"
  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 5.0"
    }
  }
  # Production: configure an S3+DynamoDB (or eu-west-1 equivalent) remote backend here.
  # The lock file is committed by `terraform init` in your workspace; do not hand-edit.
  backend "s3" {
    bucket         = "replace-with-your-tfstate-bucket"
    key            = "fraud-engine/terraform.tfstate"
    region         = "eu-west-1"
    encrypt        = true
    dynamodb_table = "replace-with-your-tfstate-locks"
  }
}

provider "aws" {
  region = var.aws_region
  default_tags {
    tags = {
      Project     = "fraud-engine"
      Environment = var.environment
      ManagedBy   = "terraform"
    }
  }
}
