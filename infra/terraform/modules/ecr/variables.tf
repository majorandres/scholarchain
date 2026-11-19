variable "name_prefix" {
  description = "Repository namespace prefix."
  type        = string
}

variable "repositories" {
  description = "Repository short names, one per runtime image."
  type        = set(string)
  default     = ["api", "worker", "loader"]
}

variable "keep_images" {
  description = "Number of newest images to keep per repository."
  type        = number
  default     = 20
}

variable "cleanup_mode" {
  description = "Course cleanup mode: allow deletion of repositories that still hold images."
  type        = bool
  default     = false
}
