# ScholarChain runbook

**Status: Part B, 2026-11-29**, checked against code commit `7fb89aa` (no code change in Phase 17; Part A
draft `b29c6ef`). Finished from the Phase 14 and 15 runbooks
([phase-14 runbook](agent-runs/phase-14/runbook-2026-11-25.md),
[window 1](agent-runs/phase-15/runbook-window1.md), [window 2](agent-runs/phase-15/runbook-window2.md)) and
their records. The deployed application no longer exists (runtime destroyed 2026-11-28; the final cleanup was
run by the human on 2026-11-29, section 9).

**Replay status.** documentation-engineer replayed none of the commands in this runbook when it wrote the text.
The local commands (section 2) were replayed in wave B2 (2026-11-29, code commit `7fb89aa`, tree dirty with
document edits only; label: local) and their results are in section 2, with the logs under
[agent-runs/phase-17/logs/replay/](agent-runs/phase-17/logs/replay/). Every AWS command is **not
replayed**: agents cannot run them (decision F). Each is documented from its script header and, where the
human ran it, from the Phase 14 or 15 record cited next to it (label `aws`). Each section says which.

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
up per script. **Two exceptions:** `cleanup.sh` exits 1 (not 3) on a bad argument, because its argument
errors go through `fail` (script lines 109 to 112 and 122 to 159), and it has no exit 3 or higher.
`archive-evidence.sh` exits 3 on bad usage (script header). Records go to `SCHOLARCHAIN_RECORDS_DIR` (default
`/tmp/scholarchain-records`), plans to `/tmp/scholarchain-plans`, both outside the repository. **`cleanup.sh`
writes to its own `--out-dir`, default `/tmp/scholarchain-cleanup`** (script line 106), not to the records
directory; see section 9 for how its inventories reach the repository.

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
| Secret values | **H**, admin profile | `read -rs V; aws secretsmanager put-secret-value --secret-id scholarchain/anthropic-api-key --secret-string "$V"`, and the same for `scholarchain/voyage-api-key`. Never put a value in a file or a command line that is logged. **Known limit (review A-11):** this form, copied from [infra/terraform/README.md](../infra/terraform/README.md) (line 854), passes the value as an argument, so it is visible in the process list of the same user (`/proc`) while the CLI runs. It is not written to history or logs. The root command is infra-engineer's and is not changed in Phase 17; a safer form (`--secret-string file://` from a 0600 file removed afterwards) is the human's choice |
| Raw data in S3 | **H** | the DBLP slice file is cut by `datasets/scripts/make_dblp_subsets.py` and uploaded (AP7 step 3). The dataset scripts never modify or delete raw files ([dataset-manifest.yaml](../datasets/dataset-manifest.yaml), `checksums.policy`) |
| Experiment manifests approved | **H** | after the human commits, run `experiments/scripts/set-approved-commit.sh COMMIT_SHA` and commit the result ([README.md](../README.md) section 8, "The experiments"). The first pin was `a35a919` (the Phase 13 commit; [agent-report-experiment-engineer-d1-d3-planning.md](agent-runs/phase-15/agent-report-experiment-engineer-d1-d3-planning.md), line 30). Phase 15 re-pinned the manifests more than once, and every manifest now carries `approvedCommit` `ec167a281bf3b3eec98414194f3abdb27fba0554` (`experiments/manifests/*.json`, line 6), set in commit `69d41a6` |

## 2. Local validation (before any AWS step)

| Step | Command | Who | Record |
|---|---|---|---|
| Agent system | `.claude/hooks/validate-agent-files.sh` | A | stdout |
| Hook tests | `.claude/hooks/tests/run-hook-tests.py` | A | summary per class |
| Full non-cloud validation | `bash scripts/check.sh [--out-dir DIR]` | A | `check-record.json` (five gates: agent system, shell, Terraform fmt and validate with `-backend=false`, schemas, `sbt check`) |
| Package jars and image | `bash scripts/package.sh [--allow-dirty] [--out-dir DIR]` | A | `package-record.json` (jar sha256, image tag = first 12 characters of the commit, image ID). Never pushes. A dirty tree is refused unless `--allow-dirty`, and `deploy.sh` then refuses the record |
| Local smoke test | `bash scripts/smoke-test.sh --local http://127.0.0.1:PORT [--health-only] [--question TEXT] [--out-dir DIR]` | A | `smoke-record.json`. Needs the fixture service running on 127.0.0.1 (next paragraph). The default question is the recorded fixture question: no model call |

**Starting the fixture service for the local smoke test (replayed form, B2).** The service reads its whole
configuration before it picks the store, so fixture mode needs these settings (names only; the values other than
the first three are placeholders, and fixture mode calls no AWS, Anthropic or Voyage service): `SCHOLARCHAIN_SERVICES_AUTH_MODE=local`,
`SCHOLARCHAIN_SERVICES_HTTP_BIND_ADDRESS=127.0.0.1` (local mode refuses any other bind),
`SCHOLARCHAIN_SERVICES_HTTP_PORT` (a free port), `SCHOLARCHAIN_AWS_REGION`, `SCHOLARCHAIN_BUCKET_RAW`,
`SCHOLARCHAIN_BUCKET_CURATED`, `SCHOLARCHAIN_BUCKET_GRAPH`, `SCHOLARCHAIN_BUCKET_RAG`,
`SCHOLARCHAIN_BUCKET_ARTIFACTS`, `SCHOLARCHAIN_BUCKET_LOGS`, `SCHOLARCHAIN_BUCKET_REPORTS`,
`SCHOLARCHAIN_VECTOR_BUCKET`, `SCHOLARCHAIN_TABLE_PREFIX`, `SCHOLARCHAIN_NEPTUNE_ENDPOINT`,
`SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN`, `SCHOLARCHAIN_ANTHROPIC_SECRET_ID` and `SCHOLARCHAIN_VOYAGE_SECRET_ID`
(the last two take an identifier, never a secret value). Then, from the repository root, as a host process:

```text
java -jar app.jar --store fixture --root "$PWD"
```

`app.jar` is the jar from the packaged image (`/app/app.jar` in `scholarchain/services:TAG`, per
`project/docker/Dockerfile` line 10). One way to copy it out: `cid=$(docker create scholarchain/services:TAG)`, then
`docker cp "$cid":/app/app.jar ./app.jar`, then `docker rm "$cid"` (**not replayed as a separate step**: B2 extracted
the jar but did not log the command line). `--root` is required, or the service stops with `build.sbt not found above the working directory`.

**Not replayed as written:** the `sbt ... ServiceMain --store fixture` form of
[modules/services/README.md](../modules/services/README.md), which hides about 15 of these settings behind `...`
(a known limit, recorded in [README.md](../README.md) section 9; that file is not changed in Phase 17), and the
image alone. **Negative result:** the container on Docker Desktop for WSL cannot serve the host's `127.0.0.1`
(smoke test `RESULT: FAIL 6 smoke check(s) failed`, exit 1,
[22-smoke-local.log](agent-runs/phase-17/logs/replay/22-smoke-local.log)).

**Replay results (label: local, B2, 2026-11-29; logs in
[agent-runs/phase-17/logs/replay/](agent-runs/phase-17/logs/replay/)):**

| Step | Result | Log |
|---|---|---|
| Agent system | exit 0, `validate-agent-files: OK (18 agents, 5 commands, matrix rows 18, hook test cases 675)` | [12-validate-agent-files.log](agent-runs/phase-17/logs/replay/12-validate-agent-files.log) |
| Hook tests | exit 0, `TOTAL 675  PASS 672  FAIL 0  OPEN 3  STALE 0` (the 3 OPEN are `HK2-O01` to `HK2-O03`, known limits 8 and 9) | [13-hook-tests.log](agent-runs/phase-17/logs/replay/13-hook-tests.log) |
| `check.sh` | exit 0, 38.6 min, `RESULT: PASS every gate passed` (all five gates). sbt "Passed: Total" lines as printed, unlabeled by project: 57, 360, 450, 212, 463, 123, 534, 201, 375, all Failed 0 and Errors 0. The log holds three runs: the `test` block (lines 1453 to 3133), the `contractTests` block (lines 3135 to 3162: nine "No tests to run" lines, then Total 50, Ignored 1) and a second full pass of the nine projects (lines 5158 to 6050) that `markTestRun` runs (`build.sbt` lines 366 to 374) | [25-check.log](agent-runs/phase-17/logs/replay/25-check.log) |
| `package.sh --allow-dirty` | exit 0, 31 s, `RESULT: PASS package record written (nothing was pushed)`, tree `dirty` (deviation: parallel document edits), image `scholarchain/services:7fb89aa58ad7` | [16-package.log](agent-runs/phase-17/logs/replay/16-package.log) |
| Local smoke test | exit 0, `RESULT: PASS all smoke checks passed`, 6 of 6, against the host process above | [24-smoke-local.log](agent-runs/phase-17/logs/replay/24-smoke-local.log) |
| `smoke-test.sh --self-test` | exit 0, `RESULT: PASS signer self-test` (botocore cross-check skipped) | [14-smoke-self-test.log](agent-runs/phase-17/logs/replay/14-smoke-self-test.log) |
| `--help` of the eleven scripts | each exit 0, usage printed | `01-help-check.log` to `11-help-emulator-check.log` in the same folder |

Everything else in this runbook is not replayed.

## 3. Deployment

The approval mechanism is the plan checksum (decision U4): `plan.sh` prints the plan and its sha256, the
human reads it and types the sha256 as `--approved-sha256`. Nothing else authorises an AWS write.
Two toggles, both default off, control cost: `analytics_enabled` (EMR and the NAT gateway) and
`runtime_enabled` (Neptune, ECS, the API, the NAT gateway). Always pass both on the command line.

### 3.1 Plan (H-ro)

```text
AWS_PROFILE=scholarchain-ro bash scripts/plan.sh [--analytics on|off] [--runtime on|off] [--name NAME] [--out-dir DIR] [--require-clean] [--emr-primary-type m5.xlarge] [--neptune-instance-class db.t4g.medium|db.r6g.large] [--emr-core-nodes 2|4]
```

- Needs `SCHOLARCHAIN_STATE_BUCKET` and `TF_VAR_budget_email`. Writes `NAME.tfplan`, `NAME.txt`,
  `NAME.record` to `/tmp/scholarchain-plans`. Never applies. Uses `plan -lock=false`.
- **A plan meant to be deployed needs `--require-clean`** on a committed tree. `deploy.sh` refuses any
  record that was not made on a clean tree.
- Read: add, change and destroy counts, replacements, IAM changes, high-cost resources, and the sha256.
  Security-relevant changes (IAM, the API Gateway mapping) also need code-reviewer review before any apply.
- Results at the Phase 13 gate (review-only, uncommitted tree): toggles off 160 to add, 0 to change, 0 to
  destroy; both toggles on 194, 0, 0
  ([phase-13 human-gate.md](agent-runs/phase-13/human-gate.md)).
- **The real plans (label `aws`).** Phase 14 made and applied 16 signed plans (17 were made; plan 12 showed an
  unexplained Cloud Map replacement, was refused and never applied). Each was read before approval, by a second
  reviewer with `terraform show` and by the orchestrator recomputing the sha256 (checksum, counts, replacement
  and destroy lines, account and Region, cost bound): [human-approvals.md](agent-runs/phase-14/human-approvals.md).
  The first was `p14-base`, 160 to add, 0 to change, 0 to destroy, sha256
  `675f7bb5281f5d512e9f53b746c3ffa2be9ccfad265bb6aa8e9149955f3b4207`, commit `b29c6efdc866`; the last was the
  toggles-off `p14-toggles-off-17`, 0 / 0 / 31, sha256
  `2e68da2647182d089edfa82f2de7b6da3e965bf63720364707e06a02a71d7321`
  ([deploy-record.json](agent-runs/phase-14/evidence/phase-14-close/records/deploy-record.json)). Plan records
  and texts (account masked, never a `.tfplan`):
  [evidence/phase-14-close/plans/](agent-runs/phase-14/evidence/phase-14-close/plans/). Phase 15 plans:
  [phase-15 human-approvals.md](agent-runs/phase-15/human-approvals.md).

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
| 3 | upload the slice's DBLP file. First define `RAW` (needs the admin profile exported, see the note below): `RAW="$(terraform -chdir=infra/terraform/envs/course output -json bucket_names \| jq -r .raw)"` | `AWS_PROFILE=scholarchain aws s3 cp datasets/raw/dblp/2026-11-01/subsets/${SLICE}/dblp-${SLICE}.xml.bz2 s3://${RAW}/raw/dblp/dblp.xml.2026-11-01/subsets/${SLICE}/dblp-${SLICE}.xml.bz2` | admin |
| 4 | upload jars and wrappers | `AWS_PROFILE=scholarchain bash scripts/run-bounded-pipeline.sh --upload-only` | admin |
| 5 | run the pipeline | `AWS_PROFILE=scholarchain bash scripts/run-bounded-pipeline.sh --profile dblp-only --slice "${SLICE}" --run-label "${RUN_LABEL}"` | admin |
| 6 | runtime on: signed plan, push and apply. **For a bulk-load window add `--neptune-instance-class db.r6g.large`** (decision K31; the default `db.t4g.medium` ran out of memory in the load) | `AWS_PROFILE=scholarchain-ro bash scripts/plan.sh --analytics off --runtime on --neptune-instance-class db.r6g.large --name ap7-runtime-on --require-clean`, then `AWS_PROFILE=scholarchain bash scripts/deploy.sh --plan-record /tmp/scholarchain-plans/ap7-runtime-on.record --approved-sha256 <sha256> --smoke-health-only` | ro, then admin |
| 7 | the loader: `plan`, then `load --stores s3,dynamodb,neptune`, as one-off Fargate tasks | `aws ecs run-task ... --overrides` with the loader override (full text in the infra README) | admin |
| 8 | the Phase 14 smoke gate | `AWS_PROFILE=scholarchain bash scripts/smoke-test.sh --aws "$(terraform -chdir=infra/terraform/envs/course output -raw api_endpoint)"` | admin |

**Admin profile for the `terraform output` calls (review A-5, Phase 13 disposition N8).** `terraform output`
reads the state from the S3 backend, so steps 3, 7 and 8 need the admin profile exported in the shell
(`export AWS_PROFILE=scholarchain`), including the `terraform -chdir=... output` inside `$(...)` of step 8,
which a per-command `AWS_PROFILE=` prefix on `smoke-test.sh` does not reach. The root cause (the sequence in
the infra README does not export it) is infra-engineer's and is recorded, not changed, in Phase 17.

`SLICE=tier-small` and `RUN_LABEL=ap7-${SLICE}-1` are the README's choices (a rerun needs a new label).

**What the real run was (label `aws`; not replayed here, documented from the records).**
- Phase 14 (AP7), run 8 `ap7-tier-small-8`, execution `pipeline-89712b4e3e39-20261124T233146Z`: SUCCEEDED in
  39 m 21 s, pipeline exit 0; runs 1 to 7 failed, were cancelled, or succeeded without exports (causes: decisions
  K12 to K27). Run ID `sc-run:v1:9177977c448d5776ba4654f6dbf41e95b8244a404756de1bf298397a5de56f92`. Records:
  [pipeline-record.json](agent-runs/phase-14/evidence/phase-14-close/records/pipeline-record.json),
  [deploy-record.json](agent-runs/phase-14/evidence/phase-14-close/records/deploy-record.json),
  [smoke-record.json](agent-runs/phase-14/evidence/phase-14-close/records/smoke-record.json),
  [package-record.json](agent-runs/phase-14/evidence/phase-14-close/records/package-record.json); the account
  of events is [Phase 14 final report](agent-runs/phase-14/final-report.md) and
  [reports/deployments/2026-11-23-course.md](../reports/deployments/2026-11-23-course.md).
- Loader (step 7): two tasks, `plan` then `load`; after the Neptune cluster was recreated the reload used
  `--stores neptune --reload --confirm-no-neptune-job` (K32, K33), and the embed used
  `EmbedMain run --units <uri> --max-units <N>` (a cap is required since Phase 15). The load took about 58 min on
  `db.r6g.large`, verification 12 of 12 counts equal, 0 failures of 200 sampled edges.
- Expected exit codes seen in practice: `deploy.sh --smoke-health-only` on an empty Neptune ends with **exit 5**
  (deployed and stable, `/readyz` 503 `GRAPH_UNAVAILABLE`; checks 1 and 6 pass), and that is the expected
  result before the loader runs ([phase-14 runbook](agent-runs/phase-14/runbook-2026-11-25.md), step 3). Do not
  run the rollback hint it prints.
- Phase 15 repeated the sequence for two windows (A, then B, C, D, E and F-api); the plans, deploys and
  smokes are in [phase-15 human-approvals.md](agent-runs/phase-15/human-approvals.md) and the two window
  runbooks.

Not replayed. Evidence for the sequence: [infra/terraform/README.md](../infra/terraform/README.md) (design)
and the records above.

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
(`terraform output api_endpoint`; the form is in [api.md](api.md), section 1).

**Check 3 and the 30-second gateway limit.** Check 3 sends a `sync` query. The deployed service answers
`202` after 25 s (decision K6), so the check follows the job instead of meeting the gateway's 30 s cut. On AWS
the full smoke passed 6 of 6 on 2026-11-25 (label `aws`,
[smoke-record.json](agent-runs/phase-14/evidence/phase-14-close/records/smoke-record.json)), and no response
over 30 s was recorded in Phases 14 and 15 ([service-limits.md](service-limits.md), "API Gateway 30-second
integration timeout: verdict"). If check 3 fails on a slow question, use a short question (`--question`).

**Smoke history that matters when you read a result (label `aws`).**
- K34: curl 7.81 `--aws-sigv4` mis-signed paths with `%3A`, so checks 3 and 4 got `403` from API Gateway;
  `smoke-test.sh` now signs with an in-script SigV4 signer (`--self-test` runs offline). A smoke before that fix
  is not evidence of an application fault ([Phase 14 final report](agent-runs/phase-14/final-report.md), section 3).
- Cold Neptune: after a Neptune start the first graph read can exceed its 10 s timeout and the query
  **abstains with `INSUFFICIENT_EVIDENCE`** (HTTP 200, 0 claims), so check 3 fails although nothing is broken.
  On 2026-11-28 the first smoke after the restart failed check 3 this way and the rerun two minutes later
  passed 6 of 6 ([phase-15 decisions.md](agent-runs/phase-15/decisions.md), W2-R; diagnosis in
  [the incident-responder report](agent-runs/phase-15/agent-report-incident-responder-w2-smoke-after-start.md)).
  Rule used afterwards: run one warm-up query after any Neptune start before judging check 3.

The API Gateway parameter mapping (`overwrite:header.x-scholarchain-caller`) worked on AWS by effect: the
signed `/v1/*` calls returned 200. Without the header the service answers 401 on `/v1/*`
([infra/terraform/README.md](../infra/terraform/README.md), "Ingress").

## 5. Bounded data run and experiments (H)

**Bounded pipeline.** `run-bounded-pipeline.sh` starts the Step Functions pipeline (twelve EMR steps, the last is `exports`) for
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
Results (label `aws`): [phase-15 summary](../experiments/results/phase-15/summary.md) (A, B 2-core and
4-core, C run 2, D at c1, c10 and c50, E with 2 repeats, F-api attempt 2) and
[evaluation.md](evaluation.md). Not run: D at c100, E with 4 repeats, and the worker variant of F
(`exp-f-failure-recovery`). The runners' known faults (C run 1 and 2, F-api attempt 1 and its 403 polls) are
kept in the summary, not fixed in Phase 17.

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
| Smoke check 3 fails with HTTP 200 and no VERIFIED claim | probably a cold Neptune after a start: the first graph read hit its 10 s timeout and the query abstained `INSUFFICIENT_EVIDENCE` (phase-15 decision W2-R; mechanism not confirmed) | run one warm-up query, then the smoke again | H |
| Smoke check 3 fails on a slow question | the 30-second API Gateway integration limit applies only if the wait exceeds it; the deployed wait is 25 s (K6), and no gateway cut was ever recorded ([service-limits.md](service-limits.md)) | retry with a short question, or `async` | H |
| Smoke checks 3 and 4 get `403` from API Gateway | before K34, curl's `--aws-sigv4` mis-signed paths containing `%3A` (IDs contain `:`) | use the current `smoke-test.sh` (in-script signer); for other signed calls, encode the colon the way the signer does | H |
| Neptune bulk load ends OUT_OF_MEMORY on `db.t4g.medium` | the default class is too small for the load (K31) | plan the runtime with `--neptune-instance-class db.r6g.large` for the load window | H |
| The loader refuses to reload after a Neptune cluster was recreated: a stage `FAILED` with an unknown load ID | `NeptuneLoading` blocks a reload whose recorded load ID the new cluster does not know | `load --stores neptune --reload --confirm-no-neptune-job`; it lifts the block only when Neptune answers `BulkLoadIdNotFoundException` (K32) or HTTP 400 "The load with id = ... does not exist" (K33); any timeout or other error still refuses | H |
| EMR cluster creation rejected: `m5.large` | EMR rejects `m5.large` (K9) | the defaults are `m5.xlarge` | H |
| EMR plan rejected for a managed-scaling policy with minimum = maximum | EMR rejects it (W1-K1) | use `--emr-core-nodes 2\|4` for a fixed-size cluster (no policy) | H |
| EMR cluster does not reach 4 core nodes, or fails to start | the account's running On-Demand Standard vCPU quota (16 on 2026-11-26) is below the need (20 for 5 x `m5.xlarge`) | request an increase in Service Quotas (the human raised it to 24) | H |
| A preflight report says "drift" while an apply is running | the preflight read the state during the apply it was checking (Phase 14 preflight 16: the human started the deploy before the preflight result) | do not start the deploy before the preflight result is back ([Phase 14 final report](agent-runs/phase-14/final-report.md), section 5). The Phase 15 `toggles-off-1` deploy was also refused once; see [phase-15 final report](agent-runs/phase-15/final-report.md), section 4 | H |
| Smoke or API: `401 UNAUTHENTICATED` on `/v1/*` | the gateway did not set `x-scholarchain-caller` (the unverified parameter mapping), or the request was not signed | check the integration `request_parameters` in `runtime_compute/main.tf` and the signing identity | H, infra-engineer |
| `/readyz` is 503 `ANTHROPIC_KEY_MISSING` or `VOYAGE_KEY_MISSING` | the secret value was never put (prerequisites), or the task has no secret injected | put the value with the admin profile (section 1); redeploy only if the task definition changed | H |
| `/readyz` is 503 `PROMPTS_MISSING` or `PROMPTS_INVALID` | prompt files missing from the image or a version mismatch | rebuild the image from a clean tree; check `project/docker/Dockerfile` (prompts are copied to `/app/prompts`) | build-engineer |
| `/readyz` is 503 `GRAPH_UNAVAILABLE` | the graph snapshot cannot be read: Neptune not loaded or unreachable | run the loader step (`plan`, then `load`); check the security groups | H |
| `/readyz` is 503 `BREAKER_OPEN`, or `503 DEPENDENCY_UNAVAILABLE` on a route | a downstream breaker opened after 5 consecutive failures for 30 s | read `GET /metrics` (`breakers`, `executors`) and the logs; the breaker closes after one successful trial | H (through the gateway, which needs `execute-api:Invoke`; `scholarchain-ro` is not known to hold it, review A-2). Logs and CloudWatch: A-ro |
| `429 OVERLOADED` | a route group's bounded queue is full | back off and retry; do not raise the limits without the human's approval | any |
| A job reads `FAILED` with `JOB_ABANDONED` | the task that ran it died or stalled past `services.jobs.staleAfterMs` (300000 ms) | send the query again with a new `Idempotency-Key` | any |
| `GET /v1/explain/{queryId}` or `evidence` is 404 for a 200 answer | the audit or evidence items were not stored (`evidencePersisted: false`) | read the `evidence-not-persisted` log line (A-ro, CloudWatch Logs) and the `evidenceWriteFailures` counter (`GET /metrics`: H, through the gateway) | A-ro for the log, H for the counter |
| The api task is stopped or replaced; in-flight queries die | ECS replaced a task. The api has no graceful shutdown: 4 jobs were in flight at the stop in INC-2026-11-28-F-API, 3 finished and 1 stayed `RUNNING`, later read as `FAILED JOB_ABANDONED`. The gateway returned 500 and 503 for 34.0 s ("No target endpoints found") until the new task answered (label `aws`) | resend with the same `Idempotency-Key` (a finished job replays) or a new key (an abandoned one); see the [incident record](incidents/2026-11-28-f-api-task-stop.md). Known limit, owner service-engineer | H, then incident (section 8) |
| Pipeline `REFUSED` at the start | the raw file is missing, the profile does not allow the slice, or the cluster is not up | upload the raw file, choose the right profile, check `analytics_enabled` | H |
| Pipeline exit 4, entity-resolution step ends with an out-of-memory exit (exit code 3) | the slice is too big for the primary node's heap (infra README "Known limits") | use the `m5.xlarge` primary node (`plan.sh --emr-primary-type m5.xlarge`), or a smaller slice (dataset-engineer) | H |
| Pipeline exit 5 | the wait timed out and the execution is still RUNNING | rerun with `--stop-on-timeout`, or stop the execution in the console; the cluster costs money | H |
| ER step: "destination prefix already holds objects" | a failed run left a partial output prefix (`scripts/emr/er-resolve.sh` refuses to write into a prefix that holds objects) | **Do not delete anything.** The output prefix contains the run segment, which is derived from `--run-label` (`scripts/emr/stage-args/dblp-only/entity-resolution.json`; `RUN_HEX` hashes the label in `scripts/run-bounded-pipeline.sh`), so a rerun with a **new `--run-label`** writes to a new prefix and never meets the old one. The old outputs stay for diagnosis (the script header says so). Deleting a prefix is needed only for a manual rerun that reuses the same run segment; that is a separate destructive decision for the human, taken after the diagnosis is archived (review A-3) | H |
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
alarm.

**Not exercised.** `rollback.sh` was never run against AWS in Phases 14 to 16: no `rollback-record.json`
exists in the Phase 14 or 15 evidence. The recovery example of the demonstration is the Phase 15 F-api task
stop, where ECS itself replaced the stopped task (no script ran; [incident record](incidents/2026-11-28-f-api-task-stop.md)).
In the deployments, the recovery from a bad state was a new signed plan and deploy at a fixed commit, for
example K30 to K34 in Phase 14. The rollback commands above are therefore documented from the script, not
from a run.

Not replayed.

## 8. Incident escalation

1. **Stop and contain.** A suspected secret exposure stops all work and goes to the human at once
   ([docs/agents.md](agents.md), "Escalation policy"). Do not paste the value anywhere.
2. **Route.** `/incident` routes to incident-responder (lifecycle stage 18). A rollback inside an active
   deployment run routes to deploy-engineer; outside one, to incident-responder.
3. **Diagnose read-only.** With `scholarchain-ro` (A-ro): CloudWatch alarms (api CPU, Neptune CPU, two
   dead-letter queues), the dashboard, ECS service events, the CloudWatch log groups, DynamoDB rows, and the
   `query-accepted` log line that links a query ID to its request and trace IDs. **`/healthz`, `/readyz` and
   `/metrics` (breakers, executors, `evidenceWriteFailures`) are behind the gateway's `AWS_IAM` route, and
   `scholarchain-ro` is not known to hold `execute-api:Invoke` on the API** (review A-2;
   [infra/terraform/README.md](../infra/terraform/README.md), "Ingress"), so the human calls them and pastes the
   request and trace IDs from the error body. A grant for the read-only profile would be a reviewed Terraform
   change by infra-engineer, with the human's IAM approval; none was made.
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

This section is the final cleanup, which the human ran on 2026-11-29 (the planned date had been Monday 2026-11-30).
It was read from `scripts/cleanup.sh` and `scripts/archive-evidence.sh` in full and is **not replayed** by
documentation-engineer, because both reach AWS and cleanup writes; what the human's runs showed is recorded under
"What was observed on 2026-11-29" below. The
toggles-off of 2026-11-28 already destroyed the runtime resources (Neptune 9, network 3, runtime_compute 19; no EMR
cluster was active, [phase-15 human-approvals](agent-runs/phase-15/human-approvals.md), "W2-T"), so the state to clean
holds the base stack. Besides what the Phase 15 final report (section 9) lists (S3 buckets, S3 Vectors, DynamoDB
tables, ECR repositories, secrets, log groups, the dashboard), the base stack in state also holds SQS (4 queues), Step
Functions, IAM, the budget, the CloudTrail trail, the alarms and the free network parts (VPC, subnets, route tables,
gateway endpoints, security groups) ([infra/terraform/README.md](../infra/terraform/README.md) line 87).

Needs `SCHOLARCHAIN_STATE_BUCKET` and `TF_VAR_budget_email` exported, `TF_VAR_emr_core_nodes` **unset**
(the script refuses it), and Terraform able to reach the state bucket.

**Every resource class the specification's cleanup list names.** Source for the "Default cleanup" column:
`scripts/cleanup.sh` header and [infra/terraform/README.md](../infra/terraform/README.md) lines 654 to 695.

| Class | In this project | Default cleanup |
|---|---|---|
| EMR | One cluster per analytics window (`module.emr`); none active at the toggles-off preflight | Destroyed if still in state (the script reads the core count first, decision D3) |
| ECS services and tasks | `api` and `worker-service` services, `loader` and `worker` task definitions, the ECS cluster (`runtime_compute`) | Already destroyed by the 2026-11-28 toggles-off; any task definition left in state is destroyed |
| Networking and load balancers | No load balancer exists: API Gateway with a VPC link and Cloud Map (decision in the [architecture](architecture.md)). Network: VPC, subnets, route tables, gateway endpoints, security groups (free), and the NAT gateway with its Elastic IP only while a toggle is on | NAT gateway and Elastic IP already destroyed on 2026-11-28; the free network parts are in state and are destroyed |
| Neptune | One instance, only while `runtime_enabled` | Already destroyed on 2026-11-28 (no final snapshot exists, `skip_final_snapshot = true`) |
| DynamoDB | 5 tables | Destroyed. Archive the `RunLedger` and `EvidenceBundle` rows first (step 1) |
| S3 Vectors | 1 vector bucket, 5 indexes | Destroyed |
| OpenSearch | **Not implemented** (no module; [infra README](../infra/terraform/README.md), "Optional OpenSearch: not deployed") | Nothing to clean |
| ECR images | 3 repositories (`api`, `worker`, `loader`) | Destroyed with their images: `force_delete = var.cleanup_mode` (`modules/ecr/main.tf` line 21) |
| S3 buckets and retained evidence | raw, curated, graph, rag, artifacts (regenerable); reports and logs (evidence); the state bucket | raw, curated, graph, rag and artifacts are **deleted with their contents**. The reports and logs buckets are **kept** (their lifecycle rules still expire logs after 30 days and noncurrent report versions after 30 days). The state bucket is always kept |
| Terraform state | The state bucket, from `infra/terraform/bootstrap` | Kept (`prevent_destroy`, `bootstrap/main.tf` line 33). Its deletion is a separate human act |
| KMS | No `aws_kms_*` resource: buckets use S3-managed encryption (AES256, `modules/data_lake/main.tf` line 67) and the services use AWS-managed keys | No key to delete |
| Secrets Manager | 2 containers, values put by the human | Deleted with no recovery window in cleanup mode (`modules/iam/main.tf` line 60); otherwise the window is 7 days |

**The complete default listing.** `--yes-destroy-course` alone deletes every resource of the course state except
`module.data_lake_evidence`: every hourly and costly resource, and the regenerable buckets (raw, curated, graph, rag,
artifacts, with their contents), the DynamoDB tables, the S3 Vectors bucket and indexes, ECR, SQS, Step Functions, log
groups, the dashboard and alarms, IAM, the secret containers, the budget, the CloudTrail trail and the network parts.
It keeps the reports and logs buckets (module `data_lake_evidence`) and the state bucket (not in the course state).
The script prints a `DELETE` or `KEEP` line for each managed resource, so the rehearsal shows the exact list.

**The specification's condition on evidence.** The evidence buckets are deleted only after the instructor approves the
archive location ([infra/terraform/README.md](../infra/terraform/README.md) line 706: "Copy ARCHIVE to the
instructor-approved location"). No record shows that approval, so the buckets were not deleted on 2026-11-29 and
`--delete-evidence-buckets` is not part of the plan. Whether the graph exports or the vectors, which the default
cleanup deletes, count as evidence required for grading is the human's call; the archive of step 1 is where that is
decided.

**Order.**

1. **Archive what must be kept first** (the human, plain shell). `archive-evidence.sh` writes under
   `docs/agent-runs/phase-NN/evidence/<label>/` (it refuses inside an agent session, refuses an existing
   label, copies plain-text files only, replaces every 12-digit number with `<account-id>` and fails with
   nothing copied if one remains). The AWS-reading options need `scholarchain-ro` or the admin profile, and
   `SCHOLARCHAIN_STATE_BUCKET`:
   ```text
   AWS_PROFILE=scholarchain-ro bash scripts/archive-evidence.sh --phase 17 --label LABEL --records-dir DIR --plans-dir DIR --export-dynamodb --include FILE
   ```
   Archive the `RunLedger` and `EvidenceBundle` rows (`--export-dynamodb`, read-only scans; this is the last
   time they can be read), the run records, the plan records and the experiment run folders. This was done at
   the Phase 14 close
   ([evidence/phase-14-close](agent-runs/phase-14/evidence/phase-14-close/archive-record.json)) and for both
   Phase 15 windows and the demonstration (`p15-w1`, `p15-w2`, `p15-demo`). **Anything not archived by then
   is lost to the cleanup** (graph exports, vectors and DynamoDB tables go with it; "Nothing required for
   grading is deleted before it is archived in the repository", decision Z11).
2. **The rehearsal: `--list-only`.** Save the output as the rehearsal log:
   ```text
   AWS_PROFILE=scholarchain-ro bash scripts/cleanup.sh --list-only --out-dir DIR 2>&1 | tee docs/agent-runs/phase-17/logs/cleanup-rehearsal.log
   ```
   It runs `terraform init`, writes the before inventory (`terraform state list`), prints a `DELETE` or
   `KEEP` line for every managed resource, the change plan and the destroy plan (full text, account masked
   on screen), and ends `RESULT: PASS list only, nothing was changed`. It uses `-lock=false` and applies
   nothing. If it prints `PRECHECK the change plan adds, destroys or replaces something`, a real run would
   REFUSE at that plan: read the cause first (as in the Phase 14 plans 7 to 9, the fix is to plan and deploy
   analytics off first). The Phase 14 carry also asked for this listing with the Neptune writer at
   `db.r6g.large` to show no writer update; with the runtime already off there is no writer.
   **Observed on 2026-11-29 (the human's run, `AWS_PROFILE=scholarchain-ro`, `--out-dir /tmp/scholarchain-cleanup-list`;
   log [cleanup-rehearsal.log](agent-runs/phase-17/logs/cleanup-rehearsal.log)):** PRECHECK change plan 0 to add, 16 to
   change, 0 to destroy; inventory before 189 entries; 150 DELETE and 13 KEEP lines; destroy plan 0 to add, 0 to
   change, 150 to destroy, with nothing from `module.data_lake_evidence`; `RESULT: PASS list only, nothing was
   changed`. Lists: [will-delete.txt](agent-runs/phase-17/logs/cleanup/will-delete.txt) (150) and
   [will-keep.txt](agent-runs/phase-17/logs/cleanup/will-keep.txt) (13).
3. **The cleanup: `--yes-destroy-course`.**
   ```text
   AWS_PROFILE=scholarchain bash scripts/cleanup.sh --yes-destroy-course --out-dir DIR
   ```
   It needs the admin profile and refuses inside an agent session. It prints the same listing, applies any
   in-place pre-destroy change plan (the script sets `cleanup_mode` and removes deletion protection; in
   `cleanup_mode` the secrets are deleted **without** a recovery window, otherwise the window is 7 days:
   `modules/iam/main.tf` line 60, `secret_recovery_window_days`), then a saved destroy plan applied as that
   file, then writes the after inventory. Exit 0 PASS, 1 FAIL (a step failed), 2 REFUSED (nothing changed).
   It never prompts and has no rollback: a destroy is final.
4. **Where its outputs go.** Everything goes to `--out-dir`, default `/tmp/scholarchain-cleanup`
   (0600 files, outside the repository): `inventory-before.txt`, `inventory-after.txt`, `will-delete.txt`,
   `will-keep.txt`, `managed.txt`, `pre-destroy-change.txt` and `.tfplan`, `destroy-plan.txt` and
   `destroy.tfplan`, `apply-change.log` and `apply-destroy.log`. **`archive-evidence.sh` does not pick them
   up by default** (its `--records-dir` defaults to `/tmp/scholarchain-records`, a different folder). The
   two inventories (`terraform state list` output: resource addresses, no account number) reach the repository
   in one of two ways:
   - `archive-evidence.sh --phase 17 --label cleanup --records-dir EMPTYDIR --plans-dir EMPTYDIR --include DIR/inventory-before.txt --include DIR/inventory-after.txt`
     where `EMPTYDIR` is an empty folder made for this run (`--include` copies a `.txt` file, redacts and checksums it;
     it is repeatable). Without `--records-dir` and `--plans-dir` the script also sweeps `/tmp/scholarchain-records/*-record.json`
     and `/tmp/scholarchain-plans/*.record` and `*.txt` when those folders exist (`archive-evidence.sh` lines 60 to 61 and
     193 to 214), so the evidence folder would hold every leftover record and plan text, not only the two inventories.
     The files are redacted, and if any swept file trips the leak check nothing is archived. Or
   - the human copies them into `docs/agent-runs/phase-17/logs/` by hand (a disclosed manual step).
   **The raw plan texts (`pre-destroy-change.txt`, `destroy-plan.txt`, `apply-*.log`) carry the account
   number** (the script masks only the terminal copy). They are **not archived**; leave them in `/tmp` and
   delete them later. A `.tfplan` is never archived.
   **What was observed on 2026-11-29 (D20).** The human copied the two inventories and the two lists into
   `docs/agent-runs/phase-17/logs/cleanup/` by hand (the second way above, a disclosed manual step); the raw plans
   and apply logs stayed in `/tmp` and are not archived.
   - *Evidence archive before the cleanup:* `archive-evidence.sh --phase 17 --label p17-final --export-dynamodb`
     with `scholarchain-ro`, RESULT: PASS
     ([archive-record.json](agent-runs/phase-17/evidence/p17-final/archive-record.json)): `RunLedger` 113 items
     ([RunLedger.json](agent-runs/phase-17/evidence/p17-final/dynamodb/RunLedger.json)) and `EvidenceBundle` 787 items
     ([EvidenceBundle.json](agent-runs/phase-17/evidence/p17-final/dynamodb/EvidenceBundle.json)), both
     `truncated=false`; checksums in
     [evidence-manifest.sha256](agent-runs/phase-17/evidence/p17-final/evidence-manifest.sha256). The three files
     under [records/](agent-runs/phase-17/evidence/p17-final/records/) are leftovers in
     `/tmp/scholarchain-records` from 2026-11-23 at commit `e7930203`, not Phase 17 runs.
   - *The final cleanup:* `--yes-destroy-course`, run by the human with the admin profile in a plain shell,
     `--out-dir /tmp/scholarchain-cleanup-final`, without `--delete-evidence-buckets`; log
     [cleanup-final.log](agent-runs/phase-17/logs/cleanup-final.log). Inventory before 189 entries
     ([inventory-before.txt](agent-runs/phase-17/logs/cleanup/inventory-before.txt)), after 39
     ([inventory-after.txt](agent-runs/phase-17/logs/cleanup/inventory-after.txt)): the 13 resources of
     `module.data_lake_evidence` plus 26 data sources. The change plan said 16 to change and its apply reported
     `0 added, 11 changed, 0 destroyed`. The human assumes that the other 5 bucket policies, shown as "known after
     apply", came out identical; **that is not confirmed** by any record. The destroy apply reported
     `0 added, 0 changed, 150 destroyed`. `RESULT: PASS cleanup finished`.
   - *Post-cleanup check* (read-only counts in us-east-1, 2026-11-29 19:40 UTC,
     [post-cleanup-check.log](agent-runs/phase-17/logs/cleanup/post-cleanup-check.log)): zero active EMR clusters,
     Neptune clusters, ECS clusters, running or pending EC2 instances, NAT gateways, Elastic IPs, load balancers,
     VPC endpoints, ScholarChain DynamoDB tables, ScholarChain ECR repositories, ScholarChain secrets, S3 vector
     buckets and Step Functions state machines. Three ScholarChain S3 buckets remain: state, reports and logs. The
     account also holds resources of an unrelated project, outside this state and untouched. Nothing bills by the
     hour.
5. **What is kept, and why.**
   - Retained after the 2026-11-29 cleanup, by kind (the 13 entries of
     [will-keep.txt](agent-runs/phase-17/logs/cleanup/will-keep.txt), equal to the resources in
     [inventory-after.txt](agent-runs/phase-17/logs/cleanup/inventory-after.txt)): for each of the reports and logs
     buckets, the bucket, its lifecycle configuration, ownership controls, bucket policy, public access block and
     server-side encryption configuration (12 resources), plus the versioning resource of the reports bucket (1; the
     logs bucket has none). The other 26 entries of the after inventory are data sources (IAM policy documents, the
     caller identity and the availability zones), which are not resources and hold nothing in AWS. The state bucket
     is a further retained item that is in neither list.
   - The **state bucket** (`infra/terraform/bootstrap`): not part of the course state, always kept; its
     deletion is a separate human act, blocked by `prevent_destroy`. It holds the Terraform state.
   - The **`reports` and `logs` buckets** (the evidence module, `module.data_lake_evidence`): kept by default
     so the evidence and the CloudTrail logs survive. They still expire objects by lifecycle rules (logs
     after 30 days, noncurrent report versions after 30 days), so archive what grading needs in the
     repository first (step 1).
   - **KMS:** the project creates no KMS key. Buckets use S3-managed encryption (`sse_algorithm = "AES256"`,
     `modules/data_lake/main.tf` line 67; decision T5), so there is no key to schedule for deletion.
   - **Secrets Manager:** the two secret containers are deleted with no recovery window in cleanup mode
     (step 3). The key values were never in the repository; after cleanup they exist only in the human's
     provider accounts.
   - Deleting the evidence buckets is separate and archive-gated (`--delete-evidence-buckets
     --archive-location TEXT --archive-manifest FILE`, a `sha256sum` listing with paths under `reports/`
     and `logs/`; [infra/terraform/README.md](../infra/terraform/README.md), "Cleanup"). It is **not**
     part of the 2026-11-29 cleanup, and the run did not use it. The script checks the manifest format and `sha256sum --check`; it cannot prove
     the archive is complete.
6. **After.** `terraform apply` of `envs/course` would recreate everything else and find the evidence
   buckets already present. Agents may take a read-only inventory with `scholarchain-ro` afterwards.

Not replayed. Evidence: the script headers and bodies (read in full), and
[infra/terraform/README.md](../infra/terraform/README.md), "Cleanup".

## 10. What is still open in this runbook

- The local commands of section 2 were replayed in B2. Open: the `sbt ... ServiceMain` form of
  `modules/services/README.md` was not replayed as written, and the container form failed on Docker Desktop for
  WSL (section 2). The clean-checkout `sbt clean check` is test-engineer's wave and is not in this runbook.
- The cleanup rehearsal, the final cleanup and the before and after inventories (D20) are recorded in section 9 as
  the human ran them on 2026-11-29. Not confirmed there: that the 5 bucket policies shown as "known after apply" in
  the change plan came out identical (the apply reported 11 changed of 16 planned).
- Not exercised on AWS: `rollback.sh` (section 7), and the gateway's behaviour above 30 s (section 4).
- Not defined in the repository: severity levels and an on-call rota (section 8).
- Known limits recorded, not fixed in Phase 17: the AP7 sequence's missing admin-profile export (A-5), the
  secret-value command line (A-11), `scholarchain-ro` without `execute-api:Invoke` (A-2).
