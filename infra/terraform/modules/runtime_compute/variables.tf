variable "name_prefix" {
  description = "Resource name prefix."
  type        = string
}

variable "region" {
  description = "Region for log configuration."
  type        = string
}

variable "app_subnet_ids" {
  description = "Private application subnet IDs for tasks and the VPC link."
  type        = list(string)
}

variable "security_group_ids" {
  description = "Security group IDs by role (api, worker, loader, vpclink), from the network module."
  type        = map(string)
}

variable "vpc_id" {
  description = "VPC ID (Cloud Map private namespace)."
  type        = string
}

variable "ecr_repository_urls" {
  description = "ECR repository URL by short name."
  type        = map(string)
}

variable "execution_role_arn" {
  description = "ECS task execution role ARN."
  type        = string
}

variable "task_role_arns" {
  description = "Task role ARN by role: api, worker, loader."
  type        = map(string)
}

variable "secret_arns" {
  description = "Secrets Manager ARN by secret name. Tasks receive values by ARN at start."
  type        = map(string)
}

variable "log_group_prefix" {
  description = "Prefix of the log groups created by the observability module."
  type        = string
}

variable "common_environment" {
  description = "Non-secret environment variables for every task (bucket, table, queue and endpoint names). Names and non-secret values only."
  type        = map(string)
  default     = {}
}

variable "queue_names" {
  description = "SQS queue names by logical name, used by queue-driven scaling."
  type        = map(string)
  default     = {}
}

variable "cpu_architecture" {
  description = "Fargate CPU architecture. Must match the architecture the images are built for."
  type        = string
  default     = "X86_64"

  validation {
    condition     = contains(["X86_64", "ARM64"], var.cpu_architecture)
    error_message = "cpu_architecture must be X86_64 or ARM64."
  }
}

variable "services" {
  description = <<-EOT
    Runtime services and one-off tasks, keyed by name. The default is one consolidated api service
    (query, graph retrieval, vector retrieval, ranking, synthesis and verification as modules) and
    one worker task definition, plus a loader task definition that is run on demand (no service).
    Terraform registers every task definition revision (deploy path (a): the image tag is
    var.image_tag, set by scripts/plan.sh from the commit, so the signed plan names it) and sets the
    initial desired_count. Autoscaling owns the count afterwards (Terraform ignores desired_count).
    max_count is the hard cost cap enforced by autoscaling.
    command: container command (arguments after the image entrypoint). main_class: run this class
    from the application jar instead of the image's main class (the one image holds every main;
    var.java_command is the java prefix). entry_point: replace the image entrypoint outright (for
    example a shell); it cannot be combined with main_class. health_check_path: container health
    check (GET, local).

    worker-service is the queue-scaled embedding worker service (decision H1): desired 0, min 0,
    max 2, SQS backlog target tracking on the embedding-work queue. No module consumes that queue,
    so a task of this service runs a holding command that makes no model call: it has no model
    secret, it starts no java process, and it exits after the hold, after which ECS starts a
    replacement while the desired count stays above 0. It exists to test the scaling policy. The
    embedding itself is the worker task definition, run once with `aws ecs run-task`.
  EOT
  nullable    = false
  type = map(object({
    role              = string # api, worker or loader: selects the task role and security group
    repository        = optional(string)
    image_tag         = optional(string) # null: var.image_tag
    cpu               = number
    memory            = number
    port              = optional(number)
    is_service        = optional(bool, true)
    ingress           = optional(bool, false)
    desired_count     = optional(number, 0)
    min_count         = optional(number, 0)
    max_count         = optional(number, 1)
    scale_queue       = optional(string)
    environment       = optional(map(string), {})
    secrets           = optional(map(string), {}) # environment variable name => secret name
    command           = optional(list(string))
    main_class        = optional(string)
    entry_point       = optional(list(string))
    health_check_path = optional(string)
  }))

  default = {
    api = {
      role              = "api"
      cpu               = 512
      memory            = 1024
      ingress           = true # no port here: var.api_port supplies it, shared with the network module
      desired_count     = 1
      min_count         = 1
      max_count         = 2
      secrets           = { ANTHROPIC_API_KEY = "scholarchain/anthropic-api-key", VOYAGE_API_KEY = "scholarchain/voyage-api-key" }
      is_service        = true
      command           = ["--store", "aws"]
      health_check_path = "/healthz"
    }
    # The embedding job (rag EmbedMain). It is a task definition only: the human runs it as a
    # one-off task with `aws ecs run-task` and a command override (run --units s3://... --max-units N; the cap is required). This is
    # how real embedding runs.
    worker = {
      role       = "worker"
      cpu        = 256
      memory     = 512
      is_service = false
      secrets    = { VOYAGE_API_KEY = "scholarchain/voyage-api-key" }
      main_class = "org.scholarchain.rag.EmbedMain"
    }
    # The queue-scaled worker service (decision H1), as Phase 12 accepted it: desired 0, min 0,
    # max 2, target tracking on the embedding-work queue. Choice (ii): its task never calls Voyage.
    # It has no secrets (no VOYAGE_API_KEY is injected), does not start the application jar, and
    # runs a shell that logs one line and holds for 1800 seconds. After the hold the task exits 0
    # and ECS starts a replacement while the desired count is above 0 (one restart per task per
    # 30 minutes at most, never a tight loop). The tasks bill Fargate time while running, bounded
    # by max_count 2. Same image and the same task role as the embedding job, which holds the
    # queue permissions a future consumer needs.
    worker-service = {
      role        = "worker"
      repository  = "worker"
      cpu         = 256
      memory      = 512
      is_service  = true
      min_count   = 0
      max_count   = 2
      scale_queue = "embedding-work"
      entry_point = ["sh", "-c"]
      command     = ["echo 'worker-service: no queue consumer exists, no model call is made'; sleep 1800"]
    }
    # The Neptune and store loader (storage LoadMain), run on demand with a command override.
    loader = {
      role       = "loader"
      cpu        = 512
      memory     = 1024
      is_service = false
      main_class = "org.scholarchain.storage.LoadMain"
    }
  }

  validation {
    condition     = alltrue([for s in values(var.services) : contains(["api", "worker", "loader"], s.role)])
    error_message = "Every service role must be api, worker or loader."
  }

  validation {
    condition     = alltrue([for s in values(var.services) : s.entry_point == null || s.main_class == null])
    error_message = "A service sets entry_point or main_class, not both."
  }

  validation {
    condition     = alltrue([for s in values(var.services) : s.scale_queue == null || (s.entry_point != null && s.main_class == null && length(s.secrets) == 0)])
    error_message = "A queue-scaled service must run a non-application entry_point with no secrets: no module consumes the queue, so a scaled-out task must not be able to call a model provider."
  }

  validation {
    condition     = alltrue([for s in values(var.services) : s.max_count <= 4])
    error_message = "max_count above 4 is an expensive scale change that needs human approval and a change to this guard."
  }
}

variable "image_tag" {
  description = "Image tag of every service that sets none. scripts/plan.sh passes the first 12 characters of the commit SHA. \"bootstrap\" names no real image: a service started with it cannot pull."
  type        = string
  default     = "bootstrap"

  validation {
    condition     = can(regex("^(bootstrap|[0-9a-f]{12})$", var.image_tag))
    error_message = "image_tag must be bootstrap or the first 12 hex characters of a commit SHA."
  }
}

variable "java_command" {
  description = "Java command prefix for a service that sets main_class (the image entrypoint, with -cp and the jar instead of -jar). Must match project/docker/Dockerfile."
  type        = list(string)
  default = [
    "java",
    "-XX:MaxRAMPercentage=75.0",
    "-XX:InitialRAMPercentage=25.0",
    "-XX:+ExitOnOutOfMemoryError",
    "-cp",
    "/app/app.jar",
  ]
}

variable "health_check_start_period_seconds" {
  description = "Grace period before container health check failures count."
  type        = number
  default     = 90
}

variable "ingress_service" {
  description = "Name of the service (an entry of services with ingress = true) that the API Gateway VPC link reaches."
  type        = string
  default     = "api"
}

variable "route_authorization" {
  description = "Authorization on the API Gateway route: AWS_IAM (requests must be SigV4-signed; the default, because the endpoint is otherwise open to the internet and spends model credits) or NONE."
  type        = string
  default     = "AWS_IAM"

  validation {
    condition     = contains(["AWS_IAM", "NONE"], var.route_authorization)
    error_message = "route_authorization must be AWS_IAM or NONE."
  }
}

variable "throttle_rate_limit" {
  description = "API Gateway steady-state request rate limit (requests per second) for the whole stage."
  type        = number
  default     = 10
}

variable "throttle_burst_limit" {
  description = "API Gateway burst limit for the whole stage."
  type        = number
  default     = 20
}

variable "cpu_scaling_target_percent" {
  description = "Target average CPU percentage for the CPU-scaled services (target tracking)."
  type        = number
  default     = 60
}

variable "cpu_scale_in_cooldown_seconds" {
  description = "Cooldown after a scale-in of a CPU-scaled service."
  type        = number
  default     = 120
}

variable "cpu_scale_out_cooldown_seconds" {
  description = "Cooldown after a scale-out of a CPU-scaled service."
  type        = number
  default     = 60
}

variable "queue_scaling_target_messages" {
  description = "Target for the queue's total visible messages (target tracking). Any backlog above it scales the worker out toward max_count."
  type        = number
  default     = 10
}

variable "queue_scale_in_cooldown_seconds" {
  description = "Cooldown after a scale-in of a queue-scaled service."
  type        = number
  default     = 300
}

variable "queue_scale_out_cooldown_seconds" {
  description = "Cooldown after a scale-out of a queue-scaled service."
  type        = number
  default     = 60
}

variable "api_port" {
  description = "Container port of the ingress api service when its entry in services sets no port. The root passes the same value to the network module, so the security group rules and the VPC link follow it."
  type        = number
  default     = 8080
}

variable "api_query_sync_timeout_ms" {
  description = "How long the api waits for a synchronous query before it answers 202 with a job reference (SCHOLARCHAIN_SERVICES_QUERY_SYNC_TIMEOUT_MS). An API Gateway HTTP API ends an integration after 30 s (hard limit), so this must stay below 30000. It must also stay below services.jobs.staleAfterMs (300000) in the application configuration. Decision K6."
  type        = number
  default     = 25000

  validation {
    condition     = var.api_query_sync_timeout_ms > 0 && var.api_query_sync_timeout_ms < 30000
    error_message = "api_query_sync_timeout_ms must be positive and below 30000, the API Gateway HTTP API integration timeout."
  }
}

variable "log_retention_days" {
  description = "Retention of the API Gateway access log group."
  type        = number
  default     = 14
}
