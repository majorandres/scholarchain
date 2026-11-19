output "cluster_identifier" {
  value = aws_neptune_cluster.this.cluster_identifier
}

output "cluster_endpoint" {
  description = "Writer endpoint (non-secret, resolves inside the VPC only)."
  value       = aws_neptune_cluster.this.endpoint
}

output "reader_endpoint" {
  value = aws_neptune_cluster.this.reader_endpoint
}

output "port" {
  value = aws_neptune_cluster.this.port
}

output "cluster_resource_id" {
  value = aws_neptune_cluster.this.cluster_resource_id
}

output "bulk_load_role_arn" {
  value = aws_iam_role.bulk_load.arn
}
