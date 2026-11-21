#!/usr/bin/env bash
# Bounded, idempotent DBLP snapshot downloader (Phase 3, decisions D2, D7, D8).
#
# Default mode downloads NOTHING. It prints the plan and the `aws s3 cp` commands a human would run.
# Nothing in this script writes to AWS: uploads are printed, never run (decision F).
#
# A full download needs ALL of these, because the official file names, sizes and checksums are UNVERIFIED
# (the DROPS collection page shows none, see dataset-manifest.yaml):
#   --full
#   --i-have-human-approval-for-size-and-cost
#   --xml-url URL --xml-sha256 HEX     (dblp.xml.gz)
#   --dtd-url URL --dtd-sha256 HEX     (dblp.dtd)
#   --max-bytes N                      (hard ceiling per file; there is no default)
# The checksums must come from the human (from the official release), never from this script. A file
# whose sha256 differs is renamed to <file>.checksum-mismatch.<UTC timestamp>.<pid> (an oversized one to
# <file>.over-cap.<...>) and kept, never deleted and never replaced by a later quarantined file (unique
# suffix, no-clobber move). An existing verified file is left untouched, so a rerun changes nothing.
# Raw snapshots are never overwritten.
set -euo pipefail

SNAPSHOT="dblp.xml.2026-11-01"
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DEST="$(cd "${HERE}/.." && pwd)/downloads/${SNAPSHOT}"

full=0
approved=0
xml_url=""
dtd_url=""
xml_sha=""
dtd_sha=""
max_bytes=""

die() {
  printf 'ERROR: %s\n' "$1" >&2
  exit 2
}

while [ $# -gt 0 ]; do
  case "$1" in
    --full) full=1 ;;
    --i-have-human-approval-for-size-and-cost) approved=1 ;;
    --xml-url) xml_url="${2:?}"; shift ;;
    --dtd-url) dtd_url="${2:?}"; shift ;;
    --xml-sha256) xml_sha="${2:?}"; shift ;;
    --dtd-sha256) dtd_sha="${2:?}"; shift ;;
    --max-bytes) max_bytes="${2:?}"; shift ;;
    --dest-dir) DEST="${2:?}"; shift ;;
    -h | --help) sed -n '2,18p' "$0"; exit 0 ;;
    *) die "unknown argument: $1" ;;
  esac
  shift
done

# The bucket is core's raw bucket SCHOLARCHAIN_BUCKET_RAW and the raw prefix is SCHOLARCHAIN_PREFIX_RAW (default raw/).
# When the bucket variable is unset the placeholder text ${SCHOLARCHAIN_BUCKET_RAW} is printed literally and
# the human substitutes it. A value is printed only if the human set one. Commands are printed, never run.
# shellcheck disable=SC2016
print_plan() {
  local bucket prefix
  bucket="${SCHOLARCHAIN_BUCKET_RAW:-}"
  [ -n "${bucket}" ] || bucket='${SCHOLARCHAIN_BUCKET_RAW}'
  prefix="${SCHOLARCHAIN_PREFIX_RAW:-raw/}"
  case "${prefix}" in */) ;; *) prefix="${prefix}/" ;; esac
  local base="s3://${bucket}/${prefix}"
  printf 'Snapshot label : %s (DROPS DOI 10.4230/dblp.xml.2026-11-01)\n' "${SNAPSHOT}"
  printf 'Destination    : %s (gitignored)\n' "${DEST}"
  printf 'Default mode   : plan only, nothing downloaded.\n'
  printf 'Upload (human, admin profile, separate terminal; bucket from SCHOLARCHAIN_BUCKET_RAW, raw prefix from SCHOLARCHAIN_PREFIX_RAW, default raw/):\n'
  printf '  aws s3 cp %s/dblp.xml.gz %sdblp/%s/dblp.xml.gz\n' "${DEST}" "${base}" "${SNAPSHOT}"
  printf '  aws s3 cp %s/dblp.dtd %sdblp/%s/dblp.dtd\n' "${DEST}" "${base}" "${SNAPSHOT}"
  printf '  aws s3 cp datasets/samples/dblp/dblp_synthetic_sample.xml %sdblp/dblp-synthetic-sample.2026-11-11/dblp_synthetic_sample.xml\n' "${base}"
  printf '  aws s3 cp datasets/samples/openalex/works_sample.jsonl %sopenalex/openalex-api.2026-11-11/works_sample.jsonl\n' "${base}"
  printf '  aws s3 cp datasets/samples/crossref/works_sample.jsonl %scrossref/crossref-api.2026-11-11/works_sample.jsonl\n' "${base}"
  printf '  aws s3 cp datasets/samples/orcid/records_sample.jsonl %sorcid/orcid-public-api-v3.0.2026-11-11/records_sample.jsonl\n' "${base}"
}

if [ "${full}" -eq 0 ]; then
  print_plan
  exit 0
fi

[ "${approved}" -eq 1 ] || die "--full needs --i-have-human-approval-for-size-and-cost (human approves size and cost)"
if [ -z "${xml_url}" ] || [ -z "${dtd_url}" ]; then
  die "--xml-url and --dtd-url are required (official file names are UNVERIFIED)"
fi
if [ -z "${xml_sha}" ] || [ -z "${dtd_sha}" ]; then
  die "refusing to proceed without expected sha256 values supplied by the human (checksums are UNVERIFIED)"
fi
[[ "${xml_sha}" =~ ^[0-9a-fA-F]{64}$ ]] || die "--xml-sha256 must be 64 hex characters"
[[ "${dtd_sha}" =~ ^[0-9a-fA-F]{64}$ ]] || die "--dtd-sha256 must be 64 hex characters"
[[ "${max_bytes}" =~ ^[1-9][0-9]*$ ]] || die "--max-bytes N is required (positive integer, per file)"

mkdir -p "${DEST}"

# Move a rejected download aside under a unique name and never replace an earlier quarantined file:
# <out>.<tag>.<UTC timestamp>.<pid>[.<n>], with a no-clobber move. Prints the new path.
quarantine() {
  local src="$1" out="$2" tag="$3" stamp dest n=0
  stamp="$(date -u +%Y%m%dT%H%M%SZ)"
  dest="${out}.${tag}.${stamp}.$$"
  while [ -e "${dest}" ]; do
    n=$((n + 1))
    dest="${out}.${tag}.${stamp}.$$.${n}"
  done
  mv -n -- "${src}" "${dest}"
  [ ! -e "${src}" ] || die "could not move ${src} aside without replacing an existing file"
  printf '%s' "${dest}"
}

fetch_one() {
  local url="$1" want="$2" name="$3"
  local out="${DEST}/${name}" part="${DEST}/${name}.part"
  want="$(printf '%s' "${want}" | tr 'A-F' 'a-f')"
  if [ -e "${out}" ]; then
    local have
    have="$(sha256sum "${out}" | cut -d' ' -f1)"
    [ "${have}" = "${want}" ] || die "${out} exists but its sha256 differs from the expected value; not overwriting"
    printf 'unchanged: %s (sha256 verified)\n' "${out}"
    return 0
  fi
  [ ! -e "${part}" ] || die "${part} exists from an interrupted run; inspect it, then move it aside (not deleted by this script)"
  curl --fail --silent --show-error --location --max-filesize "${max_bytes}" --max-time 14400 \
    --user-agent "ScholarChainSnapshotFetcher/0.1" -o "${part}" "${url}"
  local size have
  size="$(wc -c < "${part}")"
  local kept
  if [ "${size}" -gt "${max_bytes}" ]; then
    kept="$(quarantine "${part}" "${out}" over-cap)"
    die "${name} is ${size} bytes, over --max-bytes; kept as ${kept}"
  fi
  have="$(sha256sum "${part}" | cut -d' ' -f1)"
  if [ "${have}" != "${want}" ]; then
    kept="$(quarantine "${part}" "${out}" checksum-mismatch)"
    die "sha256 mismatch for ${name}: got ${have}; kept as ${kept}"
  fi
  mv "${part}" "${out}"
  printf 'downloaded: %s (%s bytes, sha256 verified)\n' "${out}" "${size}"
}

fetch_one "${xml_url}" "${xml_sha}" "dblp.xml.gz"
fetch_one "${dtd_url}" "${dtd_sha}" "dblp.dtd"
print_plan
