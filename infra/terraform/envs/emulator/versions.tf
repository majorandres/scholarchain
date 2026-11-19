terraform {
  required_version = ">= 1.11.0, < 2.0.0"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.73"
    }
  }

  # Local state on purpose: nothing about the emulator belongs in the real state bucket.
  backend "local" {
    path = "terraform.tfstate"
  }
}
