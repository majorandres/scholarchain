output "vpc_id" {
  value = aws_vpc.this.id
}

output "public_subnet_ids" {
  value = aws_subnet.public[*].id
}

output "app_subnet_ids" {
  value = aws_subnet.app[*].id
}

output "data_subnet_ids" {
  value = aws_subnet.data[*].id
}

output "nat_enabled" {
  value = var.nat_enabled
}

output "security_group_ids" {
  description = "Security group IDs by role."
  value = {
    vpclink     = aws_security_group.vpclink.id
    api         = aws_security_group.api.id
    worker      = aws_security_group.worker.id
    loader      = aws_security_group.loader.id
    neptune     = aws_security_group.neptune.id
    emr_master  = aws_security_group.emr_master.id
    emr_core    = aws_security_group.emr_core.id
    emr_service = aws_security_group.emr_service.id
  }
}
