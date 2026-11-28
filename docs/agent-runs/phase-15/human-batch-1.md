# Phase 15 — human batch 1 (prep commit, approvedCommit, tier-tiny upload)

Prepared by the orchestrator 2026-11-26 after every prep change set was approved by code-reviewer:
- D3 EMR core nodes (review-report-d3.md, APPROVE round 2);
- D1/D2 tier-tiny and enrichment coverage (review-report-d1d2.md, APPROVE re-check);
- vector budget cap, storage + rag (review-report-embed-cap.md, APPROVE re-review);
- manifests, runners, load tests (review-report-experiments.md and -r2.md, APPROVE fifth pass, then minor fixes).
`sbt check` last passed at 9:55:22 PM local (rag-check2.log, 9 passing test tasks); no checked source changed after it.

Every step is yours, in a plain shell. Stop and send me the output where marked.

## 0. Before committing: look at the cap (your rule)
- Where it is enforced: `modules/storage/src/main/scala/org/scholarchain/storage/EmbeddingQueue.scala:574-584`,
  before `pool.submit` at line 597; `EmbedMain.run` refuses a missing `--max-units` before any client is built.
- Tests that it stops before any Voyage call: EmbedUnitCapSpec "a cap of 0 makes zero embedding calls" and "a cap
  reached exactly at N makes no further embedding call"; EmbedMainSpec "L4: --max-units 0 makes zero Voyage calls".
- Diffs for review: docs/agent-runs/phase-15/diff-embed-cap-r2.patch, diff-d3.patch, diff-d1d2-r1.patch,
  diff-experiments-r3.patch (the latest manifest edits after r3 are small; `git diff` shows the final state).

## 1. Commit and push the prep (one commit)
```bash
cd ~/scholarchain
git rm experiments/manifests/exp-b-burst.json
git add datasets/README.md datasets/dataset-manifest.yaml datasets/schemas/dblp.md \
  datasets/scripts/make_dblp_subsets.py datasets/scripts/test_make_dblp_subsets.py datasets/subsets/rule.yaml \
  datasets/coverage/enrichment-coverage.json datasets/coverage/enrichment-coverage.md \
  datasets/scripts/enrichment_coverage.py datasets/scripts/test_enrichment_coverage.py \
  infra/terraform/README.md infra/terraform/envs/course/main.tf infra/terraform/envs/course/variables.tf \
  infra/terraform/modules/emr/main.tf infra/terraform/modules/emr/variables.tf \
  infra/terraform/modules/runtime_compute/variables.tf scripts/plan.sh scripts/cleanup.sh \
  modules/storage/README.md modules/storage/src/main/scala/org/scholarchain/storage/EmbeddingQueue.scala \
  modules/storage/src/test/scala/org/scholarchain/storage/EmbedFixture.scala \
  modules/storage/src/test/scala/org/scholarchain/storage/EmbeddingQueueSpec.scala \
  modules/storage/src/test/scala/org/scholarchain/storage/EmbedUnitCapSpec.scala \
  modules/rag/README.md modules/rag/src/main/scala/org/scholarchain/rag/EmbedMain.scala \
  modules/rag/src/test/scala/org/scholarchain/rag/EmbedMainSpec.scala \
  modules/rag/src/test/scala/org/scholarchain/rag/Phase13RagSpec.scala \
  experiments/manifests/exp-a-baseline.json experiments/manifests/exp-b-scale-2core.json \
  experiments/manifests/exp-b-scale-4core.json experiments/manifests/exp-c-embedding-backlog.json \
  experiments/manifests/exp-d-query-load.json experiments/manifests/exp-d-query-load-c100.json \
  experiments/manifests/exp-e-retrieval-modes.json experiments/manifests/exp-f-failure-recovery.json \
  experiments/manifests/exp-f-api-task-stop.json \
  experiments/runners/lib.sh experiments/runners/emr-pipeline.sh experiments/runners/failure-recovery.sh \
  experiments/runners/embedding-backlog.sh experiments/runners/api-task-stop.sh \
  load-tests/load-client.sh load-tests/query-load.sh load-tests/summarize-load.sh load-tests/async-probe.sh
git status --porcelain | grep -E '^( M|\?\?| D)'   # expect no output: nothing left unstaged or untracked
git commit -m "phase-15 prep (D1-D5, vector budget): tier-tiny sample and slice enrichment coverage (dataset-engineer); plan.sh --emr-core-nodes 2|4 with pinned scaling, core limit 4 (infra-engineer); per-run --max-units embedding cap that stops before any Voyage call (storage-engineer, rag-engineer); Phase 15 manifests A, B 2/4-core, C, D 1-50 + c100, E, F worker + API-task stop, provider-limit clean stop (experiment-engineer)

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
git push
git rev-parse HEAD   # send me this SHA
```
Expect the grep before the commit to print nothing (everything staged; docs/agent-runs/phase-15 is in
.git/info/exclude), and `git status --porcelain` after the push to be empty. If either prints anything, stop and
send it.

## 2. Pin the approved commit in the manifests (second commit)
```bash
cd ~/scholarchain
bash experiments/scripts/set-approved-commit.sh <SHA from step 1>; echo "pin exit=$?"
python3 -B -I experiments/scripts/validate_manifests.py
git add experiments/manifests/*.json
git commit -m "phase-15 human: approvedCommit in the experiment manifests

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
git push
git status --porcelain   # expect empty
```
Expect `pin exit=0` and "RESULT: PASS 9 manifest(s) valid" (exp-b-burst removed). The ceiling sum should print
18.50 USD.

## 3. Upload tier-tiny (AWS write, admin profile) and check it
```bash
cd ~/scholarchain
RAW="$(terraform -chdir=infra/terraform/envs/course output -json bucket_names | jq -r .raw)"
AWS_PROFILE=scholarchain aws s3 cp \
  datasets/raw/dblp/2026-11-01/subsets/tier-tiny/dblp-tier-tiny.xml.bz2 \
  "s3://${RAW}/raw/dblp/dblp.xml.2026-11-01/subsets/tier-tiny/dblp-tier-tiny.xml.bz2"
AWS_PROFILE=scholarchain-ro aws s3api head-object --bucket "${RAW}" \
  --key raw/dblp/dblp.xml.2026-11-01/subsets/tier-tiny/dblp-tier-tiny.xml.bz2 --query ContentLength
```
Expect ContentLength 1809697 (local sha256 a37c46b7416cf047568051b4ebbe3dfbb14d95e8284cf0090f1c2a217fdc8739).
The manifest's "tier-tiny is NOT uploaded yet" line is updated by dataset-engineer in a later change; it does not
block the runs.

## 4. Before window 1 (no AWS write)
- Read the month's billed total in Cost Explorer and send it (L11: billed total + window 1's estimate of about $1.6
  must stay under $20).
- Before window 2 only: set the Anthropic console spend limit at the month's spend plus about $5.

Then stop and send me: the two SHAs, `pin exit=`, the validator line, the ContentLength, and the billed total. I then
prepare the window-1 runbook (package at the pinned HEAD, the signed plans with `--emr-core-nodes 2` and
`--neptune-instance-class db.r6g.large`, experiment A, the tier-tiny Neptune load, the 2,000 paper-abstract embed with
`--max-units 2000`, A's retrieval check, toggles off).
