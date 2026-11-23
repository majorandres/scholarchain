#!/usr/bin/env bash
# hadoop-job.sh: run one Hadoop MapReduce job of modules/hadoop on the EMR primary node. It is the
# body of one EMR step, started through scripts/emr/fetch-and-run.sh and command-runner.jar. It is
# not meant to be run by hand and an agent never runs it.
#
# Usage:
#   hadoop-job.sh --jar S3_URI --jar-sha256 HEX64 --class MAIN_CLASS [--max-seconds N] -- JOB_ARGS...
#
# Why it exists: `hadoop jar` reads a local jar only (it does not read an s3:// URI), so the wrapper
# copies the assembly jar from the artifacts bucket to the node, checks its sha256 against the
# package record, and then runs the documented command of modules/hadoop/README.md ("EMR"):
#   hadoop jar <jar> org.scholarchain.hadoop.<Job> <generic options> <job options>
# JOB_ARGS are passed through unchanged, so `-D name=value` generic options (they go first) and the
# job's own `--name value` options come from the stage-argument file and nowhere else. The jobs read
# and write s3:// paths themselves (EMRFS). The wrapper adds no option of its own.
#
# Reads from S3 are retried (three tries, each under a timeout). Nothing is written to S3 here; the job
# writes its own output below its --output-base. The job runs under `timeout` (default 3300 seconds,
# a little below the 3600 seconds of the state machine's per-step timeout) so a runaway job is
# killed on the node, not only abandoned by the state machine.
#
# Output: STEP markers, then RESULT: PASS or RESULT: FAIL on the last line. No bucket name, account
# number or secret is printed by this script (the job prints its own paths in the step log).
# Exit codes: 0 PASS; 1 a step failed (fetch, hash, the job's own exit code 1, the time limit);
#             2 REFUSED (bad arguments, a missing tool, or the job's own refusal, exit code 2).
# Rollback: the job writes a new run=<segment> directory below its output base and never overwrites
# one; Hadoop refuses an existing output path. Nothing is deleted here.
#
# Credentials and the agent refusal (decisions U1, review finding 9): this wrapper runs on the EMR node,
# where the AWS CLI uses the node's instance profile. AWS_PROFILE is therefore EMPTY on the node, and
# that is legitimate: no profile is required or checked here. The wrapper refuses only inside an agent
# session (CLAUDECODE set), because it can write to S3 through the job.

set -euo pipefail

if [[ -n "${CLAUDECODE:-}" ]]; then
  echo "RESULT: REFUSED this wrapper runs on the EMR node: run it in a plain shell, not inside an agent session" >&2
  exit 2
fi

readonly DEFAULT_MAX_SECONDS=3300
jar_uri=""
jar_sha=""
main_class=""
max_seconds="${DEFAULT_MAX_SECONDS}"

fail() {
  printf 'RESULT: FAIL %s\n' "$1" >&2
  exit "${2:-1}"
}
refuse() {
  printf 'RESULT: REFUSED %s\n' "$1" >&2
  exit 2
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --jar)
      [[ $# -ge 2 ]] || refuse "--jar needs a value"
      jar_uri="$2"
      shift 2
      ;;
    --jar-sha256)
      [[ $# -ge 2 ]] || refuse "--jar-sha256 needs a value"
      jar_sha="$2"
      shift 2
      ;;
    --class)
      [[ $# -ge 2 ]] || refuse "--class needs a value"
      main_class="$2"
      shift 2
      ;;
    --max-seconds)
      [[ $# -ge 2 ]] || refuse "--max-seconds needs a value"
      max_seconds="$2"
      shift 2
      ;;
    -h | --help)
      sed -n '2,/^$/p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
      exit 0
      ;;
    --)
      shift
      break
      ;;
    *) refuse "unknown argument before --: $1" ;;
  esac
done

printf 'STEP 1/4 preflight: arguments and tools\n'
[[ "${jar_uri}" == s3://* ]] || refuse "--jar must be an s3:// URI"
[[ "${jar_sha}" =~ ^[0-9a-f]{64}$ ]] || refuse "--jar-sha256 must be 64 lower-case hex digits"
[[ "${main_class}" =~ ^org\.scholarchain\.hadoop\.[A-Za-z0-9]+$ ]] || refuse "--class must be an org.scholarchain.hadoop class"
[[ "${max_seconds}" =~ ^[0-9]+$ && "${max_seconds}" -ge 60 ]] || refuse "--max-seconds must be an integer of at least 60"
for tool in aws hadoop timeout sha256sum mktemp; do
  command -v "${tool}" > /dev/null 2>&1 || refuse "required tool not found: ${tool}"
done

work_dir="$(mktemp -d)"
trap 'rm -rf "${work_dir}"' EXIT
jar_file="${work_dir}/job.jar"

printf 'STEP 2/4 fetch: copying the job jar from the artifacts bucket\n'
tries=0
until timeout 300 aws --cli-read-timeout 60 --cli-connect-timeout 10 s3 cp --only-show-errors "${jar_uri}" "${jar_file}"; do
  tries=$((tries + 1))
  [[ "${tries}" -lt 3 ]] || fail "could not copy the jar after 3 tries"
  sleep $((tries * 2))
done

printf 'STEP 3/4 verify: sha256 of the jar against the package record\n'
got_sha="$(sha256sum "${jar_file}" | cut -d' ' -f1)"
[[ "${got_sha}" == "${jar_sha}" ]] || fail "the jar's sha256 differs from the package record: refusing to run it"

printf 'STEP 4/4 run: %s (limit %s seconds)\n' "${main_class}" "${max_seconds}"
rc=0
timeout "${max_seconds}" hadoop jar "${jar_file}" "${main_class}" "$@" || rc=$?
case "${rc}" in
  0) printf 'RESULT: PASS %s finished\n' "${main_class}" ;;
  2) fail "${main_class} refused its options or inputs (exit code 2)" 2 ;;
  124) fail "${main_class} hit the ${max_seconds} second limit and was stopped" ;;
  *) fail "${main_class} failed with exit code ${rc}" ;;
esac
