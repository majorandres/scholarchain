variable "project" {
  description = "Project tag value and name prefix part."
  type        = string
  default     = "scholarchain"

  validation {
    condition     = can(regex("^[a-z][a-z0-9-]{1,20}$", var.project))
    error_message = "project must be lowercase letters, digits and hyphens (2 to 21 characters)."
  }
}

variable "course" {
  description = "Course tag value."
  type        = string
  default     = "cs441"
}

variable "environment" {
  description = "Environment tag value and name prefix part."
  type        = string

  validation {
    condition     = can(regex("^[a-z][a-z0-9-]{1,15}$", var.environment))
    error_message = "environment must be lowercase letters, digits and hyphens (2 to 16 characters)."
  }
}

variable "owner" {
  description = "Owner tag value. A role name, never a person's name or email."
  type        = string

  validation {
    condition     = !can(regex("@", var.owner)) && length(var.owner) > 0
    error_message = "owner must be a non-empty role name, not an email address."
  }
}

variable "expiration_date" {
  description = "Expiration tag value, YYYY-MM-DD."
  type        = string

  validation {
    condition     = can(regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$", var.expiration_date))
    error_message = "expiration_date must look like YYYY-MM-DD."
  }
}
