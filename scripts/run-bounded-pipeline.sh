#!/usr/bin/env bash
# run-bounded-pipeline.sh: start the Step Functions batch pipeline on the running EMR cluster for one
# bounded slice of the dataset, wait for it with a bounded timeout, and record the run. HUMAN USE ONLY,
# with the admin profile, in a plain shell.
#
# Usage:
#   scripts/run-bounded-pipeline.sh --profile NAME --slice SLICE [--run-label LABEL] [--package-record FILE]
#                                   [--timeout-seconds N] [--poll-seconds N] [--stop-on-timeout] [--out-dir DIR]
#   scripts/run-bounded-pipeline.sh --stage-args-dir DIR --slice SLICE [same options]
#   scripts/run-bounded-pipeline.sh --upload-only [--package-record FILE] [--out-dir DIR]
#
# What the pipeline is (decision H2): one EMR step for each job, in the order of the state machine
# (infra/terraform/modules/workflow, root output pipeline_stages):
#   j01-dblp-extract, j02-source-normalize, j03-exact-identifier-index, j04-exact-identifier-join,
#   j07-publication-team, j08-coauthor-pair-expansion, j05-blocking-key, j06-candidate-join,
#   j09-graph-candidate-export (the Hadoop jobs of modules/hadoop/README.md), entity-resolution
#   (modules/entity-resolution/README.md, on local paths through scripts/emr/er-resolve.sh), spark
#   (modules/spark/README.md, "EMR"), then exports (ExportsMain, decision K27: it finds the Spark run by
#   its --out, --j09 and --er and writes load-manifest.json at the run root and the files under
#   export/). The loader (Neptune, DynamoDB, S3) is NOT a step: see NEXT-STEP.
#
# The stage arguments are JSON files, one for each step, named <step>.json, in the profile directory
# scripts/emr/stage-args/<profile>/ (--profile) or in --stage-args-dir. Each file is an array of strings
# that become the command-runner.jar arguments of its step. The profiles:
#   enriched    DBLP tier file plus the three fetched tier-main enrichment sources (slice tier-main only)
#   dblp-only   a DBLP tier file alone, any slice; the j02 step is a recorded no-op (Phase 14 AP7 uses this)
# --slice names the DBLP tier file: s3://<raw bucket>/<raw prefix>/dblp/<dblp snapshot label>/subsets/<SLICE>/dblp-<SLICE>.xml.bz2
# (datasets/dataset-manifest.yaml, s3_prefixes), for example tier-small or tier-main. Nothing in the
# stage-argument files names a tier size.
#
# Placeholders in the strings are filled in memory only: @BUCKET_<PURPOSE>@ (RAW, CURATED, GRAPH, RAG,
# ARTIFACTS, REPORTS, LOGS; the bucket names, which hold the account number and are never printed),
# @PREFIX_RAW@, @PREFIX_HADOOP@, @PREFIX_RESOLVED@, @PREFIX_GRAPH@ (the storage prefixes of core's
# scholarchain-defaults.conf, without slashes; the ECS tasks use the same ones), @SLICE@, @SNAPSHOT_DBLP@
# (the DBLP snapshot label of the dataset manifest), @RUN_HEX@ and @RUN_SEG@ (the run: sha256 of the
# commit, run label, slice, manifest values and the stage-argument files; run ID sc-run:v1:@RUN_HEX@, directory
# segment sc-run-v1-@RUN_HEX@), @JAR_HADOOP@, @JAR_ER@, @JAR_SPARK@ and @JAR_HADOOP_SHA256@,
# @JAR_ER_SHA256@ (the jars this script uploads to the artifacts bucket under jars/<tag>/), @VECTOR_BUCKET@,
# @TABLE_PREFIX@, @COMMIT@, @COMMIT12@, @RUN_LABEL@ and @REGION@. A string that is exactly
# @WRAPPER:<name>@ becomes the bootstrap of a wrapper step (bash -c scripts/emr/fetch-and-run.sh text,
# the wrapper's S3 URI under wrappers/<tag>/ and its sha256): the node copies the wrapper, checks its
# sha256 and runs it. A placeholder left unresolved is refused. Before the start, every raw input named
# by --input, --openalex, --crossref or --orcid is checked to exist (head-object), and every snapshot
# label named by --snapshot, --input-snapshots or --snapshot-<source> must appear verbatim in the dataset
# manifest.
#
# --upload-only uploads the three jars and the two wrappers and stops (the "upload" of the Phase 14 AP7
# sequence); a later run skips an object that is already there with the same size.
#
# The load into Neptune, DynamoDB and S3 is NOT a step here. It is the loader ECS task (storage
# LoadMain), which needs the runtime toggle (Neptune, the ECS cluster) and is run by the human after
# this script reports SUCCEEDED. The script prints the next step; infra/terraform/README.md has the
# exact commands. A failed execution is recorded and never retried.
#
# Required environment (names only; never printed):
#   AWS_PROFILE                       must be scholarchain (the human's admin profile)
#   SCHOLARCHAIN_STATE_BUCKET         name of the state bucket (output of infra/terraform/bootstrap)
#   SCHOLARCHAIN_RECORDS_DIR          default for --out-dir and the package record (default /tmp/scholarchain-records)
#   SCHOLARCHAIN_TF_TIMEOUT_SECONDS   bound of each terraform call (init, output); default 7200
#   AWS_REGION                        used only when terraform.tfvars names no region (no fixed fallback)
#   Prerequisites: git, terraform, aws CLI v2, jq, sha256sum, timeout. The EMR cluster must be up
#   (analytics_enabled on, applied with a signed plan) and WAITING or RUNNING, except for --upload-only.
#
# Output: OUT_DIR/pipeline-record.json (OUT_DIR/upload-record.json with --upload-only). Markers: STEP,
# STATUS, PIPELINE-RECORD, UPLOAD-RECORD, NEXT-STEP, RESULT.
# Exit codes: 0 PASS (execution SUCCEEDED, or the upload finished); 1 a step failed before the execution
#             started; 2 REFUSED; 3 bad usage; 4 the execution ended FAILED, TIMED_OUT or ABORTED
#             (recorded); 5 the wait timed out and the execution is still RUNNING (recorded; the EMR
#             cluster keeps costing money: stop it with the command printed, or pass --stop-on-timeout).
# Rollback: starting an execution writes only to the pipeline's own S3 output prefixes and the EMR
#           cluster. Nothing is deleted. To stop a running execution:
#           aws stepfunctions stop-execution --execution-arn <the ARN is not printed; use the console>
#           or re-run with --stop-on-timeout. Outputs of a failed run stay for diagnosis; a rerun needs a
#           new --run-label (the run ID, and so every output directory, changes with it).

set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=scripts/lib/common.sh
source "${script_dir}/lib/common.sh"
repo_root="$(sc_repo_root "${BASH_SOURCE[0]}")"
env_dir="${repo_root}/infra/terraform/envs/course"
manifest="${repo_root}/datasets/dataset-manifest.yaml"
core_conf="${repo_root}/modules/core/src/main/resources/scholarchain-defaults.conf"
emr_dir="${repo_root}/scripts/emr"
readonly EXIT_EXEC_FAILED=4
readonly EXIT_STILL_RUNNING=5
readonly MAX_INPUT_BYTES=200000

profile=""
stage_args_dir=""
slice=""
upload_only="no"
run_label=""
package_record=""
timeout_s=7200
poll_s=30
stop_on_timeout="no"
out_dir="${SCHOLARCHAIN_RECORDS_DIR:-/tmp/scholarchain-records}"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --profile)
      [[ $# -ge 2 ]] || sc_usage_error "--profile needs a value"
      profile="$2"
      shift 2
      ;;
    --stage-args-dir)
      [[ $# -ge 2 ]] || sc_usage_error "--stage-args-dir needs a value"
      stage_args_dir="$2"
      shift 2
      ;;
    --slice)
      [[ $# -ge 2 ]] || sc_usage_error "--slice needs a value"
      slice="$2"
      shift 2
      ;;
    --upload-only)
      upload_only="yes"
      shift
      ;;
    --run-label)
      [[ $# -ge 2 ]] || sc_usage_error "--run-label needs a value"
      run_label="$2"
      shift 2
      ;;
    --package-record)
      [[ $# -ge 2 ]] || sc_usage_error "--package-record needs a value"
      package_record="$2"
      shift 2
      ;;
    --timeout-seconds)
      [[ $# -ge 2 ]] || sc_usage_error "--timeout-seconds needs a value"
      timeout_s="$2"
      shift 2
      ;;
    --poll-seconds)
      [[ $# -ge 2 ]] || sc_usage_error "--poll-seconds needs a value"
      poll_s="$2"
      shift 2
      ;;
    --stop-on-timeout)
      stop_on_timeout="yes"
      shift
      ;;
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
if [[ "${upload_only}" == "no" ]]; then
  [[ -n "${profile}" || -n "${stage_args_dir}" ]] || sc_usage_error "--profile (or --stage-args-dir) is required"
  [[ -z "${profile}" || -z "${stage_args_dir}" ]] || sc_usage_error "give --profile or --stage-args-dir, not both"
  [[ -n "${slice}" ]] || sc_usage_error "--slice is required (for example tier-small or tier-main)"
  [[ "${slice}" =~ ^[a-z0-9][a-z0-9-]*$ ]] || sc_usage_error "--slice may contain only lower-case letters, digits and hyphens"
  if [[ -n "${profile}" ]]; then
    [[ "${profile}" =~ ^[a-z0-9-]+$ ]] || sc_usage_error "--profile may contain only lower-case letters, digits and hyphens"
    stage_args_dir="${emr_dir}/stage-args/${profile}"
  fi
fi
[[ "${timeout_s}" =~ ^[0-9]+$ && "${poll_s}" =~ ^[0-9]+$ && "${poll_s}" -ge 5 ]] || sc_usage_error "--timeout-seconds and --poll-seconds must be integers (poll at least 5)"
[[ -n "${package_record}" ]] || package_record="${out_dir}/package-record.json"

sc_step "1/8 preflight" "agent session, profile, tools, inputs"
sc_require_human_write
[[ -n "${SCHOLARCHAIN_STATE_BUCKET:-}" ]] || sc_refuse "SCHOLARCHAIN_STATE_BUCKET is not set"
sc_need_tool git terraform aws jq sha256sum timeout
[[ "$(sc_tree_state "${repo_root}")" == "clean" ]] || sc_refuse "the tree is dirty: commit or clean it (the record names the commit)"
commit="$(git -C "${repo_root}" rev-parse HEAD)"
tag="${commit:0:12}"
[[ -n "${run_label}" ]] || run_label="bounded-${tag}-$(date -u +%Y%m%d)"
[[ "${run_label}" =~ ^[A-Za-z0-9._-]+$ ]] || sc_usage_error "--run-label may contain only letters, digits, dot, underscore, hyphen"
if [[ "${upload_only}" == "no" ]]; then
  [[ -d "${stage_args_dir}" ]] || sc_refuse "stage-argument directory not found: ${stage_args_dir}"
  if [[ -f "${stage_args_dir}/profile.json" ]]; then
    jq -e '.slices == null or (.slices | type == "array")' "${stage_args_dir}/profile.json" > /dev/null || sc_refuse "profile.json is malformed"
    if [[ "$(jq -c '.slices' "${stage_args_dir}/profile.json")" != "null" ]]; then
      jq -e --arg s "${slice}" '.slices | index($s) != null' "${stage_args_dir}/profile.json" > /dev/null \
        || sc_refuse "the profile does not allow slice ${slice} (it allows: $(jq -r '.slices | join(", ")' "${stage_args_dir}/profile.json"))"
    fi
  fi
fi
[[ -f "${package_record}" ]] || sc_refuse "package record not found: ${package_record} (run scripts/package.sh on a clean tree)"
[[ "$(jq -r '.tree' "${package_record}")" == "clean" && "$(jq -r '.tag' "${package_record}")" == "${tag}" ]] \
  || sc_refuse "the package record must be clean and for tag ${tag}"
account_match="$(sc_account_matches_bootstrap)"
echo "matches the bootstrap state bucket: ${account_match}"
[[ "${account_match}" == "yes" ]] || sc_refuse "the caller's account does not match the bootstrap state bucket"

sc_step "2/8 dataset" "snapshot of datasets/dataset-manifest.yaml and the storage prefixes"
[[ -f "${manifest}" && -f "${core_conf}" ]] || sc_fail "missing ${manifest} or ${core_conf}"
manifest_sha="$(sc_sha256 "${manifest}")"
dblp_label="$(sed -n 's/^ *dblp_snapshot_label: *"\(.*\)" *$/\1/p' "${manifest}" | head -n 1)"
tier_main_sha="$(sed -n 's/^ *tier_main_input_sha256: *"\([0-9a-f]\{64\}\)".*/\1/p' "${manifest}" | head -n 1)"
[[ -n "${dblp_label}" ]] || sc_fail "no dblp_snapshot_label in the dataset manifest"
printf 'manifest sha256=%s dblp_snapshot=%s tier_main_input_sha256=%s\n' "${manifest_sha}" "${dblp_label}" "${tier_main_sha:-none}"
# prefix_of KEY: the storage prefix KEY of core's defaults (the prefixes { } block), without slashes.
prefix_of() {
  local p
  p="$(sed -n '/^ *prefixes *{/,/^ *}/p' "${core_conf}" | sed -n "s/^ *$1 *= *\"\\(.*\\)\" *\$/\\1/p" | head -n 1)"
  p="${p#/}"
  p="${p%/}"
  [[ -n "${p}" ]] || sc_fail "no storage prefix $1 in ${core_conf}"
  printf '%s' "${p}"
}
prefix_raw="$(prefix_of raw)"
prefix_hadoop="$(prefix_of hadoop)"
prefix_resolved="$(prefix_of resolved)"
prefix_graph="$(prefix_of graph)"
printf 'prefixes raw=%s hadoop=%s resolved=%s graph=%s\n' "${prefix_raw}" "${prefix_hadoop}" "${prefix_resolved}" "${prefix_graph}"

sc_step "3/8 terraform" "outputs: cluster, state machine, stages, buckets"
init_out="$(timeout "${SC_TF_TIMEOUT}" terraform -chdir="${env_dir}" init -input=false -reconfigure -backend-config="bucket=${SCHOLARCHAIN_STATE_BUCKET}" 2>&1)" || {
  printf '%s\n' "${init_out}" | sc_mask_registry >&2
  sc_fail "terraform init failed"
}
tf_out() { timeout "${SC_TF_TIMEOUT}" terraform -chdir="${env_dir}" output -json "$1" 2> /dev/null | jq -c '. // empty'; }
cluster_id="$(tf_out emr_cluster_id | jq -r '.')" || cluster_id=""
state_machine="$(tf_out state_machine_arn | jq -r '.')" || state_machine=""
buckets_json="$(tf_out bucket_names)" || buckets_json=""
stages_json="$(tf_out pipeline_stages)" || stages_json=""
vector_bucket="$(tf_out vector_bucket_name | jq -r '.')" || vector_bucket=""
table_prefix="$(tf_out name_prefix | jq -r '.')" || table_prefix=""
region="$(sed -n 's/^region *= *"\(.*\)"/\1/p' "${env_dir}/terraform.tfvars" | head -n 1)"
# No fixed Region fallback (review finding 19): the Region comes from terraform.tfvars or the environment.
region="${region:-${AWS_REGION:-${AWS_DEFAULT_REGION:-}}}"
[[ -n "${region}" ]] || sc_refuse "the Region is unknown: set region in infra/terraform/envs/course/terraform.tfvars, or AWS_REGION"
[[ -n "${buckets_json}" ]] || sc_refuse "the state has no bucket outputs"
if [[ "${upload_only}" == "no" ]]; then
  [[ -n "${cluster_id}" ]] || sc_refuse "no EMR cluster in the state: apply a signed plan with analytics on first"
  [[ -n "${state_machine}" && -n "${stages_json}" ]] || sc_refuse "the state has no state machine or pipeline_stages output (apply the signed plan of this commit first)"
  [[ -n "${vector_bucket}" && -n "${table_prefix}" ]] || sc_refuse "the state has no vector_bucket_name or name_prefix output"
  jq -e 'type == "array" and length > 0 and all(.[]; (.step | test("^[a-z0-9-]+$")) and (.args_key | test("^[A-Za-z0-9]+$")))' <<< "${stages_json}" > /dev/null \
    || sc_refuse "pipeline_stages is malformed"
  cluster_state="$(sc_aws_read emr describe-cluster --cluster-id "${cluster_id}" --query Cluster.Status.State --output text)" \
    || sc_fail "could not read the EMR cluster state"
  echo "EMR cluster state: ${cluster_state}"
  [[ "${cluster_state}" == "WAITING" || "${cluster_state}" == "RUNNING" ]] || sc_refuse "the EMR cluster is ${cluster_state}, not WAITING or RUNNING"
  # The files and the state machine's stage list must agree: a missing file, or a file no stage uses.
  while IFS= read -r step; do
    f="${stage_args_dir}/${step}.json"
    [[ -f "${f}" ]] || sc_refuse "missing stage arguments file for step ${step}: ${f}"
    jq -e 'type == "array" and length > 0 and all(.[]; type == "string")' "${f}" > /dev/null \
      || sc_refuse "${f} must be a non-empty JSON array of strings"
  done < <(jq -r '.[].step' <<< "${stages_json}")
  for f in "${stage_args_dir}"/*.json; do
    base="$(basename "${f}" .json)"
    [[ "${base}" == "profile" ]] && continue
    jq -e --arg s "${base}" 'any(.[]; .step == $s)' <<< "${stages_json}" > /dev/null \
      || sc_refuse "${f} is not a step of the state machine (steps: $(jq -r '[.[].step] | join(", ")' <<< "${stages_json}"))"
  done
fi

sc_step "4/8 upload" "jars and wrappers to the artifacts bucket (skipped when already there with the same size)"
artifacts_bucket="$(jq -r '.artifacts' <<< "${buckets_json}")"
declare -A jar_uri=()
declare -A jar_sha=()
declare -A wrapper_uri=()
declare -A wrapper_sha=()
# upload_one SRC KEY LABEL SHA: copy SRC to the artifacts bucket under KEY unless the same size is there.
upload_one() {
  local src="$1" key="$2" label="$3" sha="$4" size_remote
  size_remote="$(timeout 60 aws --cli-read-timeout 30 --cli-connect-timeout 10 s3api head-object --bucket "${artifacts_bucket}" --key "${key}" --query ContentLength --output text 2> /dev/null || true)"
  if [[ -n "${size_remote}" && "${size_remote}" == "$(stat -c %s "${src}")" ]]; then
    echo "${label}: already in the artifacts bucket under ${key%/*}/ (same size); not uploaded"
  else
    sc_aws_write s3 cp --only-show-errors --metadata "sha256=${sha}" "${src}" "s3://${artifacts_bucket}/${key}" \
      || sc_fail "upload of ${label} failed"
    echo "${label}: uploaded to the artifacts bucket under ${key%/*}/"
  fi
}
for pair in "hadoop:scholarchain-hadoop" "er:scholarchain-entity-resolution" "spark:scholarchain-spark"; do
  kind="${pair%%:*}"
  stem="${pair#*:}"
  rel="$(jq -r --arg s "${stem}-0.1.0" '.jars[] | select(.path | contains($s)) | .path' "${package_record}" | head -n 1)"
  want_sha="$(jq -r --arg s "${stem}-0.1.0" '.jars[] | select(.path | contains($s)) | .sha256' "${package_record}" | head -n 1)"
  [[ -n "${rel}" && -f "${repo_root}/${rel}" ]] || sc_refuse "the package record lists no ${kind} jar on disk (package again with scripts/package.sh)"
  [[ "$(sc_sha256 "${repo_root}/${rel}")" == "${want_sha}" ]] || sc_refuse "the ${kind} jar differs from the package record: package again"
  key="jars/${tag}/$(basename "${rel}")"
  upload_one "${repo_root}/${rel}" "${key}" "jar ${kind}" "${want_sha}"
  jar_uri["${kind}"]="s3://${artifacts_bucket}/${key}"
  jar_sha["${kind}"]="${want_sha}"
done
for name in hadoop-job.sh er-resolve.sh; do
  src="${emr_dir}/${name}"
  [[ -f "${src}" ]] || sc_fail "missing wrapper ${src}"
  digest="$(sc_sha256 "${src}")"
  key="wrappers/${tag}/${name}"
  upload_one "${src}" "${key}" "wrapper ${name}" "${digest}"
  wrapper_uri["${name}"]="s3://${artifacts_bucket}/${key}"
  wrapper_sha["${name}"]="${digest}"
done

if [[ "${upload_only}" == "yes" ]]; then
  sc_make_private_dir "${out_dir}"
  upload_record="${out_dir}/upload-record.json"
  jq -n --arg commit "${commit}" --arg tag "${tag}" --arg created "$(sc_utc_now)" \
    --arg jh "${jar_sha[hadoop]}" --arg je "${jar_sha[er]}" --arg js "${jar_sha[spark]}" \
    --arg wh "${wrapper_sha[hadoop-job.sh]}" --arg we "${wrapper_sha[er-resolve.sh]}" \
    '{schema: "upload-record@1", commit: $commit, imageTag: $tag, createdUtc: $created,
      jars: {hadoop: {sha256: $jh}, entityResolution: {sha256: $je}, spark: {sha256: $js}},
      wrappers: {"hadoop-job.sh": {sha256: $wh}, "er-resolve.sh": {sha256: $we}}, keyPrefixes: ["jars/" + $tag + "/", "wrappers/" + $tag + "/"]}' > "${upload_record}"
  chmod 644 "${upload_record}"
  if ! sc_assert_no_account_id "${upload_record}"; then
    rm -f "${upload_record}"
    sc_fail "the record held a 12-digit account-shaped number and was removed"
  fi
  echo "UPLOAD-RECORD ${upload_record} tag=${tag}"
  sc_pass "jars and wrappers are in the artifacts bucket (no execution was started)"
  exit 0
fi

sc_step "5/8 input" "substituting placeholders in memory, checking the inputs, writing the execution input"
work="$(mktemp -d)"
trap 'rm -rf "${work}"' EXIT
chmod 700 "${work}"
mkdir -p "${work}/args"

# The run: a hash of everything that decides the output, so the same inputs under the same label give the
# same run ID and a new label gives a new one (Hadoop refuses an existing output path).
stage_hashes="$(
  while IFS= read -r step; do
    printf '%s %s\n' "${step}" "$(sc_sha256 "${stage_args_dir}/${step}.json")"
  done < <(jq -r '.[].step' <<< "${stages_json}")
)"
run_hex="$(printf 'sc-pipeline-run-v1\n%s\n%s\n%s\n%s\n%s\n%s\n%s\n' "${commit}" "${run_label}" "${slice}" "${dblp_label}" "${tier_main_sha:-none}" "${manifest_sha}" "${stage_hashes}" | sha256sum | cut -d' ' -f1)"
run_seg="sc-run-v1-${run_hex}"
echo "run ID sc-run:v1:${run_hex}"

subst_pairs=()
add_ph() { subst_pairs+=("$1" "$2"); }
while IFS=$'\t' read -r k v; do
  add_ph "BUCKET_${k^^}" "${v}"
done < <(jq -r 'to_entries[] | [.key, .value] | @tsv' <<< "${buckets_json}")
add_ph PREFIX_RAW "${prefix_raw}"
add_ph PREFIX_HADOOP "${prefix_hadoop}"
add_ph PREFIX_RESOLVED "${prefix_resolved}"
add_ph PREFIX_GRAPH "${prefix_graph}"
add_ph SLICE "${slice}"
add_ph SNAPSHOT_DBLP "${dblp_label}"
add_ph RUN_HEX "${run_hex}"
add_ph RUN_SEG "${run_seg}"
add_ph JAR_HADOOP "${jar_uri[hadoop]}"
add_ph JAR_HADOOP_SHA256 "${jar_sha[hadoop]}"
add_ph JAR_ER "${jar_uri[er]}"
add_ph JAR_ER_SHA256 "${jar_sha[er]}"
add_ph JAR_SPARK "${jar_uri[spark]}"
add_ph VECTOR_BUCKET "${vector_bucket}"
add_ph TABLE_PREFIX "${table_prefix}"
add_ph COMMIT "${commit}"
add_ph COMMIT12 "${tag}"
add_ph RUN_LABEL "${run_label}"
add_ph REGION "${region}"
subst="$(printf '%s\n' "${subst_pairs[@]}" | jq -Rn '[inputs] as $a | [range(0; $a | length; 2) | {key: ("@" + $a[.] + "@"), value: $a[. + 1]}]')"

boot_file="${emr_dir}/fetch-and-run.sh"
[[ -f "${boot_file}" ]] || sc_fail "missing ${boot_file}"
boot_text="$(cat "${boot_file}")"
boot_sha="$(sc_sha256 "${boot_file}")"
wrapper_uris_json="$(jq -n --arg h "${wrapper_uri[hadoop-job.sh]}" --arg e "${wrapper_uri[er-resolve.sh]}" '{"hadoop-job.sh": $h, "er-resolve.sh": $e}')"
wrapper_shas_json="$(jq -n --arg h "${wrapper_sha[hadoop-job.sh]}" --arg e "${wrapper_sha[er-resolve.sh]}" '{"hadoop-job.sh": $h, "er-resolve.sh": $e}')"

# fill FILE: the array with every placeholder replaced (compact JSON).
fill() {
  jq -c --argjson m "${subst}" 'map(. as $s | reduce $m[] as $e ($s; split($e.key) | join($e.value)))' "$1"
}
# expand ARRAY_JSON: each @WRAPPER:<name>@ becomes the six arguments of a bootstrap.
expand() {
  jq -c --arg boot "${boot_text}" --argjson uris "${wrapper_uris_json}" --argjson shas "${wrapper_shas_json}" '
    map(if test("^@WRAPPER:[A-Za-z0-9._-]+@$") then
          (ltrimstr("@WRAPPER:") | rtrimstr("@")) as $n
          | if $uris[$n] == null then error("unknown wrapper " + $n)
            else ["bash", "-c", $boot, "emr-stage", $uris[$n], $shas[$n]] end
        else [.] end) | add' <<< "$1"
}

outputs_json="{}"
input_json="$(jq -nc --arg id "${cluster_id}" '{clusterId: $id}')"
args_hashes="{}"
declare -A seen_input=()
while IFS=$'\t' read -r step args_key; do
  filled="$(fill "${stage_args_dir}/${step}.json")" || sc_refuse "could not fill the placeholders of ${step}.json"
  if grep -q -E '@[A-Z0-9_]+@' <<< "${filled}"; then
    sc_refuse "${step}.json has a placeholder this script does not know (the supported ones are listed in the header)"
  fi
  expanded="$(expand "${filled}")" || sc_refuse "${step}.json names a wrapper this script does not upload"
  printf '%s' "${expanded}" > "${work}/args/${step}.json"
  input_json="$(jq -c --arg k "${args_key}" --slurpfile a "${work}/args/${step}.json" '. + {($k): $a[0]}' <<< "${input_json}")"
  args_hashes="$(jq -c --arg k "${step}" --arg h "$(sc_sha256 "${stage_args_dir}/${step}.json")" '. + {($k): $h}' <<< "${args_hashes}")"
  # Snapshot labels must be the manifest's, verbatim (provenance rule P4-3).
  while IFS= read -r label; do
    [[ -n "${label}" ]] || continue
    grep -q -F -- "\"${label}\"" "${manifest}" || sc_refuse "${step}: the snapshot label ${label} is not in datasets/dataset-manifest.yaml"
  done < <(jq -r '. as $a | [range(0; length - 1) | select($a[.] == "--snapshot" or $a[.] == "--input-snapshots" or $a[.] == "--snapshot-openalex" or $a[.] == "--snapshot-crossref" or $a[.] == "--snapshot-orcid") | $a[. + 1]] | .[]' <<< "${filled}")
  # Raw inputs must exist before the cluster spends money on them.
  while IFS= read -r uri; do
    [[ -n "${uri}" && -z "${seen_input[${uri}]:-}" ]] || continue
    seen_input["${uri}"]=1
    rest="${uri#s3://}"
    in_bucket="${rest%%/*}"
    in_key="${rest#*/}"
    in_size="$(sc_aws_read s3api head-object --bucket "${in_bucket}" --key "${in_key}" --query ContentLength --output text)" \
      || sc_refuse "${step}: the input ${in_key} does not exist in its bucket (upload the raw files first; see datasets/dataset-manifest.yaml s3_prefixes)"
    echo "input ok: ${in_key} (${in_size} bytes)"
  done < <(jq -r '. as $a | [range(0; length - 1) | select($a[.] == "--input" or $a[.] == "--openalex" or $a[.] == "--crossref" or $a[.] == "--orcid") | $a[. + 1]] | .[] | select(startswith("s3://"))' <<< "${filled}")
  # Output locations named by the arguments, with each bucket name replaced by <bucket:PURPOSE>.
  outputs_json="$(jq -c --arg k "${step}" --argjson b "${buckets_json}" --argjson a "${filled}" '
    def outs($a): [range(0; ($a | length) - 1) | select($a[.] == "--out" or $a[.] == "--output-base" or $a[.] == "--out-dir" or $a[.] == "--out-s3") | $a[. + 1]];
    def mask: reduce ($b | to_entries[]) as $e (.; split($e.value) | join("<bucket:" + $e.key + ">"));
    . + {($k): (outs($a) | map(mask))}' <<< "${outputs_json}")"
  echo "stage ready: ${step} ($(jq 'length' <<< "${expanded}") arguments)"
done < <(jq -r '.[] | [.step, .args_key] | @tsv' <<< "${stages_json}")
printf '%s' "${input_json}" > "${work}/input.json"
input_bytes="$(stat -c %s "${work}/input.json")"
[[ "${input_bytes}" -le "${MAX_INPUT_BYTES}" ]] || sc_refuse "the execution input is ${input_bytes} bytes, above the ${MAX_INPUT_BYTES} byte bound (Step Functions allows 262144)"
config_hash="$(jq -S -c . "${work}/input.json" | sha256sum | cut -d' ' -f1)"
echo "configuration hash (sha256 of the canonical execution input) = ${config_hash}"

sc_step "6/8 start" "starting the state machine execution"
exec_name="pipeline-${tag}-$(date -u +%Y%m%dT%H%M%SZ)"
started="$(sc_utc_now)"
exec_arn="$(sc_aws_write stepfunctions start-execution --state-machine-arn "${state_machine}" --name "${exec_name}" \
  --input "file://${work}/input.json" --query executionArn --output text)" || sc_fail "start-execution failed"
echo "execution started: ${exec_name} (the ARN is not printed)"

sc_step "7/8 wait" "polling every ${poll_s}s for at most ${timeout_s}s"
deadline=$((SECONDS + timeout_s))
final="RUNNING"
while true; do
  final="$(sc_aws_read stepfunctions describe-execution --execution-arn "${exec_arn}" --query status --output text)" || final="UNKNOWN"
  echo "STATUS ${exec_name} ${final}"
  [[ "${final}" != "RUNNING" && "${final}" != "UNKNOWN" ]] && break
  if [[ "${SECONDS}" -ge "${deadline}" ]]; then break; fi
  sleep "${poll_s}"
done

error_name=""
cause=""
if [[ "${final}" == "FAILED" || "${final}" == "TIMED_OUT" || "${final}" == "ABORTED" ]]; then
  error_name="$(sc_aws_read stepfunctions describe-execution --execution-arn "${exec_arn}" --query error --output text 2> /dev/null | sc_mask_registry || true)"
  cause="$(sc_aws_read stepfunctions describe-execution --execution-arn "${exec_arn}" --query cause --output text 2> /dev/null | head -c 300 | sc_mask_registry || true)"
fi
stopped="no"
if [[ "${final}" == "RUNNING" && "${stop_on_timeout}" == "yes" ]]; then
  sc_aws_write stepfunctions stop-execution --execution-arn "${exec_arn}" --cause "run-bounded-pipeline.sh timeout" > /dev/null && stopped="yes"
fi
ended="$(sc_utc_now)"

sc_step "8/8 record" "writing pipeline-record.json"
graph_prefixes="[]"
if [[ "${final}" == "SUCCEEDED" ]]; then
  graph_bucket="$(jq -r '.graph' <<< "${buckets_json}")"
  graph_prefixes="$(sc_aws_read s3api list-objects-v2 --bucket "${graph_bucket}" --prefix "${prefix_graph}/" --delimiter "/" --query 'CommonPrefixes[].Prefix' --output json 2> /dev/null | jq -c '. // []')" || graph_prefixes="[]"
fi
# This execution's Spark graph run (review finding 11): a graph run prefix counts only when its
# run-manifest.json (or the run-root load-manifest.json) was written at or after this execution started,
# less a 120 s allowance for clock difference. Runs from earlier executions are in graphPrefixes only.
run_ids_list=()
exports_missing_list=()
if [[ "${final}" == "SUCCEEDED" ]]; then
  cutoff_epoch=$(($(date -u -d "${started}" +%s) - 120))
  graph_bucket="$(jq -r '.graph' <<< "${buckets_json}")"
  while IFS= read -r pfx; do
    [[ "${pfx}" == "${prefix_graph}/run="* ]] || continue
    for leaf in "run-manifest.json" "load-manifest.json"; do
      lm="$(timeout 60 aws --cli-read-timeout 30 --cli-connect-timeout 10 s3api head-object --bucket "${graph_bucket}" --key "${pfx}${leaf}" \
        --query LastModified --output text 2> /dev/null || true)"
      [[ -n "${lm}" && "${lm}" != "None" ]] || continue
      lm_epoch="$(date -u -d "${lm}" +%s 2> /dev/null || true)"
      if [[ -n "${lm_epoch}" && "${lm_epoch}" -ge "${cutoff_epoch}" ]]; then
        rid="${pfx#"${prefix_graph}"/run=}"
        run_ids_list+=("${rid%/}")
        # The exports stage writes load-manifest.phase6.json after it finishes; a run without it was not exported.
        p6="$(timeout 60 aws --cli-read-timeout 30 --cli-connect-timeout 10 s3api head-object --bucket "${graph_bucket}" --key "${pfx}load-manifest.phase6.json" \
          --query LastModified --output text 2> /dev/null || true)"
        if [[ -z "${p6}" || "${p6}" == "None" ]]; then
          echo "WARNING: graph run ${rid%/} has no load-manifest.phase6.json: the exports stage did not finish for it"
          exports_missing_list+=("${rid%/}")
        fi
      fi
      break
    done
  done < <(jq -r '.[]' <<< "${graph_prefixes}")
  echo "Spark graph runs written by this execution: ${#run_ids_list[@]} (all graph run prefixes in the bucket: $(jq 'length' <<< "${graph_prefixes}"))"
  [[ "${#run_ids_list[@]}" -eq 1 ]] || echo "WARNING: expected exactly one graph run from this execution: do not guess the run, read the Spark step output"
fi
run_ids="$({ if [[ "${#run_ids_list[@]}" -gt 0 ]]; then printf '%s\n' "${run_ids_list[@]}"; fi; } | jq -Rn -c '[inputs | select(length > 0)]')"
exports_missing="$({ if [[ "${#exports_missing_list[@]}" -gt 0 ]]; then printf '%s\n' "${exports_missing_list[@]}"; fi; } | jq -Rn -c '[inputs | select(length > 0)]')"
sc_make_private_dir "${out_dir}"
record="${out_dir}/pipeline-record.json"
jq -n --arg commit "${commit}" --arg tag "${tag}" --arg run_label "${run_label}" --arg name "${exec_name}" \
  --arg started "${started}" --arg ended "${ended}" --arg final "${final}" --arg err "${error_name}" --arg cause "${cause}" \
  --arg stopped "${stopped}" --arg msha "${manifest_sha}" --arg dl "${dblp_label}" --arg tm "${tier_main_sha}" \
  --arg ch "${config_hash}" --argjson out "${outputs_json}" --argjson runs "${run_ids}" --argjson gp "${graph_prefixes}" \
  --argjson ah "${args_hashes}" --arg region "${region}" --arg slice "${slice}" \
  --arg profile "${profile:-custom}" --arg runhex "${run_hex}" --arg bootsha "${boot_sha}" \
  --argjson stages "${stages_json}" --argjson xmiss "${exports_missing}" \
  --arg jh "${jar_sha[hadoop]}" --arg je "${jar_sha[er]}" --arg js "${jar_sha[spark]}" \
  --arg wh "${wrapper_sha[hadoop-job.sh]}" --arg we "${wrapper_sha[er-resolve.sh]}" \
  '{schema: "pipeline-record@2", commit: $commit, imageTag: $tag, runLabel: $run_label, region: $region,
    profile: $profile, slice: $slice, pipelineRunId: ("sc-run:v1:" + $runhex),
    dataset: {manifestSha256: $msha, dblpSnapshotLabel: $dl, tierMainInputSha256: $tm},
    stages: [$stages[] | .step],
    executionName: $name, startedUtc: $started, endedUtc: $ended, finalState: $final,
    stoppedByScript: ($stopped == "yes"), error: $err, cause: $cause,
    configurationHash: $ch, stageArgumentFileSha256: $ah,
    artifactSha256: {jarHadoop: $jh, jarEntityResolution: $je, jarSpark: $js,
                     wrapperHadoopJob: $wh, wrapperErResolve: $we, bootstrapFetchAndRun: $bootsha},
    outputPrefixes: $out, graphPrefixes: $gp, runIdsFound: $runs, runIdsWithoutPhase6Manifest: $xmiss,
    nextStep: "human: check export/export-report.json (notExported, export.mentions.*) of the run, then run the loader ECS task (storage LoadMain, manifest at the run root: load-manifest.json) with the runtime toggle on"}' > "${record}"
chmod 644 "${record}"
if ! sc_assert_no_account_id "${record}"; then
  rm -f "${record}"
  sc_fail "the record held a 12-digit account-shaped number and was removed: a bucket or ARN leaked into it" "${EXIT_EXEC_FAILED}"
fi
echo "PIPELINE-RECORD ${record} finalState=${final}"

if [[ "${final}" == "SUCCEEDED" ]]; then
  cat << 'EOF'
NEXT-STEP (human): load the run into the stores. The exact commands are in infra/terraform/README.md,
"Phase 14 AP7 command sequence" (steps after the pipeline).
  0. Check the export report of the run: s3://<graph-bucket>/<graph prefix>/run=<RUN_ID>/export/export-report.json
     (read notExported and export.mentions.*). A WARNING above about load-manifest.phase6.json means the
     exports stage did not finish for that run: do not load it.
  1. Apply a signed runtime-on plan (scripts/plan.sh --runtime on, then scripts/deploy.sh), which creates
     Neptune and the ECS cluster. The loader task definition is already registered by that apply.
  2. Run the loader as a one-off Fargate task of the "loader" task definition with the command override
       ["plan","--manifest","s3://<graph-bucket>/<graph prefix>/run=<RUN_ID>/load-manifest.json"]
     first, then
       ["load","--manifest","s3://<graph-bucket>/<graph prefix>/run=<RUN_ID>/load-manifest.json","--stores","s3,dynamodb,neptune"]
     (modules/storage/README.md, "Loader command"). RUN_ID is the single entry of runIdsFound in
     pipeline-record.json: the Spark graph run this execution wrote (not the pipelineRunId, which names
     the Hadoop and entity-resolution outputs; graphPrefixes lists every graph run in the bucket).
EOF
  sc_pass "execution ${exec_name} SUCCEEDED"
  exit 0
fi
if [[ "${final}" == "RUNNING" ]]; then
  if [[ "${stopped}" == "yes" ]]; then
    sc_fail "the wait timed out; the execution was stopped (--stop-on-timeout)" "${EXIT_STILL_RUNNING}"
  fi
  sc_fail "the wait timed out and the execution is still RUNNING; the EMR cluster keeps costing money: stop the execution in the console or re-run with --stop-on-timeout" "${EXIT_STILL_RUNNING}"
fi
sc_fail "execution ${exec_name} ended ${final} (recorded, not retried): ${error_name:-no error name}" "${EXIT_EXEC_FAILED}"
