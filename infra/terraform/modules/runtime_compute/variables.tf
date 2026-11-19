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
    Runtime services and one-off tasks, keyed by name. Phase 10 sets the real list. The default is
    one consolidated api service (query, graph retrieval, vector retrieval, ranking, synthesis and
    verification as modules) and one SQS-fed worker, which scale independently, plus a loader task
    definition that is run on demand (no service).
    desired_count and min_count default to 0: a deployment (scripts/deploy.sh in Phase 13)
    registers the real task definition and sets the count, and Terraform ignores those two fields
    afterwards. max_count is the hard cost cap enforced by autoscaling.
  EOT
  nullable    = false
  type = map(object({
    role          = string # api, worker or loader: selects the task role and security group
    repository    = optional(string)
    image_tag     = optional(string, "bootstrap")
    cpu           = number
    memory        = number
    port          = optional(number)
    is_service    = optional(bool, true)
    ingress       = optional(bool, false)
    desired_count = optional(number, 0)
    min_count     = optional(number, 0)
    max_count     = optional(number, 1)
    scale_queue   = optional(string)
    environment   = optional(map(string), {})
    secrets       = optional(map(string), {}) # environment variable name => secret name
  }))

  default = {
    api = {
      role       = "api"
      cpu        = 512
      memory     = 1024
      ingress    = true # no port here: var.api_port supplies it, shared with the network module
      max_count  = 2
      secrets    = { ANTHROPIC_API_KEY = "scholarchain/anthropic-api-key", VOYAGE_API_KEY = "scholarchain/voyage-api-key" }
      is_service = true
    }
    worker = {
      role        = "worker"
      cpu         = 256
      memory      = 512
      max_count   = 2
      scale_queue = "embedding-work"
      secrets     = { VOYAGE_API_KEY = "scholarchain/voyage-api-key" }
    }
    loader = {
      role       = "loader"
      cpu        = 512
      memory     = 1024
      is_service = false
    }
  }

  validation {
    condition     = alltrue([for s in values(var.services) : contains(["api", "worker", "loader"], s.role)])
    error_message = "Every service role must be api, worker or loader."
  }

  validation {
    condition     = alltrue([for s in values(var.services) : s.max_count <= 4])
    error_message = "max_count above 4 is an expensive scale change that needs human approval and a change to this guard."
  }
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

variable "log_retention_days" {
  description = "Retention of the API Gateway access log group."
  type        = number
  default     = 14
}
