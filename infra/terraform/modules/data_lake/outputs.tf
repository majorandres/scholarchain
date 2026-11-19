output "bucket_names" {
  description = "Bucket name by purpose."
  value       = { for k, b in aws_s3_bucket.this : k => b.id }
}

output "bucket_arns" {
  description = "Bucket ARN by purpose."
  value       = { for k, b in aws_s3_bucket.this : k => b.arn }
}
