#!/usr/bin/env bash
# emr-precheck.sh: the EMR shape classification used by scripts/cleanup.sh (decision D3). Sourced, not run.
# It is a function so that scripts/tests/test-cleanup-emr-precheck.sh can run it against a stubbed
# `terraform` on PATH. The caller defines `refuse MESSAGE` (it must not return) and SC_TF_TIMEOUT.
#
# sc_emr_classify BEFORE_FILE ENV_DIR
#   BEFORE_FILE  the output of `terraform state list`
#   ENV_DIR      the Terraform root (passed to `terraform -chdir`)
# Reads the state read-only (`terraform state show`). Sets the global array EMR_TF_VARS to the -var
# options the plans need (empty or `-var emr_core_nodes=N`) and prints one PRECHECK line.
#   2 core with policy 2..4          the default; nothing carried
#   N core (2 or 4), no policy       fixed size; -var emr_core_nodes=N carried
#   anything else                    refuse
# The policy resource has a `count` since the W1-K1 change, so a state written after it lists
# `...aws_emr_managed_scaling_policy.this[0]` and a state written before lists `....this`. Both match.

sc_emr_classify() {
  local before_file="$1" env_dir="$2"
  local emr_cluster emr_policy emr_core emr_pmin emr_pmax emr_policy_text
  # shellcheck disable=SC2034  # read by the sourcing script (cleanup.sh)
  EMR_TF_VARS=()
  emr_cluster="$(grep -E '^module\.emr\[[0-9]+\]\.aws_emr_cluster\.this$' "${before_file}" || true)"
  emr_policy="$(grep -E '^module\.emr\[[0-9]+\]\.aws_emr_managed_scaling_policy\.this(\[0\])?$' "${before_file}" || true)"
  [[ -n "${emr_cluster}" ]] || return 0
  emr_core="$(timeout "${SC_TF_TIMEOUT}" terraform -chdir="${env_dir}" state show -no-color "${emr_cluster}" \
    | sed -n '/^ *core_instance_group {/,/^ *}/ s/^ *instance_count *= *\([0-9][0-9]*\).*$/\1/p' | head -n 1)"
  emr_pmin=""
  emr_pmax=""
  if [[ -n "${emr_policy}" ]]; then
    emr_policy_text="$(timeout "${SC_TF_TIMEOUT}" terraform -chdir="${env_dir}" state show -no-color "${emr_policy}")"
    emr_pmin="$(printf '%s\n' "${emr_policy_text}" | sed -n 's/^ *minimum_capacity_units *= *\([0-9][0-9]*\).*$/\1/p' | head -n 1)"
    emr_pmax="$(printf '%s\n' "${emr_policy_text}" | sed -n 's/^ *maximum_capacity_units *= *\([0-9][0-9]*\).*$/\1/p' | head -n 1)"
  fi
  if [[ "${emr_core}" == "2" && "${emr_pmin}" == "2" && "${emr_pmax}" == "4" ]]; then
    printf 'PRECHECK emr: 2 core nodes, managed scaling 2..4 in state (the default; nothing carried)\n'
  elif [[ ( "${emr_core}" == "2" || "${emr_core}" == "4" ) && -z "${emr_policy}" ]]; then
    # shellcheck disable=SC2034  # read by the sourcing script (cleanup.sh)
    EMR_TF_VARS=(-var "emr_core_nodes=${emr_core}")
    printf 'PRECHECK emr: %s core nodes, fixed size, no managed-scaling policy in state (carried into the plans as emr_core_nodes)\n' "${emr_core}"
  else
    refuse "emr cluster in state has core count '${emr_core}' and scaling policy '${emr_pmin}..${emr_pmax}' (policy in state: '${emr_policy:-none}'), which is neither 2 core with policy 2..4 nor N core (2 or 4) with no policy; nothing was changed"
  fi
}
