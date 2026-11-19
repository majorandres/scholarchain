output "cluster_name" {
  value = aws_ecs_cluster.this.name
}

output "service_names" {
  value = { for k, s in aws_ecs_service.this : k => s.name }
}

output "task_definition_arns" {
  value = { for k, t in aws_ecs_task_definition.this : k => t.arn }
}

output "api_endpoint" {
  description = "HTTPS invoke URL of the HTTP API (non-secret). Requests must be SigV4-signed while route_authorization is AWS_IAM."
  value       = aws_apigatewayv2_api.this.api_endpoint
}

output "service_discovery_namespace" {
  value = aws_service_discovery_private_dns_namespace.this.name
}
