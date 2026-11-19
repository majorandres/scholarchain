output "log_group_names" {
  description = "Log group name by service."
  value       = { for k, g in aws_cloudwatch_log_group.service : k => g.name }
}

output "sfn_log_group_arn" {
  value = aws_cloudwatch_log_group.sfn.arn
}

output "dashboard_name" {
  value = aws_cloudwatch_dashboard.this.dashboard_name
}
