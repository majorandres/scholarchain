#!/usr/bin/env bash
# check.sh: the full non-cloud validation gate. It stops at the first failed gate and exits nonzero.
# It makes no AWS call and changes nothing outside build output and Terraform's local .terraform
# directories. An agent may run it. From a clean checkout it needs only the prerequisites below.
#
# Usage:
#   scripts/check.sh [--out-dir DIR]
#
# Gates, in order (decision U10):
#   1 agent system   .claude/hooks/validate-agent-files.sh; JSON validity of .claude/settings.json and
#                    .mcp.json; the guard's own case tests (.claude/hooks/tests/run-hook-tests.py)
#   2 shell          `bash -n` and shellcheck on scripts/*.sh, scripts/lib/*.sh, scripts/emr/*.sh, scripts/tests/*.sh
#                    .claude/hooks/*.sh, and every *.sh under experiments/ and load-tests/ (including their tests/
#                    directories); then the offline shell tests (scripts/tests/test-cleanup-emr-precheck.sh,
#                    experiments/tests/*.sh and load-tests/tests/*.sh; the last bind 127.0.0.1 only)
#   3 terraform      `terraform fmt -check -recursive` on infra/terraform, then `terraform init
#                    -backend=false` and `terraform validate` in every root (bootstrap, envs/*), then the offline
#                    `terraform test` suites (scripts/tests/run-terraform-tests.sh)
#   4 schemas        python3 -B datasets/scripts/validate_manifest.py (the dataset manifest) and
#                    python3 -B -I experiments/scripts/validate_manifests.py (every
#                    experiments/manifests/*.json against experiments/manifest.schema.json). The gate
#                    FAILS when the experiment validator is missing. It also checks the EMR stage
#                    arguments: every profile under scripts/emr/stage-args/ holds one JSON array of
#                    strings for each step of the workflow module's default stage list, and nothing else.
#   5 sbt            `sbt check`: scalafmt check, compile, tests (including integrationTests), the
#                    AWS-free contract tests, then markTestRun (which writes the test marker; only sbt does)
#
# Environment (names only):
#   SCHOLARCHAIN_SBT_TIMEOUT_SECONDS  upper bound for gate 5 (default 5400)
#   XDG_RUNTIME_DIR                   sbt needs it; set here only when unset and /run/user/<uid> is missing
#   SCHOLARCHAIN_RECORDS_DIR          default for --out-dir (default /tmp/scholarchain-records)
#   Prerequisites (host tools, not project dependencies): bash, git, jq, shellcheck, terraform (1.11 or
#   newer; the provider registry is needed on every run: the lock-file-less scratch module copy in
#   scripts/tests/run-terraform-tests.sh contacts it for version metadata on each init, and downloads again
#   when a newer hashicorp/aws 6.x is released; the plugin cache in TF_PLUGIN_CACHE_DIR only avoids
#   re-downloading a version it already holds, so the module test may run on a newer 6.x than the root's
#   locked version; the in-place root init uses its committed lock file and its own git-ignored .terraform/),
#   python3 with PyYAML and jsonschema, sbt, a JDK 17, sha256sum, timeout.
#
# Output: OUT_DIR/check-record.json. Markers: STEP, CHECK-GATE n name PASS|FAIL, CHECK-RECORD, RESULT.
# Exit codes: 0 PASS (every gate passed); 1 a gate failed (the first failure stops the run);
#             2 REFUSED (a prerequisite tool is missing); 3 bad usage.
# Rollback: none needed. Gate 5 updates .claude/.last-test-run through sbt markTestRun only.

set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=scripts/lib/common.sh
source "${script_dir}/lib/common.sh"
repo_root="$(sc_repo_root "${BASH_SOURCE[0]}")"
out_dir="${SCHOLARCHAIN_RECORDS_DIR:-/tmp/scholarchain-records}"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --out-dir)
      [[ $# -ge 2 ]] || sc_usage_error "--out-dir needs a value"
      out_dir="$2"
      shift 2
      ;;
    -h | --help)
      sc_usage "${BASH_SOURCE[0]}"
      exit 0
      ;;
    *) sc_usage_error "unknown argument: $1" ;;
  esac
done

cd "${repo_root}"
sc_need_tool git jq shellcheck terraform python3 sbt sha256sum timeout bash

gates_json="[]"
started="$(sc_utc_now)"
current_gate="none"
final="FAIL"

write_record() {
  sc_make_private_dir "${out_dir}"
  jq -n --arg commit "$(git rev-parse HEAD)" --arg tree "$(sc_tree_state "${repo_root}")" --arg started "${started}" \
    --arg ended "$(sc_utc_now)" --arg result "${final}" --arg failed "${current_gate}" --argjson gates "${gates_json}" \
    '{schema: "check-record@1", commit: $commit, tree: $tree, startedUtc: $started, endedUtc: $ended,
      result: $result, failedGate: (if $result == "PASS" then null else $failed end), gates: $gates}' > "${out_dir}/check-record.json"
  chmod 644 "${out_dir}/check-record.json"
  echo "CHECK-RECORD ${out_dir}/check-record.json result=${final}"
}
on_exit() {
  local rc=$?
  if [[ "${rc}" -ne 0 && "${final}" != "PASS" ]]; then
    write_record || true
  fi
  exit "${rc}"
}
trap on_exit EXIT

gate_pass() {
  printf 'CHECK-GATE %s %s PASS\n' "$1" "$2"
  gates_json="$(jq -c --argjson n "$1" --arg name "$2" '. + [{n: $n, name: $name, result: "PASS"}]' <<< "${gates_json}")"
}
gate_fail() {
  printf 'CHECK-GATE %s %s FAIL\n' "$1" "$2"
  gates_json="$(jq -c --argjson n "$1" --arg name "$2" '. + [{n: $n, name: $name, result: "FAIL"}]' <<< "${gates_json}")"
  sc_fail "gate $1 ($2) failed: $3"
}

# ---- gate 1: the agent system ---------------------------------------------------------------------
current_gate="1 agent-system"
sc_step "1/5 agent-system" "agent files, JSON configuration, guard case tests"
bash .claude/hooks/validate-agent-files.sh || gate_fail 1 agent-system "validate-agent-files.sh"
jq empty .claude/settings.json || gate_fail 1 agent-system ".claude/settings.json is not valid JSON"
jq empty .mcp.json || gate_fail 1 agent-system ".mcp.json is not valid JSON"
python3 -B .claude/hooks/tests/run-hook-tests.py || gate_fail 1 agent-system "the guard case tests failed"
gate_pass 1 agent-system

# ---- gate 2: shell syntax and shellcheck -----------------------------------------------------------
current_gate="2 shell"
sc_step "2/5 shell" "bash -n and shellcheck"
shell_files=()
for f in scripts/*.sh scripts/lib/*.sh scripts/emr/*.sh scripts/tests/*.sh .claude/hooks/*.sh; do
  [[ -f "${f}" ]] && shell_files+=("${f}")
done
# The experiment runners and the load-test scripts include AWS-writing runners (review finding 10).
while IFS= read -r f; do
  shell_files+=("${f}")
done < <(find experiments load-tests -type f -name '*.sh' 2> /dev/null | sort)
[[ "${#shell_files[@]}" -gt 0 ]] || gate_fail 2 shell "no shell files found"
for f in "${shell_files[@]}"; do
  bash -n "${f}" || gate_fail 2 shell "bash -n ${f}"
done
shellcheck -x --source-path=SCRIPTDIR "${shell_files[@]}" || gate_fail 2 shell "shellcheck"
printf 'checked %s shell files\n' "${#shell_files[@]}"
# Offline shell tests (stubbed terraform and aws on PATH; no AWS call): the cleanup EMR precheck (owned
# here), the experiment runner's fixed-size check (experiments/tests) and the load client's offline tests
# (load-tests/tests, which bind 127.0.0.1 only; both owned by experiment-engineer).
unset SC_PRECHECK_LIB_OVERRIDE # the gate must test the real library, never an inherited override
unset LOAD_CLIENT # likewise: load-tests/tests must test the repository's load-client.sh, not an inherited copy
bash scripts/tests/test-cleanup-emr-precheck.sh || gate_fail 2 shell "scripts/tests/test-cleanup-emr-precheck.sh"
for t in experiments/tests/*.sh load-tests/tests/*.sh; do
  [[ -f "${t}" ]] || continue
  bash "${t}" || gate_fail 2 shell "${t}"
done
gate_pass 2 shell

# ---- gate 3: terraform -------------------------------------------------------------------------------
current_gate="3 terraform"
sc_step "3/5 terraform" "fmt -check -recursive, then init -backend=false and validate in every root"
terraform fmt -check -recursive infra/terraform || gate_fail 3 terraform "terraform fmt -check (run terraform fmt -recursive infra/terraform)"
roots=(infra/terraform/bootstrap)
for d in infra/terraform/envs/*/; do
  roots+=("${d%/}")
done
for root in "${roots[@]}"; do
  [[ -d "${root}" ]] || continue
  echo "root ${root}"
  terraform -chdir="${root}" init -backend=false -input=false -no-color > /dev/null || gate_fail 3 terraform "terraform init -backend=false in ${root}"
  terraform -chdir="${root}" validate -no-color || gate_fail 3 terraform "terraform validate in ${root}"
done
# Offline `terraform test` (mock AWS provider, plan only): the EMR module and the root's scaling wiring.
bash scripts/tests/run-terraform-tests.sh || gate_fail 3 terraform "terraform test (scripts/tests/run-terraform-tests.sh)"
gate_pass 3 terraform

# ---- gate 4: schemas -----------------------------------------------------------------------------------
current_gate="4 schemas"
sc_step "4/5 schemas" "dataset manifest and experiment manifests"
python3 -B datasets/scripts/validate_manifest.py || gate_fail 4 schemas "the dataset manifest validator"
[[ -f experiments/scripts/validate_manifests.py ]] || gate_fail 4 schemas "experiments/scripts/validate_manifests.py is missing"
python3 -B -I experiments/scripts/validate_manifests.py || gate_fail 4 schemas "the experiment manifest validator"
# EMR stage arguments (decision H2): every profile holds exactly one file for each step of the state
# machine's default stage list, each a non-empty JSON array of strings, and profile.json parses.
mapfile -t tf_steps < <(sed -n 's/.*step *= *"\([a-z0-9-]*\)".*/\1/p' infra/terraform/modules/workflow/variables.tf | sort)
[[ "${#tf_steps[@]}" -gt 0 ]] || gate_fail 4 schemas "no stages found in infra/terraform/modules/workflow/variables.tf"
for profile_dir in scripts/emr/stage-args/*/; do
  [[ -d "${profile_dir}" ]] || continue
  jq empty "${profile_dir}profile.json" || gate_fail 4 schemas "${profile_dir}profile.json is not valid JSON"
  mapfile -t file_steps < <(find "${profile_dir}" -maxdepth 1 -name '*.json' ! -name profile.json -printf '%f\n' | sed 's/\.json$//' | sort)
  [[ "${file_steps[*]}" == "${tf_steps[*]}" ]] || gate_fail 4 schemas "${profile_dir} holds ${file_steps[*]}; the state machine has ${tf_steps[*]}"
  for step in "${tf_steps[@]}"; do
    jq -e 'type == "array" and length > 0 and all(.[]; type == "string")' "${profile_dir}${step}.json" > /dev/null \
      || gate_fail 4 schemas "${profile_dir}${step}.json must be a non-empty JSON array of strings"
  done
  echo "stage arguments ok: ${profile_dir}"
done
gate_pass 4 schemas

# ---- gate 5: sbt check ---------------------------------------------------------------------------------
current_gate="5 sbt-check"
sc_step "5/5 sbt-check" "sbt check (format, compile, tests, contract tests; this takes many minutes)"
sc_set_sbt_runtime_dir
timeout "${SCHOLARCHAIN_SBT_TIMEOUT_SECONDS:-5400}" sbt -batch check || gate_fail 5 sbt-check "sbt check"
gate_pass 5 sbt-check

final="PASS"
write_record
sc_pass "every gate passed"
