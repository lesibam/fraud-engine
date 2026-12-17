output "role_arn" {
  value = length(aws_iam_role.fraud_engine) > 0 ? aws_iam_role.fraud_engine[0].arn : ""
}
