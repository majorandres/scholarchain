# Observability: log groups (always on, free until used), one dashboard, and a small set of alarms
# (at most 4 with the default queues: inside the CloudWatch free tier of 10 alarms).
# The dashboard uses SEARCH expressions so it does not depend on resources that exist only while a
# toggle is on (EMR cluster IDs, API IDs). Alarms have no notification target: the human reads
# them in the console, so no email address is needed in Terraform.

terraform {
  required_version = ">= 1.11.0, < 2.0.0"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.73"
    }
  }
}

resource "aws_cloudwatch_log_group" "service" {
  for_each = var.log_services

  name              = "${var.log_group_prefix}/${each.value}"
  retention_in_days = var.log_retention_days
}

resource "aws_cloudwatch_log_group" "sfn" {
  name              = "${var.log_group_prefix}/sfn/pipeline"
  retention_in_days = var.log_retention_days
}

resource "aws_cloudwatch_metric_alarm" "dlq_not_empty" {
  for_each = var.dlq_names

  alarm_name          = "${var.name_prefix}-${each.key}-dlq-not-empty"
  alarm_description   = "A message reached the dead-letter queue of ${each.key}."
  namespace           = "AWS/SQS"
  metric_name         = "ApproximateNumberOfMessagesVisible"
  dimensions          = { QueueName = each.value }
  statistic           = "Maximum"
  period              = var.dlq_alarm_period_seconds
  evaluation_periods  = var.dlq_alarm_evaluation_periods
  threshold           = var.dlq_alarm_threshold_messages
  comparison_operator = "GreaterThanThreshold"
  treat_missing_data  = "notBreaching"
}

resource "aws_cloudwatch_metric_alarm" "api_cpu" {
  alarm_name          = "${var.name_prefix}-api-cpu-high"
  alarm_description   = "api service CPU above ${var.cpu_alarm_threshold_percent} percent."
  namespace           = "AWS/ECS"
  metric_name         = "CPUUtilization"
  dimensions          = { ClusterName = var.ecs_cluster_name, ServiceName = var.api_service_name }
  statistic           = "Average"
  period              = var.cpu_alarm_period_seconds
  evaluation_periods  = var.cpu_alarm_evaluation_periods
  threshold           = var.cpu_alarm_threshold_percent
  comparison_operator = "GreaterThanThreshold"
  treat_missing_data  = "notBreaching"
}

resource "aws_cloudwatch_metric_alarm" "neptune_cpu" {
  alarm_name          = "${var.name_prefix}-neptune-cpu-high"
  alarm_description   = "Neptune CPU above ${var.cpu_alarm_threshold_percent} percent."
  namespace           = "AWS/Neptune"
  metric_name         = "CPUUtilization"
  dimensions          = { DBClusterIdentifier = var.neptune_cluster_identifier }
  statistic           = "Average"
  period              = var.cpu_alarm_period_seconds
  evaluation_periods  = var.cpu_alarm_evaluation_periods
  threshold           = var.cpu_alarm_threshold_percent
  comparison_operator = "GreaterThanThreshold"
  treat_missing_data  = "notBreaching"
}

locals {
  widgets = [
    { title = "EMR: idle and running apps", expr = "SEARCH('{AWS/ElasticMapReduce,JobFlowId} MetricName=\"IsIdle\" OR MetricName=\"AppsRunning\"', 'Maximum', 300)" },
    { title = "ECS: CPU and memory", expr = "SEARCH('{AWS/ECS,ClusterName,ServiceName} ClusterName=\"${var.ecs_cluster_name}\" MetricName=\"CPUUtilization\" OR MetricName=\"MemoryUtilization\"', 'Average', 300)" },
    { title = "SQS: queue depth and age", expr = "SEARCH('{AWS/SQS,QueueName} QueueName=\"${var.name_prefix}-*\" MetricName=\"ApproximateNumberOfMessagesVisible\" OR MetricName=\"ApproximateAgeOfOldestMessage\"', 'Maximum', 300)" },
    { title = "Neptune: CPU and latency", expr = "SEARCH('{AWS/Neptune,DBClusterIdentifier} DBClusterIdentifier=\"${var.neptune_cluster_identifier}\" MetricName=\"CPUUtilization\" OR MetricName=\"MainRequestQueuePendingRequests\"', 'Average', 300)" },
    { title = "DynamoDB: throttles and system errors", expr = "SEARCH('{AWS/DynamoDB,TableName} TableName=\"${var.name_prefix}-*\" MetricName=\"ThrottledRequests\" OR MetricName=\"SystemErrors\"', 'Sum', 300)" },
    { title = "API Gateway: latency and 5xx", expr = "SEARCH('{AWS/ApiGateway,ApiId} MetricName=\"Latency\" OR MetricName=\"5xx\"', 'Average', 300)" },
    { title = "Application: LLM usage, vector client, errors", expr = "SEARCH('Namespace=\"${var.custom_metric_namespace}\" (${join(" OR ", [for m in var.custom_metric_names : "MetricName=\"${m}\""])})', 'Sum', 300)" },
  ]
}

resource "aws_cloudwatch_dashboard" "this" {
  dashboard_name = "${var.name_prefix}-overview"

  dashboard_body = jsonencode({
    widgets = [
      for i, w in local.widgets : {
        type   = "metric"
        x      = (i % 2) * 12
        y      = floor(i / 2) * 6
        width  = 12
        height = 6
        properties = {
          title   = w.title
          region  = var.region
          view    = "timeSeries"
          stacked = false
          period  = 300
          metrics = [[{ expression = w.expr, id = "e${i}", label = "" }]]
        }
      }
    ]
  })
}
