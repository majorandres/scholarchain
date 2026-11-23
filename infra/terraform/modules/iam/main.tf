# Identity: least-privilege roles, separated into runtime (ecs api, worker, loader readers and
# writers, task execution), batch (EMR service and instance roles), orchestration (Step
# Functions) and deployment (assumed by the human; not used by running services).
# Secrets Manager holds containers only. There is no secret version resource anywhere: the human
# puts values with the CLI, and tasks receive them by ARN.
#
# Neptune data-plane permissions (neptune-db:*) are attached by the neptune module, because they
# need the cluster resource ID, which only exists once the cluster does.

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
  # Accounts and Regions come from variables. Resource ARNs are assembled from them.
  log_group_arn_pattern = "arn:aws:logs:${var.region}:${var.account_id}:log-group:${var.log_group_prefix}*"

  secret_arns        = { for k, s in aws_secretsmanager_secret.this : k => s.arn }
  api_secret_arns    = [for n in var.api_secret_names : local.secret_arns[n] if contains(keys(local.secret_arns), n)]
  worker_secret_arns = [for n in var.worker_secret_names : local.secret_arns[n] if contains(keys(local.secret_arns), n)]

  # The task execution role injects the values of every secret a task definition names (ECS
  # "secrets"). The application never calls Secrets Manager, so no task role reads a secret.
  execution_secret_arns = distinct(concat(local.api_secret_arns, local.worker_secret_arns))

  api_readable_table_arns = [for k in var.api_readable_tables : var.table_arns[k] if contains(keys(var.table_arns), k)]
  api_readable_table_and_index_arns = flatten([
    for arn in local.api_readable_table_arns : [arn, "${arn}/index/*"]
  ])
  api_put_table_arns         = [for k in var.api_put_tables : var.table_arns[k] if contains(keys(var.table_arns), k)]
  api_update_table_arns      = [for k in var.api_update_tables : var.table_arns[k] if contains(keys(var.table_arns), k)]
  worker_writable_table_arns = [for k in var.worker_writable_tables : var.table_arns[k] if contains(keys(var.table_arns), k)]
  loader_writable_table_arns = [for k in var.loader_writable_tables : var.table_arns[k] if contains(keys(var.table_arns), k)]

  loader_writable_table_and_index_arns = flatten([
    for arn in local.loader_writable_table_arns : [arn, "${arn}/index/*"]
  ])

  index_arns = values(var.vector_index_arns)
  queue_arns = values(var.queue_arns)

  # ecs-tasks trust, scoped to this account.
  ecs_tasks_roles = toset(["ecs-execution", "api", "worker", "loader"])
}

# ---- Secrets Manager containers (no values) --------------------------------------------------

resource "aws_secretsmanager_secret" "this" {
  for_each = var.secret_names

  name                    = each.value
  description             = "Value is put by the human with the AWS CLI. Never managed by Terraform."
  recovery_window_in_days = var.cleanup_mode ? 0 : var.secret_recovery_window_days
}

# ---- ECS task roles: trust ------------------------------------------------------------------

data "aws_iam_policy_document" "ecs_tasks_trust" {
  statement {
    effect  = "Allow"
    actions = ["sts:AssumeRole"]

    principals {
      type        = "Service"
      identifiers = ["ecs-tasks.amazonaws.com"]
    }

    condition {
      test     = "StringEquals"
      variable = "aws:SourceAccount"
      values   = [var.account_id]
    }
  }
}

resource "aws_iam_role" "ecs" {
  for_each = local.ecs_tasks_roles

  name               = "${var.name_prefix}-${each.key}"
  assume_role_policy = data.aws_iam_policy_document.ecs_tasks_trust.json
  description        = each.key == "ecs-execution" ? "ECS agent: pull images, write logs, inject secrets" : "Runtime task role: ${each.key}"
}

# ---- ECS task execution role -----------------------------------------------------------------

data "aws_iam_policy_document" "ecs_execution" {
  statement {
    sid       = "EcrAuthToken"
    actions   = ["ecr:GetAuthorizationToken"]
    resources = ["*"] # this action does not support resource-level permissions
  }

  statement {
    sid = "EcrPull"
    actions = [
      "ecr:BatchCheckLayerAvailability",
      "ecr:BatchGetImage",
      "ecr:GetDownloadUrlForLayer",
    ]
    resources = values(var.ecr_repository_arns)
  }

  statement {
    sid       = "WriteLogs"
    actions   = ["logs:CreateLogStream", "logs:PutLogEvents"]
    resources = [local.log_group_arn_pattern]
  }

  dynamic "statement" {
    for_each = length(local.execution_secret_arns) > 0 ? [1] : []

    content {
      sid       = "InjectSecrets"
      actions   = ["secretsmanager:GetSecretValue"]
      resources = local.execution_secret_arns
    }
  }
}

resource "aws_iam_role_policy" "ecs_execution" {
  name   = "execution"
  role   = aws_iam_role.ecs["ecs-execution"].id
  policy = data.aws_iam_policy_document.ecs_execution.json
}

# ---- api: the runtime reader -----------------------------------------------------------------

data "aws_iam_policy_document" "api" {
  statement {
    sid       = "ReadRuntimeData"
    actions   = ["s3:GetObject"]
    resources = ["${var.bucket_arns["rag"]}/*", "${var.bucket_arns["curated"]}/*"]
  }

  statement {
    sid       = "ListRuntimeData"
    actions   = ["s3:ListBucket"]
    resources = [var.bucket_arns["rag"], var.bucket_arns["curated"]]
  }

  # Only the two runtime tables (QuerySession, EvidenceBundle by default), never the batch-load tables.
  dynamic "statement" {
    for_each = length(local.api_readable_table_arns) > 0 ? [1] : []

    content {
      sid       = "ReadRuntimeTables"
      actions   = ["dynamodb:GetItem", "dynamodb:BatchGetItem", "dynamodb:Query"]
      resources = local.api_readable_table_and_index_arns
    }
  }

  # QuerySession (jobs, idempotency records, audit summary): PutItem and UpdateItem.
  # EvidenceBundle (audit records, evidence items): PutItem only. No delete anywhere.
  dynamic "statement" {
    for_each = length(local.api_put_table_arns) > 0 ? [1] : []

    content {
      sid       = "PutAuditAndSession"
      actions   = ["dynamodb:PutItem"]
      resources = local.api_put_table_arns
    }
  }

  dynamic "statement" {
    for_each = length(local.api_update_table_arns) > 0 ? [1] : []

    content {
      sid       = "UpdateSession"
      actions   = ["dynamodb:UpdateItem"]
      resources = local.api_update_table_arns
    }
  }

  dynamic "statement" {
    for_each = length(local.index_arns) > 0 ? [1] : []

    content {
      sid       = "QueryVectors"
      actions   = ["s3vectors:QueryVectors", "s3vectors:GetVectors", "s3vectors:GetIndex"]
      resources = local.index_arns
    }
  }

  statement {
    sid       = "EnqueueWork"
    actions   = ["sqs:SendMessage", "sqs:GetQueueAttributes"]
    resources = local.queue_arns
  }

  # No secretsmanager:GetSecretValue here: the application reads its model-provider keys from the
  # environment that ECS fills from Secrets Manager at task start (the execution role does that).

  statement {
    sid       = "PublishMetrics"
    actions   = ["cloudwatch:PutMetricData"]
    resources = ["*"] # PutMetricData has no resource-level permissions; the namespace is constrained below

    condition {
      test     = "StringEquals"
      variable = "cloudwatch:namespace"
      values   = [var.metric_namespace]
    }
  }
}

resource "aws_iam_role_policy" "api" {
  name   = "runtime-reader"
  role   = aws_iam_role.ecs["api"].id
  policy = data.aws_iam_policy_document.api.json
}

# ---- worker: SQS consumer that writes embeddings ----------------------------------------------

data "aws_iam_policy_document" "worker" {
  statement {
    sid = "ConsumeQueues"
    actions = [
      "sqs:ReceiveMessage",
      "sqs:DeleteMessage",
      "sqs:ChangeMessageVisibility",
      "sqs:GetQueueAttributes",
    ]
    resources = local.queue_arns
  }

  statement {
    sid       = "ReadRagText"
    actions   = ["s3:GetObject"]
    resources = ["${var.bucket_arns["rag"]}/*"]
  }

  statement {
    sid       = "ListRagText"
    actions   = ["s3:ListBucket"]
    resources = [var.bucket_arns["rag"]]
  }

  dynamic "statement" {
    for_each = length(local.index_arns) > 0 ? [1] : []

    content {
      sid       = "WriteVectors"
      actions   = ["s3vectors:PutVectors", "s3vectors:GetVectors", "s3vectors:GetIndex"]
      resources = local.index_arns
    }
  }

  dynamic "statement" {
    for_each = length(local.worker_writable_table_arns) > 0 ? [1] : []

    content {
      sid       = "WriteRunState"
      actions   = ["dynamodb:GetItem", "dynamodb:PutItem", "dynamodb:UpdateItem"]
      resources = local.worker_writable_table_arns
    }
  }

  # The embedding job (rag EmbedMain, Phase 8 V-H5 / S2). Text objects: create-only under
  # semantic-context/ in the rag bucket. Chunk manifests and CSV files: create-only under
  # graph/run=*/embedding/ in the graph bucket. Reject lists: the reports prefix. It reads its
  # input units under graph/run=*/export/. No delete anywhere; IAM itself does not stop an
  # overwrite under a prefix it may write (the code writes create-only, If-None-Match).
  statement {
    sid       = "WriteSemanticContextText"
    actions   = ["s3:PutObject"]
    resources = ["${var.bucket_arns["rag"]}/${var.embedding_job_prefixes.rag}*"]
  }

  statement {
    sid       = "WriteEmbeddingChunkFiles"
    actions   = ["s3:PutObject"]
    resources = ["${var.bucket_arns["graph"]}/${var.embedding_job_prefixes.graph_embedding}*"]
  }

  statement {
    sid     = "ReadEmbeddingInputsAndChunkFiles"
    actions = ["s3:GetObject"]
    resources = [
      "${var.bucket_arns["graph"]}/${var.embedding_job_prefixes.graph_export}*",
      "${var.bucket_arns["graph"]}/${var.embedding_job_prefixes.graph_embedding}*",
    ]
  }

  statement {
    sid       = "ListEmbeddingInputs"
    actions   = ["s3:ListBucket"]
    resources = [var.bucket_arns["graph"]]

    condition {
      test     = "StringLike"
      variable = "s3:prefix"
      values   = [var.embedding_job_prefixes.graph_export, "${var.embedding_job_prefixes.graph_export}*", var.embedding_job_prefixes.graph_embedding, "${var.embedding_job_prefixes.graph_embedding}*"]
    }
  }

  statement {
    sid       = "ReadWriteReportsPrefix"
    actions   = ["s3:GetObject", "s3:PutObject"]
    resources = ["${var.bucket_arns["reports"]}/${var.embedding_job_prefixes.reports}*"]
  }

  # No secretsmanager:GetSecretValue: VOYAGE_API_KEY reaches the task as an environment variable
  # (ECS "secrets", injected by the execution role).

  statement {
    sid       = "PublishMetrics"
    actions   = ["cloudwatch:PutMetricData"]
    resources = ["*"]

    condition {
      test     = "StringEquals"
      variable = "cloudwatch:namespace"
      values   = [var.metric_namespace]
    }
  }
}

resource "aws_iam_role_policy" "worker" {
  name   = "queue-worker"
  role   = aws_iam_role.ecs["worker"].id
  policy = data.aws_iam_policy_document.worker.json
}

# ---- loader: writes to the stores (never used by the api service) ----------------------------

data "aws_iam_policy_document" "loader" {
  statement {
    sid       = "ReadBatchOutputs"
    actions   = ["s3:GetObject"]
    resources = ["${var.bucket_arns["curated"]}/*", "${var.bucket_arns["graph"]}/*", "${var.bucket_arns["rag"]}/*"]
  }

  statement {
    sid       = "ListBatchOutputs"
    actions   = ["s3:ListBucket"]
    resources = [var.bucket_arns["curated"], var.bucket_arns["graph"], var.bucket_arns["rag"]]
  }

  statement {
    sid       = "WriteRagText"
    actions   = ["s3:PutObject"]
    resources = ["${var.bucket_arns["rag"]}/*"]
  }

  # Phase 7 decision G1: the loader writes its run manifest and the evidence objects under the graph
  # prefix, and its reject lists under the reports prefix. Create-only in the code (If-None-Match),
  # and no s3:DeleteObject. IAM itself does not stop an overwrite under these prefixes.
  statement {
    sid       = "WriteGraphPrefix"
    actions   = ["s3:PutObject"]
    resources = ["${var.bucket_arns["graph"]}/${var.loader_write_prefixes.graph}*"]
  }

  statement {
    sid       = "ReadWriteReportsPrefix"
    actions   = ["s3:GetObject", "s3:PutObject"]
    resources = ["${var.bucket_arns["reports"]}/${var.loader_write_prefixes.reports}*"]
  }

  # Only the tables the loader loads (var.loader_writable_tables). The runtime audit tables
  # (EvidenceBundle, QuerySession) are written by the api only, so a loader bug cannot tamper with them.
  dynamic "statement" {
    for_each = length(local.loader_writable_table_and_index_arns) > 0 ? [1] : []

    content {
      sid = "WriteLoadedTables"
      actions = [
        "dynamodb:GetItem",
        "dynamodb:PutItem",
        "dynamodb:UpdateItem",
        "dynamodb:BatchWriteItem",
        "dynamodb:Query",
      ]
      resources = local.loader_writable_table_and_index_arns
    }
  }

  dynamic "statement" {
    for_each = length(local.index_arns) > 0 ? [1] : []

    content {
      sid       = "WriteVectors"
      actions   = ["s3vectors:PutVectors", "s3vectors:GetVectors", "s3vectors:QueryVectors", "s3vectors:GetIndex"]
      resources = local.index_arns
    }
  }

  statement {
    sid       = "EnqueueEmbeddingWork"
    actions   = ["sqs:SendMessage", "sqs:GetQueueAttributes"]
    resources = local.queue_arns
  }
}

resource "aws_iam_role_policy" "loader" {
  name   = "store-loader"
  role   = aws_iam_role.ecs["loader"].id
  policy = data.aws_iam_policy_document.loader.json
}

# ---- EMR service role and instance profile ---------------------------------------------------

data "aws_iam_policy_document" "emr_service_trust" {
  statement {
    effect  = "Allow"
    actions = ["sts:AssumeRole"]

    principals {
      type        = "Service"
      identifiers = ["elasticmapreduce.amazonaws.com"]
    }

    condition {
      test     = "StringEquals"
      variable = "aws:SourceAccount"
      values   = [var.account_id]
    }
  }
}

resource "aws_iam_role" "emr_service" {
  name               = "${var.name_prefix}-emr-service"
  assume_role_policy = data.aws_iam_policy_document.emr_service_trust.json
  description        = "EMR service role: manages cluster EC2 resources tagged for EMR"
}

# AWS's tag-scoped managed policy for the EMR service role (the network module tags the VPC,
# subnets and security groups it may act on).
resource "aws_iam_role_policy_attachment" "emr_service" {
  role       = aws_iam_role.emr_service.name
  policy_arn = "arn:aws:iam::aws:policy/service-role/AmazonEMRServicePolicy_v2"
}

data "aws_iam_policy_document" "emr_service_extra" {
  statement {
    sid       = "PassInstanceProfileRoleToEc2"
    actions   = ["iam:PassRole"]
    resources = [aws_iam_role.emr_ec2.arn]

    condition {
      test     = "StringEquals"
      variable = "iam:PassedToService"
      values   = ["ec2.amazonaws.com"]
    }
  }
}

resource "aws_iam_role_policy" "emr_service_extra" {
  name   = "pass-instance-profile-role"
  role   = aws_iam_role.emr_service.id
  policy = data.aws_iam_policy_document.emr_service_extra.json
}

data "aws_iam_policy_document" "ec2_trust" {
  statement {
    effect  = "Allow"
    actions = ["sts:AssumeRole"]

    principals {
      type        = "Service"
      identifiers = ["ec2.amazonaws.com"]
    }
  }
}

resource "aws_iam_role" "emr_ec2" {
  name               = "${var.name_prefix}-emr-ec2"
  assume_role_policy = data.aws_iam_policy_document.ec2_trust.json
  description        = "EMR instance profile role: project buckets only"
}

data "aws_iam_policy_document" "emr_ec2" {
  statement {
    sid     = "ReadInputsAndArtifacts"
    actions = ["s3:GetObject"]
    resources = [
      "${var.bucket_arns["raw"]}/*",
      "${var.bucket_arns["curated"]}/*",
      "${var.bucket_arns["graph"]}/*",
      "${var.bucket_arns["artifacts"]}/*",
    ]
  }

  statement {
    sid     = "WriteJobOutputs"
    actions = ["s3:PutObject", "s3:AbortMultipartUpload"]
    resources = [
      "${var.bucket_arns["curated"]}/*",
      "${var.bucket_arns["graph"]}/*",
      "${var.bucket_arns["reports"]}/*",
    ]
  }

  # EMRFS commits output by copy then delete (the committer removes _temporary/), and a Spark
  # overwrite deletes the old output. Scoped to exactly the prefixes the jobs write; the raw,
  # artifacts and logs buckets get no delete.
  statement {
    sid     = "DeleteJobOutputs"
    actions = ["s3:DeleteObject"]
    resources = [
      "${var.bucket_arns["curated"]}/*",
      "${var.bucket_arns["graph"]}/*",
      "${var.bucket_arns["reports"]}/*",
    ]
  }

  statement {
    sid     = "WriteClusterLogs"
    actions = ["s3:PutObject", "s3:AbortMultipartUpload"]
    resources = [
      "${var.bucket_arns["logs"]}/${var.emr_log_prefix}/*",
    ]
  }

  statement {
    sid     = "ListProjectBuckets"
    actions = ["s3:ListBucket", "s3:GetBucketLocation", "s3:ListBucketMultipartUploads"]
    resources = [
      var.bucket_arns["raw"],
      var.bucket_arns["curated"],
      var.bucket_arns["graph"],
      var.bucket_arns["artifacts"],
      var.bucket_arns["reports"],
      var.bucket_arns["logs"],
    ]
  }
}

resource "aws_iam_role_policy" "emr_ec2" {
  name   = "project-buckets"
  role   = aws_iam_role.emr_ec2.id
  policy = data.aws_iam_policy_document.emr_ec2.json
}

resource "aws_iam_instance_profile" "emr_ec2" {
  name = "${var.name_prefix}-emr-ec2"
  role = aws_iam_role.emr_ec2.name
}

# ---- Step Functions role ---------------------------------------------------------------------

data "aws_iam_policy_document" "sfn_trust" {
  statement {
    effect  = "Allow"
    actions = ["sts:AssumeRole"]

    principals {
      type        = "Service"
      identifiers = ["states.amazonaws.com"]
    }

    condition {
      test     = "StringEquals"
      variable = "aws:SourceAccount"
      values   = [var.account_id]
    }
  }
}

resource "aws_iam_role" "sfn" {
  name               = "${var.name_prefix}-sfn"
  assume_role_policy = data.aws_iam_policy_document.sfn_trust.json
  description        = "Step Functions: submit and watch steps on EMR clusters"
}

data "aws_iam_policy_document" "sfn" {
  statement {
    sid = "EmrSteps"
    actions = [
      "elasticmapreduce:AddJobFlowSteps",
      "elasticmapreduce:DescribeStep",
      "elasticmapreduce:CancelSteps",
      "elasticmapreduce:DescribeCluster",
    ]
    # The cluster ID is not known until the analytics toggle is on, so the scope is "clusters in
    # this account and Region".
    resources = ["arn:aws:elasticmapreduce:${var.region}:${var.account_id}:cluster/*"]
  }

  statement {
    sid       = "EmrSyncEvents"
    actions   = ["events:PutTargets", "events:PutRule", "events:DescribeRule"]
    resources = ["arn:aws:events:${var.region}:${var.account_id}:rule/StepFunctionsGetEventForEMRAddJobFlowStepsRule"]
  }

  statement {
    sid = "ExecutionLogDelivery"
    actions = [
      "logs:CreateLogDelivery",
      "logs:GetLogDelivery",
      "logs:UpdateLogDelivery",
      "logs:DeleteLogDelivery",
      "logs:ListLogDeliveries",
      "logs:PutResourcePolicy",
      "logs:DescribeResourcePolicies",
      "logs:DescribeLogGroups",
    ]
    resources = ["*"] # these log-delivery actions do not support resource-level permissions
  }
}

resource "aws_iam_role_policy" "sfn" {
  name   = "emr-steps"
  role   = aws_iam_role.sfn.id
  policy = data.aws_iam_policy_document.sfn.json
}

# ---- Deployment role (assumed by the human; separate from every runtime role) ---------------

data "aws_iam_policy_document" "deployment_trust" {
  statement {
    effect  = "Allow"
    actions = ["sts:AssumeRole"]

    principals {
      type        = "AWS"
      identifiers = length(var.deployment_trusted_principal_arns) > 0 ? var.deployment_trusted_principal_arns : ["arn:aws:iam::${var.account_id}:root"]
    }
  }
}

resource "aws_iam_role" "deployment" {
  name                 = "${var.name_prefix}-deployment"
  assume_role_policy   = data.aws_iam_policy_document.deployment_trust.json
  max_session_duration = var.deployment_max_session_seconds
  description          = "Deploy images and service revisions. Not used by running services. Does not run Terraform."
}

data "aws_iam_policy_document" "deployment" {
  statement {
    sid       = "EcrAuthToken"
    actions   = ["ecr:GetAuthorizationToken"]
    resources = ["*"]
  }

  statement {
    sid = "EcrPushPull"
    actions = [
      "ecr:BatchCheckLayerAvailability",
      "ecr:BatchGetImage",
      "ecr:CompleteLayerUpload",
      "ecr:DescribeImages",
      "ecr:GetDownloadUrlForLayer",
      "ecr:InitiateLayerUpload",
      "ecr:PutImage",
      "ecr:UploadLayerPart",
    ]
    resources = values(var.ecr_repository_arns)
  }

  statement {
    sid = "EcsDeployRead"
    actions = [
      "ecs:DescribeTaskDefinition",
      "ecs:RegisterTaskDefinition",
      "ecs:ListTaskDefinitions",
    ]
    resources = ["*"] # task-definition actions do not support resource-level permissions
  }

  statement {
    sid = "EcsServiceUpdate"
    actions = [
      "ecs:DescribeServices",
      "ecs:UpdateService",
    ]
    resources = ["arn:aws:ecs:${var.region}:${var.account_id}:service/${var.name_prefix}-*/*"]
  }

  statement {
    sid       = "EcsRunLoaderTask"
    actions   = ["ecs:RunTask", "ecs:DescribeTasks", "ecs:StopTask"]
    resources = ["arn:aws:ecs:${var.region}:${var.account_id}:task/${var.name_prefix}-*/*", "arn:aws:ecs:${var.region}:${var.account_id}:task-definition/${var.name_prefix}-*:*"]
  }

  statement {
    sid       = "PassTaskRoles"
    actions   = ["iam:PassRole"]
    resources = [for r in aws_iam_role.ecs : r.arn]

    condition {
      test     = "StringEquals"
      variable = "iam:PassedToService"
      values   = ["ecs-tasks.amazonaws.com"]
    }
  }

  statement {
    sid     = "RunPipelineStateMachines"
    actions = ["states:StartExecution", "states:DescribeExecution", "states:StopExecution"]
    resources = [
      "arn:aws:states:${var.region}:${var.account_id}:stateMachine:${var.name_prefix}-*",
      "arn:aws:states:${var.region}:${var.account_id}:execution:${var.name_prefix}-*:*",
    ]
  }

  statement {
    sid       = "PublishJobArtifacts"
    actions   = ["s3:PutObject", "s3:GetObject"]
    resources = ["${var.bucket_arns["artifacts"]}/*"]
  }

  statement {
    sid       = "ListJobArtifacts"
    actions   = ["s3:ListBucket"]
    resources = [var.bucket_arns["artifacts"]]
  }

  statement {
    sid       = "ReadDeployLogs"
    actions   = ["logs:FilterLogEvents", "logs:GetLogEvents", "logs:DescribeLogStreams"]
    resources = [local.log_group_arn_pattern, "${local.log_group_arn_pattern}:log-stream:*"]
  }
}

resource "aws_iam_role_policy" "deployment" {
  name   = "deploy"
  role   = aws_iam_role.deployment.id
  policy = data.aws_iam_policy_document.deployment.json
}
