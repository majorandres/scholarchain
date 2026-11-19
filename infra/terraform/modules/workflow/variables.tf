variable "name_prefix" {
  description = "State machine name prefix."
  type        = string
}

variable "sfn_role_arn" {
  description = "Execution role of the state machine."
  type        = string
}

variable "log_group_arn" {
  description = "CloudWatch log group that receives execution logs."
  type        = string
}

variable "step_timeout_seconds" {
  description = "Timeout of each EMR step (bounds runaway jobs)."
  type        = number
  default     = 3600
}

variable "stages" {
  description = "Batch stages, in order. Each submits one EMR step through command-runner.jar. The execution input carries the cluster ID and the arguments of each stage under args_key. Phase 13 refines the stages and adds the load stage."
  type = list(object({
    state    = string
    step     = string
    args_key = string
  }))
  default = [
    { state = "HadoopStage", step = "hadoop", args_key = "hadoopArgs" },
    { state = "EntityResolutionStage", step = "entity-resolution", args_key = "entityResolutionArgs" },
    { state = "SparkStage", step = "spark", args_key = "sparkArgs" },
  ]
}
