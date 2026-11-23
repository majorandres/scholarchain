# Phase 13 — final report (orchestrator)

Reproducible build, deployment and experiment automation. Work order: `prompt.md`. Human decisions
H1, H2 and J1 to J8 are in `decisions.md`. The orchestrator's log is `orchestrator-notes.md`.
Review baseline: the Phase 11 accepted commit `d5f0f0d`. HEAD is still `e793020`, and nothing is
committed.

## 1. Status
- **Review:**
  - `review-report.md`: REQUEST_CHANGES, with 7 MAJOR, 10 MINOR and 4 NIT findings.
  - One repair round followed.
  - `review-report-2.md`: **APPROVE**. Findings 1 to 7 are closed, and nothing blocks the gate.
- **Final gate run (U10):** `logs/r1-check.log`, from `scripts/check.sh` after the last source change.
  It shows CHECK-GATE 1 to 5 PASS (agent system, 29 shell files, Terraform fmt and validate in 3
  roots, 6 experiment manifests and the dataset manifest, `sbt check`), `RESULT: PASS every gate
  passed`, and `rc=0`.
- **Local runs (wave 4):**
  - `package.sh --allow-dirty`: three jars and the image `scholarchain/services:e7930203fe54`, not
    pushed (`package-record.json`, tree `dirty`);
  - `smoke-test.sh --local`: 6 of 6 PASS;
  - load client `--local`: 10 of 10 returned 200.
- **Runtime masking test of `sc_mask_registry`:** PASS, with a fake account (`logs/r1-mask-test.log`).
- **Human plans** (review-only, dirty tree). The orchestrator recomputed every checksum.

  | Plan | Add / change / destroy | sha256 |
  |---|---|---|
  | p13-off | 160 / 0 / 0 | `5c6b8a09…` |
  | p13-on | 194 / 0 / 0 | `264e6012…` |
  | p13-off-r1 | 160 / 0 / 0 | `56832e86…` |
  | p13-on-r1 | 194 / 0 / 0 | `8d00718f…` |

  - **Against Phase 12:** toggles off is identical module by module. Both on is +1, the
    `worker-service` task definition (H1).
  - **r1 against the first run:** the plan bodies are identical apart from the saved-file names.
  - **Neither plan** has any replacement or destroy.
- **No AWS write, no apply, no image push, no Anthropic or Voyage call** in this phase. Nothing
  changed under `modules/entity-resolution/**` (A8). `recording-v1.jsonl` is unchanged (`94a30fde…`).

## 2. Spec gate
| Gate item | Result | Evidence |
|---|---|---|
| A clean checkout can run all non-cloud validation through the documented script | PASS (ran on a dirty tree; a fresh clone needs `terraform init` network access, as documented) | `scripts/check.sh`, `logs/r1-check.log` |
| Terraform planning is reproducible and the plan checksum is archived | PASS, review-only. Deployable plans are made at the committed HEAD with `--require-clean`, which `deploy.sh` enforces | `logs/human-plans.txt`, the plan records (commit, tree states, EMR type, image tag) |
| Deployment cannot proceed without the documented human approval | PASS | `deploy.sh`: `--approved-sha256` checked against the file and the record, a re-hash before apply, refusal of a dirty tree or dirty record, refusal of a record not at HEAD or older than 12 h, refusal of an agent session and of the read-only profile; only the saved plan is applied (U4, J3, J8) |
| Smoke tests exercise a real bounded collaboration query | PASS locally (fixture DIRECT_COAUTHORS, evidence, idempotency, INVALID_JSON). The AWS mode runs in Phase 14 AP7 step 8 | `logs/w4-smoke-local.log` |
| The same scripts are used in the README reproduction instructions and final demonstration | PASS, with MINOR text drift (review-2 N3 and finding 16) | README section 8, and `infra/terraform/README.md` "Phase 14 AP7 command sequence" |

## 3. Carry list
| Item | Owner | Outcome |
|---|---|---|
| Container settings (G13) and the api role's `GetSecretValue` | infra-engineer | Done. Env injection through ECS `secrets`; `GetSecretValue` removed from the task roles. |
| Embedding job S3 write scope (V-H5, S2) | infra-engineer | Done. |
| "Plan environment" (G11) | storage-engineer (re-owned at reconcile) | Done. `LoadMain plan` on a local manifest needs no environment. |
| API Gateway caller header (S6) | infra-engineer | Done. The `overwrite:header` syntax is unverified until the first apply (review: syntax believed correct). |
| Port 8080 | infra-engineer | Done. |
| ECS api task (G10): command, auth mode, health check, logs, runtime IAM | infra-engineer | Done. |
| Phase 12 note 4 (loader validation) and note 6 (cost arithmetic, T4g surcharge, $0.093 Neptune) | infra-engineer | Done. |
| Route groups and SQS query queue stated as options | infra-engineer | Done. |
| `cleanup.sh` note 3 and I-15 text; `plan.sh` chmod | infra-engineer | Done. Review finding 3 was dropped: it was already fixed in Phase 12 repair-01. |
| G15 (load ID at start, reload refusal, guard follows reload) | storage-engineer | Done, completed in repair round 1 (review finding 2). Residual N1 is recorded. |
| V-H17 items 1 and 4 | storage-engineer | Done. |
| V-H17 items 2, 3 and 5 (Phase 11 G5) | rag-engineer | Done. Item 5 needed no writer fix; its test passed on the first run, as a confirmation guard. |
| Retrieval mode (core, rag, services) | domain, rag, service | Done. |
| R1 to R4 | rag-engineer | Done. R4 abstains as RESEARCHER_NOT_FOUND, accepted as a known limit (J6, README section 9). |
| M5 (`requestId`, `traceId` in `rag-audit@1`) | domain, rag, service | Done. |
| N1, N2, N7 and the G3 README items | service-engineer | Done. |
| G5 TTL rule | domain-engineer | **Deferred** (J5). It conflicts with services test M1d, which needs a design decision. Next domain-engineer run. |
| V01 (fake ARN in `LoadMain`) | storage-engineer | Done (a comment). |
| Spark tier 3: `.collect` comments (V1 A01) and the N3 README wording | spark-engineer | **Deferred** (J5) to the next spark-engineer run. |
| Factory tier 3: known limits 10 to 14, HK2-L20 `before`, the wording lines, the `/rollback` writers, the aws-api retirement, plus the F1 `--profile` false block and limit 15 (auto mode, J4) | factory-engineer | Done, **PROPOSED**. It needs the human's ratification and a session restart. The guard message-text edit is already live and is kept (J4). |
| Experiment schema, manifests A to F, load client | experiment-engineer | Done. Hard ceilings sum to $14.25 of $25. `approvedCommit` is filled after the commit. |
| README reproduction section, Phase 9, 10 and 11 limits, line-186 nit | documentation-engineer | Done. |
| H1: queue-scaled `worker-service`, Terraform only | infra-engineer | Done. Holds 30 min with no Voyage call (J2). Experiment C is a scaling-policy test, and drain time is not measured. |
| H2: EMR pipeline (ER assembly, 11 stages, wrappers, slice parameter) | build-engineer, infra-engineer | Done. |
| J1: EMR primary type | infra-engineer | Done. `plan.sh --emr-primary-type`, recorded; m5.xlarge in AP7. |

## 4. Tier-3 items not done
- domain-engineer: the G5 TTL rule (J5).
- spark-engineer: the `.collect` comments and the N3 README wording (J5).
- factory-engineer: V-H10's "settings.json forms" (finding 6) and the missing Grep tool in its session;
  the Debian dashed git helpers as a known limit; and `disableBypassPermissionsMode` (deferred by J4).

## 5. Review findings recorded for Phase 14 (not fixed)
- From `review-report.md`:
  - 12: `--stage-args-dir` is not bound to the commit.
  - 13: an existing ECR tag is not digest-checked.
  - 14: `approvedCommit` does not bind the manifest content.
  - 17: unused `sqs:SendMessage` and `PublishMetrics` grants. This is IAM, and a change needs review
    and the human's approval.
  - 20: an over-limit POST refused by auth, 404 or 405 is answered without `Connection: close`.
  - 21: process.
- From `review-report-2.md`:
  - **N1 (storage):** after Neptune is recreated, a reload of a run whose loadId is unknown to the
    new cluster is refused forever. **Fix before any reload on a recreated cluster.**
  - N2: AWS CLI error lines (`s3 cp`, ECR) can print the bucket or registry with the account ID on
    the terminal. Committed evidence stays protected by `archive-evidence.sh`.
  - N3 and 16: README section 8 text drift: `--emr-primary-type` and `--require-clean` are not in
    row 3; `:381` says "no plan produced"; `:401` still says "human confirms".
  - N4: `plan.sh` records the tree state before the plan.
  - N5: `scripts/emr/*.sh --help` refuses inside an agent session.
  - N6: the cost text differs between the variable description ($0.096) and the README ($0.12).
  - N7: a re-hash mismatch exits 4 instead of 2.
  - N8: AP7 steps 3, 7 and 8 run `terraform output` without `AWS_PROFILE=`. Run them with the admin
    profile exported.

## 6. Phase 14 command sequence
All of it is the human's, in a plain shell. The AP7 block is copied from `infra/terraform/README.md`,
"Phase 14 AP7 command sequence", as reviewed in `review-report-2.md`.

### Before AP7
1. Ratify the factory diff (`diff-factory.patch`), commit Phase 13, and record `commit.txt`. Restart
   the session.
2. Fill `approvedCommit` in the six manifests:
   - run `experiments/scripts/set-approved-commit.sh <phase-13 commit sha>`;
   - commit that change;
   - run `bash scripts/run-experiment.sh --manifest experiments/manifests/<each>.json --check-only`.
3. Keep the tree clean. Every untracked path, including `docs/agent-runs/phase-14` to `phase-17`,
   makes `plan.sh --require-clean`, `deploy.sh` and the pipeline refuse. Commit or move such paths
   first.
4. Export `SCHOLARCHAIN_STATE_BUCKET` and `TF_VAR_budget_email`, and use `AWS_PROFILE=scholarchain`
   for every write. Steps 3, 7 and 8 below call `terraform output` without a profile prefix (N8), so
   export the profile in that shell.
5. Put the two secret values into the Secrets Manager containers before the runtime-on deploy.
6. Before AP5's `storageAwsIt` and any reload, note N1.

### AP7
```text
# 0. parameters
export SLICE=tier-small
export RUN_LABEL=ap7-${SLICE}-1          # a rerun needs a new label

# 1. package (jars, including the entity-resolution assembly, and the image; no AWS call)
bash scripts/package.sh

# 2. EMR on: a signed analytics-on, runtime-off plan, then apply exactly that plan (J1: m5.xlarge primary)
AWS_PROFILE=scholarchain-ro bash scripts/plan.sh --analytics on --runtime off --name ap7-analytics-on --require-clean \
  --emr-primary-type m5.xlarge
#    read the plan (the account number is masked on screen; the raw text is /tmp/scholarchain-plans/ap7-analytics-on.txt), then:
AWS_PROFILE=scholarchain bash scripts/deploy.sh --plan-record /tmp/scholarchain-plans/ap7-analytics-on.record \
  --approved-sha256 <sha256 that plan.sh printed> --no-push

# 3. put the slice's DBLP file in the raw bucket (once; the file is cut by datasets/scripts/make_dblp_subsets.py)
RAW="$(terraform -chdir=infra/terraform/envs/course output -json bucket_names | jq -r .raw)"
AWS_PROFILE=scholarchain aws s3 cp \
  "datasets/raw/dblp/2026-11-01/subsets/${SLICE}/dblp-${SLICE}.xml.bz2" \
  "s3://${RAW}/raw/dblp/dblp.xml.2026-11-01/subsets/${SLICE}/dblp-${SLICE}.xml.bz2"

# 4. upload the three jars and the two wrappers to the artifacts bucket
AWS_PROFILE=scholarchain bash scripts/run-bounded-pipeline.sh --upload-only

# 5. start the pipeline on the slice (eleven EMR steps; waits at most 2 hours; stop it with --stop-on-timeout)
AWS_PROFILE=scholarchain bash scripts/run-bounded-pipeline.sh --profile dblp-only --slice "${SLICE}" --run-label "${RUN_LABEL}"
#    the record is /tmp/scholarchain-records/pipeline-record.json; runIdsFound holds the one Spark graph run
#    that this execution wrote (graphPrefixes lists every graph run in the bucket, for reference)

# 6. runtime on: Neptune, the ECS cluster and the API (a second signed plan, then push and apply).
#    --smoke-health-only: no data is loaded yet (decision J8); step 8 is the full smoke gate.
#    Planning with analytics off removes the EMR cluster; the primary type is irrelevant then.
AWS_PROFILE=scholarchain-ro bash scripts/plan.sh --analytics off --runtime on --name ap7-runtime-on --require-clean
AWS_PROFILE=scholarchain bash scripts/deploy.sh --plan-record /tmp/scholarchain-plans/ap7-runtime-on.record \
  --approved-sha256 <sha256 that plan.sh printed> --smoke-health-only

# 7. the loader step: plan, then load, as one-off Fargate tasks of the loader task definition
cd infra/terraform/envs/course
CLUSTER="$(terraform output -raw ecs_cluster_name)"
FAMILY="$(terraform output -raw name_prefix)-loader"
SUBNETS="$(terraform output -json app_subnet_ids | jq -r 'join(",")')"
SG="$(terraform output -json security_group_ids | jq -r .loader)"
GRAPH="$(terraform output -json bucket_names | jq -r .graph)"
cd ../../../..
GRAPH_RUN="<the single entry of runIdsFound in pipeline-record.json>"   # if it holds none or several, stop and read the Spark step output
MANIFEST="s3://${GRAPH}/graph/run=${GRAPH_RUN}/export/load-manifest.json"
OV_PLAN="$(jq -nc --arg m "${MANIFEST}" '{containerOverrides:[{name:"loader",command:["plan","--manifest",$m]}]}')"
OV_LOAD="$(jq -nc --arg m "${MANIFEST}" '{containerOverrides:[{name:"loader",command:["load","--manifest",$m,"--stores","s3,dynamodb,neptune"]}]}')"
for OV in "${OV_PLAN}" "${OV_LOAD}"; do
  TASK="$(AWS_PROFILE=scholarchain aws ecs run-task --cluster "${CLUSTER}" --launch-type FARGATE --task-definition "${FAMILY}" \
    --network-configuration "awsvpcConfiguration={subnets=[${SUBNETS}],securityGroups=[${SG}],assignPublicIp=DISABLED}" \
    --overrides "${OV}" --query 'tasks[0].taskArn' --output text)"
  AWS_PROFILE=scholarchain timeout 3600 aws ecs wait tasks-stopped --cluster "${CLUSTER}" --tasks "${TASK}"
  CODE="$(AWS_PROFILE=scholarchain aws ecs describe-tasks --cluster "${CLUSTER}" --tasks "${TASK}" --query 'tasks[0].containers[0].exitCode' --output text)"
  echo "loader exit code ${CODE}"; [ "${CODE}" = "0" ] || break      # stop after a failed plan
done

# 8. the Phase 14 smoke gate: the full smoke test with the data loaded (one model call; decision J8)
AWS_PROFILE=scholarchain bash scripts/smoke-test.sh --aws "$(terraform -chdir=infra/terraform/envs/course output -raw api_endpoint)"
```

### After AP7
- Plan and deploy the toggles-off plan (`infra/terraform/README.md`, "Human steps" 7).
- Export the evidence rows read-only and archive the records (`archive-evidence.sh --phase 14 ...
  --export-dynamodb`) before any cleanup (Phase 12 I-15 note 5).
- AP8: check that the smoke answer's limits note reports no stale vectors excluded (Phase 11 G5).

## 7. Evidence index
- **Reports:**
  - wave 1: `agent-report-{storage-engineer-w1, domain-engineer-w1, domain-engineer-w1-r2,
    rag-engineer-w1, service-engineer-w1}.md`;
  - tier 2: `agent-report-{rag-engineer-t2, service-engineer-t2}.md`;
  - H2: `agent-report-build-engineer-h2.md`;
  - wave 2: `agent-report-infra-engineer-w2.md`, and `agent-report-infra-engineer-h1h2.md`;
  - wave 3: `agent-report-{experiment-engineer-w3, experiment-engineer-r1,
    documentation-engineer-w3, factory-engineer-t3}.md`;
  - wave 4: `agent-report-test-engineer-w4.md`;
  - repair: `agent-report-{storage-engineer-r1, infra-engineer-r1, documentation-engineer-r1,
    factory-engineer-r1, test-engineer-r1}.md`.
- **Reviews:** `review-report.md` and `review-report-2.md`.
- **Diffs** (against `e793020`; new files against `/dev/null`): `diff-core.patch`,
  `diff-storage.patch`, `diff-rag.patch`, `diff-services.patch`, `diff-build.patch`,
  `diff-infra.patch`, `diff-scripts.patch`, `diff-experiments.patch`, `diff-readme.patch` and
  `diff-factory.patch`.
- **Logs:**
  - checks: `logs/r1-check.log` (final gate) and `logs/w4-check.log`, plus each agent's check log;
  - local runs: `logs/w4-package.log`, `logs/w4-smoke-local.log`, `logs/w4-load-local.log`,
    `logs/w4-service.log`, `logs/r1-mask-test.log`;
  - records: `logs/check-record.json`, `logs/smoke-record.json`, `package-record.json`;
  - plans and status: `logs/human-plans.txt`, `logs/phase-13-validation.log` (`git status --short`).

## 8. Process notes
- **Rule breaks disclosed by agents:**
  - infra-engineer: one `sed -i` on its own `scripts/cleanup.sh` (wave 2);
  - storage-engineer: one `sed -i` attempt, blocked by the guard before anything changed and redone
    with Edit.
- **G5 handling:** domain-engineer's first `sbt check` was cut by its own timeout. The orchestrator
  waited for the later run with bounded `tail --pid` waits and read it.
- **rag-engineer's wrong G5 claim:** its wave-1 report claimed G5 was still active. It was not; the
  two test edits were reverted in its tier-2 run.
- **Guard false blocks:** M1, W1, W4, X1 and K1 were hit by agents and by the orchestrator on
  read-only commands. None was worked around; each was redone in a documented form.
- **The orchestrator's slip:** one diff printed a raw data-source line from an unmasked local plan
  text to the session output. It was not written to any file.
- **sbt sandbox:** sbt needs `XDG_RUNTIME_DIR=/tmp/claude-1001/x` (`/run/user/1001` is missing).
  `check.sh` and `package.sh` set it when needed.
- **Wave order:** the deferred tier-2 runs, build-engineer and the H1/H2 infra run were inserted
  between waves 2 and 3 (H2). documentation-engineer moved to the end of wave 3 so the README matches
  the final scripts. factory-engineer ran in parallel with documentation-engineer (no sbt, disjoint
  paths). The repair round ran four agents in parallel, with only storage running sbt.
- `docs/agent-runs/phase-14` to `phase-17` were not touched.

## 9. For the human at the gate
- Ratify the factory diff (`diff-factory.patch`: known limits 10 to 15, the rollback writers, the F1
  false block, the aws-api retirement, HK2-L20, and the live guard-message text), then restart the
  session.
- Optional, before the commit: the README text drift (review-2 N3 and finding 16) is a cheap
  documentation-engineer fix, not blocking.
- Optional cleanup:
  - `.claude/hooks/tests/__pycache__/` (gitignored);
  - `/tmp/claude-1001/phase-13-plans/*.tfplan`, which hold the account ID and the budget email;
    delete them after signing, as in Phase 12.
- Commit, and write `human-gate.md` and `commit.txt`.
