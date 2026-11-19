output "state_bucket_name" {
  description = "Name of the state bucket. Pass it to envs/course with -backend-config=\"bucket=<name>\"."
  value       = aws_s3_bucket.state.id
}

output "state_bucket_region" {
  description = "Region of the state bucket."
  value       = var.region
}
