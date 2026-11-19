variable "name_prefix" {
  description = "Resource name prefix."
  type        = string
}

variable "region" {
  description = "Region for the dashboard widgets."
  type        = string
}

variable "log_group_prefix" {
  description = "Prefix of the log group names, for example /scholarchain-course. Must match the iam module's log_group_prefix."
  type        = string
}

variable "log_services" {
  description = "ECS services and tasks that need a log group."
  type        = set(string)
  default     = ["api", "worker", "loader"]
}

variable "log_retention_days" {
  description = "Retention of every log group."
  type        = number
  default     = 14
}

variable "dlq_names" {
  description = "Dead-letter queue names by logical queue name. One alarm each: any visible message."
  type        = map(string)
  default     = {}
}

variable "api_service_name" {
  description = "ECS service name watched by the CPU alarm and the dashboard."
  type        = string
}

variable "ecs_cluster_name" {
  description = "ECS cluster name."
  type        = string
}

variable "neptune_cluster_identifier" {
  description = "Neptune cluster identifier (alarms and dashboard; the metrics exist only while the runtime toggle is on)."
  type        = string
}

variable "custom_metric_namespace" {
  description = "Namespace in which the application publishes its own metrics."
  type        = string
  default     = "ScholarChain"
}

variable "custom_metric_names" {
  description = "Application metric names expected from Phase 10 (assumed names; widgets show nothing until they are published)."
  type        = list(string)
  default     = ["LlmInputTokens", "LlmOutputTokens", "LlmErrors", "VectorQueryLatencyMs", "VectorQueryErrors", "QueryLatencyMs", "QueryErrors"]
}

variable "cpu_alarm_threshold_percent" {
  description = "CPU percentage that raises the api and Neptune CPU alarms."
  type        = number
  default     = 85
}

variable "cpu_alarm_period_seconds" {
  description = "Length of one evaluation period of the api and Neptune CPU alarms."
  type        = number
  default     = 300
}

variable "cpu_alarm_evaluation_periods" {
  description = "Consecutive periods above the threshold before a CPU alarm fires."
  type        = number
  default     = 3
}

variable "dlq_alarm_threshold_messages" {
  description = "Visible messages in a dead-letter queue above which its alarm fires (0 means any message)."
  type        = number
  default     = 0
}

variable "dlq_alarm_period_seconds" {
  description = "Length of one evaluation period of the dead-letter queue alarms."
  type        = number
  default     = 300
}

variable "dlq_alarm_evaluation_periods" {
  description = "Consecutive periods above the threshold before a dead-letter queue alarm fires."
  type        = number
  default     = 1
}
