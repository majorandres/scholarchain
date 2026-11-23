output "state_machine_arn" {
  value = aws_sfn_state_machine.pipeline.arn
}

output "state_machine_name" {
  value = aws_sfn_state_machine.pipeline.name
}

output "stages" {
  description = "The stages in order (state, step, args_key, timeout_seconds). scripts/run-bounded-pipeline.sh reads it to find the stage-argument file of each step."
  value       = var.stages
}
