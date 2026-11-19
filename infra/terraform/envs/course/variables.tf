variable "region" {
  description = "AWS Region (decision T2: us-east-1)."
  type        = string
  default     = "us-east-1"
}

variable "project" {
  description = "Project tag value."
  type        = string
  default     = "scholarchain"
}

variable "course" {
  description = "Course tag value."
  type        = string
  default     = "cs441"
}

variable "environment" {
  description = "Environment name (decision T2: one environment, course)."
  type        = string
  default     = "course"
}

variable "owner" {
  description = "Owner tag value: a role name, never a person's name or email."
  type        = string
  default     = "course-infra-owner"
}

variable "expiration_date" {
  description = "Expiration tag value, YYYY-MM-DD."
  type        = string
}

# ---- The two toggles (decision T3). Both false by default. --------------------------------------

variable "analytics_enabled" {
  description = "Create the EMR cluster. The human turns it on for a run window and off right after."
  type        = bool
  default     = false
}

variable "runtime_enabled" {
  description = "Create Neptune, the ECS services and the API Gateway ingress. The human turns it on for a run window and off right after; Neptune is torn down after each run."
  type        = bool
  default     = false
}

# ---- Cleanup and protection ------------------------------------------------------------------

variable "cleanup_mode" {
  description = "Set true only by scripts/cleanup.sh, before the destroy: the regenerable buckets (raw, curated, graph, rag, artifacts) and repositories become force-deletable, secrets lose their recovery window. The reports and logs buckets are not affected (see cleanup_delete_evidence_buckets)."
  type        = bool
  default     = false
}

variable "cleanup_delete_evidence_buckets" {
  description = "Set true only by scripts/cleanup.sh --delete-evidence-buckets (after its archive and checksum-manifest checks): also makes the reports and logs evidence buckets force-deletable. False keeps them, with their contents, through every cleanup."
  type        = bool
  default     = false
}

variable "deletion_protection" {
  description = "Deletion protection on DynamoDB tables and Neptune. False for the ephemeral course environment (decisions T3, T11); true for a persistent environment."
  type        = bool
  default     = false
}

# ---- Budget ---------------------------------------------------------------------------------

variable "budget_email" {
  description = "Budget alert email. Set it only as TF_VAR_budget_email in your shell. No default, never in a file."
  type        = string
  sensitive   = true
}

variable "budget_limit_usd" {
  description = "Monthly budget (decision T2, T7)."
  type        = number
  default     = 25
}

# ---- Tunables, all with bounded defaults -----------------------------------------------------

variable "vector_dimension" {
  description = "Embedding dimension (default 1024 for voyage-4-lite, decision T9)."
  type        = number
  default     = 1024
}

variable "neptune_capacity_mode" {
  description = "provisioned (db.t4g.medium, the pick) or serverless (minimum capacity). See the cost comparison in the README."
  type        = string
  default     = "provisioned"
}

variable "services" {
  description = "Runtime services map. Null uses the runtime_compute module's default (api, worker, loader). Phase 10 sets the real list."
  type        = any
  default     = null
}

variable "api_port" {
  description = "Container port of the api service. One value feeds the services map (api entry without a port), the VPC link and the api security group rules. A later phase changes this value, not the structure."
  type        = number
  default     = 8080
}

variable "neptune_port" {
  description = "Neptune port. One value feeds the Neptune cluster and the security group rules."
  type        = number
  default     = 8182
}

# ---- Scaling and alarm tuning (defaults are the values the stack was designed with) ----------

variable "cpu_scaling_target_percent" {
  description = "Target CPU percentage for the CPU-scaled ECS services."
  type        = number
  default     = 60
}

variable "cpu_scale_in_cooldown_seconds" {
  description = "Scale-in cooldown for CPU-scaled ECS services."
  type        = number
  default     = 120
}

variable "cpu_scale_out_cooldown_seconds" {
  description = "Scale-out cooldown for CPU-scaled ECS services."
  type        = number
  default     = 60
}

variable "queue_scaling_target_messages" {
  description = "Target for the total visible messages of a scaling queue. A backlog above it scales the worker out toward max_count."
  type        = number
  default     = 10
}

variable "queue_scale_in_cooldown_seconds" {
  description = "Scale-in cooldown for queue-scaled ECS services."
  type        = number
  default     = 300
}

variable "queue_scale_out_cooldown_seconds" {
  description = "Scale-out cooldown for queue-scaled ECS services."
  type        = number
  default     = 60
}

variable "cpu_alarm_threshold_percent" {
  description = "CPU percentage that raises the api and Neptune CPU alarms."
  type        = number
  default     = 85
}

variable "cpu_alarm_period_seconds" {
  description = "Evaluation period length of the CPU alarms."
  type        = number
  default     = 300
}

variable "cpu_alarm_evaluation_periods" {
  description = "Consecutive periods above the threshold before a CPU alarm fires."
  type        = number
  default     = 3
}

variable "dlq_alarm_threshold_messages" {
  description = "Visible messages in a dead-letter queue above which its alarm fires."
  type        = number
  default     = 0
}

variable "dlq_alarm_period_seconds" {
  description = "Evaluation period length of the dead-letter queue alarms."
  type        = number
  default     = 300
}

variable "dlq_alarm_evaluation_periods" {
  description = "Consecutive periods above the threshold before a dead-letter queue alarm fires."
  type        = number
  default     = 1
}

variable "deployment_trusted_principal_arns" {
  description = "Principals allowed to assume the deployment role. Empty means the account root."
  type        = list(string)
  default     = []
}

variable "interface_endpoints" {
  description = "Interface VPC endpoints to create. Each is billed per AZ-hour. Empty by default (see README cost table)."
  type        = list(string)
  default     = []
}
