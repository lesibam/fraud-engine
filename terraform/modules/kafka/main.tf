terraform {
  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 5.0"
    }
  }
}

resource "aws_security_group" "kafka" {
  name        = "fraud-engine-${var.name}-kafka"
  description = "Kafka client access from the VPC"
  vpc_id      = var.vpc_id

  ingress {
    description = "Kafka client (PLAINTEXT dev/TODO TLS+SASL)"
    from_port   = 9092
    to_port     = 9092
    protocol    = "tcp"
    cidr_blocks = [var.allowed_cidr]
  }
  egress {
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = ["0.0.0.0/0"]
  }
}

resource "aws_msk_configuration" "fraud" {
  name           = "fraud-engine-${var.name}"
  kafka_versions = ["4.0.0"]
  description    = "fraud-engine topic defaults (auto-create off; 24h retention)"

  server_properties = <<-EOT
    auto.create.topics.enable=false
    log.retention.hours=24
    offsets.topic.replication.factor=3
    transaction.state.log.replication.factor=3
    transaction.state.log.min.isr=2
    min.insync.replicas=2
  EOT
}

resource "aws_msk_cluster" "kafka" {
  cluster_name           = "fraud-engine-${var.name}"
  kafka_version          = "4.0.0"
  number_of_broker_nodes = var.broker_count

  broker_node_group_info {
    instance_type   = var.instance_class
    client_subnets  = var.subnet_ids
    security_groups = [aws_security_group.kafka.id]
    storage_info {
      ebs_storage_info {
        volume_size = 100
      }
    }
  }
  configuration_info {
    arn      = aws_msk_configuration.fraud.arn
    revision = aws_msk_configuration.fraud.latest_revision
  }
  # MSK encrypts data at rest by default (SSE); no KMS block needed in provider v6.
  encryption_info {
    encryption_in_transit {
      # TODO(prod): PLAINTEXT → TLS + SASL/IAM; app currently speaks PLAINTEXT.
      client_broker = "PLAINTEXT"
      in_cluster    = true
    }
  }
  # Topics are created out-of-band (kafka-topics / platform tooling) with:
  #   fraud.transactions.categorized.v1        partitions=6
  #   fraud.transactions.categorized.v1.dlt    partitions=6
  #   fraud.flags.raised.v1                    partitions=6
  #   fraud.auth.attempts.v1(.dlt)             partitions=6

}
