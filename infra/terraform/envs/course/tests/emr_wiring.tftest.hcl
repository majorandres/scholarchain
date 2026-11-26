# Phase 15 W1-K1 repair round 1 (review finding 4): the root wiring of the EMR scaling mode,
# `managed_scaling_enabled = var.emr_core_nodes == null` in main.tf. Offline: mock provider, plan only.
# Inverting that line fails the first three runs. scripts/tests/run-terraform-tests.sh (called by
# scripts/check.sh gate 3) runs it in place, after `terraform init -backend=false`.

mock_provider "aws" {
  mock_data "aws_caller_identity" {
    defaults = {
      account_id = "000000000000"
      arn        = "arn:aws:iam::000000000000:user/placeholder"
      user_id    = "AIDAPLACEHOLDER"
    }
  }
  mock_data "aws_availability_zones" {
    defaults = {
      names = ["us-east-1a", "us-east-1b", "us-east-1c"]
    }
  }
  mock_data "aws_iam_policy_document" {
    defaults = {
      json = "{\"Version\":\"2012-10-17\",\"Statement\":[]}"
    }
  }
}

variables {
  analytics_enabled = true
  budget_email      = "placeholder@example.invalid"
}

run "default_mode_has_policy_and_2_core" {
  command = plan

  assert {
    condition     = length(module.emr[0].managed_scaling_policy_ids) == 1
    error_message = "emr_core_nodes null (default) must create the managed-scaling policy"
  }
}

run "fixed_2_has_no_policy" {
  command = plan

  variables {
    emr_core_nodes = 2
  }

  assert {
    condition     = length(module.emr[0].managed_scaling_policy_ids) == 0
    error_message = "emr_core_nodes = 2 must create no managed-scaling policy"
  }
}

run "fixed_4_has_no_policy" {
  command = plan

  variables {
    emr_core_nodes = 4
  }

  assert {
    condition     = length(module.emr[0].managed_scaling_policy_ids) == 0
    error_message = "emr_core_nodes = 4 must create no managed-scaling policy"
  }
}

run "core_nodes_3_is_rejected" {
  command = plan

  variables {
    emr_core_nodes = 3
  }

  expect_failures = [var.emr_core_nodes]
}
