variable "name_prefix" {
  description = "Resource name prefix."
  type        = string
}

variable "bucket_suffix" {
  description = "Suffix that makes bucket names globally unique, normally the account ID (supplied by the root, never typed in a file)."
  type        = string
}

variable "region" {
  description = "Region (used in the CloudTrail source ARN)."
  type        = string
}

variable "account_id" {
  description = "Account ID (used in the CloudTrail source ARN and the delivery path)."
  type        = string
}

variable "cleanup_mode" {
  description = "Course cleanup mode. When true, buckets are created with force_destroy so a destroy can remove them while non-empty. Set true only by scripts/cleanup.sh, then destroy. The course root passes false for the evidence instance unless the archive-gated flag is given."
  type        = bool
  default     = false
}

variable "purposes" {
  description = "Bucket purposes this module instance creates. The default is all seven. The course root creates the regenerable five in one instance and logs and reports in a second one."
  type        = set(string)
  default     = ["raw", "curated", "graph", "rag", "artifacts", "logs", "reports"]

  validation {
    condition     = alltrue([for p in var.purposes : contains(["raw", "curated", "graph", "rag", "artifacts", "logs", "reports"], p)])
    error_message = "purposes may contain only raw, curated, graph, rag, artifacts, logs and reports."
  }
}

variable "cloudtrail_trail_name" {
  description = "Name of the CloudTrail trail allowed to write to the log bucket. Null disables that bucket-policy statement."
  type        = string
  default     = null
}

variable "versioned_buckets" {
  description = "Purposes whose buckets keep object versions. Curated and graph outputs are regenerated per run ID, so they are not versioned."
  type        = set(string)
  default     = ["raw", "rag", "artifacts", "reports"]
}

variable "noncurrent_version_days" {
  description = "Days to keep noncurrent object versions in versioned buckets."
  type        = number
  default     = 30
}

variable "intermediate_expiry_days" {
  description = "Days after which objects under the intermediate/ prefix of curated and graph buckets expire."
  type        = number
  default     = 14
}

variable "log_retention_days" {
  description = "Days after which log bucket objects (EMR logs, CloudTrail) expire."
  type        = number
  default     = 30
}
