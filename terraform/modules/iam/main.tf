terraform {
  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 5.0"
    }
  }
}

# IRSA role for the fraud-engine Kubernetes service account.
# Empty when no existing EKS OIDC provider is supplied (role count = 0).
data "aws_partition" "current" {}

resource "aws_iam_role" "fraud_engine" {
  count = var.oidc_provider_url != "" ? 1 : 0
  name  = "fraud-engine-${var.name}"

  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect = "Allow"
      Principal = {
        Federated = var.oidc_provider_arn
      }
      Action = "sts:AssumeRoleWithWebIdentity"
      Condition = {
        StringEquals = {
          "${replace(var.oidc_provider_url, "https://", "")}:sub" : "system:serviceaccount:${var.namespace}:${var.service_account}",
          "${replace(var.oidc_provider_url, "https://", "")}:aud" : "sts.amazonaws.com"
        }
      }
    }]
  })
}

# Least-privilege placeholder policy: CloudWatch Logs for the app namespace.
# Extend per environment (secrets access etc.) — the engine needs no AWS APIs
# for its core path (Postgres/Kafka are network-reachable, not SDK-accessed).
resource "aws_iam_policy" "logs" {
  count = var.oidc_provider_url != "" ? 1 : 0
  name  = "fraud-engine-${var.name}-logs"
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect = "Allow"
      Action = [
        "logs:CreateLogStream",
        "logs:PutLogEvents",
        "logs:DescribeLogStreams"
      ]
      Resource = "arn:${data.aws_partition.current.partition}:logs:*:*:log-group:/aws/eks/${var.name}/fraud-engine:*"
    }]
  })
}

resource "aws_iam_role_policy_attachment" "logs" {
  count      = var.oidc_provider_url != "" ? 1 : 0
  role       = aws_iam_role.fraud_engine[0].name
  policy_arn = aws_iam_policy.logs[0].arn
}
