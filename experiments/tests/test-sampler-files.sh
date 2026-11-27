#!/usr/bin/env bash
# Offline regression test for fix W2-C1 (phase 15 window 2): exp_sampler_start (experiments/runners/lib.sh) creates its
# own sample file with exp_new_log under noclobber, so a runner that also calls exp_new_log on the same file fails at
# the sampler start ("raw results are never overwritten"). Experiment C hit exactly that (queue-scaling.sh).
#
# Static part: every shell file that calls exp_sampler_start (all *.sh under experiments, load-tests and scripts, except
# lib.sh, which defines it, and the tests directories) is scanned. The file name given to exp_sampler_start must not
# also be given to exp_new_log in the same file. A name may be a literal or "${var}" / "$var" with var assigned a literal
# once in the same file. A name that cannot be resolved FAILS the test (fail closed).
# Behavioural part: with a temporary SC_RUN_DIR, exp_new_log X then exp_sampler_start X fails, and exp_sampler_start X
# alone works. No AWS call, no network.
# Run: bash experiments/tests/test-sampler-files.sh   (exit 0 when every case passes)
# The synthetic runners below hold literal "${...}" text on purpose.
# shellcheck disable=SC2016
set -uo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
work="$(mktemp -d)"
cleanup() {
  if declare -F exp_sampler_stop > /dev/null; then exp_sampler_stop; fi
  rm -rf "${work}"
}
trap cleanup EXIT

pass=0
fail=0
ok() {
  pass=$((pass + 1))
  echo "ok   $1"
}
bad() {
  fail=$((fail + 1))
  echo "FAIL $1"
}

# code_lines FILE: the lines of FILE that are not comments.
code_lines() {
  grep -v '^[[:space:]]*#' "$1"
}

# first_arg_of CALL FILE: the first argument of each non-comment call of CALL (one per line, as written).
first_args() {
  code_lines "$2" | sed -n -E "s/^[[:space:]]*$1[[:space:]]+(\"[^\"]*\"|[^[:space:]]+).*/\1/p"
}

# resolve ARG FILE: print the literal file name, or return 1 when it cannot be resolved.
resolve() {
  local arg="$1" file="$2" name val
  arg="${arg#\"}"
  arg="${arg%\"}"
  if [[ "${arg}" =~ ^[A-Za-z0-9._-]+$ ]]; then
    printf '%s\n' "${arg}"
    return 0
  fi
  if [[ "${arg}" =~ ^\$\{([A-Za-z_][A-Za-z0-9_]*)\}$ || "${arg}" =~ ^\$([A-Za-z_][A-Za-z0-9_]*)$ ]]; then
    name="${BASH_REMATCH[1]}"
    val="$(code_lines "${file}" | sed -n -E "s/^[[:space:]]*${name}=\"?([A-Za-z0-9._-]+)\"?[[:space:]]*$/\1/p")"
    # exactly one literal assignment, else unresolved
    if [[ -n "${val}" && "$(printf '%s\n' "${val}" | wc -l)" -eq 1 ]]; then
      printf '%s\n' "${val}"
      return 0
    fi
  fi
  return 1
}

# scan_file FILE: 0 when FILE is clean or has no sampler; 1 on a clash or an unresolved name. Prints the reason.
scan_file() {
  local file="$1" arg s l rc=0 s_names=() l_names=() n m
  while IFS= read -r arg; do
    [[ -n "${arg}" ]] || continue
    if s="$(resolve "${arg}" "${file}")"; then
      s_names+=("${s}")
    else
      echo "  ${file}: exp_sampler_start file argument cannot be resolved: ${arg}"
      rc=1
    fi
  done < <(first_args exp_sampler_start "${file}")
  [[ "${#s_names[@]}" -gt 0 || "${rc}" -ne 0 ]] || return 0
  while IFS= read -r arg; do
    [[ -n "${arg}" ]] || continue
    if l="$(resolve "${arg}" "${file}")"; then
      l_names+=("${l}")
    else
      echo "  ${file}: exp_new_log file argument cannot be resolved: ${arg}"
      rc=1
    fi
  done < <(first_args exp_new_log "${file}")
  for n in "${s_names[@]:-}"; do
    [[ -n "${n}" ]] || continue
    for m in "${l_names[@]:-}"; do
      if [[ "${n}" == "${m}" ]]; then
        echo "  ${file}: ${n} is passed to both exp_new_log and exp_sampler_start (the sampler creates it itself)"
        rc=1
      fi
    done
  done
  return "${rc}"
}

# ---- static scan --------------------------------------------------------------------------------------------
scanned=0
found=0
while IFS= read -r f; do
  scanned=$((scanned + 1))
  code_lines "${f}" | grep -q -E '(^|[^A-Za-z0-9_])exp_sampler_start([^A-Za-z0-9_]|$)' || continue
  found=$((found + 1))
  if out="$(scan_file "${f}")"; then
    ok "${f#"${root}"/}: no file is created by exp_new_log and again by exp_sampler_start"
  else
    bad "${f#"${root}"/}"
    printf '%s\n' "${out}"
  fi
done < <(find "${root}/experiments" "${root}/load-tests" "${root}/scripts" -type f -name '*.sh' \
  ! -path '*/tests/*' ! -name lib.sh 2> /dev/null | sort)
if [[ "${found}" -ge 3 ]]; then
  ok "the scan found ${found} files that call exp_sampler_start (of ${scanned} scanned)"
else
  bad "the scan found only ${found} files that call exp_sampler_start (expected at least 3: a scan that finds nothing proves nothing)"
fi

# The scanner itself, on synthetic runners: a clash and an unresolvable name must fail, a clean file must pass.
printf '%s\n' 'f="a.jsonl"' 'exp_new_log "${f}"' 'exp_sampler_start "${f}" 5 fn' > "${work}/clash-var.sh"
printf '%s\n' 'exp_new_log a.jsonl' 'exp_sampler_start a.jsonl 5 fn' > "${work}/clash-lit.sh"
printf '%s\n' 'exp_new_log events.jsonl' 'exp_sampler_start a.jsonl 5 fn' > "${work}/clean.sh"
printf '%s\n' '# exp_new_log a.jsonl' 'exp_sampler_start a.jsonl 5 fn' > "${work}/comment.sh"
printf '%s\n' 'exp_sampler_start "$(pick)" 5 fn' > "${work}/unresolved.sh"
printf '%s\n' 'exp_sampler_start "${undefined}" 5 fn' > "${work}/unresolved2.sh"
for c in clash-var clash-lit unresolved unresolved2; do
  if scan_file "${work}/${c}.sh" > /dev/null; then bad "scanner accepts ${c}.sh (must fail)"; else ok "scanner fails ${c}.sh"; fi
done
for c in clean comment; do
  if scan_file "${work}/${c}.sh" > /dev/null; then ok "scanner passes ${c}.sh"; else bad "scanner fails ${c}.sh (must pass)"; fi
done

# ---- behavioural part ---------------------------------------------------------------------------------------
# shellcheck source=experiments/runners/lib.sh
source "${root}/experiments/runners/lib.sh"
export SC_RUN_DIR="${work}/run" SC_DURATION_CAP_SECONDS=120
sample_fn() { echo '{"n":1}'; }

fresh() {
  rm -rf "${SC_RUN_DIR}"
  mkdir -p "${SC_RUN_DIR}/metrics"
}
case_both() { # exp_new_log X then exp_sampler_start X must fail (sc_fail exits the subshell)
  fresh
  exp_new_log x.jsonl
  exp_sampler_start x.jsonl 1 sample_fn
  exp_sampler_stop
}
case_alone() { # exp_sampler_start X alone works and the file exists
  fresh
  exp_sampler_start x.jsonl 1 sample_fn
  exp_sampler_stop
  [[ -f "${SC_RUN_DIR}/metrics/x.jsonl" ]]
}
if (case_both) > "${work}/both.out" 2> "${work}/both.err"; then
  bad "exp_new_log X then exp_sampler_start X succeeded (must fail)"
elif grep -q 'never overwritten' "${work}/both.err"; then
  ok "exp_new_log X then exp_sampler_start X fails with the noclobber message"
else
  bad "exp_new_log X then exp_sampler_start X failed, but not with the noclobber message"
fi
if (case_alone) > "${work}/alone.out" 2> "${work}/alone.err"; then
  ok "exp_sampler_start X alone works"
else
  bad "exp_sampler_start X alone failed"
fi

echo "${pass} passed, ${fail} failed"
[[ "${fail}" -eq 0 ]]
