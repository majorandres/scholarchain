# Non-secret values only. The budget email is NEVER set here: export TF_VAR_budget_email.
region          = "us-east-1"
project         = "scholarchain"
course          = "cs441"
environment     = "course"
owner           = "course-infra-owner"
expiration_date = "2026-12-31"

# Both toggles stay false in this file. Turn one on for a run window with -var on the command line
# (see infra/terraform/README.md), then off again.
analytics_enabled   = false
runtime_enabled     = false
cleanup_mode        = false
deletion_protection = false
