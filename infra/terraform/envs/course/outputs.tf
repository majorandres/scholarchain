output "bucket_names" {
  value = local.bucket_names
}

output "dynamodb_table_names" {
  value = module.dynamodb.table_names
}

output "vector_bucket_name" {
  value = module.s3_vectors.vector_bucket_name
}

output "vector_index_arns" {
  value = module.s3_vectors.index_arns
}

output "queue_urls" {
  value = module.messaging.queue_urls
}

output "ecr_repository_urls" {
  value = module.ecr.repository_urls
}

output "state_machine_arn" {
  value = module.workflow.state_machine_arn
}

output "secret_arns" {
  description = "ARNs of the empty Secrets Manager containers the human fills with the CLI."
  value       = module.iam.secret_arns
}

output "deployment_role_arn" {
  value = module.iam.deployment_role_arn
}

output "toggles" {
  value = {
    analytics_enabled = var.analytics_enabled
    runtime_enabled   = var.runtime_enabled
    nat_enabled       = local.nat_enabled
  }
}

output "emr_cluster_id" {
  description = "Null while analytics_enabled is false."
  value       = var.analytics_enabled ? module.emr[0].cluster_id : null
}

output "neptune_endpoint" {
  description = "Null while runtime_enabled is false."
  value       = var.runtime_enabled ? module.neptune[0].cluster_endpoint : null
}

output "api_endpoint" {
  description = "Null while runtime_enabled is false."
  value       = var.runtime_enabled ? module.runtime_compute[0].api_endpoint : null
}
