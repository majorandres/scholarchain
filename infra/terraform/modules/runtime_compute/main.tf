# Runtime compute: ECS cluster, Fargate task definitions and services, Cloud Map internal service
# discovery, and the approved ingress: an API Gateway HTTP API with a VPC link to the ingress
# service through Cloud Map. That gives HTTPS on the default execute-api endpoint without a domain
# and without an hourly load balancer. ECR repositories live in the ecr module (always on).
# Everything here is created only when runtime_enabled is true.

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
  # An api service that sets no port gets var.api_port, the same value the network module opens in
  # the security groups and the VPC link rule. The image tag is the service's own, or the one root
  # tag (a Git SHA prefix that scripts/plan.sh sets from the commit).
  services = {
    for k, s in var.services : k => merge(s, {
      port      = s.role == "api" && s.port == null ? var.api_port : s.port
      image_tag = coalesce(s.image_tag, var.image_tag)
    })
  }

  # The api listens on the same port the gateway, the VPC link and the security groups use
  # (services.http.port equals api_port), and trusts the caller header only in gateway mode.
  # A service's own environment wins over these.
  role_environment = {
    for k, s in local.services : k => {
      for ek, ev in {
        SCHOLARCHAIN_SERVICES_AUTH_MODE = "gateway"
        SCHOLARCHAIN_SERVICES_HTTP_PORT = tostring(s.port)
        # Below the API Gateway 30 s integration limit, so a slow query gets its 202 job reference.
        SCHOLARCHAIN_SERVICES_QUERY_SYNC_TIMEOUT_MS = tostring(var.api_query_sync_timeout_ms)
      } : ek => ev if s.role == "api"
    }
  }

  # Per-service container fields that exist only when the service sets them. Each candidate is null
  # when unset, and the filter drops nulls, so no null key reaches the container definition JSON and
  # no conditional has to unify two object types.
  optional_container_fields = {
    for k, s in local.services : k => {
      for fk, fv in {
        command    = s.command
        entryPoint = s.entry_point != null ? s.entry_point : (s.main_class == null ? null : concat(var.java_command, [s.main_class]))
        healthCheck = s.health_check_path == null || s.port == null ? null : {
          # The image is Alpine: busybox wget is there, curl is not.
          command     = ["CMD-SHELL", "wget -q -O /dev/null http://127.0.0.1:${s.port}${s.health_check_path} || exit 1"]
          interval    = 30
          timeout     = 5
          retries     = 3
          startPeriod = var.health_check_start_period_seconds
        }
      } : fk => fv if fv != null
    }
  }

  running_services = { for k, s in local.services : k => s if s.is_service }
  ingress_services = { for k, s in local.services : k => s if s.is_service && s.ingress && s.port != null }
  scaled_services  = { for k, s in local.running_services : k => s if s.max_count > 0 }
  queue_scaled     = { for k, s in local.scaled_services : k => s if s.scale_queue != null }
  cpu_scaled       = { for k, s in local.scaled_services : k => s if s.scale_queue == null }
}

resource "aws_ecs_cluster" "this" {
  name = "${var.name_prefix}-cluster"

  setting {
    name  = "containerInsights"
    value = "disabled" # enabling it adds CloudWatch cost
  }
}

resource "aws_ecs_task_definition" "this" {
  for_each = local.services

  family                   = "${var.name_prefix}-${each.key}"
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"
  cpu                      = each.value.cpu
  memory                   = each.value.memory
  execution_role_arn       = var.execution_role_arn
  task_role_arn            = var.task_role_arns[each.value.role]

  runtime_platform {
    operating_system_family = "LINUX"
    cpu_architecture        = var.cpu_architecture
  }

  # Keep replaced revisions ACTIVE: scripts/rollback.sh points a service back at an earlier revision,
  # and ECS refuses an INACTIVE one. (Revisions cost nothing.)
  skip_destroy = true

  container_definitions = jsonencode([
    merge(
      {
        name      = each.key
        image     = "${var.ecr_repository_urls[coalesce(each.value.repository, each.value.role)]}:${each.value.image_tag}"
        essential = true
        portMappings = each.value.port == null ? [] : [{
          containerPort = each.value.port
          protocol      = "tcp"
        }]
        environment = [for k, v in merge(var.common_environment, local.role_environment[each.key], each.value.environment) : { name = k, value = v }]
        # Secret values are injected by the execution role at task start (ECS "secrets"). The
        # application reads ANTHROPIC_API_KEY and VOYAGE_API_KEY from its environment and never
        # calls Secrets Manager, so the task roles hold no GetSecretValue.
        secrets = [for env_name, secret_name in each.value.secrets : {
          name      = env_name
          valueFrom = var.secret_arns[secret_name]
        }]
        # The services write JSON lines to stdout; awslogs ships them to the role's log group.
        logConfiguration = {
          logDriver = "awslogs"
          options = {
            "awslogs-group"         = "${var.log_group_prefix}/${each.value.role}"
            "awslogs-region"        = var.region
            "awslogs-stream-prefix" = each.key
          }
        }
      },
      local.optional_container_fields[each.key],
    )
  ])

  # No ignore_changes: the task definition is a Terraform resource. A new image tag or a changed
  # environment is a new revision named in the signed plan (deploy path (a), see the README).
}

# ---- Internal service discovery --------------------------------------------------------------

resource "aws_service_discovery_private_dns_namespace" "this" {
  name        = "${var.name_prefix}.internal"
  description = "Internal service discovery"
  vpc         = var.vpc_id
}

resource "aws_service_discovery_service" "this" {
  for_each = local.ingress_services

  name = each.key

  dns_config {
    namespace_id   = aws_service_discovery_private_dns_namespace.this.id
    routing_policy = "MULTIVALUE"

    dns_records {
      ttl  = 10
      type = "SRV"
    }
  }

  health_check_custom_config {}

  # The provider shows a perpetual replace diff on the deprecated custom health check; a replacement would delete a Cloud Map service with a registered task.
  lifecycle {
    ignore_changes = [health_check_custom_config]
  }
}

resource "aws_ecs_service" "this" {
  for_each = local.running_services

  name            = each.key
  cluster         = aws_ecs_cluster.this.id
  task_definition = aws_ecs_task_definition.this[each.key].arn
  desired_count   = each.value.desired_count
  launch_type     = "FARGATE"

  deployment_minimum_healthy_percent = 100
  deployment_maximum_percent         = 200

  deployment_circuit_breaker {
    enable   = true
    rollback = true
  }

  network_configuration {
    subnets          = var.app_subnet_ids
    security_groups  = [var.security_group_ids[each.value.role]]
    assign_public_ip = false
  }

  dynamic "service_registries" {
    for_each = contains(keys(local.ingress_services), each.key) ? [1] : []

    content {
      registry_arn   = aws_service_discovery_service.this[each.key].arn
      container_name = each.key
      container_port = each.value.port
    }
  }

  lifecycle {
    # Terraform sets the task definition and the initial count. Autoscaling moves the count
    # afterwards, so only the count is ignored. scripts/rollback.sh moves the task definition
    # outside Terraform; the next plan then shows that drift for the human to reconcile.
    ignore_changes = [desired_count]
  }
}

# ---- Autoscaling with hard maximums ----------------------------------------------------------

resource "aws_appautoscaling_target" "this" {
  for_each = local.scaled_services

  service_namespace  = "ecs"
  scalable_dimension = "ecs:service:DesiredCount"
  resource_id        = "service/${aws_ecs_cluster.this.name}/${aws_ecs_service.this[each.key].name}"
  min_capacity       = each.value.min_count
  max_capacity       = each.value.max_count
}

resource "aws_appautoscaling_policy" "cpu" {
  for_each = local.cpu_scaled

  name               = "${var.name_prefix}-${each.key}-cpu"
  policy_type        = "TargetTrackingScaling"
  service_namespace  = aws_appautoscaling_target.this[each.key].service_namespace
  scalable_dimension = aws_appautoscaling_target.this[each.key].scalable_dimension
  resource_id        = aws_appautoscaling_target.this[each.key].resource_id

  target_tracking_scaling_policy_configuration {
    target_value       = var.cpu_scaling_target_percent
    scale_in_cooldown  = var.cpu_scale_in_cooldown_seconds
    scale_out_cooldown = var.cpu_scale_out_cooldown_seconds

    predefined_metric_specification {
      predefined_metric_type = "ECSServiceAverageCPUUtilization"
    }
  }
}

# SQS-driven worker scaling: target tracking on the queue's total ApproximateNumberOfMessagesVisible
# (an Average over the whole queue, not a per-task figure). While that total stays above the target,
# the service keeps scaling out, so any backlog above the target drives the worker to max_count,
# the hard cost cap. It scales back in once the total falls below the target (after the cooldown).
resource "aws_appautoscaling_policy" "queue" {
  for_each = local.queue_scaled

  name               = "${var.name_prefix}-${each.key}-queue"
  policy_type        = "TargetTrackingScaling"
  service_namespace  = aws_appautoscaling_target.this[each.key].service_namespace
  scalable_dimension = aws_appautoscaling_target.this[each.key].scalable_dimension
  resource_id        = aws_appautoscaling_target.this[each.key].resource_id

  target_tracking_scaling_policy_configuration {
    target_value       = var.queue_scaling_target_messages
    scale_in_cooldown  = var.queue_scale_in_cooldown_seconds
    scale_out_cooldown = var.queue_scale_out_cooldown_seconds

    customized_metric_specification {
      namespace   = "AWS/SQS"
      metric_name = "ApproximateNumberOfMessagesVisible"
      statistic   = "Average"

      dimensions {
        name  = "QueueName"
        value = var.queue_names[each.value.scale_queue]
      }
    }
  }
}

# ---- Ingress: API Gateway HTTP API + VPC link + Cloud Map ------------------------------------

resource "aws_cloudwatch_log_group" "apigw" {
  name              = "${var.log_group_prefix}/apigw"
  retention_in_days = var.log_retention_days
}

resource "aws_apigatewayv2_api" "this" {
  name          = "${var.name_prefix}-api"
  protocol_type = "HTTP"
  description   = "ScholarChain ingress (HTTPS on the default endpoint)"
}

resource "aws_apigatewayv2_vpc_link" "this" {
  name               = "${var.name_prefix}-vpclink"
  subnet_ids         = var.app_subnet_ids
  security_group_ids = [var.security_group_ids["vpclink"]]
}

resource "aws_apigatewayv2_integration" "ingress" {
  api_id             = aws_apigatewayv2_api.this.id
  integration_type   = "HTTP_PROXY"
  integration_method = "ANY"
  connection_type    = "VPC_LINK"
  connection_id      = aws_apigatewayv2_vpc_link.this.id
  integration_uri    = aws_service_discovery_service.this[var.ingress_service].arn

  # The service trusts x-scholarchain-caller only in gateway mode (services.auth.mode). Overwrite
  # the header with the authenticated IAM identity, so a client cannot choose its own caller (the
  # idempotency scope). With an assumed role, userArn includes the session name.
  request_parameters = {
    "overwrite:header.x-scholarchain-caller" = "$context.identity.userArn"
  }

  lifecycle {
    # The VPC link and the api security group rules use var.api_port. An ingress service on another
    # port would be unreachable (503), so refuse it at plan time.
    precondition {
      condition     = local.ingress_services[var.ingress_service].port == var.api_port
      error_message = "The ingress service port must equal api_port, the port the network module opens for the VPC link. Set api_port at the root instead of a different service port."
    }
  }
}

resource "aws_apigatewayv2_route" "default" {
  api_id             = aws_apigatewayv2_api.this.id
  route_key          = "$default"
  target             = "integrations/${aws_apigatewayv2_integration.ingress.id}"
  authorization_type = var.route_authorization
}

resource "aws_apigatewayv2_stage" "default" {
  api_id      = aws_apigatewayv2_api.this.id
  name        = "$default"
  auto_deploy = true

  default_route_settings {
    throttling_rate_limit  = var.throttle_rate_limit
    throttling_burst_limit = var.throttle_burst_limit
  }

  access_log_settings {
    destination_arn = aws_cloudwatch_log_group.apigw.arn
    format = jsonencode({
      requestId      = "$context.requestId"
      routeKey       = "$context.routeKey"
      status         = "$context.status"
      responseLength = "$context.responseLength"
      latency        = "$context.responseLatency"
      integrationErr = "$context.integrationErrorMessage"
    })
  }
}
