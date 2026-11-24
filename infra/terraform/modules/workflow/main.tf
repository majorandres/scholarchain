# Workflow: one Step Functions state machine for the batch pipeline (one EMR step for each Hadoop
# job J01 to J09, then entity resolution, then Spark, then exports, run in order, each with a timeout and a
# failure path). A state machine costs nothing while idle. Execution logs record errors only and
# never the execution data.

terraform {
  required_version = ">= 1.11.0, < 2.0.0"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.73"
    }
  }
}

locals {
  last_index = length(var.stages) - 1

  stage_states = {
    for i, s in var.stages : s.state => {
      Type     = "Task"
      Resource = "arn:aws:states:::elasticmapreduce:addStep.sync"
      Parameters = {
        "ClusterId.$" = "$.clusterId"
        Step = {
          Name            = s.step
          ActionOnFailure = "CANCEL_AND_WAIT"
          HadoopJarStep = {
            Jar      = "command-runner.jar"
            "Args.$" = "$.${s.args_key}"
          }
        }
      }
      ResultPath     = "$.${s.args_key}Result"
      TimeoutSeconds = coalesce(s.timeout_seconds, var.step_timeout_seconds)
      Catch = [{
        ErrorEquals = ["States.ALL"]
        ResultPath  = "$.error"
        Next        = "PipelineFailed"
      }]
      Next = i < local.last_index ? var.stages[i + 1].state : "PipelineSucceeded"
    }
  }

  definition = {
    Comment = "ScholarChain batch pipeline: EMR steps in order"
    StartAt = var.stages[0].state
    States = merge(local.stage_states, {
      PipelineSucceeded = { Type = "Succeed" }
      PipelineFailed = {
        Type  = "Fail"
        Error = "PipelineStageFailed"
        Cause = "An EMR step failed or timed out. See the execution history."
      }
    })
  }
}

resource "aws_sfn_state_machine" "pipeline" {
  name     = "${var.name_prefix}-pipeline"
  role_arn = var.sfn_role_arn
  type     = "STANDARD"

  definition = jsonencode(local.definition)

  logging_configuration {
    log_destination        = "${var.log_group_arn}:*"
    include_execution_data = false
    level                  = "ERROR"
  }
}
