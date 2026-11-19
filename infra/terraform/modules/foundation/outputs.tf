output "tags" {
  description = "The required tag set: course, project, environment, owner, expiration."
  value       = local.tags
}

output "name_prefix" {
  description = "Prefix for resource names: <project>-<environment>."
  value       = local.name_prefix
}
