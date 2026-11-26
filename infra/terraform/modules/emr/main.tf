# EMR: one cluster with Hadoop and Spark, 1 primary + 2 core on-demand nodes, managed scaling
# capped at 4 instances, auto-termination after 30 idle minutes, logs to the log bucket. No spot.
# Fixed mode (decision D3, experiment B): the root sets core_instance_count to N (2 or 4) and
# managed_scaling_enabled to false, so there is no managed-scaling policy, no task group and no
# automatic-scaling policy: the cluster stays at 1 primary + N core.
# Everything here is hourly-billed: the root creates it only when analytics_enabled is true.

terraform {
  required_version = ">= 1.11.0, < 2.0.0"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.73"
    }
  }
}

# At-rest encryption of EMRFS data in S3 with SSE-S3 (AWS-managed, approved choice T5). In-transit
# and local-disk encryption need certificates and a customer key, so they are a documented gap.
resource "aws_emr_security_configuration" "this" {
  name = "${var.name_prefix}-emr"

  configuration = jsonencode({
    EncryptionConfiguration = {
      EnableInTransitEncryption = false
      EnableAtRestEncryption    = true
      AtRestEncryptionConfiguration = {
        S3EncryptionConfiguration = {
          EncryptionMode = "SSE-S3"
        }
      }
    }
  })
}

resource "aws_emr_cluster" "this" {
  name                   = "${var.name_prefix}-analytics"
  release_label          = var.release_label
  applications           = ["Hadoop", "Spark"]
  service_role           = var.service_role_arn
  security_configuration = aws_emr_security_configuration.this.name
  log_uri                = "s3://${var.log_bucket_name}/${var.log_prefix}/"
  configurations_json    = var.configurations_json

  # AmazonEMRServicePolicy_v2 requires this request tag on the ENIs and instances EMR creates, and EMR copies it from the cluster's tags (decision K11).
  tags = { "for-use-with-amazon-emr-managed-policies" = "true" }

  # Stay up between steps so a state machine can submit them, but stop paying when idle.
  keep_job_flow_alive_when_no_steps = true
  termination_protection            = false
  step_concurrency_level            = 1
  auto_termination_policy {
    idle_timeout = var.idle_timeout_seconds
  }

  ec2_attributes {
    subnet_id                         = var.subnet_id
    instance_profile                  = var.instance_profile_arn
    emr_managed_master_security_group = var.master_security_group_id
    emr_managed_slave_security_group  = var.core_security_group_id
    service_access_security_group     = var.service_security_group_id
  }

  master_instance_group {
    instance_type  = var.master_instance_type
    instance_count = 1
  }

  core_instance_group {
    instance_type  = var.core_instance_type
    instance_count = var.core_instance_count
  }

  dynamic "bootstrap_action" {
    for_each = var.bootstrap_actions

    content {
      name = bootstrap_action.value.name
      path = bootstrap_action.value.path
      args = bootstrap_action.value.args
    }
  }

  lifecycle {
    # Steps are submitted by the pipeline, not by Terraform.
    ignore_changes = [step]
  }
}

# Created only in the default (scaling) mode. In fixed mode there is no policy: EMR rejects a policy
# whose maximum equals its minimum (400 ValidationException, phase 15 window 1), and an instance-group
# cluster with no managed-scaling or automatic-scaling policy never resizes. No task group is defined.
resource "aws_emr_managed_scaling_policy" "this" {
  count = var.managed_scaling_enabled ? 1 : 0

  cluster_id = aws_emr_cluster.this.id

  compute_limits {
    unit_type                       = "Instances"
    minimum_capacity_units          = var.managed_scaling_min_units
    maximum_capacity_units          = var.managed_scaling_max_units
    maximum_core_capacity_units     = var.core_instance_count
    maximum_ondemand_capacity_units = var.managed_scaling_max_units
  }
}
