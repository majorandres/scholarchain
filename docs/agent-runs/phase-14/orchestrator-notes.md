# Phase 14 — orchestrator notes

Session start 2026-11-23. Orchestrator: Opus 5.5 (main thread). Work order: `prompt.md`.

## Starting state (AP2), observed
- HEAD `b29c6efdc8662aa519fd832f6f750460d28b25c7` ("phase-13 human: approvedCommit in the experiment
  manifests"). Parent `c91a68e` (commit.txt), whose parent is the Phase 13 accepted commit `a35a919`
  (`git merge-base --is-ancestor` true). The six manifests carry `approvedCommit` `a35a9195…` (J12).
- `git status -sb`: `## master...origin/master`, nothing else, so the local branch matches the
  last-fetched remote-tracking ref (not re-fetched: a fetch is not an allowed git subcommand here).
- `.git/info/exclude` lists `docs/agent-runs/phase-14/` to `phase-17/` (J11). Tree clean.
- Not yet reported by the human (AP2): the month's billed total, no leftover Neptune cluster or
  snapshot, and the CloudTrail trail check (Phase 12 I-9).

## Read before step 1
Phase 12 `human-gate.md`, `decisions.md`; Phase 13 `human-gate.md`, `decisions.md`,
`final-report.md`; `instructor-approval-2026-11-19.md`; the headers and `--help` of `plan.sh`,
`deploy.sh`, `smoke-test.sh`, `rollback.sh`, `run-bounded-pipeline.sh`, `cleanup.sh` (each `--help`
exit 0), and of `package.sh` and `archive-evidence.sh`; README section 8; `infra/terraform/README.md`
("The two toggles", "Cost table", "Scripts and the human-approval mechanism", "The EMR pipeline",
"Embedding workers", "Phase 14 AP7 command sequence", "Known limits", "Human steps");
`.claude/commands/deploy.md`, `rollback.md`, `run-pipeline.md`; `modules/rag/README.md` "EmbedMain";
`modules/spark/README.md` job 12; `datasets/dataset-manifest.yaml` tiers; core defaults
(`embedding`, `spark.maxSemanticSummaries`, `summarySplit`).

## 1. Deploy order Phase 13 documented, and the exact commands
Phase 13 documented a **different split** from AP5 step 3 (AP5 says "if Phase 13 documented a different
split, follow it"). It never plans both toggles on together:

| AP5 | Phase 13 sequence (followed) |
|---|---|
| 1 base plan, both off | Human steps 5: `plan.sh --require-clean` (toggles off), `deploy.sh --no-push` (creates the ECR repositories; two-step deploy U4) |
| 1b `storageAwsIt` | unchanged (AP5), after the base apply. N1 noted |
| 2 secrets | Human steps 6, but in the AP4 form (the README form `--secret-string "$V"` puts the value on a command line, which AP4 forbids; AP4 wins) |
| 3 package, runtime plan with both on, deploy | AP7 step 1 `package.sh`; AP7 step 2 **analytics on, runtime off**, `deploy.sh --no-push`; AP7 steps 3 to 5 (slice upload, `--upload-only`, pipeline); AP7 step 6 **analytics off, runtime on** (removes EMR), `deploy.sh --smoke-health-only` (push, apply, wait, health smoke; J8) |
| 4 verification | after AP7 step 6 |
| 5 AP7 load and embedding | AP7 step 7 (loader `plan`, then `load`); embedding: see section 2 |
| 6 smoke | AP7 step 8, full `smoke-test.sh --aws` (the Phase 14 smoke gate, J8) |
| 7 report, toggles | toggles-off plan and deploy (Human steps 7), or runtime kept on per AP11 |

Effect: EMR and Neptune never run at the same time, so the hourly cost is lower than AP5's "both on".
No difference in IAM. The plans differ from the Phase 13 gate's plans (p13-off, p13-on), which were
off and both-on; the analytics-on/runtime-off and analytics-off/runtime-on plans have no gate-signed
counterpart. The human compares their counts against the module totals of those two.

Mechanics that matter for the commands:
- `plan.sh` needs `AWS_PROFILE=scholarchain-ro`, `SCHOLARCHAIN_STATE_BUCKET`, `TF_VAR_budget_email`;
  a deployable plan needs `--require-clean`; the record is refused after 12 h or if HEAD moved.
- `deploy.sh --no-push` skips the package-record check; the runtime-on deploy needs a clean package
  record for HEAD's 12-character tag and the local image.
- Plan and record directories: so that the orchestrator can recompute the sha256 and deploy-engineer can
  read `deploy-record.json` read-only, the human passes `--out-dir /tmp/claude-1001/phase-14-plans` to
  `plan.sh` and exports `SCHOLARCHAIN_RECORDS_DIR=/tmp/claude-1001/phase-14-records` (as Phase 13 used
  `/tmp/claude-1001/phase-13-plans/`). The orchestrator reads only `*.record` and the sha256 of
  `*.tfplan`; never the raw `*.txt` (account ID, budget email).
- N8: export `AWS_PROFILE=scholarchain` in the human's shell for AP7 steps 3, 7, 8 (`terraform output`).
- `package.sh` may be run by an agent, but the human runs it: its record and the local image must be
  in the human's records dir and Docker store, and an agent-run sbt would trip the test-stop hook.

## 2. Neptune load and embedding on AWS, as Phase 13 documented them
- **Load:** the `loader` task definition (storage `LoadMain`) as two one-off Fargate tasks, `plan`
  then `load --stores s3,dynamodb,neptune`, on the manifest
  `s3://<graph>/graph/run=<the single runIdsFound entry>/export/load-manifest.json`
  (`infra/terraform/README.md` AP7 step 7). It needs `runtime_enabled`. N1: a reload on a recreated
  Neptune cluster is refused forever; this is the first load, so N1 does not apply unless a load is
  retried after Neptune is recreated.
- **Embedding:** the `worker` task definition (rag `EmbedMain`), one-off run-task with command
  `["run","--units","s3://<units>"]` and the worker security group (`infra/terraform/README.md`,
  "Embedding workers"). `--units` takes a `semantic-units/` directory or one `.jsonl` file. The key is
  injected by ECS from the Voyage secret. Bounds: `embedding.maxTokensPerRun` 5,000,000.
- **Difference (stops for the human, it changes an AWS write and the vector count):** the Phase 13
  AP7 sequence has **no embedding step**, and AP7 asks for "a few hundred" vectors counted toward the
  10,000 total (A5). Spark's export writes up to `maxSemanticSummaries` 10,000 units in five files,
  split researcher 4,000, work 4,000, topicInstitution 1,000, community 500, path 500 (on the local r4
  tier-main run: 4,000, 4,000, 1,000, 500 and 50, total 9,550). Embedding the whole directory would use
  almost all of the 10,000 vectors. `EmbedMain` has no unit limit option. The bounded choices without
  any code or script change are to pass one file:
  `export/semantic-units/collaboration-community.jsonl` (at most 500) and/or
  `collaboration-path.jsonl` (at most 500; 50 on r4). The human decides.

## 3. Who signs `smoke-test.sh --aws`
The active `AWS_PROFILE`; credentials go to curl through `-K -` only. Phase 13 documented that the
human's admin profile signs it, and that `scholarchain-ro` is **not** known to hold
`execute-api:Invoke` on the API (no IAM change was made; a grant would be a reviewed Terraform change).
The smoke-test header also says the signing profile "must not be an agent-session profile for a
deployed API: run it as the human". So under AP1 **the human runs `smoke-test.sh --aws`** (inside
`deploy.sh` at step 6, health only, and the full run at step 8) and pastes the output;
deploy-engineer does not run it.

## 4. The small real-DBLP slice for AP7 and its manifest
- Slice `tier-small`: DBLP snapshot `2026-11-01`, year 2024, Option D venues (85 data and AI venue
  keys), team cap 50, rule `dblp-subset-v2`. `counts.json`: 56,345 works, 127,784 distinct author
  names, 751,715 pairs up to the cap, max team 133. Local file
  `datasets/raw/dblp/2026-11-01/subsets/tier-small/dblp-tier-small.xml.bz2`, 7,189,056 bytes, sha256
  `4f923f3a…f128` (computed now). Raw S3 key per the AP7 step 3 command.
- Manifests (committed at HEAD): `datasets/dataset-manifest.yaml` (tier rule and measured count),
  `scripts/emr/stage-args/dblp-only/*.json` (the eleven stage-argument files), and the six
  experiment manifests (Phase 15). The run's own manifest is Spark's `run-manifest.json` under the
  graph run, plus `pipeline-record.json` (commit, snapshot, slice, configuration hash, run IDs), archived
  by `archive-evidence.sh`.
- **Difference, recorded (not a new decision):** "small" here is 56,345 works, larger than the ~10k
  run of the instructor's approval and of Phase 15. The repository has no smaller slice
  (`exp-a-baseline.json`: "there is no smaller slice than tier-small"), and the human kept the slice
  size in J1 with an m5.xlarge primary. The ER heap risk stands (exit 3 on out-of-memory → a smaller
  slice is a dataset-engineer change).
- Smoke question: the default `--aws` question "Who are Radu Timofte's strongest coauthors?". The name
  occurs 51 times in the tier-small XML (`bzcat | grep -c`), so the researcher is in the slice.

## Cost (AP11, bound $3), estimate before the run
From the cost table (estimates except Neptune): EMR with an m5.xlarge primary and the NAT about $0.59
per hour (AP11 says about $0.55); Neptune, NAT and one api task about $0.19 per hour.
- EMR window: provisioning, upload, 11 steps on tier-small; about 1.5 to 2 h → $0.9 to $1.2.
- Runtime window: Neptune creation, load, embedding, smoke; about 2 h → about $0.4; plus about $0.6 if
  kept on 3 more hours for Phase 15.
- Voyage (at most about 1,000 short units) and one Anthropic smoke query: cents.
- Total about $1.4 to $2.2, under $3. The pipeline's own wait bound is 2 h; EMR auto-terminates after
  30 idle minutes.

## Log
- 2026-11-23: reconcile done; notes written. Stopping for the human: AP2 facts, the embedding bound
  (section 2), then step 1.
- 2026-11-23: the human chose the community file only for the AP7 embedding (decisions.md K1).
  Waiting for the AP2 facts and the step 1 base plan.
- 2026-11-23: AP2 facts reported (K3): baseline $32.07, unrelated Neptune and tax excluded from the
  course total; no Neptune cluster or snapshot; no CloudTrail trail. Runtime goes off after the smoke
  gate. `cost-log.md` written. Step 1: waiting for the human's `p14-base` plan output.
- Observation (no stop: it changes no AWS write, IAM or cost): `modules/budget_audit` makes an
  account-wide monthly COST budget of $25 before credits, with no cost filter. With the $32.07
  November baseline, every ACTUAL threshold is already passed, so the alert emails fire soon after the
  base apply and the budget cannot guard November. The phase's guard is the delta in `cost-log.md`. A
  tag-filtered budget would be an infra-engineer Terraform change in a later phase, if the human wants
  one.
- Step 1: the orchestrator's miss. The brief told deploy-engineer to start its report in
  `reports/deployments/` without checking that an untracked file there makes `deploy.sh` refuse.
  The first p14-base deploy refused (dirty tree, nothing changed). The human excluded
  `reports/deployments/` locally (K4) and reran the deploy. Every later write in this phase is checked
  against the clean-tree rule first.
- Step 1 applied: p14-base PASS, apply 20:04:53Z to 20:06:50Z (`deploy-record.json`). Verification
  (`agent-report-deploy-engineer-s1-verify.md`): toggles false, 2 secrets with no version, 3 empty ECR
  repositories `scholarchain-course/{api,worker,loader}`, 4 course alarms OK, no ECS, Neptune or EMR.
  - deploy-engineer's ECR-name question checked by the orchestrator: `deploy.sh` (lines 259 to 287)
    reads `ecr_repository_urls` from Terraform and tags the local `scholarchain/services:<tag>` with each
    repository URL before pushing, so the local name and the repository names need not match. Not a
    defect.
  - `Billing_Alarm` (AWS/Billing EstimatedCharges, threshold $5, not a course resource, in ALARM since
    2026-11-22 at an estimate of $11.72, before this phase): pre-existing, from the account's unrelated
    charges. Needs the human's ruling for the spec gate "no critical alarm remains active".
- Step 1b finding before the run: `AwsStoresContractSuite` includes Neptune graph tests (bulk load,
  openCypher). Neptune does not exist with runtime off, and is in private subnets (not reachable from
  the human's shell even with runtime on). Those tests will fail for environment reasons; the suite
  needs the full set of required `SCHOLARCHAIN_*` settings from the Terraform outputs.
- K6 (infra-engineer, `agent-report-infra-engineer-k6.md`): the orchestrator read the full `git diff`
  itself. Five files, 27 insertions, 1 deletion, exactly the K6 change: variable
  `api_query_sync_timeout_ms` (default 25000, validation `> 0 && < 30000`) in the course root and the
  module, passed through, set as `SCHOLARCHAIN_SERVICES_QUERY_SYNC_TIMEOUT_MS` in `role_environment` for
  `role == "api"` only, plus one README sentence. fmt and validate passed (agent's observed output).
  No other path changed (`git status --porcelain`: the 5 files). The exact diff is the human's K6
  commit (`git show`), so no separate patch file is kept.
  - Effect on the remaining plans: the analytics-on/runtime-off plan has no task definition, so K6 does
    not show there; the runtime-on plan creates the api task definition with the new variable.
  - No automated test covers a Terraform environment value (the project has no Terraform test
    harness). The check is AP6/AP8: deploy-engineer reads the api task definition revision's
    environment after the runtime deploy, and the smoke query follows a 202 if one comes.
- K6 committed by the human: `459e821`, pushed, tree clean. Step 2 (secrets, AP4 form) and step 3
  (package, then the `p14-ap7-analytics-on` plan with m5.xlarge) commands given to the human.
- Step 1b leftover check (`agent-report-deploy-engineer-s1b-leftovers.md`): DynamoDB 5 tables 0 items,
  S3 Vectors 5 indexes 0 vectors. The S3 object count was blocked by the guard (K1 false block on
  `Contents[].Key`, listed under "False blocks": `.key` suffix); not worked around. The orchestrator's
  brief also named the wrong bucket for the staged graph CSVs (they go to the graph bucket via
  `stageGraph`; the agent caught it). The human runs the two S3 counts (reports and graph buckets).
- Step 1b S3 leftover counts, run by the orchestrator at the human's request in a form without the
  `.Key` text (scholarchain-ro, read-only, bucket names never printed): `aws s3 ls --recursive` on the
  reports and graph buckets: 0 objects each (0 `it-` keys); `head-bucket` exit 0 on both, so the empty
  listing is real. (`list-objects-v2 --query KeyCount` printed `None` on an empty bucket, a CLI
  pagination quirk.) Together with deploy-engineer's DynamoDB and S3 Vectors counts: **no `it-` item
  left anywhere**. The harness bug aborted a cleanup loop with nothing left to remove.
- Step 2: the human reported `AWSCURRENT` for both secrets (deploy-engineer confirms with
  `describe-secret`). Step 3a: `package.sh` PASS, record `commit` 459e821…, tag `459e82147ada`, tree clean,
  nothing pushed. Step 3b: `p14-ap7-analytics-on` verified (approvals row 2).
- AP7 preparation (`agent-report-experiment-engineer-ap7-prep.md`), routed as /run-pipeline with Gate 0
  items 1 to 4 from the approvals. Orchestrator checks: `--timeout-seconds`, `--poll-seconds` and
  `--stop-on-timeout` exist in `run-bounded-pipeline.sh` (lines 130 to 140); `ls` of
  `scripts/emr/stage-args/dblp-only/` gives 12 files (11 stages plus `profile.json`; the report's "13" is
  a miscount, its list has 12). Commands for steps 3 to 5 handed to the human. Order to save EMR idle
  time: steps 3 and 4 need no cluster, so the human runs them right after the apply PASS; step 5's own
  preflight refuses unless the cluster is WAITING, while deploy-engineer verifies the cluster in
  parallel.
- AP7 step 2 failed (K9). deploy-engineer's read-only record
  (`agent-report-deploy-engineer-s3-failed-apply.md`): 4 of 6 created (security configuration, EIP,
  NAT gateway from 20:32:09Z, route); the cluster was rejected at RunJobFlow, the scaling policy not
  attempted; no cluster in any state since 19:00Z. The state says analytics true with no cluster.
  `terraform state list` 190 lines (unchecked; data sources likely). No rollback needed.
- K9 change (`agent-report-infra-engineer-k9.md`). The orchestrator read the .tf and .sh diff itself:
  4 files, 39 insertions and 38 deletions; module master and core defaults m5.xlarge; root default and
  allowlist m5.xlarge only; plan.sh default and checks m5.xlarge only; README text and cost table
  revised. Remaining `m5.large` in infra and scripts are only in K9 explanations and the historical
  known limit. fmt, validate, `bash -n`, `shellcheck -x` and `--help` passed (agent's observed output).
  Expected next plan from the partial state: 2 to add (cluster, scaling policy), 0 change, 0 destroy.
- K9 committed by the human: `1e3952088fbadb4dde68f9c21bf2e7660bb82bca`, pushed, tree clean.
  `package.sh` PASS at it (record tag `1e3952088fba`, clean). Plan `p14-ap7-analytics-on-2` verified
  by the orchestrator (approvals row 3): sha256 recomputed equal, record at HEAD, clean, age about 1 min
  at 20:42:10Z, plan file (14:41:26 local) not newer than the record (14:41:27), 2/0/0, both instance
  types m5.xlarge.
- **Process deviation, disclosed:** the human asked for the deploy command and AP7 steps 3 to 5 at once,
  to run them back to back (NAT already billing, EMR idle time). The orchestrator did the AP1 preflight
  of row 3 itself instead of routing it to deploy-engineer first, because the checks are the same ones
  just recorded for rows 1 and 2 and `deploy.sh` enforces each of them again (sha256, record at HEAD,
  clean tree and record, age, package record). deploy-engineer verifies the apply and the cluster
  read-only afterwards and records the preflight facts in the deployment report.
- AP7 step 2, second attempt failed (K10): `TERMINATED_WITH_ERRORS`, `VALIDATION_ERROR: Service role
  ...-emr-service has insufficient EC2 permissions`, exit 4, no instances. NAT still up. The human is
  reading CloudTrail for the denied action; the orchestrator started no agent, as instructed. Steps 3 to
  5 were not reached (the guarded block stops after a non-zero deploy exit), so no slice upload, jar
  upload or pipeline execution happened, unless the human reports otherwise.
- K11 change (`agent-report-infra-engineer-k11.md`), diff read by the orchestrator: one file, 3 added
  lines in `aws_emr_cluster.this` (comment and the tag map). The network module already carries the same
  tag as `local.emr_tag` on the VPC, app subnets and the two EMR security groups; the emr module uses
  its own literal (wiring the local through would need a new output and variable). No README mention
  existed. Expected next plan (not a fact): the cluster as a create or a replace (the one explained
  change, K11), plus the managed scaling policy create; nothing else.
- K11 committed: `5bce77e7b5b5e0b8f5c6f0d9a7e7a321c7215095`, pushed, clean; `package.sh` PASS (tag
  `5bce77e7b5b5`). Plan `p14-ap7-analytics-on-3` verified by the orchestrator (approvals row 4), same
  disclosed deviation as row 3. Deploy and AP7 steps 3 to 5 given to the human as one guarded block;
  the failed `-2` deploy record is copied aside first.
- AP7 step 2 to 5 (human's report): deploy of `p14-ap7-analytics-on-3` PASS (`lastStep=done`); slice
  upload exit 0; jar and wrapper upload PASS; pipeline execution `pipeline-5bce77e7b5b5-20261123T205957Z`
  started 20:59:57Z (run label `ap7-tier-small-1`), RUNNING, 60 s polls, 7200 s bound. deploy-engineer
  verifies the cluster; experiment-engineer monitors the run (both read-only).
- Cluster verified (`agent-report-deploy-engineer-s3-cluster.md`): `j-075061527YC3SAC0YT6J`, emr-7.14.0,
  WAITING, created 20:52:55Z, ready 20:57:41Z, 1 + 2 m5.xlarge RUNNING, K11 tag present; attempt 2's
  cluster `j-0715227LKAHBNSXYMF` TERMINATED_WITH_ERRORS with 0 instances. `GetAutoTerminationPolicy` and
  `GetManagedScalingPolicy` are AccessDenied for `scholarchain-ro` (K8 covered s3vectors only). Evidence
  from the signed plan `p14-ap7-analytics-on-3` instead (orchestrator grep of the plan text, lines 282
  and 322 to 326): `idle_timeout = 1800`; managed scaling `minimum_capacity_units = 2`,
  `maximum_capacity_units = 4`, `maximum_core_capacity_units = 2`, `maximum_ondemand_capacity_units = 4`,
  `unit_type = "Instances"`. That is what was applied (the saved plan file); the live policy is
  unconfirmed until the human reads it with the admin profile (optional).
  - Confirmed live by the human with the admin profile: `IdleTimeout` 1800; managed scaling min 2,
    max 4, max core 2, max on-demand 4. Matches the signed plan.
- AP7 run stuck (monitor checks 2 and 3): j01 `s-0789382DN77BI4WMG8C` PENDING from 20:59:57Z, still at
  21:20:20Z; cluster WAITING, no `steps/` log folder, YARN with no application. The primary's
  `bootstrap-actions/master.log`: "i-00f91c5d22563f068: failed to start. bootstrap action 1 failed with
  non-zero exit code" at 20:54:48Z; both core nodes "all bootstrap actions complete". Orchestrator check:
  the course root passes no `bootstrap_actions` (the module's dynamic block is empty by default), so
  "bootstrap action 1" is EMR-internal, not ours (fact from the code; what it is remains unknown). The
  state machine uses `addStep.sync`, so cancelling the step makes the task fail, the execution end via
  its Catch, and `run-bounded-pipeline.sh` record the failure itself (exit 4). Stopping is the human's.
- Run 1 recorded FAILED (`agent-report-experiment-engineer-ap7-run1-record.md`): execution FAILED
  21:28:45Z (`PipelineStageFailed`), step CANCELLED never started, cluster TERMINATED (USER_REQUEST)
  21:28:57Z, runtime 0.600 h, about $0.43; no outputs in curated, graph or reports. The human's terminal:
  the script ended exit 3 at STEP 8/8 because its jq record writer failed (K15), so my earlier "the
  script records the failure itself" was wrong for this build.
- K14 first diff: only `emr_master_to_service`; its audit table came from the agent's memory. The
  orchestrator fetched the AWS page (aws-docs MCP) and found the core 9443 egress missing too; sent back,
  now added (`emr_core_to_service`). K15 (jq `label`) added to the same uncommitted change. code-reviewer
  reviews the combined diff (security change).
- code-reviewer: **APPROVE** (`review-report-k14-k15.md`), one MINOR (README sentence overstated the match
  with the AWS tables). Fixed by infra-engineer before the commit: the sentence now names the deliberate
  narrowing (443 egress instead of all-traffic and the S3 prefix-list row). Prose only; fmt and validate
  not rerun (no .tf change since). Reviewer's open point recorded: the root cause is confirmed only when
  the next cluster actually starts a step. Four files ready for the human's commit.
- K14/K15 committed `eb0d885`; K16 recorded; plan `p14-ap7-analytics-on-4` verified (approvals row 5).
  Found in the records dir: a 0-byte `pipeline-record.json` (15:29:18 local), the crashed jq redirect of
  run 1 (K15). The block for run 2 moves it aside first (`pipeline-record-ap7-tier-small-1-empty.json`),
  and copies the run-3 deploy record aside, so neither is overwritten.
- AP7 run 2 (human's report): deploy of `p14-ap7-analytics-on-4` PASS, upload PASS, execution
  `pipeline-eb0d885dd941-20261123T215507Z` started 21:55:07Z, label `ap7-tier-small-2`.
  experiment-engineer checks j01 reaches RUNNING (the K14 test); deploy-engineer verifies the cluster
  and the live 9443 rules.
- Run 2 checks: j01 RUNNING 0.3 s after submission (K14 confirmed). j01 to j09 COMPLETED, counters match
  the slice. Step 10 (entity resolution) FAILED after 12 s on Java 8 (K17). `pipeline-record.json` written
  (K15 confirmed). Reported to the human with a terminate-now suggestion.
- Human's K17 decision (recorded in decisions.md): cluster 4 TERMINATED; infra-engineer fixes
  `scripts/emr/er-resolve.sh` (Java 17 binary choice plus a fail-fast version gate, tests); code-reviewer
  reviews; bare-java audit of the other EMR wrappers before the rerun; run 2 recorded as evidence, not
  retried; the retry is a new run `ap7-tier-small-3`. Routed in parallel: infra-engineer (fix and audit),
  experiment-engineer (run 2 record, cluster EndDateTime for the cost log).
- Guard false block (X1) on my own heredoc append to these notes: backticks in the body. Used Edit
  instead; no workaround.
- K17 fix: infra-engineer round 1, code-reviewer APPROVE with 3 MINOR; round 2 fixed all three; re-check
  APPROVE with 2 residual MINOR (README line 474 length; an unanchored version regex that a contrived
  `JAVA_TOOL_OPTIONS` value could fool), carried to the gate for infra-engineer. Human committed
  `aedb1ea` (K17), package PASS, plan `p14-ap7-analytics-on-5` 2/0/1 approved (approvals row 6),
  preflight by deploy-engineer PASS 7/7. My work-order wording error ("2 will be created"; it is 1 create
  plus 1 replace) noted in the archived preflight report.
- AP7 run 3 (human's report): deploy and upload PASS; upload record shows the K17 wrapper sha256
  e9f68079…248aca; execution `pipeline-aedb1ea00cd2-20261124T010914Z` started 01:09:14Z, label
  `ap7-tier-small-3`. The human terminates the cluster as soon as the pipeline exits. experiment-engineer
  monitors to the end of ER (K17 live check); deploy-engineer verifies the cluster.
- Run 3: j01 to j09 and ER PASS (K17 confirmed live); Spark FAILED after 30 s (K18). Human terminated the
  cluster at 01:32:11Z. K18 fix by spark-engineer, code-reviewer APPROVE with 4 MINOR (carried to the gate).
  The Stop hook refused my completion once because spark-engineer reported `sbt check` finished at 19:51
  local when that was only a first pass; I waited for the process and read the log: marker updated at
  20:07:50 local, 0 failures. I stopped spark-engineer at the human's request (no change after review).
  K19: bound raised to $5. Human committed `a57926ac2127` (K18); plan `p14-ap7-analytics-on-6` 2/0/1
  approved (row 7), preflight PASS 7/7.
- Run 4: execution `pipeline-a57926ac2127-20261124T022643Z` started 02:26:43Z, label `ap7-tier-small-4`.
  The human's message left the upload-record check as a placeholder, so I counted it myself (a local
  read of `upload-record.json`): spark `e98f1383` 1, old spark `2f16da01` 0, er-resolve `e9f68079` 1;
  the three run-3 records were set aside. experiment-engineer monitors through Spark; deploy-engineer
  verifies the cluster.
