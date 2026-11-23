STATUS: COMPLETE (H1 and H2 written and statically checked. Nothing was run on AWS or EMR. Two items need the human: the ER heap risk, and the choice of H1 variant (ii), which I made a holding command rather than an immediate exit. Both are listed under RISKS and MANUAL ACTION.)
OWNER: infra-engineer
WORK ORDER: Phase 13 follow-up, human decisions H1 (queue-scaled worker service, Terraform only) and H2 (EMR stage arguments and wrapper scripts, ER jar wiring, README, AP7 sequence)

FILES CREATED:
- /home/majorandres/scholarchain/scripts/emr/fetch-and-run.sh
- /home/majorandres/scholarchain/scripts/emr/hadoop-job.sh
- /home/majorandres/scholarchain/scripts/emr/er-resolve.sh
- /home/majorandres/scholarchain/scripts/emr/stage-args/enriched/profile.json
- /home/majorandres/scholarchain/scripts/emr/stage-args/enriched/j01-dblp-extract.json
- /home/majorandres/scholarchain/scripts/emr/stage-args/enriched/j02-source-normalize.json
- /home/majorandres/scholarchain/scripts/emr/stage-args/enriched/j03-exact-identifier-index.json
- /home/majorandres/scholarchain/scripts/emr/stage-args/enriched/j04-exact-identifier-join.json
- /home/majorandres/scholarchain/scripts/emr/stage-args/enriched/j07-publication-team.json
- /home/majorandres/scholarchain/scripts/emr/stage-args/enriched/j08-coauthor-pair-expansion.json
- /home/majorandres/scholarchain/scripts/emr/stage-args/enriched/j05-blocking-key.json
- /home/majorandres/scholarchain/scripts/emr/stage-args/enriched/j06-candidate-join.json
- /home/majorandres/scholarchain/scripts/emr/stage-args/enriched/j09-graph-candidate-export.json
- /home/majorandres/scholarchain/scripts/emr/stage-args/enriched/entity-resolution.json
- /home/majorandres/scholarchain/scripts/emr/stage-args/enriched/spark.json
- /home/majorandres/scholarchain/scripts/emr/stage-args/dblp-only/profile.json
- /home/majorandres/scholarchain/scripts/emr/stage-args/dblp-only/j01-dblp-extract.json
- /home/majorandres/scholarchain/scripts/emr/stage-args/dblp-only/j02-source-normalize.json (a recorded no-op)
- /home/majorandres/scholarchain/scripts/emr/stage-args/dblp-only/j03-exact-identifier-index.json
- /home/majorandres/scholarchain/scripts/emr/stage-args/dblp-only/j04-exact-identifier-join.json
- /home/majorandres/scholarchain/scripts/emr/stage-args/dblp-only/j07-publication-team.json
- /home/majorandres/scholarchain/scripts/emr/stage-args/dblp-only/j08-coauthor-pair-expansion.json
- /home/majorandres/scholarchain/scripts/emr/stage-args/dblp-only/j05-blocking-key.json
- /home/majorandres/scholarchain/scripts/emr/stage-args/dblp-only/j06-candidate-join.json
- /home/majorandres/scholarchain/scripts/emr/stage-args/dblp-only/j09-graph-candidate-export.json
- /home/majorandres/scholarchain/scripts/emr/stage-args/dblp-only/entity-resolution.json
- /home/majorandres/scholarchain/scripts/emr/stage-args/dblp-only/spark.json

FILES MODIFIED:
- /home/majorandres/scholarchain/scripts/run-bounded-pipeline.sh (rewritten; it is untracked in git, so it is new relative to e793020)
- /home/majorandres/scholarchain/scripts/package.sh (ER jar, sha256 recorded)
- /home/majorandres/scholarchain/scripts/check.sh (gate 2 covers scripts/emr/*.sh; gate 4 checks the stage-argument files against the workflow's default stage list)
- /home/majorandres/scholarchain/infra/terraform/modules/workflow/variables.tf (11 stages, optional per-stage timeout_seconds, validations)
- /home/majorandres/scholarchain/infra/terraform/modules/workflow/main.tf (ResultPath keyed on args_key, per-stage timeout)
- /home/majorandres/scholarchain/infra/terraform/modules/workflow/outputs.tf (stages output)
- /home/majorandres/scholarchain/infra/terraform/modules/runtime_compute/variables.tf (entry_point field, worker-service entry, two validations)
- /home/majorandres/scholarchain/infra/terraform/modules/runtime_compute/main.tf (entryPoint from entry_point first)
- /home/majorandres/scholarchain/infra/terraform/envs/course/outputs.tf (pipeline_stages, app_subnet_ids, security_group_ids)
- /home/majorandres/scholarchain/infra/terraform/envs/course/variables.tf (services description only)
- /home/majorandres/scholarchain/infra/terraform/README.md
No `sed -i`. Every change was made with Write or Edit, apart from `terraform fmt`, which reported no change. No path outside my owned paths was touched. No `.github/workflows`.

OUTPUTS: none. I wrote no log files.

COMMANDS RUN (all observed):
- `terraform fmt -recursive infra/terraform`, then `fmt -check -recursive`: clean.
- `terraform init -backend=false -input=false` and `terraform validate` in bootstrap, envs/course and envs/emulator: "Success! The configuration is valid." for all three. This was run twice, after the Terraform edits and again after the README edits.
- `bash -n` on scripts/*.sh, scripts/lib/*.sh and scripts/emr/*.sh: no failure.
- `shellcheck -x --source-path=SCRIPTDIR` on scripts/*.sh, scripts/lib/*.sh, scripts/emr/*.sh and .claude/hooks/*.sh: clean.
- `--help` of run-bounded-pipeline.sh, package.sh, check.sh, emr/hadoop-job.sh and emr/er-resolve.sh: each printed its header and exited 0. I did not run emr/fetch-and-run.sh, which has no `--help` and would run.
- `grep` heuristics over the stage-argument JSON for a trailing comma, a missing comma and bracket or quote balance: no problem found.
- `grep -F` of the four snapshot labels against datasets/dataset-manifest.yaml: all four are in it, quoted.
- Not run, as ordered: check.sh, package.sh, any wrapper, plan, apply, destroy, any AWS call, sbt. I did not use `jq`, so the JSON files are NOT machine-parsed yet. `check.sh` gate 4 will parse them (`jq empty` and the array-of-strings test).

TEST RESULTS: none (scripts and Terraform have no unit tests).
VALIDATION RESULTS: see COMMANDS RUN. Not run: checkov, tfsec, tflint, trivy (not installed). The container-definition JSON, the state-machine JSON and the policy documents are not rendered by any observed command. The first plan will show them.

## H1: choice and behaviour
Choice (ii): a scaled-out task never calls Voyage. Detail:
- New entry `worker-service` in `runtime_compute` `services`. It runs the same image and the same `worker` task role, with `is_service` true, desired 0, `min_count` 0, `max_count` 2, `scale_queue` "embedding-work". The existing variables set the target (10 messages), the scale-out cooldown (60 s) and the scale-in cooldown (300 s). Target tracking on `ApproximateNumberOfMessagesVisible`, as Phase 12 accepted.
- The `worker` entry stays the embedding job: a task definition only (`is_service` false, `main_class` EmbedMain, `VOYAGE_API_KEY` injected). Real embedding is still `aws ecs run-task` with a command override. I needed two entries because `run-task` cannot override an entry point. The service key is `worker-service` so the job's name is unchanged.
- A `worker-service` task has `entry_point = ["sh","-c"]` and `command = ["echo '...'; sleep 1800"]`. It has no secrets (no `VOYAGE_API_KEY` is injected), it starts no java process, and it makes no model call.
- Two validations in the module refuse a service that sets both entry_point and main_class. They also refuse any queue-scaled service that is not a non-application entry point with no secrets. The vector bound is therefore that of the real embedding run (token cap, units file, run ledger); a scaled-out task adds none.
- Restart behaviour: the task exits 0 after 1800 s and ECS starts a replacement while the desired count is above 0. That is at most one restart per task per 30 minutes, never a tight loop, and never more than 2 tasks. Each costs about $0.012 per hour (my estimate from the unit prices).
- DEVIATION TO CONFIRM: your option (ii) says "exits without calling Voyage". I made it hold 30 minutes before it exits. An immediate exit would make ECS restart it in a tight crash loop and the task count would flicker, which would spoil the experiment C evidence. If you want the literal immediate exit, it is the one `command` line in `modules/runtime_compute/variables.tf` (drop `sleep 1800`), but I do not recommend it.
- Known gap, written in the README ("Embedding workers"): no module consumes the queue, so experiment C is a scaling-policy test (seed, scale out, purge, scale in). Queue depth and task count are measured and drain time is not. The README also notes that an idle SQS queue stops reporting metrics, and target tracking does not scale in on missing data, so run the test while the queue is active. If a task is still running at the end, the human sets the count to 0 (an AWS write).

## H2: the EMR step list (state machine order, 11 steps)
Every Hadoop step is `command-runner.jar bash -c <text of scripts/emr/fetch-and-run.sh> emr-stage <s3 uri of wrapper> <wrapper sha256> hadoop-job.sh args`, which expands to `--jar <s3 hadoop jar> --jar-sha256 <hex> --class org.scholarchain.hadoop.<Job> -- --snapshot <dblp label> --run-id sc-run:v1:<hex> --output-base s3://<curated>/<hadoop prefix> <job options>`. Job options are copied from `modules/hadoop/scripts/run-tier-main-chain.sh` (enriched) and `run-tier-chain.sh` (dblp-only), with local paths turned into S3 run directories:
1. `j01-dblp-extract`: DblpExtractJob. `--input s3://<raw>/<raw prefix>/dblp/<label>/subsets/<slice>/dblp-<slice>.xml.bz2 --input-snapshots <label>`.
2. `j02-source-normalize`: SourceNormalizeJob. `--openalex`, `--crossref`, `--orcid` (the tier-main files) and `--snapshot-openalex|crossref|orcid` (the three manifest labels). In profile dblp-only it is a recorded no-op: `bash -c echo ...`.
3. `j03-exact-identifier-index`: ExactIdentifierIndexJob. `--works`, `--mentions`, `--researchers`, `--non-person-homepages`, `--work-links`: J01 directories, plus J02 in enriched.
4. `j04-exact-identifier-join`: ExactIdentifierJoinJob. `--index <J03>/identifier-index`.
5. `j07-publication-team`: PublicationTeamJob. `--works`, `--mentions`.
6. `j08-coauthor-pair-expansion`: CoauthorPairExpansionJob. `--teams <J07>/publication-teams`.
7. `j05-blocking-key`: BlockingKeyJob. `--mention-inputs`, `--work-inputs` (J07), `--venues` (J01, and J02 in enriched), `--j04-output <J04 run dir>`.
8. `j06-candidate-join`: CandidateJoinJob. `--j05-output <J05 run dir>`.
9. `j09-graph-candidate-export`: GraphCandidateExportJob. `--j01`, `--j02` (enriched only), `--j04`, `--j06`, `--j07`, `--j08`.
10. `entity-resolution`: `er-resolve.sh --jar <s3 ER jar> --jar-sha256 <hex> --source-prefix s3://<curated>/<hadoop prefix> --snapshot <label> --run-seg sc-run-v1-<hex> --jobs j01,[j02,]j04,j05,j06,j07 run dirs --out-s3 s3://<curated>/<resolved prefix>/er-resolve/snapshot=<label>/run=<seg>`.
    - The wrapper copies those run directories from S3 to `/mnt` (or the temp dir) in the `--chain-root` layout and checks object counts and bytes.
    - It runs `java -Xmx<70% of node memory> -XX:+ExitOnOutOfMemoryError -cp <er jar> org.scholarchain.entityresolution.cli.Main resolve --chain-root <dir> --out <dir>`, with no `--run-id` and no `--adjudications`, so no model call.
    - It then refuses a destination that already holds objects, uploads, and checks counts and bytes there.
11. `spark`: `spark-submit --deploy-mode cluster --class org.scholarchain.spark.Main` plus `--conf spark.yarn.appMasterEnv.SCHOLARCHAIN_*` for the driver, the S3 jar, `--j09 s3://<curated>/<hadoop prefix>/j09-graph-candidate-export/snapshot=<label>/run=<seg> --er s3://<curated>/<resolved prefix>/er-resolve/snapshot=<label>/run=<seg> --out s3://<graph>/<graph prefix> --commit-sha <sha>`.

Notes:
- Not passed, so the config defaults hold: `--reducers`, `--max-team-size`, `--max-block-size`, `--shuffle-partitions`. I did not invent a value.
- Profiles: `dblp-only` (any slice) and `enriched` (slice tier-main only, enforced by profile.json). `--slice` is required, and the DBLP file path comes from it. No size appears in any file.
- Placeholders now filled by the script: the existing ones, plus @PREFIX_RAW|HADOOP|RESOLVED|GRAPH@ (read from core's scholarchain-defaults.conf), @SLICE@, @RUN_HEX@, @RUN_SEG@, @JAR_ER@, @JAR_HADOOP_SHA256@, @JAR_ER_SHA256@, @VECTOR_BUCKET@, @TABLE_PREFIX@ and @WRAPPER:name@.
- @RUN_HEX@ is a sha256 over the commit, run label, slice, manifest values and the stage files, so a rerun needs a new `--run-label`.
- Every AWS call in the wrappers runs under `timeout` with the CLI read and connect timeouts. Only reads are retried (3 tries). The ER copy-out is one attempt. The wrappers run strict mode with STEP and RESULT markers, and exit 0 or 1, or 2 for REFUSED.
- How the wrappers reach the node: `run-bounded-pipeline.sh` uploads the three jars to `jars/<tag>/` and the two wrappers to `wrappers/<tag>/` in the artifacts bucket. Each step's `fetch-and-run.sh` text copies the wrapper and checks its sha256 against the committed file before running it.
- `run-bounded-pipeline.sh` changes:
  - New `--profile` and `--slice`. `--stage-args-dir` is kept as the other way to name the files.
  - New `--upload-only` (writes `upload-record.json`).
  - It reads the stage list from the new root output `pipeline_stages` and refuses on any missing or extra stage file.
  - Before the start it checks that every raw input exists (head-object) and that every snapshot label is in the manifest verbatim.
  - The record is `pipeline-record@2` (profile, slice, pipeline run ID, artifact sha256s).
  - It still does not start the loader.
- experiment-engineer: `experiments/runners/emr-pipeline.sh` calls `--stage-args-dir` without `--slice`. It must now also pass `--slice` (and may use `--profile`).

## Phase 14 AP7 command sequence
It is in `infra/terraform/README.md`, section "Phase 14 AP7 command sequence", ready to copy. Steps, in order (all in a plain shell, on a clean committed tree):
0. `export SLICE=tier-small; export RUN_LABEL=ap7-${SLICE}-1`. `SCHOLARCHAIN_STATE_BUCKET` and `TF_VAR_budget_email` must also be exported.
1. `bash scripts/package.sh` (builds the Hadoop, ER and Spark jars and the image).
2. Plan the analytics-on, runtime-off stack, then apply that signed plan:
   `AWS_PROFILE=scholarchain-ro bash scripts/plan.sh --analytics on --runtime off --name ap7-analytics-on --require-clean`
   `AWS_PROFILE=scholarchain bash scripts/deploy.sh --plan-record /tmp/scholarchain-plans/ap7-analytics-on.record --approved-sha256 <sha256 printed by plan.sh> --no-push`
3. Upload the slice's DBLP file to the raw bucket once (`aws s3 cp datasets/raw/dblp/2026-11-01/subsets/${SLICE}/dblp-${SLICE}.xml.bz2 s3://<raw>/raw/dblp/dblp.xml.2026-11-01/subsets/${SLICE}/...`). This uses `terraform output -json bucket_names | jq -r .raw`.
4. Upload: `AWS_PROFILE=scholarchain bash scripts/run-bounded-pipeline.sh --upload-only`
5. Start the pipeline on the slice: `AWS_PROFILE=scholarchain bash scripts/run-bounded-pipeline.sh --profile dblp-only --slice "${SLICE}" --run-label "${RUN_LABEL}"`. `runIdsFound` in `/tmp/scholarchain-records/pipeline-record.json` holds the Spark graph run.
6. Runtime on:
   `AWS_PROFILE=scholarchain-ro bash scripts/plan.sh --analytics off --runtime on --name ap7-runtime-on --require-clean`
   then `AWS_PROFILE=scholarchain bash scripts/deploy.sh --plan-record /tmp/scholarchain-plans/ap7-runtime-on.record --approved-sha256 <sha256> --smoke-health-only`
7. Loader step: read cluster, subnets, loader security group, the `<name prefix>-loader` family and the graph bucket from `terraform output`. Set `MANIFEST=s3://<graph>/graph/run=<GRAPH_RUN>/export/load-manifest.json`. Run `aws ecs run-task` twice with the overrides `["plan","--manifest",M]` and then `["load","--manifest",M,"--stores","s3,dynamodb,neptune"]`. Wait with `aws ecs wait tasks-stopped` under `timeout 3600`, and check the container exit code is 0. The README has the full loop.
8. `AWS_PROFILE=scholarchain bash scripts/smoke-test.sh --aws "$(terraform -chdir=infra/terraform/envs/course output -raw api_endpoint)"`, then the toggles-off plan and deploy.
The slice name tier-small is my assumption for "the small slice". Change `SLICE` if AP7 names another.

## Plan summary
Plan not run: ordered not to, and it needs the human's TF_VAR_budget_email and the state bucket. Checksum: n/a. Expected differences in the next human `plan.sh` runs, compared with the Phase 12 plans (resource counts by module), on top of the wave-2 changes already reported:
- workflow (both plans, always): 1 in-place change, `aws_sfn_state_machine.pipeline` (3 states become 11, with the same failure path). Adds 0, destroys 0.
- runtime_compute (runtime-on plans only):
  - Phase 12 had 18 resources; this has 19 (+1).
  - The +1 is `aws_ecs_task_definition.this["worker-service"]`, because the embedding `worker` task definition stays and the service has its own.
  - Restored versus the wave-2 plan: `aws_ecs_service.this["worker-service"]`, its `aws_appautoscaling_target` and its queue `aws_appautoscaling_policy`. That is 3, so vs Phase 12 they are the same 3 resources renamed to the key `worker-service`.
  - All 4 task definitions have new container definitions (image tag, entryPoint, command, env, secrets) and show "must be replaced" if already in state, otherwise they are adds.
  - If the Phase 12 stack was already applied, the old service key `worker` is destroyed (0 tasks, not stateful) and `worker-service` is created: 1 service and 1 autoscaling target and policy destroy plus create. I could not check the state.
- emr: no change. iam: no new change in this run (the wave-2 in-place changes stand).
- Toggles-off plan: resource count unchanged from Phase 12, plus the 1 in-place state-machine change above.
- New root outputs (no resources): pipeline_stages, app_subnet_ids, security_group_ids.
- Stateful replacements: none expected. High-cost resources: unchanged (NAT, EMR, Neptune, the api service). The new idle worker-service tasks cost about $0.012 per hour each while a scaling test runs, at most 2.

## IAM changes in this run
None. The EMR instance role (`emr_ec2`) already reads the artifacts, raw and curated buckets (wrappers, jars, inputs), lists all project buckets and writes the curated bucket (Hadoop output, the ER output). The `worker-service` task has the existing worker role and the execution role injects no secret for it. The state machine role is unchanged. The step arguments hold no account number or secret reference: the Neptune and secret settings that Spark's `ConfigLoader` requires are passed as the literal `not-used-by-the-spark-stage`.

ASSUMPTIONS:
- The slice is a DBLP tier file at `s3://<raw>/<raw prefix>/dblp/dblp.xml.2026-11-01/subsets/<slice>/dblp-<slice>.xml.bz2`, from the manifest's s3_prefixes. The raw prefix and the other prefixes come from core's defaults, which Terraform does not override.
- `ConfigLoader.validate` only checks that the Neptune endpoint, role ARN and two secret IDs are non-empty (read from Configuration.scala, not run). The README says the Spark run uses none of them.
- The Spark driver alone needs the SCHOLARCHAIN_* variables (`Main` calls `loadFromProcessEnvironment` on the driver), so I set `appMasterEnv` only, not `executorEnv`.
- The checkpoint directory is `hdfs:///user/hadoop/scholarchain-checkpoints`. The Spark README allows an HDFS or S3 URI, and the path is my choice.
- `hadoop jar` reads local jars only, which is why `hadoop-job.sh` copies the jar. The AWS CLI and java are on the primary node's PATH for the hadoop user, and /mnt is writable. None of this was verified.

RISKS:
1. ER memory: `resolve` needs about 7 to 8 GB of heap on tier-small and tier-main (ER README). The step runs on the primary node, which is an m5.large (8 GiB) that also runs the Hadoop daemons. The wrapper's default heap is 70% of memory (about 5.6 GB) and it refuses above 85%. ER on tier-small may well fail with an out-of-memory exit (code 3). A bigger primary node (about $0.12 per hour more, my estimate) is an expensive scale change for the human to approve, so I changed no Terraform default. The alternative is a smaller slice (dataset-engineer). This could block AP7.
2. Never run on a cluster. Unverified: the Hadoop assembly's classpath against EMR's own jars, `spark.yarn.appMasterEnv.*` reaching the driver, the placeholder values, the `hdfs:///user/hadoop` path, `aws s3 ls --summarize` output parsing, and EMR accepting a step argument as long as the bootstrap text (about 1.9 KB; the documented limit I remember is 10 KB per argument, which I did not confirm). A failure shows in the first AP7 run.
3. The ER copy-in takes whole run directories, J05 and J06 included, which can be large. The wrapper refuses when free disk is below input plus 1 GiB (a guard I chose, not a measured need). The output size is unchecked.
4. The ER upload is a single attempt. A failure leaves a partial prefix that the next run refuses until the human deletes it.
5. The step timeout is the existing 3600 s and the wrappers stop at 3300 s. J05 and ER may need more on a bigger slice. A stage can set `timeout_seconds`, and nothing sets it.
6. The `dblp-only` J02 no-op relies on `bash -c` through command-runner.jar. The `enriched` profile cannot run on a slice other than tier-main (enforced).
7. The experiment manifests and runner `experiments/runners/emr-pipeline.sh` still use the old interface (see the H2 notes above).
8. `check.sh` gate 4 now fails if a profile does not match the workflow default stage list. That is deliberate.

MANUAL ACTION REQUIRED (human):
- Decide on the ER heap risk before AP7 (bigger primary node, or a smaller slice).
- Confirm the H1 variant (hold 30 minutes, then exit, versus an immediate exit).
- Run the plans and sign them as usual. Everything else in "Phase 14 AP7 command sequence" is the human's. Nothing in this run needs a new IAM approval.
- code-reviewer review of the new state machine, the worker-service entry and its two validations, and the wrappers (no security-relevant IAM change this run).

BLOCKED-ON OWNER: none for H1 and H2. (experiment-engineer must add `--slice` to its runner.)
BLOCKED-ON EVIDENCE: none.
NEXT GATE: experiment-engineer (experiment C revised to the scaling-policy test; runners A and B pass `--slice`), then documentation-engineer, then wave 4 (an agent runs `check.sh`, which parses the stage-argument JSON for the first time), then code-reviewer. The human then runs `plan.sh` twice and signs.

Environment variables (names only): AWS_PROFILE, SCHOLARCHAIN_STATE_BUCKET, TF_VAR_budget_email (plan.sh only; never read or printed), SCHOLARCHAIN_RECORDS_DIR, SCHOLARCHAIN_SBT_TIMEOUT_SECONDS, SC_AWS_READ_TIMEOUT, SC_AWS_WRITE_TIMEOUT, CLAUDECODE (checked, never set). On the EMR node: the Spark driver gets SCHOLARCHAIN_AWS_REGION, SCHOLARCHAIN_BUCKET_{RAW,CURATED,GRAPH,RAG,ARTIFACTS,LOGS,REPORTS}, SCHOLARCHAIN_VECTOR_BUCKET, SCHOLARCHAIN_TABLE_PREFIX, SCHOLARCHAIN_NEPTUNE_ENDPOINT, SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN, SCHOLARCHAIN_ANTHROPIC_SECRET_ID, SCHOLARCHAIN_VOYAGE_SECRET_ID, SCHOLARCHAIN_SPARK_CHECKPOINT_DIR through `spark.yarn.appMasterEnv.*`; the wrappers read AWS_MAX_ATTEMPTS (set to 1 for the one write); the AP7 sequence sets SLICE and RUN_LABEL. I never read or printed ANTHROPIC_API_KEY, VOYAGE_API_KEY or TF_VAR_budget_email.

Human approval points:
1. Sign each plan (analytics-on and runtime-on) and type its sha256 into `deploy.sh`.
2. Approve or change the ER primary-node sizing (cost) before step 5.
3. Run `run-bounded-pipeline.sh --upload-only` and the pipeline, the loader `run-task` commands, and the smoke test, in a plain shell with the admin profile.
4. Confirm the H1 hold variant.
5. code-reviewer review of the Terraform and the wrappers before any apply.
