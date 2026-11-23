# Phase 13 — orchestrator notes

Orchestrator: main session (Opus 5.5), 2026-11-22.

## Pre-phase snapshot
- HEAD at start: `e793020` ("phase-11 human: record accepted commit hash"). The review baseline is the
  Phase 11 accepted commit `d5f0f0d59e39fec10df24186d92d14c1b04a5e58` (`phase-11/commit.txt`).
  `e793020` differs from it only in `docs/agent-runs/phase-11/commit.txt`.
- The working tree was clean apart from the untracked `docs/agent-runs/phase-13/` to `phase-17/`.
  So the pre-phase snapshot of every path this phase changes is `git show e793020:<path>`. New files
  diff against `/dev/null`. `phase-14/` to `phase-17/` are not touched.
- Phase 12 is accepted at `aa5e784`, an ancestor of `d5f0f0d` (Phase 12 ran early, under T1).

## Reconcile (before wave 0)
Read: `phase-12/human-gate.md`, `phase-12/decisions.md` (I-1 to I-15), `phase-12/review-report-r1.md`
notes 3, 4 and 6; the Phase 13 dispositions in `phase-07/` to `phase-11/` human gates, decisions and
final reports; `scripts/plan.sh`, `scripts/cleanup.sh`, `scripts/emulator-check.sh`;
`.claude/commands/{deploy,rollback,run-pipeline,experiment}.md`. Carry items checked against the code.

### Differences between the work order and the code (the code wins)
1. **Carry "Plan environment (Phase 7 G11, review finding 12)" is not about Terraform.**
   `phase-07/review-report.md` finding 12 is a NIT on `LoadMain.scala:102-104`: the loader's `plan`
   subcommand on a local manifest needs the full `SCHOLARCHAIN_*` environment although it touches no
   AWS. Its owner is storage-engineer. G11 deferred it to "Phase 13 packaging". The human's rerun of the
   two Terraform plans is G14, a separate item. Routing: storage-engineer settles it in wave 1, with
   one rule: either `plan` requires only what it reads, with a test shown failing first, or the
   requirement is documented in the module README and `run-bounded-pipeline.sh` supplies the
   environment. infra-engineer is told the outcome. No U-decision changes.
2. **Carry "cleanup.sh review finding 3 (step 5's full apply never listed)" is already fixed.**
   Phase 12 repair-01 (I-8 item 3) replaced it with a saved, printed change plan. That plan is refused
   on any add, destroy or replace, and the saved file is what gets applied (`cleanup.sh:288-319`).
   `review-report-r1.md` rates item 3 PASS. Dropped as done. The other two `cleanup.sh` items (note 3,
   and the I-15 "KEEP … every object" text) are still open, at lines 242-245 and 340.
3. **ECS task definitions and desired counts are outside Terraform after creation.**
   `modules/runtime_compute/main.tf:84-87` sets `ignore_changes = [container_definitions]`. The
   `services` variable description (`variables.tf`) says "a deployment (scripts/deploy.sh in Phase 13)
   registers the real task definition and sets the count, and Terraform ignores those two fields
   afterwards". `image_tag` defaults to `"bootstrap"`. As written, U4 says "push, `terraform apply`
   of the saved plan, wait for stable", but that apply alone cannot put a new image into a running
   service.
   - This does not change U4. U4 already allows "the approved deployment path exactly as documented",
     and U5 points services at recorded revisions without Terraform.
   - infra-engineer must pick and document the path:
     - (a) Terraform registers the revision. `image_tag` comes from the commit, `ignore_changes` is
       dropped for the image, and the signed plan names the tag. Preferred.
     - (b) `deploy.sh` registers the revision from the Terraform template with the U3 tag and updates
       the services.
   - Either way: every AWS write `deploy.sh` makes is gated by the approved sha256, is derived only
     from the approved commit, and is recorded in `deploy-record.json`.
   - The README must also say how a change to the task environment reaches a running service.
4. **Step Functions module path.** U7 says `modules/workflow`. The code is
   `infra/terraform/modules/workflow`. Its `stages` variable has 3 stages (hadoop, entity-resolution,
   spark), and its description says "Phase 13 refines the stages and adds the load stage". The
   Neptune load is the `loader` ECS task (not an EMR step), so `run-bounded-pipeline.sh` either starts
   the loader after the execution or documents it as the next human step. Routed to infra-engineer.
5. **`plan.sh` prints `RESULT: OK`, and U2 says `RESULT: PASS|FAIL`.** infra-engineer aligns every
   script to U2, including `plan.sh`, `cleanup.sh` and `emulator-check.sh`. A `REFUSED` marker
   (distinct exit code) is kept where the scripts already use one, and is documented as a FAIL
   subtype.
6. **V-H17 item 3 (ledger) spans both modules.** The counters are in `storage/EmbeddingQueue.scala`
   and the ledger and token cap are in `rag/EmbedMain.scala`. The wave plan gives item 3 to
   rag-engineer. storage-engineer is told to leave a seam if rag needs one, and to return
   `BLOCKED-ON` if the fix needs a storage change it was not given.
7. **Experiment manifests and `check.sh` ordering.** U10 has `check.sh` validate the experiment
   manifests, but experiment-engineer writes the schema in wave 3, after `check.sh` exists. The
   interface is fixed now:
   - experiment-engineer provides `experiments/scripts/validate_manifests.py` (Python standard
     library only; `python3 -B -I`; exit 0 when every `experiments/manifests/*.json` validates
     against `experiments/manifest.schema.json`);
   - `check.sh` calls it and fails if it is missing;
   - the dataset manifest uses the existing `datasets/scripts/validate_manifest.py`.
8. **Hosts tools present** (observed): terraform 1.17.1, shellcheck, jq, docker 29.9.2, sbt, curl,
   timeout, python3 with yaml and jsonschema. These are host prerequisites, not project dependencies.

No difference changes a decision, so the phase proceeds.

## Wave 0: carry list confirmed, tier 3 decision
Every carry item in `prompt.md` was checked against the code. All are still open, except the
`cleanup.sh` finding 3 item (difference 2). G11 is re-owned (difference 1).

Tier 3 items that fit, because they ride on a run that happens anyway:
- storage V01 (with storage-engineer's wave-1 run);
- the domain TTL rule (with domain-engineer's M5 and retrieval-mode run, as the prompt says);
- the services README G3 known limit and N3 correction (with service-engineer's wave-1 run).

Tier 3 items that need their own run, scheduled in wave 3 after documentation-engineer and only if
tier 1 and 2 are done:
- spark-engineer: the `.collect` comments and the N3 README wording (one `sbt check`);
- factory-engineer: documentation only, no guard code, and no sbt (constitutional paths are not
  checked by the test-stop hook). The human ratifies it.
- documentation-engineer's README line-186 nit rides with its wave-3 run.

## Wave 1 log
- storage-engineer (done 23:36, report `agent-report-storage-engineer-w1.md`). `sbt check` [success]
  in 1369 s, marker updated. The orchestrator checked the tail of the log
  (`logs/storage-w1-check.log`) and found no `[error]` line. G11 choice: `LoadMain plan` on a local
  manifest needs no environment; an `s3://` manifest and `load` still need it. Seam for rag (V-H17
  item 3): `EmbeddingFailure.*.billedTokens` and `TokenCapReached`. Sandbox note:
  sbt needs `XDG_RUNTIME_DIR=/tmp/claude-1001/x`, which later briefs pass on.
  `diff-storage.patch` was written against `e793020`.
- Orchestrator guard events (known false blocks, not worked around): M1 on an `ls` of the marker; W1 on
  a relative `mkdir` after a `cd` the guard resolved against the old cwd, redone with an absolute
  path.
- **Time decision (U12 and the wave-1 clause).** It is 23:36 on the day before Phase 14 and each
  `sbt check` takes about 23 minutes. So wave 1 runs only:
  - tier 1: the retrieval mode, and V-H17 items 2, 3 and 5;
  - M5, because its optional fields go into the same core record as the retrieval mode;
  - domain-engineer's TTL rule, which is one line.

  rag-engineer's R1 to R4 and service-engineer's N1, N2, N7 and G3 README items wait until after
  wave 2, as the prompt allows.

- domain-engineer, first stop (report `agent-report-domain-engineer-w1.md`, BLOCKED-ON). The retrieval
  mode and the M5 fields are green in core (362 passed). The G5 TTL rule broke four tests in other
  owners' trees:
  - storage `Phase10JobsSpec`;
  - rag `RuntimeOptionsSpec` and `RuntimeBudgetSpec`;
  - services `RepairRound1Spec` M1d, which deliberately builds an idempotency TTL longer than the
    session TTL.

  The agent's `sbt check` was cut by its own `timeout 590`, so no full check was observed.
  **Decision: G5 (tier 3) is deferred out of Phase 13.** Fixing it would take another storage run
  and a design decision on M1d. domain-engineer was resumed to remove the rule and its tests, revert
  `Phase9Spec.scala` to `e793020`, and run the full `sbt check` as one background Bash command. That
  is a completion notification, not a polling loop.

- domain-engineer, resumed:
  - G5 was removed. `Configuration.scala` and `Phase9Spec.scala` are back at `e793020`: `git status`
    lists only `AuditRecords.scala`, `ServiceRecords.scala` and the new `Phase13Spec.scala`.
  - A guard P2 block on `git checkout` was not worked around; the revert was done with Edit.
  - The agent handed back while its background `sbt check` ran. The orchestrator waited for that
    process with bounded foreground `timeout 580 tail --pid` calls (no loop, no second sbt) and read
    the log: `[success] Total time: 972 s`, completed 00:27:57 on 2026-11-23, `rc=0`, "Test marker
    updated after 9 passing test tasks", and no `[error]` line. Saved as `logs/domain-w1-check.log`.
    `diff-core.patch` was written against `e793020`.

- rag-engineer (done 01:07, report `agent-report-rag-engineer-w1.md`):
  - `sbt check` [success] in 961 s, `exit=0`, marker updated, no `[error]` line
    (`logs/rag-w1-check.log`).
  - Replay matches the accepted figures: 94.2 / 94.2 / 90.1 % (219/243), 0 refused
    (`logs/rag-w1-replay.log`). The recording's sha256 is unchanged (`94a30fde…`).
  - V-H17 item 5 (Phase 11 G5) needed no writer fix. Its test passed on the first run, so it has no
    red run. That is accepted as a confirmation test, which is what G5 asked for.
  - **Wrong claim corrected.** The agent's ASSUMPTIONS say the G5 TTL rule "is still active in
    core". It is not. The orchestrator checked that `git diff e793020 --
    modules/core/.../Configuration.scala` is empty and that no "ttlSeconds must be <=" rule exists.
    The agent edited `RuntimeOptionsSpec.scala` and `RuntimeBudgetSpec.scala` to set the idempotency
    TTL equal to the session TTL, with comments that cite "G5 (Phase 13)". The edits are harmless,
    and green either way, but the comments are wrong.
  - **Routing:** rag-engineer reverts both edits in its deferred R1 to R4 run after wave 2, rather
    than spending another 16-minute check now.
  - `diff-rag.patch` was written against `e793020`. `prompts/**` is unchanged.

- service-engineer (done 01:43, report `agent-report-service-engineer-w1.md`). `sbt check` [success]
  in 966 s, marker updated, no `[error]` line (`logs/services-w1-check.log`). The retrieval mode works
  on `POST /v1/query` (400 on a bad value, part of the body hash, sync and async), and M5 IDs reach
  the audit record. N1, N2, N7 and the G3 README items are deferred as ordered. `diff-services.patch`
  was written against `e793020`.
- **Wave 1 closed at 01:43 on 2026-11-23.** Wave 2 (infra-engineer) starts. It touches no checked
  path, so it runs no sbt.

## Wave 2 log
- infra-engineer (done 02:0x, report `agent-report-infra-engineer-w2.md`). Results: fmt and validate
  clean in 3 roots; `bash -n`, shellcheck and `--help` clean on 11 scripts; no plan and no AWS call.
  `diff-infra.patch` and `diff-scripts.patch` were written against `e793020` (new files diffed against
  `/dev/null`). The orchestrator grepped `scripts/` and `infra/terraform/` and found no 12-digit
  account-shaped number. Orchestrator guard event: W4 on a `$P/...` redirect target (a known false
  block); redone with literal paths.
- **Rule break disclosed by the agent:** one `sed -i` on `scripts/cleanup.sh` (`RESULT: OK` became
  `RESULT: PASS`, three lines). Recorded. The diff covers it, and code-reviewer will see it.
- **Orchestrator decisions on its open points:**
  - **U4 "plan file older than the record".** Read literally, this would always refuse, because
    `plan.sh` writes the record after the plan. The agent's reading is accepted provisionally:
    refuse a plan file newer than its record, refuse a record older than 12 hours, and refuse any
    sha256 mismatch. The human confirms at the gate.
  - **The `--no-push` (two-step deploy) and `--smoke-health-only` flags** are within U4's two-step
    clause. They go to the human at the gate.
  - **`runner` manifest key:** added. U8's field list is a minimum. experiment-engineer matches
    infra-engineer's key names.
  - **Deploy path (a):** accepted. The signed plan names the image tag and the task environment.
  - **Loader:** the loader stays a printed next human step (A.10).
- **Open, and going to the human:**
  1. **The EMR stage arguments do not exist.** The workflow has one Hadoop step but J01 to J09 are
     separate jobs. `packageJobs` builds no entity-resolution jar. ER documents only local-path
     `runMain`. A8 freezes `modules/entity-resolution/**`, but an assembly alias in `build.sbt`
     (build-engineer) and EMR wrapper scripts and stage argument files under `scripts/`
     (infra-engineer) would not touch it. Needed before Phase 15 experiment A, not before the
     Phase 14 deploy.
  2. **Embedding worker scaling (spec Phase 15 experiment C and the "Embedding workers" scaling
     rule).** The spec requires ECS scaling on SQS backlog per task, with queue depth, task count and
     drain time as evidence. The code has no SQS consumer (the orchestrator's grep for
     `ReceiveMessage` or `SqsClient` under `modules/*/src/main` is empty), so infra-engineer made the
     worker a run-task job and removed the worker service and its queue scaling. That follows the
     code but leaves the spec requirement unmet. Asked of the human.
- Also: the `api` service now starts at desired 1 (min 1) under runtime-on, about $0.025 per hour,
  where the default was 0.

## Human decisions (2026-11-23, about 02:30, answered in session)
- **H1. Embedding workers: restore Terraform only, with conditions.**
  - infra-engineer restores the worker ECS service on the `embedding-work` queue as Phase 12 accepted
    it: desired 0, min 0, max 2, SQS backlog target tracking.
  - The run-task embedding job stays the way real embedding runs.
  - A scaled-out worker task must not be able to add vectors beyond the bounded run or make unbounded
    Voyage calls. Either it runs the same bounded embedding command, which skips units already
    embedded, or it runs a command that exits without calling Voyage. infra-engineer states which,
    and what a scaled-out task does, in its report and in the infra README.
  - The README states the known gap: no module consumes the queue, so Phase 15 experiment C is a
    scaling-policy test (seed, scale out, purge, scale in) and drain time is not measured.
  - No Scala change and no extra sbt run. The wave-5 review covers it.
- **H2. The EMR pipeline gap is fixed within Phase 13.** It blocks Phase 14 too: AP7, the small
  real-DBLP run (instructor condition A1), runs the EMR pipeline through `run-bounded-pipeline.sh`,
  and it is the smoke test's data. It runs after the deferred tier-2 runs and before wave 4.
  - build-engineer: the entity-resolution assembly is a `build.sbt` change only. Nothing under
    `modules/entity-resolution/**` changes (A8), and the jar is built from the unchanged source. One
    `sbt check`.
  - infra-engineer: EMR stage arguments and wrapper scripts under `scripts/`, one step per job in the
    workflow's real order, for the bounded snapshot in `datasets/dataset-manifest.yaml`. If entity
    resolution reads only local paths, the wrapper copies inputs from S3 to the node and outputs
    back. No ER code change. Timeouts on every AWS call. No agent runs them: `bash -n`, shellcheck
    and `--help` only.
  - The stage arguments take the snapshot as a parameter (AP7 runs the small slice first), never a
    fixed 10k or 50k path.
  - The wave-5 review covers both. The final report lists the exact Phase 14 AP7 command sequence.
- experiment-engineer (wave 3, done; report `agent-report-experiment-engineer-w3.md`):
  - schema, stdlib validator (6 manifests valid, hard ceilings sum to $15.50), runners and load
    client;
  - `--check-only` refuses untracked manifests, which is expected before the commit;
  - `approvedCommit` is a placeholder of 40 zeros, which the human fills with `set-approved-commit.sh`
    after committing.
  - Its experiment C manifest predates H1, so it is revised after infra-engineer's H1 run.

## Revised order after wave 2 (follows H2; wave numbering kept)
1. rag-engineer, deferred tier 2: R1 to R4, plus reverting the two G5 test edits.
2. service-engineer, deferred tier 2: N1, N2, N7 and the G3 README items.
3. build-engineer: the ER assembly (H2).
4. infra-engineer: H1 and H2.
5. experiment-engineer: experiment C revised to the H1 scaling-policy test, and A and B pointed at
   the real stage arguments.
6. documentation-engineer (wave 3): README, after the scripts are final, so the reproduction
   section matches them.
7. Tier 3 (spark-engineer, factory-engineer): only if time allows.
8. Wave 4.

## Deferred tier-2 runs
- rag-engineer (done 09:10, report `agent-report-rag-engineer-t2.md`):
  - R1 to R4 are fixed, each with a red-then-green test. `sbt check` [success] in 944 s, no `[error]`
    line (`logs/rag-t2-check.log`).
  - The orchestrator rechecked the recording's sha256 (`94a30fde…`, unchanged).
  - The two G5 test edits are reverted: both files are gone from `git status`.
  - Replay is unchanged at 94.2 / 94.2 / 90.1 %, with 0 refused.
  - For the reviewer: R4 now abstains as RESEARCHER_NOT_FOUND, because core forbids
    AMBIGUOUS_RESEARCHER with one candidate.
  - `diff-rag.patch` was regenerated.
- service-engineer (done 09:48, report `agent-report-service-engineer-t2.md`). N1 (new 408
  `REQUEST_TIMEOUT`, retryable), N2 (413 with `Connection: close` under the armed deadline), N7 (a
  bounded retry of the write-once audit and item puts in jobs) and the G3 README text are done.
  `sbt check` [success] in 957 s, no `[error]` line (`logs/services-t2-check.log`). No leftover
  process (checked with `ps`). `diff-services.patch` was regenerated. For the reviewer: the N2
  chunked test's red run used the first input shape; the revised input was not rerun on the old code
  (the agent disclosed this).
- build-engineer (done 10:22, report `agent-report-build-engineer-h2.md`). `entityResolution` uses
  `assemblySettings` with main class `org.scholarchain.entityresolution.cli.Main`, and `packageJobs`
  builds three jars. `sbt check` [success] in 944 s, rc=0, no `[error]` line (`logs/build-check.log`).
  The orchestrator read `diff-build.patch` (13 changed lines, no dependency or edge change) and
  checked that `git status modules/entity-resolution` is empty (A8 held). The ER jar is 78 MiB and
  starts under plain `java -cp`.
- infra-engineer, H1 and H2 (done, report `agent-report-infra-engineer-h1h2.md`). fmt and validate
  clean in 3 roots; bash -n, shellcheck and `--help` clean.
  - Orchestrator checks: every `scripts/emr/stage-args/*/*.json` file parses with `jq empty`; there is
    no 12-digit account-shaped number in `scripts/emr`; and `tier-small` exists in
    `datasets/dataset-manifest.yaml` (2024, 56,345 works measured). The diffs were regenerated.
  - **H1:** a `worker-service` entry (desired 0, max 2, SQS target tracking) runs `sh -c "echo …;
    sleep 1800"` with no secrets and no java. The `worker` task definition stays the real embedding
    job. The 30-minute hold rather than an immediate exit is a deviation the agent asks the human to
    confirm: an immediate exit would make ECS restart in a tight loop.
  - **H2:** 11 EMR steps (J01, J02 (a no-op in dblp-only), J03, J04, J07, J08, J05, J06, J09, ER,
    Spark), two profiles (`dblp-only`, `enriched`), and `--slice` as a parameter. The ER wrapper copies
    from S3 to `/mnt`, runs the jar with no model call, and copies back with a refuse-if-nonempty
    check. The AP7 sequence is in `infra/terraform/README.md`. No IAM change.
  - **New open item for the human: the ER heap.** `resolve` needs 7 to 8 GB of heap. The primary node
    is an m5.large (8 GiB), and the wrapper uses 70 %. The choices are a bigger primary node (an
    expensive scale change, about $0.12 per hour more) or a smaller slice. This may block AP7.
- experiment-engineer revision (done, report `agent-report-experiment-engineer-r1.md`):
  - C is the H1 scaling-policy test (`queue-scaling.sh`: seed 30 marker messages, scale out to at
    most 2, purge, observe scale-in, reset to 0 on exit).
  - A is `dblp-only` on `tier-small`, and B is `dblp-only` on `tier-main` with managed scaling 2 to 4.
  - The validator passes, rerun by the orchestrator: 6 manifests, hard ceilings sum to $14.25.
  - `diff-experiments.patch` was written (all new files).
  - The agent hit a guard F1 false block: `--profile` here is the stage profile, not an AWS profile.
    It was not worked around, and it is routed to factory-engineer as a known false block.
- **Wave 3 run in parallel (no sbt, disjoint non-checked paths):** documentation-engineer (README),
  and factory-engineer (tier 3, documentation only). Their paths are disjoint and the test-stop hook
  checks neither, so they cannot interfere.
- documentation-engineer (done, report `agent-report-documentation-engineer-w3.md`):
  - README sections 8 (scripts, in order, U1, U4, U11) and 9 (known limits, Phases 9 to 13) are
    added, and the line-186 nit is fixed;
  - each command line was checked against the script's `--help`;
  - the orchestrator grepped the README and found no 12-digit number and no email address;
  - `diff-readme.patch` was written;
  - flagged: the stale section 1 phase table, which carries a staleness notice and is not
    rewritten.
- factory-engineer (done, report `agent-report-factory-engineer-t3.md`; PROPOSED, not ratified):
  - known limits 10 to 14 with a backstop paragraph, the rollback-writers table, the F1 `--profile`
    false block, and the aws-api retirement;
  - `cases.jsonl` HK2-L20 `before` changed from 0 to 2;
  - the orchestrator reran the hook suite: 675 cases, 672 pass, 0 fail, 3 open, 0 stale;
  - `diff-factory.patch` was written.
  - **For the human:** a message-string change in `guard-dangerous.sh` (a row-id conditional in the
    deny-table block text; no rule or exit code changes) is already live, because hooks are read on
    every call. Confirm that it fits "no new guard code", or restore it from the agent's backup.
    The agent also notes that this session runs in auto mode, which weakens the "permission prompt"
    backstop that V-H9 relies on. That is for the human to judge.
- **Tier 3, not done: spark-engineer's `.collect` comments (V1 A01) and the N3 README wording.** They
  are deferred to the next spark-engineer run, because each run costs another 16-minute `sbt check`
  for comment-only changes.
- Process note: the session's scratchpad directory became unavailable after a session change. All
  later logs use `/tmp/claude-1001/` and are copied into `logs/`.

## Wave 4 log
- test-engineer (done, report `agent-report-test-engineer-w4.md`). The orchestrator read the logs
  itself:
  - `logs/w4-check.log`: CHECK-GATE 1 to 5 PASS, `RESULT: PASS every gate passed`, `rc=0`, and no
    `[error]` line. **This is the phase's final gate run** (U10). The sbt part ran in 972 s and
    updated the marker.
  - `package-record.json` (tag `e7930203fe54`, tree `dirty`, three jars with sha256, local image ID;
    nothing pushed);
  - smoke `--local` 6 of 6 PASS (`logs/w4-smoke-local.log`, `logs/smoke-record.json`);
  - load client `--local` 10 of 10 returned 200 (`logs/w4-load-local.log`);
  - the fixture service made no model or AWS call (`logs/w4-service.log`), and no process was left
    running (the orchestrator checked with `ps`).
  - No 12-digit number in any copied record. `logs/phase-13-validation.log` holds `git status
    --short`.
- Orchestrator guard events: X1 on a regex `$` anchor after `(` in a grep (a known false block),
  redone as plain commands. The Grep tool is not available in this session.
- **Stop for the human's `plan.sh` runs.**
  - The orchestrator's predictions, from infra-engineer's two reports and not from a plan:
    - toggles off: 160 to add, 0, 0 (Phase 12: 160);
    - both on: 194 to add, 0, 0 (Phase 12: 193). The +1 is the `worker-service` task definition.
  - Nothing is applied, so every resource is "to add" and no replacement can appear.
  - Content differences expected: the IAM policy documents (api and worker), the state machine with
    11 states, the 4 task definitions with real container settings and the image tag, and the
    `request_parameters` on the API Gateway integration.

- **Human plans (results).**
  - `p13-off`: 160/0/0, sha256 `5c6b8a09…`. `p13-on`: 194/0/0, sha256 `264e6012…`. The orchestrator
    recomputed both from `/tmp/claude-1001/phase-13-plans/` and they match.
  - **Comparison with Phase 12**, counting "will be created" per module:
    - toggles off is identical module by module to the Phase 12 r1 tally (budget 2, data_lake 33,
      evidence 13, dynamodb 5, ecr 6, iam 20, messaging 10, network 55, observability 9, s3_vectors 6,
      workflow 1);
    - both on is +1 against Phase 12's 193: `runtime_compute` has 19 (the `worker-service` task
      definition), plus emr 3, neptune 9 and network 58.
  - No line says "must be replaced" or "will be destroyed".
  - Plans with "IAM changes" have 36 (off) and 43 (on) IAM resources, all creates. The high-cost
    resources in the on plan are EMR, the Neptune writer, NAT, and the `api` and `worker-service`
    services.
  - The prediction held exactly.
  - Guard events: a K1 false block on a regex `.*` segment, redone with `[^ ]*`.
- The human's decisions J1 to J7 are in `decisions.md`. J1: `master_instance_type` is not exposed at
  the root (checked by grep in `envs/course`), so it goes to the repair round, and the human reruns
  both plans after it.
- Wave 5: code-reviewer. The verdict is **REQUEST_CHANGES** (`review-report.md`): 7 MAJOR, 10 MINOR
  and 4 NIT findings. The reviewer ranks 1 to 7 as fix-before-Phase-14, with 8 to 11 and 16 cheap
  enough to fix in the same round.

## Repair round 1 (the only round, per the work order)
- Finding 5 went to the human, who chose J8: health-only at AP7 step 6, and the full smoke after the
  load at step 8 is the gate.
- Routed in parallel. The paths are disjoint, and only storage runs sbt. The non-sbt agents were told
  not to run sbt if the stop hook names storage's files.
  - storage-engineer: 2 (G15 covers a FAILED-but-live load and RUNNING without a loadId);
  - infra-engineer: 1, 3 (J1), 4, 5 (J8), 8, 9, 10, 11, 15 (infra part), 16 (infra part), 18 and
    19. 12, 13, 14, 17 and 21 are recorded, not fixed.
  - documentation-engineer: 6 (R4 limit), 15, 16, and the J4 auto-mode limit in README section 9;
  - factory-engineer: 7 (J4 auto-mode known limit in `docs/agents.md`).
- 20 (service NIT) is recorded, not fixed.
- Results:
  - documentation-engineer r1: 6, 15, 16 and the J4 limit are done.
  - factory-engineer r1: known limit 15 (auto mode) and the backstop paragraph are corrected. Hook
    suite unchanged at 672/0/3. PROPOSED.
  - infra-engineer r1: 1, 3, 4, 5, 8, 9, 10, 11, 15, 16, 18 and 19 are fixed, with the new
    `--emr-primary-type` and the `emr_primary_instance_type` record field. Masking was verified by
    reading only, because the guard blocked inline sample pipes, so the `check.sh` rerun adds a
    runtime masking test from a script file. 12, 13, 14, 17 and 21 are recorded.
  - storage-engineer r1: 2 is fixed (FAILED with a live loadId refuses; status unknown refuses;
    RUNNING without a loadId refuses unless `--confirm-no-neptune-job`). Red 5 of 18, green 18 of 18.
    `sbt check` exit 0 in 1035 s, no `[error]` line (`logs/storage-r1-check.log`). A `sed -i` attempt
    was blocked by the guard before it changed anything, and was redone with Edit (disclosed).
  - The diffs were regenerated.
- **Human plan reruns r1** (review-only, dirty tree):
  - `p13-off-r1` 160/0/0, sha256 `56832e86…`; `p13-on-r1` 194/0/0, sha256 `8d00718f…`. The
    orchestrator recomputed both, and they match.
  - The records carry `emr_primary_instance_type=m5.large` and `tree_all=dirty`, and the new
    PLAN-SUMMARY line says that a dirty-tree plan is review-only.
  - The human reports no 12-digit number in the full terminal output (finding 4).
  - The r1 plan bodies are identical to the first plans apart from the saved-file names and the order
    of the data-source reads (diff of the plan text with data-source lines, markers and `image_tag`
    removed: 8 lines, all file names). So the repair round changed no resource.
  - Process slip: one orchestrator diff printed a raw data-source line from the unmasked `.txt` plan
    file to the session output. It was not written to any file, and the comparison was redone with
    those lines filtered.
- **Gate rerun r1** (test-engineer, report `agent-report-test-engineer-r1.md`):
  - `logs/r1-check.log`: CHECK-GATE 1 to 5 PASS, `RESULT: PASS every gate passed`, `rc=0`, and no
    `[error]` line. **This is now the phase's final gate run** (U10), after the last source change of
    the repair round.
  - Masking test: the orchestrator replayed `bash /tmp/claude-1001/p13-r1/mask-test.sh` (rc 0, PASS),
    using a fake account only. Its output is saved as `logs/r1-mask-test.log` and the script as
    `logs/r1-mask-test.sh.txt`.
  - No process was left running.
- Re-review (`review-report-2.md`): **APPROVE**.
  - Findings 1 to 7 are CLOSED. 16 is PARTLY closed (README:401).
  - The new findings N1 to N8 are MINOR or NIT and recorded for Phase 14.
  - Nothing blocks the gate.
- `final-report.md` is written, and `logs/phase-13-validation.log` is refreshed: hook suite 672/0/3,
  no change under `modules/entity-resolution`, recording sha256 unchanged.
- **Stopped at the human gate.**
- After the round: `check.sh` is rerun by an agent; the human reruns both plans (J1, and the plan.sh
  output and record changed); then code-reviewer re-reviews.

Wave order is kept exactly as written, one sbt at a time. infra-engineer is not run in parallel with
wave 1, because the SubagentStop hook would refuse its stop over wave-1 module changes made after its
start.
