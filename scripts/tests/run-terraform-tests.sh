#!/usr/bin/env bash
# run-terraform-tests.sh: runs the offline `terraform test` suites (mock AWS provider, plan only; no AWS call,
# no credentials). Called by scripts/check.sh gate 3, and runnable by hand.
#   modules/emr  scaling_mode.tftest.hcl   the module's fixed-size and default shapes
#   envs/course  emr_wiring.tftest.hcl     the root's `managed_scaling_enabled = var.emr_core_nodes == null` wiring
# The module is tested in a scratch COPY (mktemp, outside the repository), so `init -backend=false` leaves
# no .terraform directory or .terraform.lock.hcl behind in infra/terraform/modules/emr. If a lock file is
# committed in the module it is copied along and pins the provider. The root is tested in place: its lock
# file is committed and `.terraform/` is git-ignored, so nothing untracked is left.
# Exit codes: 0 pass, 1 a suite failed.
set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo_root="$(cd "${script_dir}/../.." && pwd)"
work="$(mktemp -d)"
trap 'rm -rf "${work}"' EXIT

echo "STEP terraform-test modules/emr (scratch copy)"
cp -r "${repo_root}/infra/terraform/modules/emr" "${work}/emr"
rm -rf "${work}/emr/.terraform"
terraform -chdir="${work}/emr" init -backend=false -input=false -no-color > /dev/null
terraform -chdir="${work}/emr" test -no-color

echo "STEP terraform-test envs/course (in place)"
terraform -chdir="${repo_root}/infra/terraform/envs/course" init -backend=false -input=false -no-color > /dev/null
terraform -chdir="${repo_root}/infra/terraform/envs/course" test -no-color
echo "RESULT: PASS terraform tests"
