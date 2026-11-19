variable "name_prefix" {
  description = "Queue name prefix."
  type        = string
}

variable "queues" {
  description = "Work queues by logical name. Each gets a dead-letter queue. Phase 7 and 10 may change this map."
  type = map(object({
    visibility_timeout_seconds = optional(number, 120)
    message_retention_seconds  = optional(number, 345600)
    max_message_size           = optional(number, 262144)
    max_receive_count          = optional(number, 5)
  }))
  default = {
    embedding-work = {}
    graph-load     = {}
  }
}

variable "dlq_retention_seconds" {
  description = "Retention of dead-letter queue messages (14 days, the SQS maximum)."
  type        = number
  default     = 1209600
}
