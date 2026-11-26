# Phase 15 window 1 repair (W1-K1): EMR rejects a managed-scaling policy whose maximum equals its
# minimum, so fixed-size mode (experiment B, decision D3) creates NO policy. Offline: mock provider.
# Run: terraform -chdir=infra/terraform/modules/emr init -backend=false && terraform -chdir=... test

mock_provider "aws" {}

variables {
  name_prefix               = "test"
  subnet_id                 = "subnet-00000000"
  master_security_group_id  = "sg-00000001"
  core_security_group_id    = "sg-00000002"
  service_security_group_id = "sg-00000003"
  service_role_arn          = "arn:aws:iam::000000000000:role/placeholder"
  instance_profile_arn      = "arn:aws:iam::000000000000:instance-profile/placeholder"
  log_bucket_name           = "placeholder-log-bucket"
}

run "fixed_2_core_has_no_policy" {
  command = plan

  variables {
    core_instance_count     = 2
    managed_scaling_enabled = false
  }

  assert {
    condition     = length(aws_emr_managed_scaling_policy.this) == 0
    error_message = "fixed mode with 2 core must create no managed-scaling policy"
  }

  assert {
    condition     = one(aws_emr_cluster.this.core_instance_group).instance_count == 2
    error_message = "core_instance_count must be 2"
  }
}

run "fixed_4_core_has_no_policy" {
  command = plan

  variables {
    core_instance_count     = 4
    managed_scaling_enabled = false
  }

  assert {
    condition     = length(aws_emr_managed_scaling_policy.this) == 0
    error_message = "fixed mode with 4 core must create no managed-scaling policy"
  }

  assert {
    condition     = one(aws_emr_cluster.this.core_instance_group).instance_count == 4
    error_message = "core_instance_count must be 4"
  }
}

run "default_has_policy_2_to_4" {
  command = plan

  assert {
    condition     = length(aws_emr_managed_scaling_policy.this) == 1
    error_message = "default mode must create exactly one managed-scaling policy"
  }

  assert {
    condition     = one(aws_emr_cluster.this.core_instance_group).instance_count == 2
    error_message = "default core count must be 2"
  }

  assert {
    condition     = one(aws_emr_managed_scaling_policy.this[0].compute_limits).minimum_capacity_units == 2 && one(aws_emr_managed_scaling_policy.this[0].compute_limits).maximum_capacity_units == 4
    error_message = "default policy must be 2..4"
  }
}

run "policy_min_equal_max_is_rejected" {
  command = plan

  variables {
    managed_scaling_min_units = 2
    managed_scaling_max_units = 2
  }

  expect_failures = [var.managed_scaling_min_units]
}

run "core_above_4_is_rejected" {
  command = plan

  variables {
    core_instance_count     = 5
    managed_scaling_enabled = false
  }

  expect_failures = [var.core_instance_count]
}
