variable "name" { type = string }
variable "username" { type = string }
variable "password" {
  type      = string
  sensitive = true
}
variable "instance_class" { type = string }
variable "allocated_storage_gb" { type = number }
variable "backup_retention" { type = number }
variable "deletion_protection" { type = bool }
variable "subnet_ids" { type = list(string) }
variable "vpc_id" { type = string }
variable "allowed_cidr" { type = string }
