variable "name_prefix" {
  description = "Role and policy name prefix."
  type        = string
}

variable "region" {
  description = "Region used to build ARNs."
  type        = string
}

variable "account_id" {
  description = "Account ID used to build ARNs and trust conditions (from the root's caller identity)."
  type        = string
}

variable "bucket_arns" {
  description = "Data lake bucket ARNs by purpose: raw, curated, graph, rag, artifacts, logs, reports."
  type        = map(string)
}

variable "table_arns" {
  description = "DynamoDB table ARNs by logical name."
  type        = map(string)
}

variable "vector_index_arns" {
  description = "S3 Vectors index ARNs by index name."
  type        = map(string)
}

variable "queue_arns" {
  description = "SQS queue ARNs by logical name."
  type        = map(string)
}

variable "ecr_repository_arns" {
  description = "ECR repository ARNs by short name."
  type        = map(string)
}

variable "emr_log_prefix" {
  description = "Prefix inside the log bucket where EMR writes logs."
  type        = string
  default     = "emr"
}

variable "log_group_prefix" {
  description = "Prefix of the CloudWatch log groups the ECS tasks and state machine write to (the observability module creates them)."
  type        = string
}

variable "metric_namespace" {
  description = "Custom CloudWatch namespace the runtime may publish to."
  type        = string
  default     = "ScholarChain"
}

variable "secret_names" {
  description = "Secrets Manager containers to create (no values, ever)."
  type        = set(string)
  default     = ["scholarchain/anthropic-api-key", "scholarchain/voyage-api-key"]
}

variable "api_secret_names" {
  description = "Secret names the api task and the task execution role may read."
  type        = set(string)
  default     = ["scholarchain/anthropic-api-key", "scholarchain/voyage-api-key"]
}

variable "worker_secret_names" {
  description = "Secret names the worker task may read."
  type        = set(string)
  default     = ["scholarchain/voyage-api-key"]
}

variable "cleanup_mode" {
  description = "Course cleanup mode: secrets are deleted without a recovery window."
  type        = bool
  default     = false
}

variable "secret_recovery_window_days" {
  description = "Recovery window for deleted secrets outside cleanup mode."
  type        = number
  default     = 7
}

variable "api_writable_tables" {
  description = "Tables the api task may write (audit and session records)."
  type        = set(string)
  default     = ["QuerySession", "EvidenceBundle"]
}

variable "worker_writable_tables" {
  description = "Tables the worker task may write."
  type        = set(string)
  default     = ["RunLedger", "ArtifactRegistry"]
}

variable "loader_writable_tables" {
  description = "Tables the loader task may read and write: the batch-load bookkeeping tables. The runtime audit tables (EvidenceBundle, QuerySession) are deliberately absent."
  type        = set(string)
  default     = ["RunLedger", "EntityLinkCache", "ArtifactRegistry"]
}

variable "loader_write_prefixes" {
  description = "Object-key prefixes the loader task may write: graph in the graph bucket (s3:PutObject), reports in the reports bucket (s3:GetObject and s3:PutObject). Each ends in / and does not start with /."
  type = object({
    graph   = optional(string, "graph/")
    reports = optional(string, "reports/")
  })
  default = {}

  validation {
    condition = alltrue([
      for p in [var.loader_write_prefixes.graph, var.loader_write_prefixes.reports] :
      endswith(p, "/") && !startswith(p, "/")
    ])
    error_message = "Each loader write prefix must end with / and must not start with /."
  }
}

variable "deployment_trusted_principal_arns" {
  description = "IAM principals allowed to assume the deployment role. Empty means the account root (any principal in the account that is itself allowed sts:AssumeRole). Prefer listing the human's role or user."
  type        = list(string)
  default     = []
}

variable "deployment_max_session_seconds" {
  description = "Maximum session duration of the deployment role."
  type        = number
  default     = 3600
}
