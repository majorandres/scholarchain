#!/usr/bin/env bash
# package.sh: build the Hadoop, entity-resolution and Spark job jars and the service image locally,
# and record their checksums (sha256) and the image tag. It builds only. It never pushes (pushing is part of deploy.sh) and it
# makes no AWS call. An agent may run it.
#
# Usage:
#   scripts/package.sh [--allow-dirty] [--out-dir DIR]
#
# What it does (decision U3):
#   - tag = the first 12 characters of the commit SHA. A dirty tree (tracked changes or untracked files)
#     is refused unless --allow-dirty is given, which labels the record "dirty" (deploy.sh refuses such
#     a record).
#   - `sbt packageJobs dockerLocal`: the Hadoop, entity-resolution and Spark assembly jars, and the service image
#     scholarchain/services:local (project/docker/Dockerfile), then tags it scholarchain/services:<tag>.
#   - writes package-record.json: commit, tag, tree state, jar paths with sha256, the image tag and
#     the local image ID.
#
# Environment (names only):
#   XDG_RUNTIME_DIR                   sbt needs it; set here only when unset and /run/user/<uid> is missing
#   SCHOLARCHAIN_SBT_TIMEOUT_SECONDS  upper bound for the sbt run (default 3600)
#   SCHOLARCHAIN_RECORDS_DIR          default for --out-dir (default /tmp/scholarchain-records)
#   Prerequisites: git, sbt, docker (running), jq, sha256sum, timeout.
#
# Output: OUT_DIR/package-record.json. Markers: STEP, PACKAGE-RECORD, RESULT.
# Exit codes: 0 PASS; 1 a step failed (build, docker, record); 2 REFUSED (dirty tree, missing tool);
#             3 bad usage.
# Rollback: nothing outside the repository's target/ directories and the local Docker image store
#           changes. Remove the local tag with `docker rmi scholarchain/services:<tag>`.

set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=scripts/lib/common.sh
source "${script_dir}/lib/common.sh"
repo_root="$(sc_repo_root "${BASH_SOURCE[0]}")"

allow_dirty="no"
out_dir="${SCHOLARCHAIN_RECORDS_DIR:-/tmp/scholarchain-records}"
readonly IMAGE_REPO="scholarchain/services"
readonly IMAGE_LOCAL_TAG="${IMAGE_REPO}:local"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --allow-dirty)
      allow_dirty="yes"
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

sc_step "1/5 preflight" "tools and source tree"
sc_need_tool git sbt docker jq sha256sum timeout
docker info > /dev/null 2>&1 || sc_refuse "docker is not running or not reachable"
commit="$(git -C "${repo_root}" rev-parse HEAD)"
tag="${commit:0:12}"
tree="$(sc_tree_state "${repo_root}")"
printf 'commit=%s tag=%s tree=%s\n' "${commit}" "${tag}" "${tree}"
if [[ "${tree}" == "dirty" ]]; then
  [[ "${allow_dirty}" == "yes" ]] || sc_refuse "the tree is dirty; commit first, or pass --allow-dirty (the record is then labelled dirty and deploy.sh refuses it)"
  echo "WARNING: the tree is dirty; the record will say so"
fi

sc_step "2/5 sbt" "packageJobs and dockerLocal (this takes minutes)"
sc_set_sbt_runtime_dir
(cd "${repo_root}" && timeout "${SCHOLARCHAIN_SBT_TIMEOUT_SECONDS:-3600}" sbt -batch packageJobs dockerLocal) \
  || sc_fail "sbt packageJobs dockerLocal failed"

sc_step "3/5 jars" "locating the assembly jars and hashing them"
find_one() {
  # find_one DIR NAME: the one assembly jar DIR/scala-*/NAME (not the plain package jar).
  local found
  found="$(find "${repo_root}/$1" -maxdepth 3 -type f -name "$2" -path '*/scala-*/*' | sort)"
  [[ -n "${found}" && "$(printf '%s\n' "${found}" | wc -l)" -eq 1 ]] || sc_fail "expected exactly one $2 under $1, found: ${found:-none}"
  printf '%s' "${found}"
}
hadoop_jar="$(find_one modules/hadoop/target scholarchain-hadoop-0.1.0-SNAPSHOT.jar)"
er_jar="$(find_one modules/entity-resolution/target scholarchain-entity-resolution-0.1.0-SNAPSHOT.jar)"
spark_jar="$(find_one modules/spark/target scholarchain-spark-0.1.0-SNAPSHOT.jar)"
jars_json="[]"
for jar in "${hadoop_jar}" "${er_jar}" "${spark_jar}"; do
  rel="${jar#"${repo_root}"/}"
  digest="$(sc_sha256 "${jar}")"
  bytes="$(stat -c %s "${jar}")"
  printf 'jar %s sha256=%s bytes=%s\n' "${rel}" "${digest}" "${bytes}"
  jars_json="$(jq -c --arg p "${rel}" --arg s "${digest}" --argjson b "${bytes}" '. + [{path: $p, sha256: $s, bytes: $b}]' <<< "${jars_json}")"
done

sc_step "4/5 image" "tagging the local image with the commit tag (no push)"
image_id="$(docker image inspect --format '{{.Id}}' "${IMAGE_LOCAL_TAG}")" || sc_fail "local image ${IMAGE_LOCAL_TAG} not found after dockerLocal"
docker tag "${IMAGE_LOCAL_TAG}" "${IMAGE_REPO}:${tag}"
printf 'image %s:%s id=%s\n' "${IMAGE_REPO}" "${tag}" "${image_id}"

sc_step "5/5 record" "writing package-record.json"
sc_make_private_dir "${out_dir}"
record="${out_dir}/package-record.json"
jq -n \
  --arg commit "${commit}" --arg tag "${tag}" --arg tree "${tree}" --arg created "$(sc_utc_now)" \
  --argjson jars "${jars_json}" --arg repo "${IMAGE_REPO}" --arg id "${image_id}" \
  '{schema: "package-record@1", commit: $commit, tag: $tag, tree: $tree, createdUtc: $created,
    jars: $jars, image: {repository: $repo, tag: $tag, localImageId: $id}}' > "${record}"
chmod 644 "${record}"
echo "PACKAGE-RECORD ${record} tag=${tag} tree=${tree}"
sc_pass "package record written (nothing was pushed)"
