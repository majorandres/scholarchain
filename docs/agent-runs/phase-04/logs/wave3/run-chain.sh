#!/bin/bash
# Wave 3 driver: J01..J09 through "sbt hadoop/runMain" on the repository samples.
# usage: run-chain.sh LABEL RUNHEX64 MAXTEAM MAXBLOCK
# The same arguments except RUNHEX64 (and caps for run C) give runs A and B.
set -euo pipefail
LABEL="$1"; HEX="$2"; TEAM="$3"; BLOCK="$4"
ROOT=/home/majorandres/scholarchain
S="$ROOT/datasets/samples"
OUT="$ROOT/modules/hadoop/target/wave3/run-$LABEL"
SNAP=2026-11-01
RUNID="sc-run:v1:$HEX"
SEG="sc-run-v1-$HEX"
COMMON="--snapshot $SNAP --run-id $RUNID --output-base $OUT --max-team-size $TEAM --max-block-size $BLOCK --reducers 2"
d() { echo "$OUT/$1/snapshot=$SNAP/run=$SEG"; }
M=org.scholarchain.hadoop
cd "$ROOT"
exec sbt \
  "hadoop/Test/runMain $M.DblpExtractJob $COMMON --input $S/dblp/dblp_real_sample.xml,$S/dblp/dblp_synthetic_sample.xml" \
  "hadoop/Test/runMain $M.SourceNormalizeJob $COMMON --openalex $S/openalex/works_sample.jsonl --crossref $S/crossref/works_sample.jsonl --orcid $S/orcid/records_sample.jsonl" \
  "hadoop/Test/runMain $M.ExactIdentifierIndexJob $COMMON --works $(d j01-dblp-extract)/works,$(d j02-source-normalize)/works --mentions $(d j01-dblp-extract)/author-mentions,$(d j02-source-normalize)/author-mentions --researchers $(d j01-dblp-extract)/researchers,$(d j02-source-normalize)/researchers" \
  "hadoop/Test/runMain $M.ExactIdentifierJoinJob $COMMON --index $(d j03-exact-identifier-index)/identifier-index" \
  "hadoop/Test/runMain $M.PublicationTeamJob $COMMON --works $(d j01-dblp-extract)/works,$(d j02-source-normalize)/works --mentions $(d j01-dblp-extract)/author-mentions,$(d j02-source-normalize)/author-mentions" \
  "hadoop/Test/runMain $M.CoauthorPairExpansionJob $COMMON --teams $(d j07-publication-team)/publication-teams" \
  "hadoop/Test/runMain $M.BlockingKeyJob $COMMON --mention-inputs $(d j07-publication-team)/mention-blocking-inputs --work-inputs $(d j07-publication-team)/work-blocking-inputs --venues $(d j01-dblp-extract)/venues,$(d j02-source-normalize)/venues --exact-matches $(d j04-exact-identifier-join)/exact-matches,$(d j04-exact-identifier-join)/exact-conflicts" \
  "hadoop/Test/runMain $M.CandidateJoinJob $COMMON --j05-output $(d j05-blocking-key)" \
  "hadoop/Test/runMain $M.GraphCandidateExportJob $COMMON --j01 $(d j01-dblp-extract) --j02 $(d j02-source-normalize) --j04 $(d j04-exact-identifier-join) --j06 $(d j06-candidate-join) --j07 $(d j07-publication-team) --j08 $(d j08-coauthor-pair-expansion)"
