variable "region" {
  description = "AWS Region for the state bucket."
  type        = string
  default     = "us-east-1"
}

variable "project" {
  description = "Project tag value."
  type        = string
  default     = "scholarchain"
}

variable "course" {
  description = "Course tag value."
  type        = string
  default     = "cs441"
}

variable "environment" {
  description = "Environment tag value."
  type        = string
  default     = "course"
}

variable "owner" {
  description = "Owner tag value. A role name, never a person's name or email."
  type        = string
  default     = "course-infra-owner"

  validation {
    condition     = !can(regex("@", var.owner))
    error_message = "owner must be a role name, not an email address."
  }
}

variable "expiration_date" {
  description = "Expiration tag value (YYYY-MM-DD): the date after which the resource should be gone."
  type        = string

  validation {
    condition     = can(regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$", var.expiration_date))
    error_message = "expiration_date must look like YYYY-MM-DD."
  }
}

variable "state_noncurrent_retention_days" {
  description = "Days to keep noncurrent (older) versions of state objects."
  type        = number
  default     = 90
}
