variable "name_prefix" {
  description = "Resource name prefix."
  type        = string
}

variable "region" {
  description = "Region (neptune-db ARNs)."
  type        = string
}

variable "account_id" {
  description = "Account ID (neptune-db ARNs)."
  type        = string
}

variable "subnet_ids" {
  description = "Data subnet IDs (at least two AZs) for the subnet group."
  type        = list(string)
}

variable "security_group_id" {
  description = "Neptune security group (inbound only from api, worker, loader)."
  type        = string
}

variable "graph_bucket_arn" {
  description = "Graph bucket ARN the bulk-load role may read."
  type        = string
}

variable "reader_role_names" {
  description = "Names of the IAM roles that get read-only data-plane access (runtime readers)."
  type        = set(string)
}

variable "loader_role_names" {
  description = "Names of the IAM roles that get load and write data-plane access."
  type        = set(string)
}

variable "capacity_mode" {
  description = "provisioned (smallest instance class, the pick in README per decision T11) or serverless (minimum capacity)."
  type        = string
  default     = "provisioned"

  validation {
    condition     = contains(["provisioned", "serverless"], var.capacity_mode)
    error_message = "capacity_mode must be provisioned or serverless."
  }
}

variable "instance_class" {
  description = "Instance class in provisioned mode. The smallest class that supports the pinned engine."
  type        = string
  default     = "db.t4g.medium"
}

variable "serverless_min_ncu" {
  description = "Minimum NCUs in serverless mode."
  type        = number
  default     = 1
}

variable "serverless_max_ncu" {
  description = "Maximum NCUs in serverless mode (the cost bound)."
  type        = number
  default     = 4
}

variable "engine_version" {
  description = "Pinned Neptune engine version (verified orderable in us-east-1 for db.t4g.medium with a read-only describe call)."
  type        = string
  default     = "1.4.8.1"
}

variable "parameter_group_family" {
  description = "Parameter group family matching the engine version."
  type        = string
  default     = "neptune1.4"
}

variable "port" {
  description = "Neptune port."
  type        = number
  default     = 8182
}

variable "backup_retention_days" {
  description = "Automated backup retention. 1 day for the ephemeral course environment."
  type        = number
  default     = 1
}

variable "query_timeout_ms" {
  description = "Server-side query timeout (bounds unbounded graph queries)."
  type        = number
  default     = 120000
}

variable "deletion_protection" {
  description = "Deletion protection. False for the ephemeral course environment (decision T11); true in a persistent environment."
  type        = bool
  default     = false
}

variable "skip_final_snapshot" {
  description = "Skip the final snapshot on delete. True for the ephemeral course environment (cleanup-mode choice, decision T11)."
  type        = bool
  default     = true
}
