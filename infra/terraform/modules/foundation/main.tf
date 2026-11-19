# Foundation: the required tag set, the name prefix, and the validation of both.
# It creates no resources. Provider versions are pinned in every root and module (versions in
# required_providers) and recorded in each root's .terraform.lock.hcl.

terraform {
  required_version = ">= 1.11.0, < 2.0.0"
}

locals {
  tags = {
    course      = var.course
    project     = var.project
    environment = var.environment
    owner       = var.owner
    expiration  = var.expiration_date
  }

  name_prefix = "${var.project}-${var.environment}"
}
