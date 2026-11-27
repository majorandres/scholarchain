#!/usr/bin/env bash
# run-terraform-tests.sh: runs the `terraform test` suites (mock AWS provider, plan only; no AWS resource call,
# no credentials; `terraform init` does need the provider registry, see Network). Called by scripts/check.sh
# gate 3, and runnable by hand.
#   modules/emr  scaling_mode.tftest.hcl   the module's fixed-size and default shapes
#   envs/course  emr_wiring.tftest.hcl     the root's `managed_scaling_enabled = var.emr_core_nodes == null` wiring
# The module is tested in a scratch COPY (mktemp, outside the repository), so `init -backend=false` leaves
# no .terraform directory or .terraform.lock.hcl behind in infra/terraform/modules/emr. The module's
# git-ignored .terraform/ is not copied. If a lock file is committed in the module it is copied along and
# pins the provider; none is committed today, so the scratch init sets
# TF_PLUGIN_CACHE_MAY_BREAK_DEPENDENCY_LOCK_FILE=true (Terraform 1.4+ otherwise skips the cache when there
# is no lock file). That applies to the scratch init only. The root is tested in place: its lock file is
# committed, so its init uses the cache normally, and `.terraform/` is git-ignored, so nothing untracked is left.
# Network: every run needs access to the provider registry. The scratch module copy has no lock file, so its init
# contacts the registry for version metadata on each run, and downloads the provider again when a newer
# hashicorp/aws 6.x is released. The plugin cache, TF_PLUGIN_CACHE_DIR (default
# ${XDG_CACHE_HOME:-$HOME/.cache}/scholarchain/terraform-plugin-cache), only avoids re-downloading a version it
# already holds. The module test may therefore run on a newer 6.x than the root's locked version (6.73.0 when
# written; 6.74.0 was current). The in-place root init uses its committed lock file.
# Exit codes: 0 pass, 1 a suite failed.
set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo_root="$(cd "${script_dir}/../.." && pwd)"
work="$(mktemp -d)"
trap 'rm -rf "${work}"' EXIT
# Provider plugin cache (outside the repository): the scratch copy has no lock file or .terraform, so each
# `init` would otherwise download the AWS provider again. The cache only avoids re-downloading a version it
# already holds; every init still contacts the provider registry (see Network above).
TF_PLUGIN_CACHE_DIR="${TF_PLUGIN_CACHE_DIR:-${XDG_CACHE_HOME:-${HOME}/.cache}/scholarchain/terraform-plugin-cache}"
mkdir -p "${TF_PLUGIN_CACHE_DIR}"
export TF_PLUGIN_CACHE_DIR

echo "STEP terraform-test modules/emr (scratch copy)"
mkdir "${work}/emr"
# copy the module without its git-ignored .terraform/ (tar exclude; dotfiles such as a lock file are kept)
tar -C "${repo_root}/infra/terraform/modules/emr" --exclude=./.terraform -cf - . | tar -C "${work}/emr" -xf -
# no lock file in the scratch copy: let the plugin cache supply an already-held provider version (scratch init only)
TF_PLUGIN_CACHE_MAY_BREAK_DEPENDENCY_LOCK_FILE=true \
  terraform -chdir="${work}/emr" init -backend=false -input=false -no-color > /dev/null
terraform -chdir="${work}/emr" test -no-color

echo "STEP terraform-test envs/course (in place)"
terraform -chdir="${repo_root}/infra/terraform/envs/course" init -backend=false -input=false -no-color > /dev/null
terraform -chdir="${repo_root}/infra/terraform/envs/course" test -no-color
echo "RESULT: PASS terraform tests"
