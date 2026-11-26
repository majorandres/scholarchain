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

variable "image_tag" {
  description = "Image tag of the runtime services: the first 12 characters of the commit SHA. scripts/plan.sh sets it from HEAD, so the signed plan names the tag that scripts/deploy.sh pushes. \"bootstrap\" (the default) names no real image."
  type        = string
  default     = "bootstrap"

  validation {
    condition     = can(regex("^(bootstrap|[0-9a-f]{12})$", var.image_tag))
    error_message = "image_tag must be bootstrap or the first 12 hex characters of a commit SHA."
  }
}

variable "synthesis_model_id" {
  description = "Answer-synthesis and query-planner model ID (SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID). Null keeps the application default in modules/core scholarchain-defaults.conf."
  type        = string
  default     = null
}

variable "embedding_model_id" {
  description = "Embedding model ID (SCHOLARCHAIN_EMBEDDING_MODEL_ID). Null keeps the application default in modules/core scholarchain-defaults.conf. The dimension always follows vector_dimension."
  type        = string
  default     = null
}

variable "anthropic_secret_name" {
  description = "Name of the Secrets Manager container that holds the Anthropic API key (a key of the iam module's secret_arns). Its ARN is passed as SCHOLARCHAIN_ANTHROPIC_SECRET_ID. The value reaches the task through ECS secrets."
  type        = string
  default     = "scholarchain/anthropic-api-key"
}

variable "voyage_secret_name" {
  description = "Name of the Secrets Manager container that holds the Voyage API key (a key of the iam module's secret_arns). Its ARN is passed as SCHOLARCHAIN_VOYAGE_SECRET_ID."
  type        = string
  default     = "scholarchain/voyage-api-key"
}

variable "neptune_capacity_mode" {
  description = "provisioned (the pick; class from neptune_instance_class) or serverless (minimum capacity). See the cost comparison in the README."
  type        = string
  default     = "provisioned"
}

variable "neptune_instance_class" {
  description = "Neptune instance class in provisioned mode (decision K31). db.t4g.medium (default, 4 GiB) or db.r6g.large (16 GiB), which is for bulk-load windows only: plan back to the default afterwards. Set it through scripts/plan.sh --neptune-instance-class so the plan record shows it."
  type        = string
  default     = "db.t4g.medium"
  validation {
    condition     = contains(["db.t4g.medium", "db.r6g.large"], var.neptune_instance_class)
    error_message = "neptune_instance_class must be db.t4g.medium or db.r6g.large."
  }
}

variable "services" {
  description = "Runtime services map. Null uses the runtime_compute module's default (api, worker, worker-service, loader): the worker is the embedding job (a task definition, run once), worker-service is the queue-scaled service of decision H1."
  type        = any
  default     = null
}

variable "api_port" {
  description = "Container port of the api service. One value feeds the services map (api entry without a port), the VPC link and the api security group rules. A later phase changes this value, not the structure."
  type        = number
  default     = 8080
}

variable "api_query_sync_timeout_ms" {
  description = "How long the api waits for a synchronous query before it answers 202 with a job reference. An API Gateway HTTP API ends an integration after 30 s (hard limit), so this must stay below 30000. Decision K6."
  type        = number
  default     = 25000

  validation {
    condition     = var.api_query_sync_timeout_ms > 0 && var.api_query_sync_timeout_ms < 30000
    error_message = "api_query_sync_timeout_ms must be positive and below 30000, the API Gateway HTTP API integration timeout."
  }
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

variable "master_instance_type" {
  description = "Instance type of the single EMR primary node (analytics_enabled only). m5.xlarge is the only allowed type: EMR rejects m5.large (ValidationException, decision K9) and the larger heap helps the entity-resolution driver (decision J1). Set it through scripts/plan.sh --emr-primary-type so the plan record shows it."
  type        = string
  default     = "m5.xlarge"

  validation {
    condition     = contains(["m5.xlarge"], var.master_instance_type)
    error_message = "master_instance_type must be m5.xlarge (an allowlist: EMR rejects m5.large, decision K9; a larger type is a cost change that needs approval)."
  }
}

variable "emr_core_nodes" {
  description = "Fixed EMR core node count for experiment B (decision D3; analytics_enabled only): 2 or 4. When set, the cluster is created with that many core nodes and the managed-scaling policy is pinned to minimum = maximum = that count (maximum core and on-demand units equal too), so capacity cannot change during a run. Null (the default) keeps the Phase 14 behaviour: 2 core nodes with managed scaling 2..4. Set it through scripts/plan.sh --emr-core-nodes so the plan record shows it."
  type        = number
  default     = null

  validation {
    condition     = var.emr_core_nodes == null ? true : contains([2, 4], var.emr_core_nodes)
    error_message = "emr_core_nodes must be 2 or 4 (an allowlist: more nodes is a cost change that needs approval) or null."
  }
}

variable "interface_endpoints" {
  description = "Interface VPC endpoints to create. Each is billed per AZ-hour. Empty by default (see README cost table)."
  type        = list(string)
  default     = []
}
