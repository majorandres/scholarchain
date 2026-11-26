# ScholarChain course environment (us-east-1), decision T2 to T12.
#
# Always on (billed by use, or close to zero): foundation, network (VPC, subnets, gateway endpoints,
# security groups), data lake buckets, DynamoDB on-demand tables, the S3 Vectors bucket and
# indexes, ECR, SQS, Step Functions, log groups, dashboard and alarms, IAM, Secrets Manager
# containers, the budget, and the CloudTrail trail.
#
# Hourly resources, each behind a toggle (both false by default):
#   analytics_enabled -> EMR cluster
#   runtime_enabled   -> Neptune, ECS services, API Gateway ingress
#   NAT gateway exists only while either toggle is on.

provider "aws" {
  region = var.region

  default_tags {
    tags = {
      course      = var.course
      project     = var.project
      environment = var.environment
      owner       = var.owner
      expiration  = var.expiration_date
    }
  }
}

data "aws_caller_identity" "current" {}

data "aws_availability_zones" "available" {
  state = "available"
}

locals {
  account_id       = data.aws_caller_identity.current.account_id
  azs              = slice(data.aws_availability_zones.available.names, 0, 2)
  nat_enabled      = var.analytics_enabled || var.runtime_enabled
  log_group_prefix = "/${module.foundation.name_prefix}"
  trail_name       = "${module.foundation.name_prefix}-management"
  emr_log_prefix   = "emr"

  # All seven buckets by purpose, from the two data_lake instances.
  bucket_names = merge(module.data_lake.bucket_names, module.data_lake_evidence.bucket_names)
  bucket_arns  = merge(module.data_lake.bucket_arns, module.data_lake_evidence.bucket_arns)
}

module "foundation" {
  source = "../../modules/foundation"

  project         = var.project
  course          = var.course
  environment     = var.environment
  owner           = var.owner
  expiration_date = var.expiration_date
}

module "network" {
  source = "../../modules/network"

  name_prefix         = module.foundation.name_prefix
  region              = var.region
  azs                 = local.azs
  nat_enabled         = local.nat_enabled
  interface_endpoints = var.interface_endpoints
  api_port            = var.api_port
  neptune_port        = var.neptune_port
}

# Regenerable buckets: cleanup.sh removes them with the rest of the stack.
module "data_lake" {
  source = "../../modules/data_lake"

  name_prefix   = module.foundation.name_prefix
  bucket_suffix = local.account_id
  region        = var.region
  account_id    = local.account_id
  purposes      = ["raw", "curated", "graph", "rag", "artifacts"]
  cleanup_mode  = var.cleanup_mode
}

# Evidence buckets (reports, and logs with the CloudTrail trail's objects). A separate module
# instance so cleanup.sh can destroy everything else and keep this one, with its contents, in state.
# Only the archive-gated flag makes these force-deletable.
module "data_lake_evidence" {
  source = "../../modules/data_lake"

  name_prefix           = module.foundation.name_prefix
  bucket_suffix         = local.account_id
  region                = var.region
  account_id            = local.account_id
  purposes              = ["logs", "reports"]
  cleanup_mode          = var.cleanup_mode && var.cleanup_delete_evidence_buckets
  cloudtrail_trail_name = local.trail_name
}

module "dynamodb" {
  source = "../../modules/dynamodb"

  name_prefix         = module.foundation.name_prefix
  deletion_protection = var.deletion_protection
}

module "s3_vectors" {
  source = "../../modules/s3_vectors"

  name_prefix   = module.foundation.name_prefix
  bucket_suffix = local.account_id
  dimension     = var.vector_dimension
  cleanup_mode  = var.cleanup_mode
}

module "messaging" {
  source = "../../modules/messaging"

  name_prefix = module.foundation.name_prefix
}

module "ecr" {
  source = "../../modules/ecr"

  name_prefix  = module.foundation.name_prefix
  cleanup_mode = var.cleanup_mode
}

module "iam" {
  source = "../../modules/iam"

  name_prefix                       = module.foundation.name_prefix
  region                            = var.region
  account_id                        = local.account_id
  bucket_arns                       = local.bucket_arns
  table_arns                        = module.dynamodb.table_arns
  vector_index_arns                 = module.s3_vectors.index_arns
  queue_arns                        = module.messaging.queue_arns
  ecr_repository_arns               = module.ecr.repository_arns
  emr_log_prefix                    = local.emr_log_prefix
  log_group_prefix                  = local.log_group_prefix
  cleanup_mode                      = var.cleanup_mode
  deployment_trusted_principal_arns = var.deployment_trusted_principal_arns
}

module "observability" {
  source = "../../modules/observability"

  name_prefix                = module.foundation.name_prefix
  region                     = var.region
  log_group_prefix           = local.log_group_prefix
  dlq_names                  = module.messaging.dlq_names
  api_service_name           = "api"
  ecs_cluster_name           = "${module.foundation.name_prefix}-cluster"
  neptune_cluster_identifier = "${module.foundation.name_prefix}-graph"

  cpu_alarm_threshold_percent  = var.cpu_alarm_threshold_percent
  cpu_alarm_period_seconds     = var.cpu_alarm_period_seconds
  cpu_alarm_evaluation_periods = var.cpu_alarm_evaluation_periods
  dlq_alarm_threshold_messages = var.dlq_alarm_threshold_messages
  dlq_alarm_period_seconds     = var.dlq_alarm_period_seconds
  dlq_alarm_evaluation_periods = var.dlq_alarm_evaluation_periods
}

module "workflow" {
  source = "../../modules/workflow"

  name_prefix   = module.foundation.name_prefix
  sfn_role_arn  = module.iam.sfn_role_arn
  log_group_arn = module.observability.sfn_log_group_arn
}

module "budget_audit" {
  source = "../../modules/budget_audit"

  name_prefix           = module.foundation.name_prefix
  budget_email          = var.budget_email
  budget_limit_usd      = var.budget_limit_usd
  log_bucket_name       = local.bucket_names["logs"]
  cloudtrail_trail_name = local.trail_name

  # The trail needs the bucket policy that lets it write.
  depends_on = [module.data_lake_evidence]
}

# ---- analytics_enabled: EMR ------------------------------------------------------------------

module "emr" {
  count  = var.analytics_enabled ? 1 : 0
  source = "../../modules/emr"

  name_prefix               = module.foundation.name_prefix
  subnet_id                 = module.network.app_subnet_ids[0]
  master_security_group_id  = module.network.security_group_ids["emr_master"]
  core_security_group_id    = module.network.security_group_ids["emr_core"]
  service_security_group_id = module.network.security_group_ids["emr_service"]
  service_role_arn          = module.iam.emr_service_role_arn
  instance_profile_arn      = module.iam.emr_instance_profile_arn
  log_bucket_name           = local.bucket_names["logs"]
  log_prefix                = local.emr_log_prefix
  master_instance_type      = var.master_instance_type

  # Decision D3: with emr_core_nodes set, the cluster starts with N core nodes and the managed-scaling
  # policy is pinned (min = max = N, maximum core = N, maximum on demand = N), so no task node is
  # ever added. Null keeps the default: 2 core nodes, scaling 2..4.
  core_instance_count       = var.emr_core_nodes == null ? 2 : var.emr_core_nodes
  managed_scaling_min_units = var.emr_core_nodes == null ? 2 : var.emr_core_nodes
  managed_scaling_max_units = var.emr_core_nodes == null ? 4 : var.emr_core_nodes
}

# ---- runtime_enabled: Neptune, ECS, ingress --------------------------------------------------

module "neptune" {
  count  = var.runtime_enabled ? 1 : 0
  source = "../../modules/neptune"

  name_prefix         = module.foundation.name_prefix
  region              = var.region
  account_id          = local.account_id
  subnet_ids          = module.network.data_subnet_ids
  security_group_id   = module.network.security_group_ids["neptune"]
  graph_bucket_arn    = module.data_lake.bucket_arns["graph"]
  reader_role_names   = toset([module.iam.ecs_task_role_names["api"]])
  loader_role_names   = toset([module.iam.ecs_task_role_names["loader"]])
  capacity_mode       = var.neptune_capacity_mode
  instance_class      = var.neptune_instance_class
  deletion_protection = var.deletion_protection
  port                = var.neptune_port
}

locals {
  common_environment = merge(
    {
      # Phase 7 names. Every key that modules/core scholarchain.conf (lines 9-30) leaves without a
      # default is set here: region, the seven buckets, the vector bucket, the table prefix
      # (tables are "<name_prefix>-<logical name>", see modules/dynamodb), and (below, when the
      # runtime is enabled) the Neptune endpoint and bulk-load role ARN.
      SCHOLARCHAIN_AWS_REGION       = var.region
      SCHOLARCHAIN_VECTOR_BUCKET    = module.s3_vectors.vector_bucket_name
      SCHOLARCHAIN_TABLE_PREFIX     = module.foundation.name_prefix
      SCHOLARCHAIN_BUCKET_RAW       = module.data_lake.bucket_names["raw"]
      SCHOLARCHAIN_BUCKET_CURATED   = module.data_lake.bucket_names["curated"]
      SCHOLARCHAIN_BUCKET_GRAPH     = module.data_lake.bucket_names["graph"]
      SCHOLARCHAIN_BUCKET_RAG       = module.data_lake.bucket_names["rag"]
      SCHOLARCHAIN_BUCKET_ARTIFACTS = local.bucket_names["artifacts"]
      SCHOLARCHAIN_BUCKET_LOGS      = local.bucket_names["logs"]
      SCHOLARCHAIN_BUCKET_REPORTS   = local.bucket_names["reports"]
    },
    {
      # Phase 13 (G13). The dimension is the one the S3 Vectors indexes were created with, so the
      # application's preflight cannot disagree with Terraform. The secret IDs name the containers
      # (ARNs, no values); the application requires them (llm.anthropicSecretId and
      # embedding.voyageSecretId) but reads the key values from ANTHROPIC_API_KEY and
      # VOYAGE_API_KEY, which ECS injects.
      SCHOLARCHAIN_EMBEDDING_DIMENSION = tostring(var.vector_dimension)
      SCHOLARCHAIN_ANTHROPIC_SECRET_ID = module.iam.secret_arns[var.anthropic_secret_name]
      SCHOLARCHAIN_VOYAGE_SECRET_ID    = module.iam.secret_arns[var.voyage_secret_name]
    },
    var.synthesis_model_id == null ? {} : { SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID = var.synthesis_model_id },
    var.embedding_model_id == null ? {} : { SCHOLARCHAIN_EMBEDDING_MODEL_ID = var.embedding_model_id },
    { for k, url in module.messaging.queue_urls : "SCHOLARCHAIN_QUEUE_URL_${upper(replace(k, "-", "_"))}" => url },
    var.runtime_enabled ? {
      SCHOLARCHAIN_NEPTUNE_ENDPOINT      = module.neptune[0].cluster_endpoint
      SCHOLARCHAIN_NEPTUNE_PORT          = tostring(module.neptune[0].port)
      SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN = module.neptune[0].bulk_load_role_arn
    } : {}
  )
}

module "runtime_compute" {
  count  = var.runtime_enabled ? 1 : 0
  source = "../../modules/runtime_compute"

  name_prefix         = module.foundation.name_prefix
  region              = var.region
  vpc_id              = module.network.vpc_id
  app_subnet_ids      = module.network.app_subnet_ids
  security_group_ids  = module.network.security_group_ids
  ecr_repository_urls = module.ecr.repository_urls
  execution_role_arn  = module.iam.ecs_execution_role_arn
  task_role_arns      = module.iam.ecs_task_role_arns
  secret_arns         = module.iam.secret_arns
  log_group_prefix    = local.log_group_prefix
  common_environment  = local.common_environment
  queue_names         = module.messaging.queue_names
  services            = var.services
  api_port            = var.api_port
  image_tag           = var.image_tag

  api_query_sync_timeout_ms = var.api_query_sync_timeout_ms

  cpu_scaling_target_percent       = var.cpu_scaling_target_percent
  cpu_scale_in_cooldown_seconds    = var.cpu_scale_in_cooldown_seconds
  cpu_scale_out_cooldown_seconds   = var.cpu_scale_out_cooldown_seconds
  queue_scaling_target_messages    = var.queue_scaling_target_messages
  queue_scale_in_cooldown_seconds  = var.queue_scale_in_cooldown_seconds
  queue_scale_out_cooldown_seconds = var.queue_scale_out_cooldown_seconds

  depends_on = [module.observability]
}
