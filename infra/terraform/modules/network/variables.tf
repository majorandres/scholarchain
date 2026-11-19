variable "name_prefix" {
  description = "Resource name prefix."
  type        = string
}

variable "region" {
  description = "Region, used to build VPC endpoint service names."
  type        = string
}

variable "azs" {
  description = "Availability Zones to use. At least two."
  type        = list(string)

  validation {
    condition     = length(var.azs) >= 2
    error_message = "At least two Availability Zones are required."
  }
}

variable "vpc_cidr" {
  description = "VPC CIDR block."
  type        = string
  default     = "10.20.0.0/16"
}

variable "nat_enabled" {
  description = "Create the single NAT gateway (and its Elastic IP). Hourly cost. True only while analytics_enabled or runtime_enabled is on."
  type        = bool
  default     = false
}

variable "interface_endpoints" {
  description = "Short names of interface VPC endpoints to create (for example \"ecr.api\"). Each costs money per AZ-hour. Empty by default."
  type        = list(string)
  default     = []
}

variable "api_port" {
  description = "Container port of the api service. The VPC link reaches it on this port."
  type        = number
  default     = 8080
}

variable "neptune_port" {
  description = "Neptune port."
  type        = number
  default     = 8182
}
