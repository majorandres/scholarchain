#!/usr/bin/env bash
# set-approved-commit.sh: replace the approvedCommit placeholder in every experiment manifest with a real
# commit. HUMAN USE, after committing the phase. Local only: no AWS call.
#
# Usage:
#   experiments/scripts/set-approved-commit.sh COMMIT_SHA
#
# The committed manifests carry the placeholder (forty zeros) because a manifest cannot name the commit
# that contains it. The human commits the phase, runs this with that commit's SHA, and commits the
# result. run-experiment.sh then accepts the manifests (the approved commit is an ancestor of HEAD).
# It refuses a SHA that is not a commit, not HEAD or an ancestor of HEAD, or a manifest whose
# approvedCommit is not the placeholder (an approved manifest is never rewritten).
# Exit codes: 0 done; 1 a step failed; 2 refused; 3 bad usage.
# Rollback: git checkout -- experiments/manifests

set -euo pipefail

placeholder="0000000000000000000000000000000000000000"
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"

[[ $# -eq 1 ]] || {
  echo "RESULT: FAIL usage: set-approved-commit.sh COMMIT_SHA" >&2
  exit 3
}
sha="$1"
[[ "${sha}" =~ ^[0-9a-f]{7,40}$ ]] || {
  echo "RESULT: FAIL usage: the argument must be a hex commit SHA (7 to 40 characters)" >&2
  exit 3
}
[[ -z "${CLAUDECODE:-}" ]] || {
  echo "RESULT: REFUSED this rewrites approved manifests: the human runs it in a plain shell" >&2
  exit 2
}
git -C "${root}" cat-file -e "${sha}^{commit}" 2> /dev/null || {
  echo "RESULT: REFUSED ${sha} is not a commit in this repository" >&2
  exit 2
}
git -C "${root}" merge-base --is-ancestor "${sha}" HEAD || {
  echo "RESULT: REFUSED ${sha} is not HEAD or an ancestor of HEAD" >&2
  exit 2
}
shopt -s nullglob
files=("${root}"/experiments/manifests/*.json)
[[ ${#files[@]} -gt 0 ]] || {
  echo "RESULT: FAIL no manifests found" >&2
  exit 1
}
for f in "${files[@]}"; do
  grep -q "\"approvedCommit\": \"${placeholder}\"" "${f}" || {
    echo "RESULT: REFUSED $(basename "${f}") does not carry the placeholder: nothing was changed" >&2
    exit 2
  }
done
for f in "${files[@]}"; do
  sed -i "s/\"approvedCommit\": \"${placeholder}\"/\"approvedCommit\": \"${sha}\"/" "${f}"
  echo "set approvedCommit in $(basename "${f}")"
done
echo "RESULT: PASS ${#files[@]} manifests updated; review with git diff, then commit"
