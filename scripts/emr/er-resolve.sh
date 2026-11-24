#!/usr/bin/env bash
# er-resolve.sh: run entity resolution (`resolve`) on the EMR primary node, on local paths. It is the
# body of the entity-resolution EMR step, started through scripts/emr/fetch-and-run.sh and
# command-runner.jar. It is not meant to be run by hand and an agent never runs it.
#
# Usage:
#   er-resolve.sh --jar S3_URI --jar-sha256 HEX64 --source-prefix S3_URI --snapshot LABEL --run-seg SEGMENT
#                 --jobs JOB_DIR[,JOB_DIR...] --out-s3 S3_URI [--max-seconds N] [--heap-mb N]
#
# Why it exists: entity resolution reads and writes only local paths (modules/entity-resolution/README.md,
# "Commands": `resolve --chain-root <chain dir> [--out <dir>]`, `--chain-root` holds
# `jNN-*/snapshot=*/run=*/`). The Hadoop jobs wrote to S3, so this wrapper
#   1. copies the run directory <source-prefix>/<job>/snapshot=<snapshot>/run=<run-seg>/ of each job in
#      --jobs from S3 to a chain directory on the node (the layout `--chain-root` expects, one run for
#      each job, so nothing is ambiguous),
#   2. runs `java -cp <er jar> org.scholarchain.entityresolution.cli.Main resolve --chain-root <chain>
#      --out <local dir>` (no --run-id and no --adjudications: the run ID is derived from the policy and
#      the chain run names, and no model is called). The java is /usr/lib/jvm/jre-17/bin/java, else
#      $JAVA_HOME/bin/java, else java on PATH, because the bare java of the EMR 7.14.0 primary node is
#      Java 8. The preflight stops when its major version is below 17 (decision K17),
#   3. copies the output back to --out-s3, which must hold no object yet (nothing is overwritten), and
#      checks that the object count and the byte total there equal the local ones.
# No entity-resolution code is changed (decision A8). The ER jar is the assembly of
# `entityResolution/assembly` (sbt packageJobs), copied from the artifacts bucket and checked against
# the package record's sha256.
#
# Reads from S3 are retried (three tries, each under the remaining time). Writes are not retried: the
# upload is one attempt (AWS_MAX_ATTEMPTS=1), and a failed upload leaves a partial prefix that the
# next run refuses until the human clears it. The whole wrapper stops after --max-seconds (default 3300,
# below the state machine's 3600 second per-step timeout).
#
# Memory: `resolve` holds the mention and work tables in memory (README: -Xmx8g for tier-main, -Xmx7g was
# enough for tier-small). The default heap is 70 percent of the node's memory, printed at the start; the
# wrapper refuses a --heap-mb above 85 percent. The step runs on the PRIMARY node, which also runs the
# Hadoop daemons.
#
# Disk: the chain inputs are copied in full. The wrapper refuses when the free space of its work
# directory is below the input size plus 1 GiB (a guard, not a measured need: the output of tier-small
# was 2.1 GB).
#
# Output: STEP markers and RESULT: PASS or RESULT: FAIL on the last line. No bucket name or account
# number is printed.
# Exit codes: 0 PASS; 1 a step failed (copy, resolve exit code 1, the time limit, the upload check);
#             2 REFUSED or refused-class (bad arguments, a missing tool, a non-empty destination, too
#             little disk or memory, or resolve's own refusal, exit code 2). The java version gate (java
#             below 17 or an unreadable version) and resolve's refusal print RESULT: FAIL, not REFUSED,
#             and still exit 2.
# Rollback: the work directory is removed on exit. S3 holds a new prefix only; delete it by hand to rerun.
#
# Credentials and the agent refusal (decisions U1, review finding 9): this wrapper runs on the EMR node,
# where the AWS CLI uses the node's instance profile. AWS_PROFILE is therefore EMPTY on the node, and
# that is legitimate: no profile is required or checked here. The wrapper refuses only inside an agent
# session (CLAUDECODE set), because it writes to S3.

set -euo pipefail

if [[ -n "${CLAUDECODE:-}" ]]; then
  echo "RESULT: REFUSED this wrapper runs on the EMR node: run it in a plain shell, not inside an agent session" >&2
  exit 2
fi

readonly DEFAULT_MAX_SECONDS=3300
readonly DISK_MARGIN_BYTES=1073741824
jar_uri=""
jar_sha=""
source_prefix=""
snapshot=""
run_seg=""
jobs_csv=""
out_s3=""
max_seconds="${DEFAULT_MAX_SECONDS}"
heap_mb=""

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
    --source-prefix)
      [[ $# -ge 2 ]] || refuse "--source-prefix needs a value"
      source_prefix="$2"
      shift 2
      ;;
    --snapshot)
      [[ $# -ge 2 ]] || refuse "--snapshot needs a value"
      snapshot="$2"
      shift 2
      ;;
    --run-seg)
      [[ $# -ge 2 ]] || refuse "--run-seg needs a value"
      run_seg="$2"
      shift 2
      ;;
    --jobs)
      [[ $# -ge 2 ]] || refuse "--jobs needs a value"
      jobs_csv="$2"
      shift 2
      ;;
    --out-s3)
      [[ $# -ge 2 ]] || refuse "--out-s3 needs a value"
      out_s3="$2"
      shift 2
      ;;
    --max-seconds)
      [[ $# -ge 2 ]] || refuse "--max-seconds needs a value"
      max_seconds="$2"
      shift 2
      ;;
    --heap-mb)
      [[ $# -ge 2 ]] || refuse "--heap-mb needs a value"
      heap_mb="$2"
      shift 2
      ;;
    -h | --help)
      sed -n '2,/^$/p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
      exit 0
      ;;
    *) refuse "unknown argument: $1" ;;
  esac
done

printf 'STEP 1/7 preflight: arguments, tools, memory\n'
[[ "${jar_uri}" == s3://* && "${source_prefix}" == s3://* && "${out_s3}" == s3://* ]] || refuse "--jar, --source-prefix and --out-s3 must be s3:// URIs"
[[ "${jar_sha}" =~ ^[0-9a-f]{64}$ ]] || refuse "--jar-sha256 must be 64 lower-case hex digits"
[[ "${snapshot}" =~ ^[A-Za-z0-9._-]+$ ]] || refuse "--snapshot has characters outside letters, digits, dot, underscore, hyphen"
[[ "${run_seg}" =~ ^sc-run-v1-[0-9a-f]{64}$ ]] || refuse "--run-seg must look like sc-run-v1-<64 hex digits>"
[[ "${max_seconds}" =~ ^[0-9]+$ && "${max_seconds}" -ge 60 ]] || refuse "--max-seconds must be an integer of at least 60"
[[ -n "${jobs_csv}" ]] || refuse "--jobs is required"
IFS=',' read -r -a jobs <<< "${jobs_csv}"
for job in "${jobs[@]}"; do
  [[ "${job}" =~ ^j0[1-9]-[a-z0-9-]+$ ]] || refuse "a --jobs entry is not a Hadoop job directory name"
done
for tool in aws timeout sha256sum mktemp df find awk; do
  command -v "${tool}" > /dev/null 2>&1 || refuse "required tool not found: ${tool}"
done
# Choose the java binary (decision K17). The bare `java` on the EMR 7.14.0 primary node is Java 8, but the
# entity-resolution jar is class file version 61 (Java 17). Prefer the node's Java 17 runtime, then JAVA_HOME.
if [[ -x /usr/lib/jvm/jre-17/bin/java ]]; then
  java_bin="/usr/lib/jvm/jre-17/bin/java"
elif [[ -n "${JAVA_HOME:-}" && -x "${JAVA_HOME}/bin/java" ]]; then
  java_bin="${JAVA_HOME}/bin/java"
else
  java_bin="java"
  command -v java > /dev/null 2>&1 || refuse "required tool not found: java"
fi
# Version gate: java -version writes to stderr. The line with `version "` is like `openjdk version "1.8.0_402"`
# or `openjdk version "17.0.9" 2023-10-17`; a `Picked up _JAVA_OPTIONS ...` line may come before it. Major 8
# is printed as 1.8, so for "1.x" the major is x.
java_out="$("${java_bin}" -version 2>&1 || true)"
java_line=""
java_major=""
while IFS= read -r line || [[ -n "${line}" ]]; do
  if [[ "${line}" =~ version\ \"([0-9]+)(\.([0-9]+))? ]]; then
    java_line="${line}"
    java_major="${BASH_REMATCH[1]}"
    if [[ "${java_major}" == "1" ]]; then
      java_major="${BASH_REMATCH[3]:-}"
    fi
    break
  fi
done <<< "${java_out}"
if [[ -z "${java_line}" ]]; then
  java_line="${java_out%%$'\n'*}"
fi
if [[ ! "${java_major}" =~ ^[0-9]+$ || "${java_major}" -lt 17 ]]; then
  fail "java at ${java_bin} is not Java 17 or newer (version line: ${java_line:-none}); the jar needs class file version 61" 2
fi
printf 'java %s (major %s)\n' "${java_bin}" "${java_major}"
mem_total_mb="$(awk '/^MemTotal:/ {print int($2 / 1024)}' /proc/meminfo)"
[[ -n "${mem_total_mb}" && "${mem_total_mb}" -gt 0 ]] || refuse "could not read the node's memory"
if [[ -z "${heap_mb}" ]]; then
  heap_mb=$((mem_total_mb * 70 / 100))
fi
[[ "${heap_mb}" =~ ^[0-9]+$ && "${heap_mb}" -ge 512 ]] || refuse "--heap-mb must be an integer of at least 512"
[[ "${heap_mb}" -le $((mem_total_mb * 85 / 100)) ]] || refuse "--heap-mb ${heap_mb} is above 85 percent of the node's ${mem_total_mb} MB"
printf 'node memory %s MB, java heap %s MB\n' "${mem_total_mb}" "${heap_mb}"

deadline=$((SECONDS + max_seconds))
left_s=0
# check_time: sets left_s to the seconds that are left, and fails when none are.
check_time() {
  left_s=$((deadline - SECONDS))
  [[ "${left_s}" -gt 0 ]] || fail "the ${max_seconds} second limit of the wrapper is used up"
}
# aws_read ARGS...: a read call, up to three tries, each under the time that is left.
aws_read() {
  local attempt rc=0
  for attempt in 1 2 3; do
    check_time
    rc=0
    timeout "${left_s}" aws --cli-read-timeout 60 --cli-connect-timeout 10 "$@" && return 0 || rc=$?
    [[ "${attempt}" -lt 3 ]] && sleep $((attempt * 2))
  done
  return "${rc}"
}
# split_s3 URI: sets s3_bucket and s3_key (the key without a trailing slash).
split_s3() {
  local rest="${1#s3://}"
  s3_bucket="${rest%%/*}"
  s3_key="${rest#*/}"
  s3_key="${s3_key%/}"
  [[ -n "${s3_bucket}" && -n "${s3_key}" && "${rest}" == */* ]] || refuse "an s3:// URI needs a bucket and a key prefix"
}
# remote_totals URI: prints "<objects> <bytes>" of every object under the prefix URI/ (reads, retried).
remote_totals() {
  local listing
  listing="$(aws_read s3 ls --recursive --summarize "$1/")" || return 1
  awk '/Total Objects:/ {o = $3} /Total Size:/ {s = $3} END {printf "%d %d\n", o, s}' <<< "${listing}"
}
# local_totals DIR: prints "<files> <bytes>".
local_totals() {
  find "$1" -type f -printf '%s\n' | awk '{n++; s += $1} END {printf "%d %d\n", n, s}'
}

if [[ -d /mnt && -w /mnt ]]; then
  work_dir="$(mktemp -d /mnt/scholarchain-er.XXXXXX)"
else
  work_dir="$(mktemp -d)"
fi
trap 'rm -rf "${work_dir}"' EXIT
chain_dir="${work_dir}/chain"
out_dir="${work_dir}/resolve-out"
jar_file="${work_dir}/er.jar"
mkdir -p "${chain_dir}"

printf 'STEP 2/7 fetch: the entity-resolution jar, and its sha256 against the package record\n'
aws_read s3 cp --only-show-errors "${jar_uri}" "${jar_file}" || fail "could not copy the jar after 3 tries"
got_sha="$(sha256sum "${jar_file}" | cut -d' ' -f1)"
[[ "${got_sha}" == "${jar_sha}" ]] || fail "the jar's sha256 differs from the package record: refusing to run it"

printf 'STEP 3/7 destination: it must hold no object\n'
split_s3 "${out_s3}"
out_bucket="${s3_bucket}"
out_key="${s3_key}"
existing="$(aws_read s3api list-objects-v2 --bucket "${out_bucket}" --prefix "${out_key}/" --max-keys 1 --query KeyCount --output text)" \
  || fail "could not list the destination"
[[ "${existing}" == "0" ]] || refuse "the destination already holds objects: entity resolution never overwrites (delete it by hand to rerun)"

printf 'STEP 4/7 inputs: sizes of the chain directories, then free disk\n'
split_s3 "${source_prefix}"
src_bucket="${s3_bucket}"
src_key="${s3_key}"
total_in_bytes=0
declare -A want_objects=()
declare -A want_bytes=()
for job in "${jobs[@]}"; do
  src="s3://${src_bucket}/${src_key}/${job}/snapshot=${snapshot}/run=${run_seg}"
  totals="$(remote_totals "${src}")" || fail "could not list the run directory of ${job}"
  read -r n b <<< "${totals}"
  [[ "${n}" -gt 0 ]] || refuse "the run directory of ${job} holds no object (did the Hadoop step of that job succeed?)"
  want_objects["${job}"]="${n}"
  want_bytes["${job}"]="${b}"
  total_in_bytes=$((total_in_bytes + b))
  printf 'input %s objects=%s bytes=%s\n' "${job}" "${n}" "${b}"
done
free_bytes="$(df --output=avail -B1 "${work_dir}" | tail -n 1 | tr -d ' ')"
printf 'chain input %s bytes, free disk %s bytes\n' "${total_in_bytes}" "${free_bytes}"
[[ "${free_bytes}" -ge $((total_in_bytes + DISK_MARGIN_BYTES)) ]] || refuse "too little free disk for the chain input plus a 1 GiB margin"

printf 'STEP 5/7 copy-in: S3 to the node\n'
for job in "${jobs[@]}"; do
  src="s3://${src_bucket}/${src_key}/${job}/snapshot=${snapshot}/run=${run_seg}"
  dst="${chain_dir}/${job}/snapshot=${snapshot}/run=${run_seg}"
  mkdir -p "${dst}"
  aws_read s3 sync --only-show-errors "${src}/" "${dst}/" || fail "could not copy ${job} to the node"
  read -r ln lb <<< "$(local_totals "${dst}")"
  [[ "${ln}" == "${want_objects[${job}]}" && "${lb}" == "${want_bytes[${job}]}" ]] \
    || fail "the copy of ${job} differs from S3 (files ${ln} of ${want_objects[${job}]}, bytes ${lb} of ${want_bytes[${job}]})"
done

printf 'STEP 6/7 resolve: org.scholarchain.entityresolution.cli.Main resolve (heap %s MB)\n' "${heap_mb}"
rc=0
check_time
(
  cd "${work_dir}"
  timeout "${left_s}" "${java_bin}" "-Xmx${heap_mb}m" -XX:+ExitOnOutOfMemoryError -cp "${jar_file}" \
    org.scholarchain.entityresolution.cli.Main resolve --chain-root "${chain_dir}" --out "${out_dir}"
) || rc=$?
case "${rc}" in
  0) ;;
  2) fail "resolve refused its options or inputs (exit code 2)" 2 ;;
  124) fail "resolve hit the time limit and was stopped" ;;
  *) fail "resolve failed with exit code ${rc} (exit 137 or 3 can mean the heap was too small)" ;;
esac
[[ -d "${out_dir}/assignments" && -f "${out_dir}/summary.json" ]] || fail "the output has no assignments/ directory or summary.json"

printf 'STEP 7/7 copy-out: the output to S3, then a count and byte check\n'
read -r out_files out_bytes <<< "$(local_totals "${out_dir}")"
printf 'output files=%s bytes=%s\n' "${out_files}" "${out_bytes}"
check_time
AWS_MAX_ATTEMPTS=1 timeout "${left_s}" aws --cli-read-timeout 60 --cli-connect-timeout 10 s3 sync --only-show-errors "${out_dir}/" "${out_s3%/}/" \
  || fail "the upload failed: the destination may hold a partial copy (delete it by hand before a rerun)"
totals="$(remote_totals "${out_s3%/}")" || fail "could not list the uploaded output"
read -r rn rb <<< "${totals}"
[[ "${rn}" == "${out_files}" && "${rb}" == "${out_bytes}" ]] \
  || fail "the uploaded output differs from the local one (objects ${rn} of ${out_files}, bytes ${rb} of ${out_bytes})"
printf 'RESULT: PASS entity resolution wrote %s objects (%s bytes) to the resolved prefix\n' "${rn}" "${rb}"
