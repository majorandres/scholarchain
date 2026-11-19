output "secret_arns" {
  description = "Secrets Manager ARN by secret name. Values are never in Terraform."
  value       = { for k, s in aws_secretsmanager_secret.this : k => s.arn }
}

output "ecs_execution_role_arn" {
  value = aws_iam_role.ecs["ecs-execution"].arn
}

output "ecs_task_role_arns" {
  description = "Task role ARN by role: api, worker, loader."
  value       = { for k in ["api", "worker", "loader"] : k => aws_iam_role.ecs[k].arn }
}

output "ecs_task_role_names" {
  description = "Task role name by role: api, worker, loader. The neptune module attaches its data-plane policies to these."
  value       = { for k in ["api", "worker", "loader"] : k => aws_iam_role.ecs[k].name }
}

output "emr_service_role_arn" {
  value = aws_iam_role.emr_service.arn
}

output "emr_instance_profile_arn" {
  value = aws_iam_instance_profile.emr_ec2.arn
}

output "sfn_role_arn" {
  value = aws_iam_role.sfn.arn
}

output "deployment_role_arn" {
  value = aws_iam_role.deployment.arn
}
