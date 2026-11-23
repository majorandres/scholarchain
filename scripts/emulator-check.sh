#!/usr/bin/env bash
# emulator-check.sh: validate and plan infra/terraform/envs/emulator against AWS Emulator
# (github.com/aws/aws-emulator), running locally. It refuses to continue unless
# `aws sts get-caller-identity` returns account 000000000000, so nothing aimed at the emulator
# can reach a real account.
#
# Usage:
#   scripts/emulator-check.sh [--apply]
#
# Default: init (local state), validate, plan. --apply also applies to the emulator (human use
# only: it refuses inside an agent session, the same way cleanup.sh does).
#
# Required environment (names only; this script never reads or prints credential files or values):
#   AWS_ENDPOINT_URL                  must be exactly https://127.0.0.1:9297 (set to that when unset)
#   AWS_CA_BUNDLE                     path of the emulator's self-signed CA certificate
#   Credentials, either of:
#     AWS_SHARED_CREDENTIALS_FILE + AWS_CONFIG_FILE   emulator files (path must contain /emulator/)
#     AWS_ACCESS_KEY_ID + AWS_SECRET_ACCESS_KEY       emulator key values
#   AWS_REGION                        must be us-east-1 when set (set to that when unset)
#   AWS_EC2_METADATA_DISABLED         set to true by this script
#   AWS_DISABLE_HOST_PREFIX_INJECTION set to true by this script
#   AWS_PROFILE must NOT be set to a scholarchain profile.
#
# Greppable markers: lines starting with STEP, RESULT (RESULT: PASS|FAIL|REFUSED).
# Exit codes: 0 PASS; 1 FAIL (a step failed, or an unknown argument); 2 REFUSED (wrong endpoint,
# profile, account or Region, missing variable, or --apply inside an agent session; nothing changed).
# Rollback: the emulator keeps state in memory only; stopping it discards everything. No real account
# is reachable (the account check refuses anything but 000000000000).

set -euo pipefail

readonly EMULATOR_ACCOUNT="000000000000"
readonly EMULATOR_ENDPOINT="https://127.0.0.1:9297"
readonly EMULATOR_REGION="us-east-1"

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo_root="$(cd "${script_dir}/.." && pwd)"
env_dir="${repo_root}/infra/terraform/envs/emulator"

apply="no"

step() { printf 'STEP %s: %s\n' "$1" "$2"; }
fail() {
  printf 'RESULT: FAIL %s\n' "$1" >&2
  exit 1
}
refuse() {
  printf 'RESULT: REFUSED %s\n' "$1" >&2
  exit 2
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --apply)
      apply="yes"
      shift
      ;;
    -h | --help)
      sed -n '2,28p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
      exit 0
      ;;
    *)
      fail "unknown argument: $1"
      ;;
  esac
done

step "1/6 preflight" "environment and tools"
command -v terraform > /dev/null || fail "terraform not found"
command -v aws > /dev/null || fail "aws CLI not found"
[[ -d "${env_dir}" ]] || fail "missing ${env_dir}"

if [[ "${apply}" == "yes" ]]; then
  # An agent session sets CLAUDECODE. An apply, even to the emulator, is a human act.
  [[ -z "${CLAUDECODE:-}" ]] || refuse "--apply must be run by the human in a plain shell, not inside an agent session"
fi

case "${AWS_PROFILE:-}" in
  scholarchain | scholarchain-ro) refuse "AWS_PROFILE is a real-account profile; unset it for emulator work" ;;
  *) ;;
esac

export AWS_ENDPOINT_URL="${AWS_ENDPOINT_URL:-${EMULATOR_ENDPOINT}}"
endpoint_re='^https://127\.0\.0\.1:9297/?$'
[[ "${AWS_ENDPOINT_URL}" =~ ${endpoint_re} ]] || refuse "AWS_ENDPOINT_URL must be ${EMULATOR_ENDPOINT} (127.0.0.1, not localhost)"

[[ -n "${AWS_CA_BUNDLE:-}" ]] || refuse "AWS_CA_BUNDLE is not set (the emulator certificate is self-signed)"

have_files="no"
if [[ -n "${AWS_SHARED_CREDENTIALS_FILE:-}" && -n "${AWS_CONFIG_FILE:-}" ]]; then
  have_files="yes"
  [[ "${AWS_SHARED_CREDENTIALS_FILE}" == */emulator/* ]] || refuse "AWS_SHARED_CREDENTIALS_FILE does not look like an emulator file (path must contain /emulator/)"
  [[ "${AWS_CONFIG_FILE}" == */emulator/* ]] || refuse "AWS_CONFIG_FILE does not look like an emulator file (path must contain /emulator/)"
fi
have_keys="no"
if [[ -n "${AWS_ACCESS_KEY_ID:-}" && -n "${AWS_SECRET_ACCESS_KEY:-}" ]]; then
  have_keys="yes"
fi
if [[ "${have_files}" != "yes" && "${have_keys}" != "yes" ]]; then
  refuse "set AWS_SHARED_CREDENTIALS_FILE and AWS_CONFIG_FILE (emulator files), or AWS_ACCESS_KEY_ID and AWS_SECRET_ACCESS_KEY"
fi

export AWS_REGION="${AWS_REGION:-${EMULATOR_REGION}}"
[[ "${AWS_REGION}" == "${EMULATOR_REGION}" ]] || refuse "AWS_REGION must be ${EMULATOR_REGION} (the emulator has one Region)"
export AWS_DEFAULT_REGION="${AWS_REGION}"
export AWS_EC2_METADATA_DISABLED="true"
export AWS_DISABLE_HOST_PREFIX_INJECTION="true"

step "2/6 account-check" "aws sts get-caller-identity must return ${EMULATOR_ACCOUNT}"
account="$(aws sts get-caller-identity --query Account --output text)" || refuse "could not reach the emulator"
if [[ "${account}" != "${EMULATOR_ACCOUNT}" ]]; then
  refuse "caller account is not ${EMULATOR_ACCOUNT}; stopping so nothing reaches a real account"
fi
echo "account=${account}"

step "3/6 init" "terraform init with local state"
terraform -chdir="${env_dir}" init -input=false

step "4/6 validate" "terraform validate"
terraform -chdir="${env_dir}" validate

step "5/6 plan" "terraform plan against the emulator (full output follows)"
terraform -chdir="${env_dir}" plan -input=false -no-color -out="${env_dir}/emulator.tfplan"

if [[ "${apply}" == "yes" ]]; then
  step "6/6 apply" "applying the saved plan to the emulator (account ${account})"
  terraform -chdir="${env_dir}" apply -input=false "${env_dir}/emulator.tfplan"
else
  step "6/6 apply" "skipped (pass --apply to apply to the emulator)"
fi

echo "RESULT: PASS emulator check finished"
