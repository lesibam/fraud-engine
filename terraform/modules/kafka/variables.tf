variable "name" { type = string }
variable "broker_count" { type = number }
variable "instance_class" { type = string }
variable "subnet_ids" { type = list(string) }
variable "vpc_id" { type = string }
variable "allowed_cidr" { type = string }
