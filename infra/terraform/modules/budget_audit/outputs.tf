output "budget_name" {
  value = aws_budgets_budget.monthly.name
}

output "trail_arn" {
  value = aws_cloudtrail.management.arn
}
