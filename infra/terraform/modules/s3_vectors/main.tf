# S3 Vectors: one vector bucket and one index per spec index. Encryption uses the service default
# (SSE-S3, approved choice T5). There is no public access mode for vector buckets: access is by
# IAM identity policy scoped to these index ARNs (see the iam module), so no resource policy is
# attached.

terraform {
  required_version = ">= 1.11.0, < 2.0.0"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.73"
    }
  }
}

resource "aws_s3vectors_vector_bucket" "this" {
  vector_bucket_name = "${var.name_prefix}-${var.bucket_suffix}-vectors"
  force_destroy      = var.cleanup_mode

  encryption_configuration {
    sse_type = "AES256"
  }
}

resource "aws_s3vectors_index" "this" {
  for_each = var.index_names

  vector_bucket_name = aws_s3vectors_vector_bucket.this.vector_bucket_name
  index_name         = each.value
  data_type          = "float32"
  dimension          = var.dimension
  distance_metric    = var.distance_metric

  encryption_configuration {
    sse_type = "AES256"
  }

  metadata_configuration {
    non_filterable_metadata_keys = var.non_filterable_metadata_keys
  }
}
