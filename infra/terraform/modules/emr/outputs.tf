output "cluster_id" {
  value = aws_emr_cluster.this.id
}

output "cluster_arn" {
  value = aws_emr_cluster.this.arn
}

# Empty in fixed-size mode (no managed-scaling policy). Exposed so the root wiring can be tested.
output "managed_scaling_policy_ids" {
  value = aws_emr_managed_scaling_policy.this[*].id
}
