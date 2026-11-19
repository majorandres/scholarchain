variable "name_prefix" {
  description = "Resource name prefix."
  type        = string
}

variable "bucket_suffix" {
  description = "Suffix for a unique vector bucket name, normally the account ID (supplied by the root)."
  type        = string
}

variable "dimension" {
  description = "Embedding dimension of every index. 1024 matches voyage-4-lite (decision T9)."
  type        = number
  default     = 1024

  validation {
    condition     = var.dimension >= 1 && var.dimension <= 4096
    error_message = "dimension must be between 1 and 4096."
  }
}

variable "distance_metric" {
  description = "Distance metric of every index."
  type        = string
  default     = "cosine"

  validation {
    condition     = contains(["cosine", "euclidean"], var.distance_metric)
    error_message = "distance_metric must be cosine or euclidean."
  }
}

variable "index_names" {
  description = "Index names (the five of the spec's S3 Vectors design, each -v1)."
  type        = set(string)
  default = [
    "researcher-profile-v1",
    "collaboration-community-v1",
    "paper-abstract-v1",
    "collaboration-path-v1",
    "topic-institution-summary-v1",
  ]
}

variable "non_filterable_metadata_keys" {
  description = "Metadata keys that are stored but not filterable: the S3 text pointer and the content hash."
  type        = set(string)
  default     = ["textS3Uri", "textHash"]
}

variable "cleanup_mode" {
  description = "Course cleanup mode: allow Terraform to delete a non-empty vector bucket."
  type        = bool
  default     = false
}
