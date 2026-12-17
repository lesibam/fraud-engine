terraform {
  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 5.0"
    }
  }
}

resource "aws_security_group" "postgres" {
  name        = "fraud-engine-${var.name}-postgres"
  description = "Postgres ingress from the VPC (app/security groups by CIDR; tighten to SG refs in prod)"
  vpc_id      = var.vpc_id

  ingress {
    description = "PostgreSQL from VPC"
    from_port   = 5432
    to_port     = 5432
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

resource "aws_db_parameter_group" "postgres" {
  name   = "fraud-engine-${var.name}-pg17"
  family = "postgres17"
  # App connects without TLS by default (plain JDBC URL). rds.force_ssl defaults on
  # for PG17 — explicitly off here with a TODO: enable force_ssl + sslmode=require
  # in the JDBC URL once certificates are wired (Helm config.db.url).
  parameter {
    name         = "rds.force_ssl"
    value        = "0"
    apply_method = "immediate"
  }
}

resource "aws_db_subnet_group" "postgres" {
  name       = "fraud-engine-${var.name}"
  subnet_ids = var.subnet_ids
}

resource "aws_db_instance" "postgres" {
  identifier              = "fraud-engine-${var.name}"
  engine                  = "postgres"
  engine_version          = "17"
  instance_class          = var.instance_class
  allocated_storage       = var.allocated_storage_gb
  storage_type            = "gp3"
  storage_encrypted       = true
  db_name                 = "fraud"
  username                = var.username
  password                = var.password
  parameter_group_name    = aws_db_parameter_group.postgres.name
  db_subnet_group_name    = aws_db_subnet_group.postgres.name
  vpc_security_group_ids  = [aws_security_group.postgres.id]
  publicly_accessible     = false
  multi_az                = true
  backup_retention_period = var.backup_retention
  deletion_protection     = var.deletion_protection
  skip_final_snapshot     = !var.deletion_protection
  apply_immediately       = true
}
