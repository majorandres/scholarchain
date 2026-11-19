# Neptune: one cluster with one instance (no replica), encrypted with the AWS-managed key,
# IAM database authentication on, 1-day backups, private data subnets, a bounded query timeout.
# Data-plane access is by IAM: a read-only policy for runtime readers and a load/write policy for
# loaders, both scoped to this cluster's resource ID.
# Everything in this module is hourly-billed: the root creates it only when runtime_enabled is true.

terraform {
  required_version = ">= 1.11.0, < 2.0.0"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.73"
    }
  }
}

locals {
  serverless = var.capacity_mode == "serverless"
}

resource "aws_neptune_subnet_group" "this" {
  name       = "${var.name_prefix}-graph"
  subnet_ids = var.subnet_ids
}

resource "aws_neptune_cluster_parameter_group" "this" {
  name        = "${var.name_prefix}-graph"
  family      = var.parameter_group_family
  description = "ScholarChain Neptune cluster parameters"

  parameter {
    name  = "neptune_query_timeout"
    value = tostring(var.query_timeout_ms)
  }
}

resource "aws_neptune_parameter_group" "this" {
  name        = "${var.name_prefix}-graph"
  family      = var.parameter_group_family
  description = "ScholarChain Neptune instance parameters"
}

resource "aws_neptune_cluster" "this" {
  cluster_identifier                   = "${var.name_prefix}-graph"
  engine                               = "neptune"
  engine_version                       = var.engine_version
  port                                 = var.port
  neptune_subnet_group_name            = aws_neptune_subnet_group.this.name
  neptune_cluster_parameter_group_name = aws_neptune_cluster_parameter_group.this.name
  vpc_security_group_ids               = [var.security_group_id]
  storage_encrypted                    = true # AWS-managed key (approved choice T5)
  iam_database_authentication_enabled  = true
  iam_roles                            = [aws_iam_role.bulk_load.arn]
  backup_retention_period              = var.backup_retention_days
  copy_tags_to_snapshot                = true
  deletion_protection                  = var.deletion_protection
  skip_final_snapshot                  = var.skip_final_snapshot
  final_snapshot_identifier            = var.skip_final_snapshot ? null : "${var.name_prefix}-graph-final"
  apply_immediately                    = true

  dynamic "serverless_v2_scaling_configuration" {
    for_each = local.serverless ? [1] : []

    content {
      min_capacity = var.serverless_min_ncu
      max_capacity = var.serverless_max_ncu
    }
  }
}

resource "aws_neptune_cluster_instance" "writer" {
  identifier                   = "${var.name_prefix}-graph-1"
  cluster_identifier           = aws_neptune_cluster.this.id
  engine                       = "neptune"
  engine_version               = var.engine_version
  instance_class               = local.serverless ? "db.serverless" : var.instance_class
  neptune_subnet_group_name    = aws_neptune_subnet_group.this.name
  neptune_parameter_group_name = aws_neptune_parameter_group.this.name
  publicly_accessible          = false
  apply_immediately            = true
  auto_minor_version_upgrade   = false
}

# ---- Bulk-load role (assumed by Neptune itself) ----------------------------------------------

data "aws_iam_policy_document" "bulk_load_trust" {
  statement {
    effect  = "Allow"
    actions = ["sts:AssumeRole"]

    principals {
      type        = "Service"
      identifiers = ["rds.amazonaws.com"]
    }

    condition {
      test     = "StringEquals"
      variable = "aws:SourceAccount"
      values   = [var.account_id]
    }
  }
}

resource "aws_iam_role" "bulk_load" {
  name               = "${var.name_prefix}-neptune-bulk-load"
  assume_role_policy = data.aws_iam_policy_document.bulk_load_trust.json
  description        = "Neptune bulk loader: read the graph bucket"
}

data "aws_iam_policy_document" "bulk_load" {
  statement {
    sid       = "ReadGraphExports"
    actions   = ["s3:GetObject"]
    resources = ["${var.graph_bucket_arn}/*"]
  }

  statement {
    sid       = "ListGraphExports"
    actions   = ["s3:ListBucket", "s3:GetBucketLocation"]
    resources = [var.graph_bucket_arn]
  }
}

resource "aws_iam_role_policy" "bulk_load" {
  name   = "read-graph-bucket"
  role   = aws_iam_role.bulk_load.id
  policy = data.aws_iam_policy_document.bulk_load.json
}

# ---- Data-plane IAM: read-only runtime role and loader role ---------------------------------

locals {
  data_resource = "arn:aws:neptune-db:${var.region}:${var.account_id}:${aws_neptune_cluster.this.cluster_resource_id}/*"
}

data "aws_iam_policy_document" "reader" {
  statement {
    sid = "ReadGraph"
    actions = [
      "neptune-db:ReadDataViaQuery",
      "neptune-db:GetQueryStatus",
      "neptune-db:GetEngineStatus",
      "neptune-db:GetGraphSummary",
    ]
    resources = [local.data_resource]
  }
}

data "aws_iam_policy_document" "loader" {
  statement {
    sid = "LoadGraph"
    actions = [
      "neptune-db:ReadDataViaQuery",
      "neptune-db:WriteDataViaQuery",
      "neptune-db:DeleteDataViaQuery",
      "neptune-db:GetQueryStatus",
      "neptune-db:GetEngineStatus",
      "neptune-db:StartLoaderJob",
      "neptune-db:GetLoaderJobStatus",
      "neptune-db:ListLoaderJobs",
      "neptune-db:CancelLoaderJob",
    ]
    resources = [local.data_resource]
  }
}

resource "aws_iam_role_policy" "reader" {
  for_each = var.reader_role_names

  name   = "neptune-read-only"
  role   = each.value
  policy = data.aws_iam_policy_document.reader.json
}

resource "aws_iam_role_policy" "loader" {
  for_each = var.loader_role_names

  name   = "neptune-load"
  role   = each.value
  policy = data.aws_iam_policy_document.loader.json
}
