# ScholarChain runbook

**Status: first draft (Part A), 2026-11-23**, checked against commit
`b29c6efdc8662aa519fd832f6f750460d28b25c7` (branch `phase-17-part-a`). Part B finishes it from the Phase
14 to 16 records. Everything marked `(Part B)` is a fact that only the Phase 14 to 16 runs can supply.

**Replay status.** No command in this runbook was replayed by documentation-engineer. Part A runs no
script (the work order forbids it; the command replay is wave B2). Each command below is copied from the
argument parsing and header of the script or from [infra/terraform/README.md](../infra/terraform/README.md),
and is therefore **not replayed**. AWS commands are documented from their scripts and, in Part B, from the
human's records. See the replay list at the end of each section.

Sources: [scripts/](../scripts/) (`*.sh`, `emr/`, `lib/common.sh`),
[infra/terraform/README.md](../infra/terraform/README.md) ("Scripts and the human-approval mechanism",
"Phase 14 AP7 command sequence", "Cleanup", "Human steps"), [README.md](../README.md) section 8,
[docs/agents.md](agents.md) ("Rollback writers", "Execution authority"), and
[.claude/commands/](../.claude/commands/). Related: [architecture.md](architecture.md),
[service-limits.md](service-limits.md), [api.md](api.md), [threat-model.md](threat-model.md),
[demo-script.md](demo-script.md).

## 0. Who runs what

Decision F ([docs/agents.md](agents.md), "Execution authority"): agents hold only the read-only profile
`scholarchain-ro`. Every step that writes to AWS is run by the human in a separate terminal, in a plain
shell, with the admin profile `scholarchain`. An agent that reaches such a step returns `BLOCKED-ON` human
with the exact approved command, and does not attempt it.

| Mark | Meaning |
|---|---|
| **H** | the human, in a plain shell (not inside an agent session), with the profile shown |
| **H-ro** | the human, with `scholarchain-ro` (no AWS write) |
| **A** | an agent may run it (no AWS write); also runnable by the human |
| **A-ro** | an agent, read-only, with `scholarchain-ro` |

Every AWS-writing script refuses when `CLAUDECODE` is set (an agent session) and with `scholarchain-ro`,
and requires `AWS_PROFILE=scholarchain`. Run scripts as `bash scripts/NAME.sh` (they are committed without
the executable bit), from the repository root. Every script prints `STEP` markers, one record marker and
`RESULT: PASS|FAIL|REFUSED`. Exit codes: 0 PASS, 1 FAIL, 2 REFUSED (nothing changed), 3 bad usage, and 4 and
up per script. Records go to `SCHOLARCHAIN_RECORDS_DIR` (default `/tmp/scholarchain-records`), plans to
`/tmp/scholarchain-plans`, both outside the repository.

**Environment variable names** used below (values are never written here or printed by a script):
`SCHOLARCHAIN_STATE_BUCKET` (output of `infra/terraform/bootstrap`), `TF_VAR_budget_email`,
`AWS_PROFILE`, `SCHOLARCHAIN_RECORDS_DIR`, `SCHOLARCHAIN_MAX_PLAN_AGE_HOURS` (default 12),
`SCHOLARCHAIN_STABLE_TIMEOUT_SECONDS` (default 900), `SCHOLARCHAIN_TF_TIMEOUT_SECONDS` (default 7200),
`SCHOLARCHAIN_SBT_TIMEOUT_SECONDS`, `SCHOLARCHAIN_SMOKE_QUESTION`,
`SCHOLARCHAIN_SMOKE_QUERY_WAIT_SECONDS` (default 90), `SCHOLARCHAIN_BUCKET_REPORTS`,
`SCHOLARCHAIN_EXPERIMENT_RESULTS_DIR`, `SCHOLARCHAIN_EXPORT_MAX_ITEMS`,
`SCHOLARCHAIN_ARCHIVE_MAX_FILE_BYTES`, and, for the model keys, `ANTHROPIC_API_KEY` and `VOYAGE_API_KEY`
(held in Secrets Manager, injected into tasks; never exported in a shell that records history).

## 1. Prerequisites

| Item | Who | Notes |
|---|---|---|
| Tools: git, terraform (1.11 to below 2.0), AWS CLI v2, jq, sha256sum, timeout, curl 7.75 or newer, docker, sbt, JDK 17, shellcheck, python3 with PyYAML and jsonschema | H, A | each script header lists its own subset |
| Bootstrap state bucket (once) | **H**, `AWS_PROFILE=scholarchain` | `cd infra/terraform/bootstrap`, then `terraform init`, `terraform plan -out=bootstrap.tfplan`, `terraform apply bootstrap.tfplan`, `terraform output -raw state_bucket_name`. Then `export SCHOLARCHAIN_STATE_BUCKET=<name>` ([infra README](../infra/terraform/README.md), "Human steps" 1) |
| Course stack initialisation | **H** | `export TF_VAR_budget_email=<address>` (never in a file), then `cd infra/terraform/envs/course` and `terraform init -backend-config="bucket=${SCHOLARCHAIN_STATE_BUCKET}"` |
| Secret values | **H**, admin profile | `read -rs V; aws secretsmanager put-secret-value --secret-id scholarchain/anthropic-api-key --secret-string "$V"`, and the same for `scholarchain/voyage-api-key`. Never put a value in a file or a command line that is logged |
| Raw data in S3 | **H** | the DBLP slice file is cut by `datasets/scripts/make_dblp_subsets.py` and uploaded (AP7 step 3). The dataset scripts never modify or delete raw files ([dataset-manifest.yaml](../datasets/dataset-manifest.yaml), `checksums.policy`) |
| Experiment manifests approved | **H** | after the human commits, run `experiments/scripts/set-approved-commit.sh COMMIT_SHA` and commit the result ([README.md](../README.md) section 8, "The experiments"). The human did this in commit `b29c6ef` |

## 2. Local validation (before any AWS step)

| Step | Command | Who | Record |
|---|---|---|---|
| Agent system | `.claude/hooks/validate-agent-files.sh` | A | stdout |
| Hook tests | `.claude/hooks/tests/run-hook-tests.py` | A | summary per class |
| Full non-cloud validation | `bash scripts/check.sh [--out-dir DIR]` | A | `check-record.json` (five gates: agent system, shell, Terraform fmt and validate with `-backend=false`, schemas, `sbt check`) |
| Package jars and image | `bash scripts/package.sh [--allow-dirty] [--out-dir DIR]` | A | `package-record.json` (jar sha256, image tag = first 12 characters of the commit, image ID). Never pushes. A dirty tree is refused unless `--allow-dirty`, and `deploy.sh` then refuses the record |
| Local smoke test | `bash scripts/smoke-test.sh --local http://127.0.0.1:PORT [--health-only] [--question TEXT] [--out-dir DIR]` | A | `smoke-record.json`. Needs `ServiceMain --store fixture` running on 127.0.0.1 with `SCHOLARCHAIN_SERVICES_AUTH_MODE=local` ([modules/services/README.md](../modules/services/README.md), "ServiceMain"). The default question is the recorded fixture question: no model call |

Not replayed here. Replay and logs: wave B2 (`logs/replay/`).

## 3. Deployment

The approval mechanism is the plan checksum (decision U4): `plan.sh` prints the plan and its sha256, the
human reads it and types the sha256 as `--approved-sha256`. Nothing else authorises an AWS write.
Two toggles, both default off, control cost: `analytics_enabled` (EMR and the NAT gateway) and
`runtime_enabled` (Neptune, ECS, the API, the NAT gateway). Always pass both on the command line.

### 3.1 Plan (H-ro)

```text
AWS_PROFILE=scholarchain-ro bash scripts/plan.sh [--analytics on|off] [--runtime on|off] [--name NAME] [--out-dir DIR] [--require-clean] [--emr-primary-type m5.large|m5.xlarge]
```

- Needs `SCHOLARCHAIN_STATE_BUCKET` and `TF_VAR_budget_email`. Writes `NAME.tfplan`, `NAME.txt`,
  `NAME.record` to `/tmp/scholarchain-plans`. Never applies. Uses `plan -lock=false`.
- **A plan meant to be deployed needs `--require-clean`** on a committed tree. `deploy.sh` refuses any
  record that was not made on a clean tree.
- Read: add, change and destroy counts, replacements, IAM changes, high-cost resources, and the sha256.
  Security-relevant changes (IAM, the API Gateway mapping) also need code-reviewer review before any apply.
- Results at the Phase 13 gate (review-only, uncommitted tree): toggles off 160 to add, 0 to change, 0 to
  destroy; both toggles on 194, 0, 0
  ([phase-13 human-gate.md](agent-runs/phase-13/human-gate.md)). The signed plan of the real apply, with its
  checksum and counts: `(Part B)`.

### 3.2 Deploy (H, admin profile)

```text
AWS_PROFILE=scholarchain bash scripts/deploy.sh --plan-record NAME.record --approved-sha256 HEX64 [--package-record FILE] [--out-dir DIR] [--smoke-health-only]
AWS_PROFILE=scholarchain bash scripts/deploy.sh --plan-record NAME.record --approved-sha256 HEX64 --no-push [--out-dir DIR]
```

`deploy.sh` refuses (exit 2, nothing changed) when: the tree is dirty; the plan record's commit is not HEAD
or its image tag differs; the record says the plan tree was not clean; the approved sha256 differs from the
plan file's or the record's; the plan file is newer than its record, or the record is older than
`SCHOLARCHAIN_MAX_PLAN_AGE_HOURS`; the package record is missing, dirty or for another tag; or the account
differs from the bootstrap state bucket. Then, in order: push the image (an existing immutable tag is not
pushed again), re-hash the plan file, `terraform apply` of that saved plan file only, wait for the services
to be stable, write `deploy-record.json` (image digests, task definition revisions before and after), and
run `smoke-test.sh --aws`. Exit 4: failed after a write began (read the record). Exit 5: deployed and stable,
but the smoke test failed.

**Two-step deploy** (the ECR repositories must exist before an image is pushed): step one is a signed
`--runtime off` plan applied with `--no-push` (refused for a runtime-on plan). Step two is package, then a
second signed `--runtime on` plan, applied without `--no-push`. A deploy before any data is loaded uses
`--smoke-health-only` (decision J8). The full smoke test runs after the load.

### 3.3 The Phase 14 AP7 sequence (H)

The exact, ordered list is in [infra/terraform/README.md](../infra/terraform/README.md), "Phase 14 AP7
command sequence". It is the one copy to keep correct. Its steps:

| # | Step | Command (from that README) | Profile |
|---|---|---|---|
| 1 | package | `bash scripts/package.sh` | none (local) |
| 2 | EMR on: signed analytics-on plan, then apply | `AWS_PROFILE=scholarchain-ro bash scripts/plan.sh --analytics on --runtime off --name ap7-analytics-on --require-clean --emr-primary-type m5.xlarge`, then `AWS_PROFILE=scholarchain bash scripts/deploy.sh --plan-record /tmp/scholarchain-plans/ap7-analytics-on.record --approved-sha256 <sha256> --no-push` | ro, then admin |
| 3 | upload the slice's DBLP file | `AWS_PROFILE=scholarchain aws s3 cp datasets/raw/dblp/2026-11-01/subsets/${SLICE}/dblp-${SLICE}.xml.bz2 s3://${RAW}/raw/dblp/dblp.xml.2026-11-01/subsets/${SLICE}/dblp-${SLICE}.xml.bz2` | admin |
| 4 | upload jars and wrappers | `AWS_PROFILE=scholarchain bash scripts/run-bounded-pipeline.sh --upload-only` | admin |
| 5 | run the pipeline | `AWS_PROFILE=scholarchain bash scripts/run-bounded-pipeline.sh --profile dblp-only --slice "${SLICE}" --run-label "${RUN_LABEL}"` | admin |
| 6 | runtime on: signed plan, push and apply | `AWS_PROFILE=scholarchain-ro bash scripts/plan.sh --analytics off --runtime on --name ap7-runtime-on --require-clean`, then `AWS_PROFILE=scholarchain bash scripts/deploy.sh --plan-record /tmp/scholarchain-plans/ap7-runtime-on.record --approved-sha256 <sha256> --smoke-health-only` | ro, then admin |
| 7 | the loader: `plan`, then `load --stores s3,dynamodb,neptune`, as one-off Fargate tasks | `aws ecs run-task ... --overrides` with the loader override (full text in the infra README) | admin |
| 8 | the Phase 14 smoke gate | `AWS_PROFILE=scholarchain bash scripts/smoke-test.sh --aws "$(terraform -chdir=infra/terraform/envs/course output -raw api_endpoint)"` | admin |

`SLICE=tier-small` and `RUN_LABEL=ap7-${SLICE}-1` are the README's choices (a rerun needs a new label). The
real run's records (plan checksums, deploy record, image digests, task definition revisions, pipeline record,
run IDs, loader exit codes, smoke record): `(Part B)`.

Not replayed. Evidence for the sequence: [infra/terraform/README.md](../infra/terraform/README.md) (design),
and, once run, `(Part B)`.

## 4. Smoke tests

| Check | Command | Who |
|---|---|---|
| Local, six checks | `bash scripts/smoke-test.sh --local http://127.0.0.1:PORT` | A |
| Deployed API | `AWS_PROFILE=scholarchain bash scripts/smoke-test.sh --aws URL [--health-only] [--question TEXT] [--out-dir DIR]` | **H** (one model call; spends credits) |

Checks, in order: 1 `healthz` is 200; 2 `readyz` is 200; 3 `query` (a sync `POST /v1/query` returns an
answer with at least one VERIFIED claim that cites evidence; a 202 is followed to the job result within
`SCHOLARCHAIN_SMOKE_QUERY_WAIT_SECONDS`); 4 `evidence` (`GET /v1/evidence/{id}` is 200); 5 `idempotency` (the
same body and key returns `Idempotent-Replayed: true`); 6 `invalid-json` (400 `INVALID_JSON` with a trace
ID). `--health-only` runs 1, 2 and 6. Bodies are never printed. `--aws` signs with `curl --aws-sigv4`;
credentials reach curl through `-K -` on standard input only. `URL` is the HTTPS `execute-api` invoke URL
`(Part B)`.

**Known conflict for check 3:** check 3 sends a `sync` query. Behind API Gateway a query that takes longer
than 30 seconds ends at the gateway ([service-limits.md](service-limits.md), "Known conflict"). If check 3
fails on a slow question, use a short question (`--question`), and record whether the gateway cut the call.
The first AWS run of this check is `(Part B)`.

The API Gateway parameter mapping (`overwrite:header.x-scholarchain-caller`) is unverified until the first
`--aws` run: without the header the service answers 401 on `/v1/*`
([infra/terraform/README.md](../infra/terraform/README.md), "Ingress").

## 5. Bounded data run and experiments (H)

**Bounded pipeline.** `run-bounded-pipeline.sh` starts the Step Functions pipeline (eleven EMR steps) for
one slice, polls with a bound, and writes `pipeline-record.json`:

```text
AWS_PROFILE=scholarchain bash scripts/run-bounded-pipeline.sh --upload-only [--package-record FILE] [--out-dir DIR]
AWS_PROFILE=scholarchain bash scripts/run-bounded-pipeline.sh --profile NAME --slice SLICE [--run-label LABEL] [--package-record FILE] [--timeout-seconds N] [--poll-seconds N] [--stop-on-timeout] [--out-dir DIR]
AWS_PROFILE=scholarchain bash scripts/run-bounded-pipeline.sh --stage-args-dir DIR --slice SLICE [same options]
```

`NAME` is `dblp-only` (any slice; the J02 step is a recorded no-op) or `enriched` (slice `tier-main` only).
It checks that every raw input exists and every snapshot label is in the dataset manifest. Exit 4: the
execution ended FAILED, TIMED_OUT or ABORTED (recorded); exit 5: the wait timed out while the execution is
still RUNNING, and the EMR cluster keeps costing money, so stop it (`--stop-on-timeout`, or the console). A
failed execution is never retried; a rerun needs a new `--run-label`. The loader is not a pipeline step:
the script prints the next human step.

**Experiments** (manifests A to F in [experiments/manifests/](../experiments/manifests/)):

```text
bash scripts/run-experiment.sh --manifest experiments/manifests/NAME.json --check-only
AWS_PROFILE=scholarchain bash scripts/run-experiment.sh --manifest experiments/manifests/NAME.json --approved-ceiling-usd N [--results-dir DIR] [--upload-s3]
```

`--check-only` calls no AWS and may run anywhere. A real run needs a committed, unchanged manifest and
runner, a clean tree, an `approvedCommit` that is HEAD or an ancestor, and `--approved-ceiling-usd` at least
the manifest's hard ceiling. Each run writes a new folder with `run-record.json`. Experiment C is a
scaling-policy test only (nothing consumes the queue, so drain time is not measured). Concurrency, ceilings
and durations are in the manifests. The EMR comparison is resource scaling, not automatic elasticity.
Results: `(Part B)`.

**Evidence archive** (H; it writes under `docs/agent-runs/`, which agents never write; run it before
cleanup):

```text
AWS_PROFILE=scholarchain-ro bash scripts/archive-evidence.sh --phase NN [--label LABEL] [--records-dir DIR] [--plans-dir DIR] [--experiments-dir DIR] [--include FILE]... [--cloudwatch --start ISO --end ISO] [--export-dynamodb] [--s3-copy]
```

It copies plain-text records only (never a `.tfplan`), replaces every account number with `<account-id>`, and
fails with nothing copied if a 12-digit number remains. `--export-dynamodb` exports the `RunLedger` and
`EvidenceBundle` rows. `--s3-copy` needs the admin profile.

## 6. Common failures

Each row is taken from a script header, a module README or a Phase 13 review record. Status: documented,
not reproduced.

| Symptom | Likely cause (source) | Action | Who |
|---|---|---|---|
| Any script prints `RESULT: REFUSED`, exit 2 | a precondition failed before anything changed: wrong profile, run inside an agent session, dirty tree, plan too old, commit or tag mismatch (script headers) | read the `STEP` lines, fix the precondition, run again | H |
| `deploy.sh` refuses: "plan file newer than its record" or "record older than 12 hours" | the plan was re-run or is stale (deploy.sh header, decision J3) | make a new plan with `plan.sh --require-clean` and sign it again | H-ro, H |
| `deploy.sh` exit 4 | failed after a write began: an image was pushed, the apply ran, or the stability wait failed | read `deploy-record.json` and the apply log (0600, in the out dir); do not re-run blindly. Roll back (section 7) if the service is unhealthy | H, then incident (section 8) |
| `deploy.sh` exit 5 | deployed and stable, but the smoke test failed | run the smoke test again with `--health-only`, then the checks one by one; decide on rollback | H |
| Smoke check 3 fails on a slow question | the 30-second API Gateway integration limit (service-limits.md) | retry with a short question, or `async` | H |
| Smoke or API: `401 UNAUTHENTICATED` on `/v1/*` | the gateway did not set `x-scholarchain-caller` (the unverified parameter mapping), or the request was not signed | check the integration `request_parameters` in `runtime_compute/main.tf` and the signing identity | H, infra-engineer |
| `/readyz` is 503 `ANTHROPIC_KEY_MISSING` or `VOYAGE_KEY_MISSING` | the secret value was never put (prerequisites), or the task has no secret injected | put the value with the admin profile (section 1); redeploy only if the task definition changed | H |
| `/readyz` is 503 `PROMPTS_MISSING` or `PROMPTS_INVALID` | prompt files missing from the image or a version mismatch | rebuild the image from a clean tree; check `project/docker/Dockerfile` (prompts are copied to `/app/prompts`) | build-engineer |
| `/readyz` is 503 `GRAPH_UNAVAILABLE` | the graph snapshot cannot be read: Neptune not loaded or unreachable | run the loader step (`plan`, then `load`); check the security groups | H |
| `/readyz` is 503 `BREAKER_OPEN`, or `503 DEPENDENCY_UNAVAILABLE` on a route | a downstream breaker opened after 5 consecutive failures for 30 s | read `GET /metrics` (`breakers`, `executors`) and the logs; the breaker closes after one successful trial | A-ro, H |
| `429 OVERLOADED` | a route group's bounded queue is full | back off and retry; do not raise the limits without the human's approval | any |
| A job reads `FAILED` with `JOB_ABANDONED` | the task that ran it died or stalled past `services.jobs.staleAfterMs` (300000 ms) | send the query again with a new `Idempotency-Key` | any |
| `GET /v1/explain/{queryId}` or `evidence` is 404 for a 200 answer | the audit or evidence items were not stored (`evidencePersisted: false`) | read the `evidence-not-persisted` log line and the `evidenceWriteFailures` counter | A-ro |
| Pipeline `REFUSED` at the start | the raw file is missing, the profile does not allow the slice, or the cluster is not up | upload the raw file, choose the right profile, check `analytics_enabled` | H |
| Pipeline exit 4, entity-resolution step ends with an out-of-memory exit (exit code 3) | the slice is too big for the primary node's heap (infra README "Known limits") | use the `m5.xlarge` primary node (`plan.sh --emr-primary-type m5.xlarge`), or a smaller slice (dataset-engineer) | H |
| Pipeline exit 5 | the wait timed out and the execution is still RUNNING | rerun with `--stop-on-timeout`, or stop the execution in the console; the cluster costs money | H |
| ER step: "destination prefix already holds objects" | a failed copy left a partial prefix | the human deletes that prefix (a destructive action, so not an agent's) and reruns with a new `--run-label` | H |
| Loader refuses to reload after a Neptune cluster was recreated | `NeptuneLoading` blocks a run whose recorded load ID is unknown to the new cluster (Phase 13 review, N1) | do not proceed; needs a storage-engineer fix or a new pipeline run (the only escape is a ledger data repair, a human decision) | H, storage-engineer |
| An AWS CLI error line shows the account number on screen | the CLI error paths are not masked (Phase 13 review, N2) | keep terminals out of recordings and out of files; use `<account-id>` in anything written | H |
| `terraform apply` or `destroy` is blocked in an agent session | by design (guard, deny rules) | the human runs it | H |
| A guard block on a legitimate read-only command | known false blocks, listed in [docs/agents.md](agents.md) "False blocks" | do not work around it; use the workaround listed there or ask the human | any |

## 7. Rollback

The writers table in [docs/agents.md](agents.md) ("Rollback writers") governs who does what.

| Actor | Does | Where |
|---|---|---|
| Human (H, admin profile) | the AWS-side rollback: `scripts/rollback.sh` | the ECS services; the record goes to `--out-dir` (`SCHOLARCHAIN_RECORDS_DIR`), outside the repository; `archive-evidence.sh` copies it later |
| deploy-engineer, inside an active deployment run | prepares the evidence and the exact command, then verifies read-only | `reports/deployments/**` |
| incident-responder, outside a deployment run | the same, plus cause, follow-up owner and a preventive test or control before anyone deploys again | `docs/incidents/**` |
| Orchestrator | archives the routed agent's report verbatim | `docs/agent-runs/phase-*/` |

```text
AWS_PROFILE=scholarchain-ro bash scripts/rollback.sh --deploy-record FILE --list
AWS_PROFILE=scholarchain bash scripts/rollback.sh --deploy-record FILE [--to before|after] [--out-dir DIR]
```

`--list` is read-only and checks that the target revisions are ACTIVE. The default target is `before` (the
revision each service ran before that deploy); `--to after` targets the revision that deploy created, which
also undoes a rollback. The script updates each service with one attempt, waits for stability, and writes
`rollback-record.json`. It never runs Terraform, deregisters a task definition, changes the desired count,
pushes an image or deletes anything. A service created by that deploy has no earlier revision and is
skipped: take it down with the runtime toggle through Terraform.

After a rollback, Terraform shows the task definition as drift. Plan again at the earlier commit (so the image
tag in the plan is the earlier tag) and apply that signed plan. Verify read-only with `scholarchain-ro`: the
target revision is live, `/healthz` and `/readyz` pass, `smoke-test.sh` passes, and no critical alarm is in
alarm. The first rollback record and its verification: `(Part B)` (the failure and recovery example, Phase 15
experiment F).

Not replayed.

## 8. Incident escalation

1. **Stop and contain.** A suspected secret exposure stops all work and goes to the human at once
   ([docs/agents.md](agents.md), "Escalation policy"). Do not paste the value anywhere.
2. **Route.** `/incident` routes to incident-responder (lifecycle stage 18). A rollback inside an active
   deployment run routes to deploy-engineer; outside one, to incident-responder.
3. **Diagnose read-only** with `scholarchain-ro`: `/healthz`, `/readyz`, `/metrics` (breakers, executors,
   `evidenceWriteFailures`), CloudWatch alarms (api CPU, Neptune CPU, two dead-letter queues), the dashboard,
   service events, the request and trace IDs from the error body, and the `query-accepted` log line that links
   a query ID to its request and trace IDs.
4. **Escalate to the human** for any data, security, schema or destructive action, and for every AWS write
   (decision F). The incident record is `docs/incidents/**`, written by incident-responder.
5. **Close** only after the cause, a follow-up owner and a preventive test or control are recorded.

Severity levels and an on-call rota are not defined in the repository; none is invented here.

## 9. Cleanup (H)

`scripts/cleanup.sh` is human-only and prints what it will delete and keep before it changes anything.

```text
AWS_PROFILE=scholarchain-ro bash scripts/cleanup.sh --list-only [--delete-evidence-buckets] [--out-dir DIR]
AWS_PROFILE=scholarchain bash scripts/cleanup.sh --yes-destroy-course [--out-dir DIR]
AWS_PROFILE=scholarchain bash scripts/cleanup.sh --yes-destroy-course --delete-evidence-buckets --archive-location TEXT --archive-manifest FILE [--out-dir DIR]
```

Needs `SCHOLARCHAIN_STATE_BUCKET` and `TF_VAR_budget_email`. Order:

1. Archive the evidence first: `archive-evidence.sh` (section 5), including `--export-dynamodb`, and the
   experiment run folders. Nothing required for grading is deleted before it is archived in the repository.
2. `--list-only` (the rehearsal): inventory, the DELETE and KEEP listing, the change plan and the destroy
   plan. Changes nothing. Its saved output is the cleanup rehearsal, `(Part B)`.
3. `--yes-destroy-course`: deletes every hourly and costly resource and the regenerable buckets (raw,
   curated, graph, rag, artifacts). **Keeps** the `reports` and `logs` buckets and the state bucket. The kept
   buckets still expire objects by lifecycle rules (logs after 30 days, noncurrent report versions after 30
   days). Any change before the destroy is a saved plan that must contain in-place updates only; the destroy
   is a saved plan applied as that file and refused if it would touch the evidence module.
4. Deleting the evidence buckets is separate and archive-gated: sync them to an archive, write
   `manifest.sha256` with `sha256sum`, copy the archive to the instructor-approved location, then run the
   third command above ([infra/terraform/README.md](../infra/terraform/README.md), "Cleanup"). The script
   checks the manifest format and `sha256sum --check`; it cannot prove the archive is complete.
5. Take the second inventory, after the cleanup (`--list-only` again, or the read-only inventory), and keep
   both inventories as the before and after evidence (D20). Both inventories and the cleanup output:
   `(Part B)`.

The bootstrap state bucket survives cleanup; its deletion is a separate human act, blocked by
`prevent_destroy`. After a cleanup, `terraform apply` of `envs/course` would recreate everything else.

Not replayed. The cleanup rehearsal output is saved in Part B (`logs/cleanup-rehearsal.log`).

## 10. What Part B adds

`(Part B)` placeholders to fill from the human's Phase 14 to 16 records: the signed plan checksums and
counts, the deploy record (image digests, task-definition revisions), the pipeline record and run IDs, the
loader exit codes, the first `smoke-test.sh --aws` result (including whether check 3 hit the 30-second
gateway limit), measured times and costs, the rollback record, the cleanup rehearsal and the before and
after inventories, and the replay log of each local command (wave B2).
