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

output "pipeline_stages" {
  description = "The EMR pipeline stages in order. scripts/run-bounded-pipeline.sh reads the step names and args keys from here."
  value       = module.workflow.stages
}

output "app_subnet_ids" {
  description = "Private application subnet IDs (the loader and embedding run-task commands use them)."
  value       = module.network.app_subnet_ids
}

output "security_group_ids" {
  description = "Security group IDs by role (the loader and embedding run-task commands use the loader and worker groups)."
  value       = module.network.security_group_ids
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

output "name_prefix" {
  description = "Resource name prefix (tables are <prefix>-<logical name>)."
  value       = module.foundation.name_prefix
}

output "image_tag" {
  description = "Image tag the runtime task definitions use (set by scripts/plan.sh from the commit)."
  value       = var.image_tag
}

output "ecs_cluster_name" {
  description = "Null while runtime_enabled is false."
  value       = var.runtime_enabled ? module.runtime_compute[0].cluster_name : null
}

output "ecs_service_names" {
  description = "ECS service names by key. Null while runtime_enabled is false."
  value       = var.runtime_enabled ? module.runtime_compute[0].service_names : null
}

output "api_endpoint" {
  description = "Null while runtime_enabled is false."
  value       = var.runtime_enabled ? module.runtime_compute[0].api_endpoint : null
}
