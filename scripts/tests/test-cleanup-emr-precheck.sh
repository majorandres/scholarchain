#!/usr/bin/env bash
# Offline test of the EMR precheck in scripts/cleanup.sh (phase 15 W1-K1 repair round 1, review findings 1 and 2).
# No AWS and no real Terraform: a stub `terraform` on PATH answers `state list`, `state show`, `plan` and
# `output` from fixture files. Two layers:
#   unit  sc_emr_classify (scripts/lib/emr-precheck.sh) called directly, with a `refuse` that records and returns
#   e2e   scripts/cleanup.sh --list-only, run through step 5 (the precheck, then the change plan) against the stub
# Cases: default with `this[0]` and with legacy `this`; fixed 2 and 4 with no policy (carries emr_core_nodes=N);
# policy with 4 core, policy min = max, core 3 (refuse); no cluster in the state (nothing printed).
# SC_PRECHECK_LIB_OVERRIDE=FILE tests another copy of the library (used to show the test fails on the unfixed regex).
# Run: bash scripts/tests/test-cleanup-emr-precheck.sh   (exit 0 when every case passes)
# Each case runs in its own subshell on purpose, so PATH and the stub settings never leak between cases.
# shellcheck disable=SC2030,SC2031
set -uo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
work="$(mktemp -d)"
trap 'rm -rf "${work}"' EXIT

# A scratch repo layout: cleanup.sh, lib/ (with the library under test) and an empty Terraform root.
mkdir -p "${work}/repo/scripts/lib" "${work}/repo/infra/terraform/envs/course" "${work}/bin" "${work}/fx"
cp "${root}/scripts/cleanup.sh" "${work}/repo/scripts/cleanup.sh"
cp "${root}/scripts/lib/common.sh" "${work}/repo/scripts/lib/common.sh"
cp "${SC_PRECHECK_LIB_OVERRIDE:-${root}/scripts/lib/emr-precheck.sh}" "${work}/repo/scripts/lib/emr-precheck.sh"
lib="${work}/repo/scripts/lib/emr-precheck.sh"

cat > "${work}/bin/terraform" << 'STUB'
#!/usr/bin/env bash
# stub terraform: records every call, answers from $FX (state-list.txt, cluster.txt, policy.txt).
echo "$*" >> "${FX}/calls.log"
case "$*" in
  *"state list"*) cat "${FX}/state-list.txt" ;;
  *"state show"*aws_emr_cluster*) cat "${FX}/cluster.txt" ;;
  *"state show"*aws_emr_managed_scaling_policy*) cat "${FX}/policy.txt" ;;
  *"state show"*) echo "stub: unexpected state show" >&2; exit 9 ;;
  *" plan "*) echo "No changes." ;;
  *" output "*) echo "{}" ;;
  *" init "*) : ;;
  *) echo "stub: unexpected call: $*" >&2; exit 9 ;;
esac
STUB
chmod +x "${work}/bin/terraform"

pass=0
fail=0
check() { # check NAME CONDITION-RESULT(0 = ok) DETAIL
  if [[ "$2" -eq 0 ]]; then
    pass=$((pass + 1))
    printf 'ok   %s\n' "$1"
  else
    fail=$((fail + 1))
    printf 'FAIL %s: %s\n' "$1" "$3"
  fi
}

# mkfx POLICY_ADDR CORE PMIN PMAX: POLICY_ADDR in this | this[0] | none; PMIN empty means no policy file content.
mkfx() {
  local addr="$1" core="$2" pmin="$3" pmax="$4"
  {
    echo "module.network[0].aws_vpc.this"
    echo "module.emr[0].aws_emr_cluster.this"
    [[ "${addr}" == "none" ]] || echo "module.emr[0].aws_emr_managed_scaling_policy.${addr}"
  } > "${work}/fx/state-list.txt"
  printf '# module.emr[0].aws_emr_cluster.this:\nresource "aws_emr_cluster" "this" {\n    core_instance_group {\n        instance_count = %s\n        instance_type  = "m5.xlarge"\n    }\n}\n' "${core}" > "${work}/fx/cluster.txt"
  printf 'resource "aws_emr_managed_scaling_policy" "this" {\n    compute_limits {\n        maximum_capacity_units          = %s\n        minimum_capacity_units          = %s\n        unit_type                       = "Instances"\n    }\n}\n' "${pmax}" "${pmin}" > "${work}/fx/policy.txt"
  : > "${work}/fx/calls.log"
}

# unit NAME EXPECT(default|fixed2|fixed4|refuse) POLICY_ADDR CORE PMIN PMAX
unit() {
  local name="$1" expect="$2"
  mkfx "$3" "$4" "$5" "$6"
  local out refused
  out="$(
    export PATH="${work}/bin:${PATH}" FX="${work}/fx" SC_TF_TIMEOUT=30
    refuse() { echo "REFUSED $1"; exit 77; }
    # shellcheck source=/dev/null
    source "${lib}"
    sc_emr_classify "${work}/fx/state-list.txt" "${work}/repo/infra/terraform/envs/course"
    echo "VARS=${EMR_TF_VARS[*]-}"
  )"
  refused=$?
  case "${expect}" in
    default) [[ "${refused}" -eq 0 && "${out}" == *"the default; nothing carried"* && "${out}" == *$'\n'"VARS=" ]]; check "unit ${name}" $? "got rc=${refused}: ${out}" ;;
    fixed2) [[ "${refused}" -eq 0 && "${out}" == *"VARS=-var emr_core_nodes=2"* ]]; check "unit ${name}" $? "got rc=${refused}: ${out}" ;;
    fixed4) [[ "${refused}" -eq 0 && "${out}" == *"VARS=-var emr_core_nodes=4"* ]]; check "unit ${name}" $? "got rc=${refused}: ${out}" ;;
    refuse) [[ "${refused}" -eq 77 && "${out}" == REFUSED* ]]; check "unit ${name}" $? "got rc=${refused}: ${out}" ;;
    *) check "unit ${name}" 1 "bad expectation" ;;
  esac
}

# e2e NAME EXPECT(default|fixed2|fixed4|refuse) POLICY_ADDR CORE PMIN PMAX
e2e() {
  local name="$1" expect="$2" rc out
  mkfx "$3" "$4" "$5" "$6"
  out="$(
    cd "${work}" || exit 1
    PATH="${work}/bin:${PATH}" FX="${work}/fx" AWS_PROFILE=scholarchain-ro SCHOLARCHAIN_STATE_BUCKET=placeholder-bucket \
      TF_VAR_budget_email=placeholder@example.invalid SCHOLARCHAIN_TF_TIMEOUT_SECONDS=30 \
      bash "${work}/repo/scripts/cleanup.sh" --list-only --out-dir "${work}/out" 2>&1
  )"
  rc=$?
  local carried="no"
  grep -q -- '-var emr_core_nodes=' "${work}/fx/calls.log" && carried="yes"
  case "${expect}" in
    default) [[ "${rc}" -eq 0 && "${out}" == *"the default; nothing carried"* && "${carried}" == "no" ]]; check "e2e ${name}" $? "rc=${rc} carried=${carried}: ${out}" ;;
    fixed2) [[ "${rc}" -eq 0 && "${out}" == *"2 core nodes, fixed size"* ]] && grep -q -- '-var emr_core_nodes=2' "${work}/fx/calls.log"; check "e2e ${name}" $? "rc=${rc}: ${out}" ;;
    fixed4) [[ "${rc}" -eq 0 && "${out}" == *"4 core nodes, fixed size"* ]] && grep -q -- '-var emr_core_nodes=4' "${work}/fx/calls.log"; check "e2e ${name}" $? "rc=${rc}: ${out}" ;;
    refuse) [[ "${rc}" -eq 2 && "${out}" == *"RESULT: REFUSED emr cluster in state"* && "${carried}" == "no" ]]; check "e2e ${name}" $? "rc=${rc}: ${out}" ;;
    *) check "e2e ${name}" 1 "bad expectation" ;;
  esac
}

#    name                          expect  policy-addr  core pmin pmax
unit "default this[0] 2..4"        default "this[0]"    2    2    4
unit "default legacy this 2..4"    default "this"       2    2    4
unit "fixed 2 no policy"           fixed2  none         2    ""   ""
unit "fixed 4 no policy"           fixed4  none         4    ""   ""
unit "policy with 4 core"          refuse  "this[0]"    4    2    4
unit "policy min = max"            refuse  "this[0]"    2    4    4
unit "core 3 no policy"            refuse  none         3    ""   ""
unit "legacy this with 4 core"     refuse  "this"       4    2    4

e2e "default this[0] 2..4"         default "this[0]"    2    2    4
e2e "default legacy this 2..4"     default "this"       2    2    4
e2e "fixed 2 no policy"            fixed2  none         2    ""   ""
e2e "fixed 4 no policy"            fixed4  none         4    ""   ""
e2e "policy with 4 core"           refuse  "this[0]"    4    2    4
e2e "policy min = max"             refuse  "this[0]"    2    4    4
e2e "core 3 no policy"             refuse  none         3    ""   ""

# No cluster in the state: the precheck prints nothing and carries nothing.
printf 'module.network[0].aws_vpc.this\n' > "${work}/fx/state-list.txt"
out="$(
  export PATH="${work}/bin:${PATH}" FX="${work}/fx" SC_TF_TIMEOUT=30
  refuse() { echo "REFUSED $1"; exit 77; }
  # shellcheck source=/dev/null
  source "${lib}"
  sc_emr_classify "${work}/fx/state-list.txt" "${work}/repo/infra/terraform/envs/course"
  echo "VARS=${EMR_TF_VARS[*]-}"
)"
[[ "${out}" == "VARS=" ]]
check "unit no cluster in state" $? "${out}"

printf 'SUMMARY: %s passed, %s failed\n' "${pass}" "${fail}"
[[ "${fail}" -eq 0 ]]
