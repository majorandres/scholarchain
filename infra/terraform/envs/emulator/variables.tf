variable "region" {
  description = "Region the emulator pretends to be."
  type        = string
  default     = "us-east-1"
}

variable "emulator_endpoint" {
  description = "AWS Emulator endpoint: a fixed local address. Use 127.0.0.1, not localhost (S3 needs path-style requests)."
  type        = string
  default     = "https://127.0.0.1:9297"

  validation {
    condition     = can(regex("^https://127\\.0\\.0\\.1:[0-9]+/?$", var.emulator_endpoint))
    error_message = "emulator_endpoint must be an https://127.0.0.1:PORT address."
  }
}

variable "emulator_account_id" {
  description = "The only account this root may talk to: the emulator's default account. The AWS provider refuses any other account, so a misconfigured endpoint can never reach a real one."
  type        = string
  default     = "000000000000"
}

variable "project" {
  type    = string
  default = "scholarchain"
}

variable "course" {
  type    = string
  default = "cs441"
}

variable "environment" {
  description = "Environment name used in resource names and tags."
  type        = string
  default     = "emulator"
}

variable "owner" {
  description = "Owner tag value: a role name, never a person's name or email."
  type        = string
  default     = "course-infra-owner"
}

variable "expiration_date" {
  description = "Expiration tag value, YYYY-MM-DD."
  type        = string
}
