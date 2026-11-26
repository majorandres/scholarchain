variable "name_prefix" {
  description = "Resource name prefix."
  type        = string
}

variable "subnet_id" {
  description = "Private application subnet ID for the cluster."
  type        = string
}

variable "master_security_group_id" {
  description = "EMR managed security group of the primary node."
  type        = string
}

variable "core_security_group_id" {
  description = "EMR managed security group of the core and task nodes."
  type        = string
}

variable "service_security_group_id" {
  description = "EMR service-access security group (needed for private subnets)."
  type        = string
}

variable "service_role_arn" {
  description = "EMR service role ARN."
  type        = string
}

variable "instance_profile_arn" {
  description = "EMR instance profile ARN."
  type        = string
}

variable "log_bucket_name" {
  description = "Log bucket name for cluster logs."
  type        = string
}

variable "log_prefix" {
  description = "Prefix in the log bucket for cluster logs. Must match the instance role's write scope."
  type        = string
  default     = "emr"
}

variable "release_label" {
  description = "EMR release. Fixed by CLAUDE.md (EMR 7.14.0: Hadoop 3.4.2, Spark 3.5.8, Java 17). Changing it is a constitutional change."
  type        = string
  default     = "emr-7.14.0"
}

variable "master_instance_type" {
  description = "Instance type of the single primary node (on demand). m5.xlarge is EMR's smallest supported m5 type; EMR rejects m5.large (decision K9)."
  type        = string
  default     = "m5.xlarge"
}

variable "core_instance_type" {
  description = "Instance type of the core nodes (on demand). m5.xlarge is EMR's smallest supported m5 type; EMR rejects m5.large (decision K9)."
  type        = string
  default     = "m5.xlarge"
}

variable "core_instance_count" {
  description = "Number of core nodes."
  type        = number
  default     = 2

  validation {
    condition     = var.core_instance_count >= 1 && var.core_instance_count <= 4
    error_message = "core_instance_count above 4 is an expensive scale change that needs human approval and a change to this guard (raised from 2 to 4 for the fixed-size experiment B, decision D3, approved 2026-11-26)."
  }
}

variable "managed_scaling_enabled" {
  description = "Create the managed-scaling policy (default mode: min..max, with min strictly below max). False gives a fixed-size cluster of 1 primary + core_instance_count core nodes with no policy (experiment B): EMR rejects a policy with min = max."
  type        = bool
  default     = true
}

variable "managed_scaling_min_units" {
  description = "Managed scaling minimum (instances), used only when managed_scaling_enabled. Must be strictly below managed_scaling_max_units (EMR rejects min = max)."
  type        = number
  default     = 2

  validation {
    condition     = var.managed_scaling_min_units >= 1 && var.managed_scaling_min_units < var.managed_scaling_max_units
    error_message = "managed_scaling_min_units must be at least 1 and strictly below managed_scaling_max_units (EMR rejects a policy whose maximum is not greater than its minimum)."
  }
}

variable "managed_scaling_max_units" {
  description = "Managed scaling maximum (instances). The cost cap."
  type        = number
  default     = 4

  validation {
    condition     = var.managed_scaling_max_units <= 4
    error_message = "managed_scaling_max_units above 4 needs human approval (expensive scale change); edit this guard together with that approval."
  }
}

variable "idle_timeout_seconds" {
  description = "The cluster terminates itself after this many idle seconds (30 minutes)."
  type        = number
  default     = 1800
}

variable "bootstrap_actions" {
  description = "Bootstrap actions (script path in the artifacts bucket and arguments). None by default."
  type = list(object({
    name = string
    path = string
    args = optional(list(string), [])
  }))
  default = []
}

variable "configurations_json" {
  description = "EMR configuration classifications as a JSON string (spark-defaults and similar). Null uses the EMR defaults."
  type        = string
  default     = null
}
