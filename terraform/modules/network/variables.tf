variable "name" { type = string }
variable "cidr_block" { type = string }
variable "availability_zones" { type = list(string) }
variable "enable_nat" {
  type    = bool
  default = false
}
