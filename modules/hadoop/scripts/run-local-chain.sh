#!/bin/bash
# Local driver for the nine Hadoop jobs J01 to J09 on the repository samples (decision P4-12).
# It is the only documented way to run the whole chain locally. EMR runs the assembly jar with
# `hadoop jar` instead (README, "EMR"); this script submits nothing to AWS and writes only below
# modules/hadoop/target/local-chain/.
#
# usage: bash modules/hadoop/scripts/run-local-chain.sh LABEL RUNHEX64 [MAXTEAM [MAXBLOCK [REDUCERS]]]
#   LABEL     name of the run directory: modules/hadoop/target/local-chain/run-LABEL
#   RUNHEX64  64 hex digits; the run ID is sc-run:v1:RUNHEX64 (a second run of the same input with
#             another RUNHEX64 must give a logically equal result: modules/hadoop RunCompare)
#   MAXTEAM, MAXBLOCK, REDUCERS  override the configured caps and reducer count (default: core's
#             configuration, 50, 1000 and 2)
# Environment:
#   HADOOP_GENERIC_OPTS  Hadoop generic options placed before every job's own options, for example
#                        HADOOP_GENERIC_OPTS="-D mapreduce.job.counters.max=200"
#
# Snapshot labels (decision P4-3). Every record carries the manifest label of its input, verbatim
# from datasets/dataset-manifest.yaml. A job refuses to run when an input has no label.
#   dblp.xml.2026-11-01                  the DBLP dump and the tiers cut from it (also the run's
#                                        snapshot below, which names the output directories)
#   dblp-real-sample.2026-11-11          datasets/samples/dblp/dblp_real_sample.xml
#   dblp-synthetic-sample.2026-11-11     datasets/samples/dblp/dblp_synthetic_sample.xml
#   openalex-api.2026-11-11              datasets/samples/openalex/works_sample.jsonl
#   crossref-api.2026-11-11              datasets/samples/crossref/works_sample.jsonl
#   orcid-public-api-v3.0.2026-11-11     datasets/samples/orcid/records_sample.jsonl
set -euo pipefail

if [ "$#" -lt 2 ]; then
  echo "usage: bash modules/hadoop/scripts/run-local-chain.sh LABEL RUNHEX64 [MAXTEAM [MAXBLOCK [REDUCERS]]]" >&2
  exit 2
fi
LABEL="$1"
HEX="$2"
TEAM="${3:-}"
BLOCK="${4:-}"
REDUCERS="${5:-}"

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
S="$ROOT/datasets/samples"
OUT="$ROOT/modules/hadoop/target/local-chain/run-$LABEL"
SNAP="dblp.xml.2026-11-01"
RUNID="sc-run:v1:$HEX"
SEG="sc-run-v1-$HEX"
GENERIC="${HADOOP_GENERIC_OPTS:-}"

COMMON="--snapshot $SNAP --run-id $RUNID --output-base $OUT"
[ -n "$TEAM" ] && COMMON="$COMMON --max-team-size $TEAM"
[ -n "$BLOCK" ] && COMMON="$COMMON --max-block-size $BLOCK"
[ -n "$REDUCERS" ] && COMMON="$COMMON --reducers $REDUCERS"

# the output directory of job $1
d() { echo "$OUT/$1/snapshot=$SNAP/run=$SEG"; }
M=org.scholarchain.hadoop

cd "$ROOT"
exec sbt \
  "hadoop/Test/runMain $M.DblpExtractJob $GENERIC $COMMON --input $S/dblp/dblp_real_sample.xml,$S/dblp/dblp_synthetic_sample.xml --input-snapshots dblp-real-sample.2026-11-11,dblp-synthetic-sample.2026-11-11" \
  "hadoop/Test/runMain $M.SourceNormalizeJob $GENERIC $COMMON --openalex $S/openalex/works_sample.jsonl --crossref $S/crossref/works_sample.jsonl --orcid $S/orcid/records_sample.jsonl --snapshot-openalex openalex-api.2026-11-11 --snapshot-crossref crossref-api.2026-11-11 --snapshot-orcid orcid-public-api-v3.0.2026-11-11" \
  "hadoop/Test/runMain $M.ExactIdentifierIndexJob $GENERIC $COMMON --works $(d j01-dblp-extract)/works,$(d j02-source-normalize)/works --mentions $(d j01-dblp-extract)/author-mentions,$(d j02-source-normalize)/author-mentions --researchers $(d j01-dblp-extract)/researchers,$(d j02-source-normalize)/researchers --non-person-homepages $(d j01-dblp-extract)/non-person-homepages --work-links $(d j01-dblp-extract)/work-links,$(d j02-source-normalize)/work-links" \
  "hadoop/Test/runMain $M.ExactIdentifierJoinJob $GENERIC $COMMON --index $(d j03-exact-identifier-index)/identifier-index" \
  "hadoop/Test/runMain $M.PublicationTeamJob $GENERIC $COMMON --works $(d j01-dblp-extract)/works,$(d j02-source-normalize)/works --mentions $(d j01-dblp-extract)/author-mentions,$(d j02-source-normalize)/author-mentions" \
  "hadoop/Test/runMain $M.CoauthorPairExpansionJob $GENERIC $COMMON --teams $(d j07-publication-team)/publication-teams" \
  "hadoop/Test/runMain $M.BlockingKeyJob $GENERIC $COMMON --mention-inputs $(d j07-publication-team)/mention-blocking-inputs --work-inputs $(d j07-publication-team)/work-blocking-inputs --venues $(d j01-dblp-extract)/venues,$(d j02-source-normalize)/venues --j04-output $(d j04-exact-identifier-join)" \
  "hadoop/Test/runMain $M.CandidateJoinJob $GENERIC $COMMON --j05-output $(d j05-blocking-key)" \
  "hadoop/Test/runMain $M.GraphCandidateExportJob $GENERIC $COMMON --j01 $(d j01-dblp-extract) --j02 $(d j02-source-normalize) --j04 $(d j04-exact-identifier-join) --j06 $(d j06-candidate-join) --j07 $(d j07-publication-team) --j08 $(d j08-coauthor-pair-expansion)"
