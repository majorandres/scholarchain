# shellcheck shell=bash
# Shared helpers for scripts/*.sh. Sourced, never run. It prints nothing by itself.
#
# Conventions (decision U2), the same in every script:
#   STEP n/N name: text     progress, greppable
#   RESULT: PASS ...        success (exit 0)
#   RESULT: FAIL ...        a step failed (exit 1, or a script-specific code above 2, documented in the script)
#   RESULT: REFUSED ...     a precondition refused the run before anything changed (exit 2); a FAIL subtype
# Exit codes: 0 pass, 1 failed, 2 refused, 3 bad usage. Codes from 4 up belong to one script and are
# documented in its header.
#
# Nothing here prints a key, a secret value, the budget email or the account number. The account is
# only ever named as "matches the bootstrap state bucket: yes|no".

readonly SC_RO_PROFILE="scholarchain-ro"
readonly SC_ADMIN_PROFILE="scholarchain"
readonly SC_EXIT_FAIL=1
readonly SC_EXIT_REFUSED=2
readonly SC_EXIT_USAGE=3

# Short timeouts for AWS calls, in seconds. Override only to lengthen.
SC_AWS_READ_TIMEOUT="${SC_AWS_READ_TIMEOUT:-60}"
SC_AWS_WRITE_TIMEOUT="${SC_AWS_WRITE_TIMEOUT:-300}"

# Bound for one Terraform call that reaches AWS (init, plan, output, apply), in seconds. Generous on
# purpose: an apply that creates Neptune, EMR and the runtime stack can take a long time. Override with
# SCHOLARCHAIN_TF_TIMEOUT_SECONDS (a larger value only lengthens the wait; it never skips the bound).
# shellcheck disable=SC2034 # used by the scripts that source this file
SC_TF_TIMEOUT="${SCHOLARCHAIN_TF_TIMEOUT_SECONDS:-7200}"

sc_step() { printf 'STEP %s: %s\n' "$1" "$2"; }
sc_fail() {
  printf 'RESULT: FAIL %s\n' "$1" >&2
  exit "${2:-${SC_EXIT_FAIL}}"
}
sc_refuse() {
  printf 'RESULT: REFUSED %s\n' "$1" >&2
  exit "${SC_EXIT_REFUSED}"
}
sc_usage_error() {
  printf 'RESULT: FAIL usage: %s\n' "$1" >&2
  exit "${SC_EXIT_USAGE}"
}
sc_pass() { printf 'RESULT: PASS %s\n' "$1"; }

# sc_usage FILE: print the leading comment block of FILE (up to the first blank line).
sc_usage() {
  sed -n '2,/^$/p' "$1" | sed 's/^# \{0,1\}//'
}

# sc_need_tool NAME...: refuse when a tool is missing (a documented prerequisite).
sc_need_tool() {
  local t
  for t in "$@"; do
    command -v "${t}" > /dev/null 2>&1 || sc_refuse "required tool not found: ${t}"
  done
}

# sc_repo_root SCRIPT_PATH: the repository root, from a script in scripts/.
sc_repo_root() {
  (cd "$(dirname "$1")/.." && pwd)
}

# sc_tree_state ROOT: "clean" or "dirty". Untracked files count as dirty: they can change a build.
sc_tree_state() {
  if [[ -n "$(git -C "$1" status --porcelain)" ]]; then
    echo "dirty"
  else
    echo "clean"
  fi
}

sc_utc_now() { date -u +%Y-%m-%dT%H:%M:%SZ; }

# sc_sha256 FILE: the hex digest only.
sc_sha256() { sha256sum "$1" | cut -d' ' -f1; }

# sc_require_human_write: the gate in front of every AWS-writing step (decision U1). An agent session
# sets CLAUDECODE. The read-only profile can never write. Only the human's admin profile is accepted.
sc_require_human_write() {
  [[ -z "${CLAUDECODE:-}" ]] || sc_refuse "this script writes to AWS: run it in a plain shell, not inside an agent session"
  [[ -n "${AWS_PROFILE:-}" ]] || sc_refuse "AWS_PROFILE is not set: the human's admin profile (${SC_ADMIN_PROFILE}) is needed"
  [[ "${AWS_PROFILE}" != "${SC_RO_PROFILE}" ]] || sc_refuse "AWS_PROFILE is the read-only profile ${SC_RO_PROFILE}: write steps need the admin profile"
  [[ "${AWS_PROFILE}" == "${SC_ADMIN_PROFILE}" ]] || sc_refuse "AWS_PROFILE must be ${SC_ADMIN_PROFILE} (the human's admin profile) for write steps"
}

# sc_aws_read ARGS...: a read call. Timeout, the CLI's own timeouts, and up to three tries with a
# short pause (reads are safe to repeat). The output goes to stdout, errors to stderr.
sc_aws_read() {
  local attempt rc=0
  for attempt in 1 2 3; do
    rc=0
    timeout "${SC_AWS_READ_TIMEOUT}" aws --cli-read-timeout 30 --cli-connect-timeout 10 "$@" && return 0 || rc=$?
    [[ "${attempt}" -lt 3 ]] && sleep $((attempt * 2))
  done
  return "${rc}"
}

# sc_aws_write ARGS...: a write call. Exactly one attempt (the CLI's own retry is switched off), under a
# timeout. Retrying a write is a human decision.
sc_aws_write() {
  AWS_MAX_ATTEMPTS=1 timeout "${SC_AWS_WRITE_TIMEOUT}" aws --cli-read-timeout 60 --cli-connect-timeout 10 "$@"
}

# sc_account_matches_bootstrap: prints "yes" or "no". The state bucket is named
# scholarchain-tfstate-<account id> (infra/terraform/bootstrap), so the caller's account is compared
# with its suffix. The number itself is never printed. Needs SCHOLARCHAIN_STATE_BUCKET.
sc_account_matches_bootstrap() {
  local acct
  acct="$(sc_aws_read sts get-caller-identity --query Account --output text 2> /dev/null)" || {
    echo "no"
    return 0
  }
  if [[ -n "${acct}" && "${SCHOLARCHAIN_STATE_BUCKET:-}" == *"-${acct}" ]]; then
    echo "yes"
  else
    echo "no"
  fi
}

# sc_mask_registry: stdin to stdout, with ECR registry host names and bare account numbers hidden
# (a 12-digit number bounded by non-alphanumerics, as in bucket names and ARNs, becomes <account-id>).
# The account substitution runs twice, so two numbers separated by one character are both hidden.
# Use it on every terminal copy of Terraform or AWS output; keep the raw text only in 0600 files.
sc_mask_registry() {
  sed -E 's#[0-9]{12}\.dkr\.ecr\.[a-z0-9-]+\.amazonaws\.com#<registry>#g; s#(^|[^0-9A-Za-z])[0-9]{12}([^0-9A-Za-z]|$)#\1<account-id>\2#g; s#(^|[^0-9A-Za-z])[0-9]{12}([^0-9A-Za-z]|$)#\1<account-id>\2#g'
}

# sc_assert_no_account_id FILE...: fail (return 1) when a 12-digit number bounded by non-alphanumeric
# characters remains. Hex digests are alphanumeric runs, so they do not match.
sc_account_shape_re='(^|[^0-9A-Za-z])[0-9]{12}([^0-9A-Za-z]|$)'
sc_assert_no_account_id() {
  local f
  for f in "$@"; do
    if grep -q -E "${sc_account_shape_re}" "${f}"; then
      return 1
    fi
  done
  return 0
}

# sc_make_private_dir DIR: create DIR (mode 0700) when missing, refuse a symlink or a directory owned
# by another user, and chmod an existing one to 0700.
sc_make_private_dir() {
  local d="$1"
  [[ ! -L "${d}" ]] || sc_refuse "${d} is a symbolic link"
  mkdir -p "${d}"
  [[ -O "${d}" ]] || sc_refuse "${d} is owned by another user"
  chmod 700 "${d}"
}

# sc_set_sbt_runtime_dir: sbt in a sandbox needs XDG_RUNTIME_DIR. Set it only when it is unset and
# /run/user/<uid> is missing.
sc_set_sbt_runtime_dir() {
  if [[ -z "${XDG_RUNTIME_DIR:-}" && ! -d "/run/user/$(id -u)" ]]; then
    XDG_RUNTIME_DIR="/tmp/sbt-run-$(id -u)"
    mkdir -p "${XDG_RUNTIME_DIR}"
    chmod 700 "${XDG_RUNTIME_DIR}"
    export XDG_RUNTIME_DIR
  fi
}

# sc_record_value FILE KEY: the value of KEY in a key=value record (first match, exact key).
sc_record_value() {
  local line
  line="$(grep -m1 -E "^$2=" "$1" || true)"
  printf '%s' "${line#*=}"
}
