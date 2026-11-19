variable "name_prefix" {
  description = "Resource name prefix."
  type        = string
}

variable "budget_email" {
  description = "Email that receives budget alerts. Supplied only through TF_VAR_budget_email in the human's shell. No default, never written to a file."
  type        = string
  sensitive   = true

  validation {
    condition     = can(regex("^[^@\\s]+@[^@\\s]+$", var.budget_email))
    error_message = "budget_email must be an email address (set TF_VAR_budget_email)."
  }
}

variable "budget_limit_usd" {
  description = "Monthly budget in USD (the course ceiling, decision T2)."
  type        = number
  default     = 25
}

variable "actual_alert_usd" {
  description = "Actual-cost alert thresholds in USD."
  type        = list(number)
  default     = [10, 20, 25]
}

variable "forecast_alert_usd" {
  description = "Forecast-cost alert thresholds in USD."
  type        = list(number)
  default     = [25]
}

variable "log_bucket_name" {
  description = "Log bucket that receives the CloudTrail logs. Its bucket policy must allow the trail (data_lake module, same trail name)."
  type        = string
}

variable "cloudtrail_trail_name" {
  description = "Trail name. Must equal the data_lake module's cloudtrail_trail_name."
  type        = string
}
