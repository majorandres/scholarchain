terraform {
  required_version = ">= 1.11.0, < 2.0.0"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.73"
    }
  }

  # Remote state in the bootstrap bucket, with native S3 locking (no DynamoDB lock table).
  # The bucket name carries the account ID, so it is NOT written here. Supply it at init:
  #   terraform init -backend-config="bucket=<state_bucket_name output of bootstrap>"
  backend "s3" {
    key          = "envs/course/terraform.tfstate"
    region       = "us-east-1"
    encrypt      = true
    use_lockfile = true
  }
}
