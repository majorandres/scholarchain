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
  description = "Timeout of each EMR step (bounds runaway jobs). A stage may set its own timeout_seconds."
  type        = number
  default     = 3600
}

variable "stages" {
  description = <<-EOT
    Batch stages, in order: one EMR step through command-runner.jar for each job (decision H2). The
    execution input carries the cluster ID and the arguments of each stage under args_key.
    scripts/run-bounded-pipeline.sh reads this list from the root output pipeline_stages and
    builds that input from scripts/emr/stage-args/<profile>/<step>.json, so the files and this
    list cannot drift apart: a missing file refuses the run. The order is the one of
    modules/hadoop/scripts/run-tier-main-chain.sh (J01, J02, J03, J04, J07, J08, J05, J06, J09),
    then entity resolution, then Spark, then exports (ExportsMain, decision K27: it writes the load
    manifest and the export files under the Spark run root). There is no load stage: the Neptune and
    store load is the loader ECS task (storage LoadMain), which needs the runtime toggle and is run
    by the human after the execution succeeds.
  EOT
  type = list(object({
    state           = string
    step            = string
    args_key        = string
    timeout_seconds = optional(number)
  }))
  default = [
    { state = "J01DblpExtract", step = "j01-dblp-extract", args_key = "j01DblpExtractArgs" },
    { state = "J02SourceNormalize", step = "j02-source-normalize", args_key = "j02SourceNormalizeArgs" },
    { state = "J03ExactIdentifierIndex", step = "j03-exact-identifier-index", args_key = "j03ExactIdentifierIndexArgs" },
    { state = "J04ExactIdentifierJoin", step = "j04-exact-identifier-join", args_key = "j04ExactIdentifierJoinArgs" },
    { state = "J07PublicationTeam", step = "j07-publication-team", args_key = "j07PublicationTeamArgs" },
    { state = "J08CoauthorPairExpansion", step = "j08-coauthor-pair-expansion", args_key = "j08CoauthorPairExpansionArgs" },
    { state = "J05BlockingKey", step = "j05-blocking-key", args_key = "j05BlockingKeyArgs" },
    { state = "J06CandidateJoin", step = "j06-candidate-join", args_key = "j06CandidateJoinArgs" },
    { state = "J09GraphCandidateExport", step = "j09-graph-candidate-export", args_key = "j09GraphCandidateExportArgs" },
    { state = "EntityResolutionStage", step = "entity-resolution", args_key = "entityResolutionArgs" },
    { state = "SparkStage", step = "spark", args_key = "sparkArgs", timeout_seconds = 9000 },
    { state = "ExportsStage", step = "exports", args_key = "exportsArgs", timeout_seconds = 1800 },
  ]

  validation {
    condition     = length(var.stages) > 0
    error_message = "stages must hold at least one stage."
  }

  validation {
    condition     = length(distinct([for s in var.stages : s.state])) == length(var.stages) && length(distinct([for s in var.stages : s.step])) == length(var.stages) && length(distinct([for s in var.stages : s.args_key])) == length(var.stages)
    error_message = "Every stage needs its own state, step and args_key."
  }

  validation {
    condition     = alltrue([for s in var.stages : can(regex("^[a-z0-9-]+$", s.step)) && can(regex("^[A-Za-z][A-Za-z0-9]*$", s.args_key)) && can(regex("^[A-Za-z][A-Za-z0-9]*$", s.state)) && !contains(["PipelineSucceeded", "PipelineFailed"], s.state)])
    error_message = "step is lower-case letters, digits and hyphens; state and args_key are letters and digits; state may not be PipelineSucceeded or PipelineFailed."
  }
}
