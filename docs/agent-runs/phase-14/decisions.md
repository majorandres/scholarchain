# Phase 14 — human decisions

Recorded by the orchestrator from the human's answers in the Phase 14 session. The reasoning and
evidence are in `orchestrator-notes.md`.

## At reconcile (2026-11-23, before step 1)
- **K1. AP7 embedding bound: the community file only.** The Phase 13 AP7 sequence has no embedding
  step, and the full `semantic-units/` export holds up to 10,000 units. AP7 embeds only
  `export/semantic-units/collaboration-community.jsonl` of the AP7 graph run (at most 500 units,
  `summarySplit.community`), as one `worker` run-task of `EmbedMain run --units <that file>`. No code,
  script or Terraform change. The researcher-profile index stays empty in AP7; the vectors count toward
  the 10,000 total (A5).
- **K2. Order: the Phase 13 split is followed** (AP5: "if Phase 13 documented a different split, follow
  it"): base plan toggles off with `--no-push`; `storageAwsIt`; secrets; package; analytics on and
  runtime off with `--no-push`; slice upload, jar upload, pipeline; analytics off and runtime on with
  push and `--smoke-health-only`; verification; load; embedding; full smoke. Recorded by the
  orchestrator, not a new human choice.

## AP2 report (2026-11-23)
- **K3. Cost baseline and minimum footprint.**
  - November billed total before and after credits: $32.07. Of that, Neptune $27.86 and most of the
    $4.18 tax come from an unrelated personal project (its cluster is deleted); S3 $0.03 is
    ScholarChain. $32.07 is the baseline; Phase 14's AWS cost is the change from it. The deployment
    report and the final report state the unrelated charge in one line and exclude it from the course
    total.
  - No Neptune cluster or snapshot exists. No CloudTrail trail exists.
  - Phase 14 stays at its minimum: every toggle goes off as soon as its step is done, and
    `runtime_enabled` is **not** kept on for Phase 15 (this settles AP11's choice: after the smoke gate,
    a toggles-off plan is signed and deployed).

## At step 1 (2026-11-23, after the first `deploy.sh` refusal)
- **K4. `reports/deployments/` is excluded locally, as in Phase 13 J11.** The first `deploy.sh --no-push`
  of p14-base refused at its clean-tree check (exit 2, nothing changed) because deploy-engineer's draft
  `reports/deployments/2026-11-23-course.md` was untracked. The human added `reports/deployments/` to
  `.git/info/exclude` (local, never committed). The Phase 14 commit removes that line (or uses
  `git add -f`) before staging the report. During Phase 14, agents and the orchestrator write only
  under `docs/agent-runs/phase-14/` and `reports/deployments/`, so the tree stays clean for
  `deploy.sh`. The orchestrator checked after the change: `git status --porcelain` empty, HEAD
  `b29c6efdc866` unchanged, so the p14-base record and its approval still hold.

## After the base apply (2026-11-23)
- **K5. `Billing_Alarm` is left as it is.** It is an AWS/Billing EstimatedCharges alarm (threshold $5)
  that is not a course resource and was in ALARM since 2026-11-22 (estimate $11.72), before this phase,
  from the account's unrelated charges (K3). It is not changed (any change is an AWS write on a non-course
  resource). The deployment report and the final report record it as pre-existing and non-course; the
  spec gate item "no critical alarm remains active" is judged on the four course alarms.
- **K6. API Gateway 30 s integration limit: the api's sync timeout becomes 25 s, in Terraform, before
  the step 2 EMR plan.** Found by the human in Phase 17 Part A: API Gateway HTTP APIs end an integration
  at 30 s (hard limit), while the api waits up to `services.query.syncTimeoutMs` = 60000 before answering
  202. A sync query over 30 s would return a gateway timeout without the job reference, breaking
  smoke-test check 3, experiment D and the demo.
  - infra-engineer sets `SCHOLARCHAIN_SERVICES_QUERY_SYNC_TIMEOUT_MS=25000` in the api container's
    environment in Terraform. No Scala change: the key exists since Phase 10 (`scholarchain.conf`), and
    `smoke-test.sh` already follows a 202 to the job result. The value is a variable with that default
    (CLAUDE.md: no hard-coded thresholds), not a literal in the module.
  - infra-engineer runs `terraform fmt` and `validate` only (no plan, no sbt) and reports the diff.
  - The human commits it by explicit path. Every remaining plan is made at that new HEAD. This is a
    deliberate exception to the work order's "no change to Terraform" rule, made by the human.
  - It may run while the human's `storageAwsIt` runs, because infra-engineer runs no sbt.
  - The human's own instruction for the log: read the per-test results only, and never print raw lines
    that contain bucket names.
  - Committed by the human as `459e82147ada440eedcc0e6b9c242bd5399a0296` (5 files, 27 insertions,
    1 deletion), pushed. Every later plan is made at this HEAD.

## After step 1b (2026-11-23)
- **K7. `storageAwsIt` result accepted; one storage-engineer test finding, not blocking.** `Failed: Total
  25, Failed 3, Errors 0, Passed 22, Ignored 23` (the 23 ignored are the non-AWS suites), exit 1. The
  orchestrator read the per-test lines of `/tmp/claude-1001/phase-14-records/storageAwsIt.log`
  (filtered, no bucket name printed) and confirms:
  - `graph: vertices then edges load, and the reader answers with parameterized queries` and `graph: an
    edge whose endpoint vertex is missing fails the load job`: `SdkClientException` from an
    `UnknownHostException` on the `.invalid` placeholder endpoint. Expected environment limit (no
    Neptune with runtime off; Neptune is in private subnets). The Neptune path is exercised by the AP7
    loader task inside the VPC.
  - `object: a missing key is None, and a malformed key is refused before any call`: the storage code
    refused `a//b` as intended, then `AwsStoreHarness.cleanup`
    (`modules/storage/src/test/scala/org/scholarchain/storage/StoreHarness.scala:311`) threw
    `IllegalStateException: refusing to remove a//b`, because the recording object store registers a
    key it never wrote. A test-harness bug, recorded as a **Phase 14 finding for storage-engineer**
    (owner of `modules/storage/src/test/**`). Not blocking. Not fixed in this phase.
  - The leftover check (no `it-` items in S3, DynamoDB, S3 Vectors) is deploy-engineer's, read-only.

## At step 3b (2026-11-23, first `p14-ap7-analytics-on` plan)
- **K8. Read-only IAM change on the operator user, outside Terraform (disclosed manual change).** The
  first `p14-ap7-analytics-on` plan failed: the IAM user behind `scholarchain-ro`
  (`scholarchain-readonly`) lacked `s3vectors:ListTagsForResource` on the vector bucket, which now
  exists (the base plan never read it, because the bucket did not exist yet). No plan file was used
  from that run.
  - The human added an inline policy `scholarchain-ro-s3vectors-read` to `scholarchain-readonly`
    with the admin profile CLI: `s3vectors:Get*` and `s3vectors:List*` only. Then reran the plan.
  - Outside Terraform, like the user itself: the operator users and their profiles were never in
    `infra/terraform/**`, so this is not drift of the course stack. It is disclosed here as a manual
    change (CLAUDE.md, "Security invariants").
  - Effect on agents: `scholarchain-ro` can now read S3 Vectors metadata and vectors (`GetVectors`,
    `ListVectors`, `GetIndex`, and the like). It gains no write. `QueryVectors` is not `Get*` or
    `List*`, so it is not granted.
  - CLAUDE.md treats IAM changes as security changes that need code-reviewer review and human approval.
    The human made and approved it; the code-reviewer read is offered at the gate (the policy text is
    not in the repository).

## At AP7 step 2 (2026-11-23, the analytics-on apply failed)
- **K9. EMR instance types: m5.xlarge everywhere; m5.large removed.** The `p14-ap7-analytics-on` apply
  failed: `ValidationException: Instance type 'm5.large' is not supported` (RunJobFlow, HTTP 400).
  EMR's smallest supported m5 type is m5.xlarge, and the core instance group still defaulted to
  m5.large. `deploy.sh` exit 4, `lastStep=apply`: a partial apply. NAT gateway, Elastic IP and route
  were probably created; no EMR cluster exists. The human does not rerun that plan.
  - infra-engineer: `core_instance_type` default m5.xlarge in `modules/emr` (core instance count
    unchanged); the course root `master_instance_type` default m5.xlarge; m5.large removed from the
    allowlists (root variable validation and `plan.sh --emr-primary-type`), with the infra README
    (toggle table, cost table, known limits, human steps) and the `plan.sh` header made consistent.
    `terraform fmt` and `validate` and `bash -n`/shellcheck only; report the diff.
  - The human commits by explicit path, reruns `package.sh` at the new HEAD (the pipeline and deploy
    refuse a package record whose tag is not HEAD), then makes a new `--require-clean` plan from the
    current (partial) state. The steps 3 to 5 commands are reissued with the new HEAD.
  - deploy-engineer checks read-only what the partial apply created.
  - Cost: 3 x m5.xlarge is about $0.72 per hour for EMR (EC2 $0.192 plus EMR fee $0.048 per node, from
    memory, I-6), about $0.83 per hour with the NAT and EBS; at the managed-scaling cap (1 primary plus 4)
    about $1.20 per hour for EMR. The NAT gateway and Elastic IP bill (about $0.05 per hour) from the
    partial apply until the toggles-off plan.
  - Mentions outside infra-engineer's paths are not changed now, and are recorded as findings:
    `experiments/manifests/exp-a-baseline.json` and `exp-b-burst.json` (cost basis and ER note assume
    m5.large) and `experiments/runners/emr-pipeline.sh` (header note and the default $0.12 node-hour)
    for experiment-engineer before Phase 15 (the manifests are approved with `approvedCommit`, so a
    change needs re-approval); `README.md` line 483 (8 GiB primary) for documentation-engineer (Phase 17).
  - Committed by the human as `1e3952088fbadb4dde68f9c21bf2e7660bb82bca`, pushed; `package.sh` PASS at it.

## At AP7 step 2, second attempt (2026-11-23, `p14-ap7-analytics-on-2` failed)
- **K10. EMR service role lacks EC2 permissions: recorded, no agent yet.** The `p14-ap7-analytics-on-2`
  apply failed (`deploy.sh` exit 4, `lastStep=apply`): the cluster went to `TERMINATED_WITH_ERRORS` with
  `VALIDATION_ERROR: Service role ...-emr-service has insufficient EC2 permissions`. No instances were
  launched. The NAT gateway is still up. The human reruns nothing, and is reading the CloudTrail event
  history to find the exact denied action before any fix. **No agent is started on it until the human
  says so.**
  - Notes for the fix, when it comes (orchestrator, not decided): the EMR service role is IAM under
    `infra/terraform/modules/iam` (infra-engineer). An IAM change is a security change: code-reviewer
    review and the human's approval before plan (CLAUDE.md escalation policy). The Terraform state may
    now hold the failed cluster (a terminated `aws_emr_cluster`, possibly tainted), so the next plan may
    show that cluster as destroyed or replaced. That is not stateful data, but AP3 says any destroy or
    stateful replacement stops for the human, so the human rules on it when the plan shows it.
- **K11. Root cause of K10 and the fix: tag the EMR cluster; no IAM change.** From the human's
  CloudTrail reading: the `emr-service` role was denied `ec2:CreateNetworkInterface` on
  `network-interface/*` (and then `RunInstances`). The request's `tagSpecificationSet` held only the
  provider default tags (owner, course, project, environment, expiration), not
  `for-use-with-amazon-emr-managed-policies=true`. `AmazonEMRServicePolicy_v2` requires that request tag
  on the ENIs and instances it creates, and EMR takes those tags from the cluster's own tags; the VPC,
  subnets and security groups are tagged, but `aws_emr_cluster.this` is not.
  - infra-engineer adds `tags = { "for-use-with-amazon-emr-managed-policies" = "true" }` to
    `aws_emr_cluster.this` in `infra/terraform/modules/emr/main.tf` (merged with the provider default
    tags), with a one-line comment why. No IAM change. `terraform fmt` and `validate` only; report the
    diff.
  - After the human's commit: `package.sh` at the new HEAD, then a new `--require-clean` plan.
  - The failed cluster is in the state (`TERMINATED_WITH_ERRORS`), so the new plan is expected to
    replace or recreate it. **The human names that as the one explained replacement** (AP3); it holds no
    data. Any other destroy or replacement still stops.
  - No instances launched, so EMR billed nothing; the NAT gateway is still up.
  - Orchestrator note: the tag is what the AWS-managed policy's condition keys on, so it widens what the
    existing service role may do only in the way AWS designed (resources created for this cluster). It
    changes no policy document. Recorded as security-adjacent; the code-reviewer read is offered at the
    gate together with K8.
  - Committed by the human as `5bce77e7b5b5e0b8f5c6f0d9a7e7a321c7215095`. Plan `p14-ap7-analytics-on-3`
    (2/0/0) applied PASS; the cluster came up (`j-075061527YC3SAC0YT6J`, ready 20:57:41Z).

## During the AP7 run (2026-11-23, run `ap7-tier-small-1` stuck)
- **K12. The AP7 run `ap7-tier-small-1` is FAILED: infrastructure cause, missing EMR security-group
  egress.** The pipeline execution `pipeline-5bce77e7b5b5-20261123T205957Z` submitted j01
  (`s-0789382DN77BI4WMG8C`) at 20:59:57Z; it stayed PENDING, no step process started. The primary's
  log: "bootstrap action 1 failed with non-zero exit code" (20:54:48Z); the core nodes completed theirs.
  The human's live security-group check: the `emr-master` group's egress allows only all traffic to
  `emr-master` and `emr-core`, plus TCP 443 to 0.0.0.0/0; **there is no TCP 9443 egress to the
  `emr-service` group** (the service-access group EMR requires in a private subnet). So only the primary
  failed its bootstrap action 1, and its step runner never took the step. The run is recorded as FAILED
  with this cause and never discarded; no Hadoop, ER or Spark output was produced.
- **K13. The human cancelled the step and terminated the cluster directly with the admin CLI
  (disclosed manual change).** The cancel stuck at `CANCEL_PENDING` (the primary's step runner is the
  broken part). To stop EMR billing, the human terminated `j-075061527YC3SAC0YT6J` with the admin CLI,
  outside a saved plan and outside `scripts/`. It is a stop, not a destroy of data (CLAUDE.md
  "Security invariants": disclosed; brought back in line by the next signed plan, which recreates the
  cluster). The NAT gateway, Elastic IP and route stay up for the retry.
- **K14. Fix: the missing egress rule, plus an audit of every EMR private-subnet rule.** infra-engineer
  adds `aws_vpc_security_group_egress_rule` `emr_master_to_service` (TCP 9443 to the `emr_service`
  group) and checks every other EMR private-subnet rule against AWS's documented list for EMR-managed
  security groups in a private subnet; any further gap is reported and, if it is the same kind
  (a documented required rule that is missing), added with the citation. `terraform fmt` and `validate`
  only, then the diff. Then the human commits, packages, plans, deploys, and runs the pipeline with
  `RUN_LABEL=ap7-tier-small-2`.
  - Orchestrator note: a security-group change is a security change (CLAUDE.md escalation policy:
    code-reviewer review and human approval before plan). The orchestrator routes the diff to
    code-reviewer as soon as it exists, so the review runs while the human packages.
  - Follow-up (orchestrator, from the AWS page fetched through the aws-docs MCP:
    `emr/latest/ManagementGuide/emr-man-sec-groups.html`): the core and task group's documented minimum
    egress also lists TCP 9443 to the service-access group for releases 7.x and earlier; it was missing
    too and is added as `emr_core_to_service`. The documented 443-to-service-access and S3 prefix-list
    rows are covered by the existing wider 443-to-0.0.0.0/0 egress (accepted in Phase 12), so nothing is
    added for them. No service-access inbound from core is added (not documented; EMR repairs missing
    inbound rules itself).
- **K15. `run-bounded-pipeline.sh` and `archive-evidence.sh` cannot write their records: `$label` is a jq
  keyword.** From the human's terminal: the pipeline of run `ap7-tier-small-1` ended with exit 3 at
  STEP 8/8, jq "syntax error, unexpected label" while writing `pipeline-record.json`. In jq, `label` is
  reserved, so `--arg label` / `$label` cannot be a variable. Same bug at
  `scripts/run-bounded-pipeline.sh` lines 487 and 496 (pipeline record) and
  `scripts/archive-evidence.sh` lines 293 and 295 (archive record). It would fail after a successful run
  too, and AP7 step 7 needs `pipeline-record.json`. The orchestrator reproduced it on the local jq 1.6
  (`jq -n --arg label x '{runLabel: $label}'`: "syntax error, unexpected label, expecting IDENT or
  __loc__") and grepped every `--arg`/`--argjson` name in `scripts/` and `experiments/`: these two are the
  only jq keywords used.
  - Added to infra-engineer's current fix: rename the jq variable in both scripts (for example
    `--arg run_label` and `$run_label`), keeping the JSON keys `runLabel` and `label` unchanged, and add a
    quick check that each record's jq template parses (a dry run of each record's jq expression with
    dummy values). Committed together with K14.
  - **Run `ap7-tier-small-1` is recorded as FAILED** (primary bootstrap failed, no 9443 egress; and the
    record writer crashed), from the human's terminal lines and experiment-engineer's read-only
    describes; no `pipeline-record.json` exists for it.
  - code-reviewer APPROVED K14 and K15 (`review-report-k14-k15.md`, one MINOR README wording finding,
    fixed before the commit). Committed by the human as `eb0d885dd941999e7633cedb0c586a835b4d380d`,
    pushed; `package.sh` PASS at it (tag `eb0d885dd941`, clean).
- **K16. Read-only EMR permissions on the operator user, outside Terraform (disclosed manual change,
  like K8).** The first `p14-ap7-analytics-on-4` plan failed: `scholarchain-readonly` lacked
  `elasticmapreduce:GetManagedScalingPolicy` (the terminated cluster's scaling policy is now in the
  state, so the refresh reads it). The human added the inline policy `scholarchain-ro-emr-read` to
  `scholarchain-readonly` with the admin CLI: `elasticmapreduce:GetManagedScalingPolicy` and
  `elasticmapreduce:GetAutoTerminationPolicy` only. Then reran the plan. Read-only; no write. It also closes
  the gap deploy-engineer reported (both calls were AccessDenied for `scholarchain-ro`). The policy text is
  not in the repository; the code-reviewer read is offered at the gate together with K8.

## Correction to K12's evidence (2026-11-23, run 2, recorded by the orchestrator)
- Run `ap7-tier-small-2` on cluster `j-0040799MIPST95NE4F5` (with K14): j01 went RUNNING 0.3 s after
  submission (submitted 21:55:06.860Z, started 21:55:07.147Z). Its primary's `bootstrap-actions/master.log`
  shows **the same** "failed to start. bootstrap action 1 failed with non-zero exit code" line as run 1,
  with no "all bootstrap actions complete" line for the primary. So that log line is **not** evidence of
  the cause; it appears in a working cluster too. The cause recorded in K12 (no TCP 9443 egress from
  `emr-master` to `emr-service`) stands on the human's security-group finding and on the before-and-after
  behaviour (no rule: step never started; rule added: step starts at once). The log line is removed as
  evidence for K12; it is recorded as an unexplained, apparently benign line.

## Run 2 failed at entity resolution (2026-11-23, recorded by the orchestrator; fix pending the human)
- **K17 (open). Run `ap7-tier-small-2` is FAILED at step 10, entity resolution: Java 8 ran a Java 17
  jar.** Steps 1 to 9 (all Hadoop jobs) COMPLETED with counters that match the slice exactly (56,345
  works, 751,715 pairs under the cap, max team 133). The entity-resolution step
  (`s-01667573KZ14M1JEOJQI`) failed after 12 s, exit 1: `java.lang.UnsupportedClassVersionError:
  org/scholarchain/entityresolution/cli/Main has been compiled by a more recent version of the Java
  Runtime (class file version 61.0)`, with Java 8 class-loader frames. `scripts/emr/er-resolve.sh`
  line 255 runs a bare `java`, which on the EMR 7.14 primary resolves to Java 8; the Hadoop steps were
  unaffected because `hadoop jar` uses Hadoop's configured Java 17. Not a heap failure. The execution
  ended FAILED at 22:12:02Z; `pipeline-record.json` was written (the K15 fix works): `finalState`
  FAILED, `runIdsFound` empty, `pipelineRunId`
  `sc-run:v1:50a3039bc1fcea299f2172ea8943c11cacdd0e7b8db5167fa52afa2c882e1ea9`. Hadoop outputs are
  kept under that run in the curated bucket; never discarded.
  - Owner of the defect: infra-engineer (`scripts/emr/er-resolve.sh`). The fix and the retry are the
    human's decision; nothing is routed yet.
  - j06 wrote 0 candidate pairs (`SAME_SOURCE_PAIRS_SKIPPED` 8,385,237). Orchestrator check: this is the
    designed behaviour, not a defect: `hadoop.skipSameSourcePairs` defaults to true (decision E2, Phase 5
    matches across sources only, `modules/hadoop/README.md` J06), and a DBLP-only slice has one source. So
    in `dblp-only`, entity resolution resolves exact-identifier groups only. Recorded as a known effect
    of the AP7 profile.

## K17 decided by the human (2026-11-23)
- **K17 (decided).** The human confirms: only entity resolution failed (j01 to j09 COMPLETED), cluster
  `j-0040799MIPST95NE4F5` is TERMINATED. The node has Java 17 at `/usr/lib/jvm/jre-17/bin/java` (the step
  runner's own java, per the step's `controller.gz`). Fix, the smallest change in
  `scripts/emr/er-resolve.sh`, owner infra-engineer:
  1. The preflight picks the java binary: `/usr/lib/jvm/jre-17/bin/java` if executable, otherwise
     `${JAVA_HOME}/bin/java`, otherwise `java`. That variable is used at the launch line (old line 255)
     and in the tool check.
  2. The preflight reads that binary's major version and fails fast with a clear `RESULT: FAIL` when it
     is below 17, so a wrong Java can never again cost a 17-minute chain.
  3. Run the existing wrapper and shell tests; add one test for the version gate if the wrapper tests
     support it.
  - Then code-reviewer reviews it. The wrapper sha256 changes, so after the human's commit: `package.sh`,
    a plan (expected: the EMR cluster create plus wrapper object changes only), deploy, and a **new**
    bounded pipeline run (no resume from run 2's outputs), `RUN_LABEL=ap7-tier-small-3`.
  - Before the rerun, check that no other EMR wrapper calls a bare `java` (the human saw only
    `er-resolve.sh`).
  - Run `ap7-tier-small-2` is recorded as evidence: FAILED, recorded, not retried.

## Run 3 failed at Spark (2026-11-24, recorded by the orchestrator; fix pending the human)
- **K17 confirmed live.** Run `ap7-tier-small-3` (commit `aedb1ea`, cluster `j-029330611UKGM3EJPCIQ`): j01
  to j09 COMPLETED with counters equal to run 2; the ER step printed `java /usr/lib/jvm/jre-17/bin/java
  (major 17)` and `RESULT: PASS` (9 objects, 17,776,129 bytes, 60 s; researcher decisions 6,910, unresolved
  21; assignments exact_id 250,678, singleton 30,512, work singleton 56,345). j06 again 0 pairs (E2, one
  source): ER output is exact-identifier groups and singletons only; no fuzzy or adjudication path ran.
- **K18 (open). The Spark step FAILED after 30 s: `java.util.NoSuchElementException: key not found:
  sha256`** at `org.scholarchain.spark.Inputs$.identity(Inputs.scala:243)`. Execution
  `pipeline-aedb1ea00cd2-20261124T010914Z` FAILED at 01:26:59Z; no Spark output, no graph run ID.
  - Cause (orchestrator check of the code): `modules/spark/.../Inputs.scala:227,243-244` reads
    `summary("adjudicationCache")("sha256")` and `("path")` unconditionally. ER writes
    `{"used": false}` when resolve runs without `--adjudications`
    (`modules/entity-resolution/.../resolve/Resolver.scala:83`), and documents that form as valid
    (`modules/entity-resolution/README.md:113`). `scripts/emr/er-resolve.sh` deliberately passes no
    `--adjudications` (header, line 17). Every earlier Spark run (local wave 3, R4) used the committed
    cache, so no test exercised `used: false`. A cross-module contract defect: the reader does not accept
    a documented producer form.
  - Owner candidates: spark-engineer (`modules/spark/**`: accept `used: false`), or infra-engineer
    (`er-resolve.sh` passes a cache). Fix, owner and retry are the human's decision; nothing routed yet.
  - Run 3 outputs (Hadoop and ER under run segment `sc-run-v1-5923b881…5f76`) are kept, never discarded.

## K18 decided by the human (2026-11-24)
- **K18 (decided).** The human confirms: run 3 pipeline exit=4 (spark FAILED); the human terminated
  cluster `j-029330611UKGM3EJPCIQ` right after (disclosed manual termination, as K13). Fix, owner
  spark-engineer, the smallest change in `modules/spark/.../Inputs.scala` only: when
  `adjudicationCache.used` is false, record "no cache" instead of throwing. entity-resolution stays
  untouched (A8). Add a unit test with a `summary.json` whose `adjudicationCache` is `{"used": false}`.
  Check every downstream use of `adjudicationCacheSha256` and `adjudicationCachePath` (the run-ID hash,
  the metrics, ExportJob) and say whether `SparkVersions.Metric` must be bumped. Then code-reviewer, the
  human's commit, package, plan, deploy, and run 4 (`ap7-tier-small-4`).
- `run-bounded-pipeline.sh` has no option to start at the spark stage (usage lines 7 to 10; lines 71 and
  72: a rerun needs a new `--run-label`, which changes the run ID and every output directory), so run 4
  is a full new run, as the human allows.
- j06 empty (`_SUCCESS` only, 0 bytes) and work decisions 0 are expected for `dblp-only`: one source,
  same-source pairs skipped by design (E2; `modules/hadoop/README.md:220,384`,
  `CandidateJoinJob.scala:35`; the dblp-only j06 stage-args pass no override). ER's output is exact-identifier
  groups and singletons only (summary: researcher.exact_id 250,678, researcher.singleton 30,512,
  work.singleton 56,345; no fuzzy or adjudication outcome). The deployment report states that AP7 does
  not exercise ER's fuzzy matching or adjudication.

## K18 review and the cost bound (2026-11-24, the human's decisions)
- **K18 review.** code-reviewer APPROVE (`review-report-k18.md`) with four MINOR findings, all
  spark-engineer: (1) the "distinct run ID" test assertion is vacuous; (2) other bare
  `NoSuchElementException` paths in `Inputs.identity` (`runId`, non-object JSON); (3) untested cache input
  forms; (4) the Spark README does not document the `""` no-cache encoding. `sbt check` passed with the
  marker updated at 20:07:50 local (the orchestrator read the log). The human: commit now; carry all four to
  the gate; 1 and 4 to be fixed there; no AWS run depends on them.
- **K19. Phase 14 cost bound raised from $3 to $5** by the human, still well inside the $25 course total
  (instructor condition A10). Reason: three failed EMR runs (K12, K17, K18) used about $1.41 of EMR plus
  NAT time; a full run 4 and the runtime window would leave almost no margin under $3.

## Run 4 cancelled by a cluster termination (2026-11-24, recorded by the orchestrator; cause pending the human)
- **K20 (open).** Run `ap7-tier-small-4` (commit `a57926ac2127`, cluster `j-07263152U8FLAT14MBPH`): j01 to
  j04 COMPLETED; j07 started 02:34:23Z and was CANCELLED ("Job terminated") when the cluster went
  TERMINATING with reason USER_REQUEST; execution `pipeline-a57926ac2127-20261124T022643Z` FAILED at
  02:35:19.8Z. Spark never ran, so K18 is not yet tested live.
  - CloudTrail (experiment-engineer, read-only): a `TerminateJobFlows` call by the IAM user
    `scholarchain-readonly` (CLI `aws emr terminate-clusters`) at 02:34:17Z, **AccessDenied**. No admin
    `TerminateJobFlows` event for this cluster was visible at 02:35Z (CloudTrail lag possible).
  - Orchestrator check: no subagent and not the main thread issued a terminate call in this session (count
    over all subagent transcripts; the only matches are experiment-engineer's read-only CloudTrail query).
  - The cause (who terminated the cluster, and from where the read-only call came) is for the human. Run 4
    is recorded as FAILED, not retried; its j01 to j04 outputs are kept.
- **K20 (decided by the human).** "Human error: I terminated run 4's cluster (j-07263152U8FLAT14MBPH) at
  about 8:35 PM while the pipeline was still running." Run `ap7-tier-small-4` is recorded as **aborted by a
  manual terminate, not a code failure**, disclosed like K13. The human's terminal showed `RESULT: FAIL ...
  PipelineStageFailed`, pipeline exit=4, and `pipeline-record.json` with finalState FAILED. The denied
  read-only `TerminateJobFlows` call at 02:34:17Z fits a first attempt from a shell on the read-only
  profile, just before the admin call (orchestrator reading; the human attributes the termination to
  themselves). Contributing cause on the orchestrator's side: the run-4 message put the terminate commands
  in the same reply as the run block, so a copy of the whole reply carried them; from run 5 on they are
  sent only after the human reports the pipeline exit.
- Run 5 (`ap7-tier-small-5`) at the same HEAD `a57926ac2127`: no `package.sh`; a new analytics-on plan
  `p14-ap7-analytics-on-7`. `--upload-only` is skipped: the full pipeline run does the same upload as its
  step 4/8 and skips objects already present with the same size (`scripts/run-bounded-pipeline.sh` 259-296),
  so a separate upload adds nothing.

## Run 5 failed at Spark load (2026-11-24, the human's report and decision)
- **K18 confirmed live.** Run `ap7-tier-small-5` (commit `a57926ac2127`, plan `p14-ap7-analytics-on-7`):
  j01 to j09 and entity resolution COMPLETED; Spark got past input identity. The human terminated the
  cluster after the pipeline exited. (The orchestrator did not monitor this run: no `execution started` line
  reached it before the human's result report.)
- **K21 (decided by the human). Spark FAILED at load:** `AnalysisException: [PATH_NOT_FOUND] Path does
  not exist: .../hadoop/j09-graph-candidate-export/snapshot=dblp.xml.2026-11-01/run=sc-run-v1-4bcff4ad.../topics`.
  j09's `_export-manifest.json` lists `topics`, `work-topic-links`, `exact-identifier-truncated`,
  `exact-identifier-oversize-members`, `match-candidates` and `match-decisions` with records 0, and on EMR
  Hadoop writes no directory for an empty output. `Inputs.load` (`Inputs.scala` about 182 to 203) reads
  every dataset path unconditionally. Expected data for `dblp-only` (DBLP has no topics); the reader is
  the defect.
  - Fix, owner spark-engineer, the smallest change in `modules/spark` `Inputs.scala`: read the j09
    manifest; a dataset listed with records 0 becomes an empty DataFrame with its schema
    (`spark.createDataFrame(emptyRDD[Row], schema)`) instead of a path read; a dataset with records > 0
    whose path is missing stays an error naming the path. A unit test with a manifest that lists `topics`
    with records 0 and no `topics` directory. A read-only check that nothing after load assumes non-empty
    `topics` or `work-topic-links` (CanonicalBuilder `Rejects.split` on topicId; SemanticSummaries and
    SemanticUnits joins on topics). Whether `SparkVersions.Metric` must change.
  - Then code-reviewer, the human's commit, package, plan `p14-ap7-analytics-on-8`, deploy, run 6
    (`ap7-tier-small-6`).

## K21 review and commit (2026-11-24, the human's decision)
- spark-engineer's change (`agent-report-spark-engineer-k21.md`): `Inputs.exportRecordCounts` and
  `emptyFrame`, `load` decided by the manifest, the fixture manifest with a `datasets` list, and the new
  `K21EmptyDatasetSpec` (5 tests). `sbt check` passed (sparkAnalytics 517 passed; marker updated after 9
  passing test tasks). `SparkVersions.Metric` unchanged.
- code-reviewer: **APPROVE**, four MINOR findings, all spark-engineer's (`review-report-k21.md`).
- **The human's decision:** "K21 findings 1-4 go to the gate." Committed and pushed as
  `3c833877596c4cb3c477d7e016e2e65807a91563`. `package.sh` PASS (tag `3c833877596c`). Plan
  `p14-ap7-analytics-on-8` approved (row 9 in `human-approvals.md`).
- Run 6 (`ap7-tier-small-6`) is a full new run at the new commit, **with `--upload-only` first** (the
  human's choice), so the new Spark jar's upload has its own record before the pipeline starts. The records
  set aside before it: `deploy-record.json` (plan 7), `pipeline-record.json` (run 5) and
  `upload-record.json` (tag `a57926ac2127`, from run 4).

## Run 6 cancelled by the Spark step timeout (2026-11-24, open: K22)
- Run `ap7-tier-small-6` (commit `3c833877596c`, plan `p14-ap7-analytics-on-8`, cluster
  `j-07482151A3V1VIUL16XD`): j01 to j09 and entity resolution COMPLETED (05:28 to 05:44Z). The spark step
  ran from 05:44:34Z and was CANCELLED at 06:44:43Z. The execution was FAILED at 06:44:34Z with
  PipelineStageFailed. That is the per-stage timeout of 3600 s (`infra/terraform/modules/workflow/variables.tf:19`,
  `main.tf:36`).
- No exception. The spark-submit client log shows the YARN application RUNNING for 60 minutes. The driver
  and container logs were not read, so it is not yet known where the time went, or whether K21's load
  passed. Managed scaling added one TASK node during the run.
- Run 6 is recorded as FAILED (timeout), not retried; its outputs are kept.
- **K22 (open, for the human):** why Spark on tier-small takes more than 60 minutes on 3 to 4 m5.xlarge
  nodes. Possible causes include a slow stage, skew, a hang, or a timeout bound that is too low for this
  job; none is diagnosed yet. Proposed: a read-only read of the YARN driver and container logs under the
  cluster's log prefix, then route to spark-engineer (code) or infra-engineer (the timeout bound).

## K22 diagnosed and decided, K23 the cost bound (2026-11-24, the human)
- The human terminated `j-07482151A3V1VIUL16XD` after `pipeline exit=4` (TERMINATING confirmed).
- **Diagnosis, by the human, from a read-only read of the Spark driver log** (`containers/.../container_..._000001/stderr.gz`):
  - **K21 confirmed live:** the input load passed.
  - Spark ran about 50 minutes of real jobs: canonical 3 min, coauthor graph 2, metrics 1, components 18,
    communities 5, bridges 1.
  - It then ran `KCoreJob.coreness` from 06:35Z at about 1 round per minute. Each round does two
    `Iterative.cp` checkpoints (7 s plus 30 to 45 s) on 1000 shuffle partitions.
  - The code comment (`KCoreJob.scala:47-49`) says about 1000 rounds on real data, so about 16 h. No
    timeout fixes that.
  - No separate log read was made by an agent.
- **K22 (decided).** The human's order:
  1. KCoreJob: compute coreness per window with the O(m) bucket algorithm (Batagelj-Zaversnik) on the driver
     over collected edges, with an explicit configured edge-count guard that refuses and names it, and the same
     output schema. The existing KCore tests pass unchanged, with the same coreness values. "If a
     driver-side step breaks a spec or CLAUDE.md rule, say so and propose the alternative."
     - The orchestrator's routing note: CLAUDE.md's architecture invariant reads "Spark never collects the
       full graph, or all-pairs paths, on the driver". `KCoreJob.scala:21-22` says "The driver never holds
       the graph". spark-engineer is asked to rule on this, and to implement a rule-compliant alternative
       if the driver collection breaks the rule. The human then chooses at commit time.
  2. Set `spark.sql.shuffle.partitions` for the dblp-only spark stage to a value that fits about 4
     executors (for example 64), in configuration rather than code, if that does not change outputs or the
     run-ID rules; say if it does. The existing CLI flag `--shuffle-partitions` (`Pipeline.scala:634`, "a
     Spark setting, not a core key") is passed from `scripts/emr/stage-args/dblp-only/spark.json`, which
     is infra-engineer's file.
  3. Give the spark stage its own `timeout_seconds` (for example 5400), inside the 7200 s pipeline bound.
     This is infra-engineer's Terraform.
  - Also say whether `SparkVersions.Metric` changes. Then code-reviewer, the human's commit in the morning,
    package, plan `p14-ap7-analytics-on-9`, and run 7.
- **K23 (cost bound).** "I'm raising the Phase 14 bound from $5 to $7 (still well inside the $25 total)."
- Evidence note (code-reviewer, K22 round 2, finding 8): the measured peeling count on the phase-06 local
  tier-main runs is 438 rounds (`docs/agent-runs/phase-06/r4-results/r4-run-manifest.json`, `job8.rounds`).
  The "about 1000 rounds" is an old code comment. Run 6 ran about 9 rounds before the cancel. Either way, the
  conclusion holds: at about 1 round per minute, peeling would not fit any stage timeout.

## K22 fixed and reviewed (2026-11-24, overnight)
- spark-engineer ruled that the human's driver-side Batagelj-Zaversnik breaks CLAUDE.md's "Spark never
  collects the full graph ... on the driver". code-reviewer agrees. spark-engineer implemented the distributed
  h-index iteration instead (Lü et al. 2016). It gives the same coreness values by construction, with one
  checkpoint per round. **The human chooses at commit time.**
- infra-engineer:
  - `--shuffle-partitions 64` in the dblp-only `spark.json`; Spark output content and the Spark run-ID rule are
    unchanged, but the pipeline run ID changes because the stage-argument files are hashed;
  - `timeout_seconds = 5400` on SparkStage;
  - the infra README.
- `SparkVersions` is unchanged. The manifest's `methods.kcore.method` text records the method and what
  `job8.rounds` counts.
- Review rounds:
  - round 1 REQUEST_CHANGES (`review-report-k22.md`);
  - round 2 APPROVE (`review-report-k22-r2.md`), with new MINOR finding 8 (an unsupported "1000 rounds,
    16 hours" doc claim), routed to spark-engineer overnight.
- Carried to the gate:
  - finding 5b, `experiments/manifests/exp-b-burst.json:5` (experiment-engineer);
  - a configured round cap (not chosen).
- For the human: finding 4, whether 5400 s is enough.

## K24 and K25 decided (2026-11-24, morning, the human)
- **K22 method accepted.** "Decision 1: I accept the distributed h-index iteration for K22."
- **K24 (finding 4, the spark stage budget).** "Decision 2: option B, with more margin. Have infra-engineer
  set the spark stage timeout_seconds to 9000 (not 5400 or 7200): run 6 spent ~50 min in Spark before k-core,
  and the four later jobs look like ~55 min on EMR, so 7200 leaves k-core only ~15 min. Update the
  infra/terraform/README.md text to match. I'll run run 7 with --timeout-seconds 10800 (Hadoop + ER took
  ~16 min in run 6)."
  - Arithmetic: 16 min Hadoop and ER plus 150 min Spark cap is 166 min, under the 180 min wait.
  - Routed to infra-engineer: `variables.tf:51` 5400 to 9000, and README:424-425. No `terraform init`.
    `infra/terraform/**` is not a checked path, so no new `sbt check` is needed.
- **K25 (cost bound).** "Cost: a worst-case 3 h run is about $3, so I'm raising the Phase 14 bound from $7
  to $9 (still well inside the $25 total); record it."
- The human deleted `/tmp/claude-1001/run6-driver.log` ("my reviewer copy").

## Run 7 started (2026-11-24, the human's report)
- Commit `2f899a8e90c2`, plan `p14-ap7-analytics-on-9` (approval row 10, preflight
  `agent-report-deploy-engineer-s3-preflight-9.md`). "deploy exit=0, upload exit=0." Execution
  `pipeline-2f899a8e90c2-20261124T163400Z` RUNNING at 16:34Z, run label `ap7-tier-small-7`, wait 10800 s
  with `--poll-seconds 60 --stop-on-timeout`.
- Read-only monitoring routed to experiment-engineer (snapshots; the per-round k-core lines are in the driver's
  `stdout.gz`). Terminate commands are sent only after the human reports `pipeline exit=` (K20).
- Snapshot 1 at 16:35:02Z: J01 running; cluster `j-01516653US0PWGNTJM53` created 16:19:25Z, 3 nodes, no TASK node.
- **The human, about 16:40Z:** "I'm away until 3 PM. Leave run 7 alone; the cluster's 30-min idle
  auto-termination will shut it down after the pipeline ends. When I'm back I'll send the pipeline exit= line,
  and you can check whether the cluster is already terminated before giving me any terminate command."
  The orchestrator stopped its snapshot timer; no further monitoring until the human returns. Then: a read-only
  check of the cluster state before any terminate command.
- Worst-case bound (estimate): wait ends 19:34Z (10800 s from 16:34Z); the Spark step's own limit is 9000 s; the
  cluster then idles out 30 min after its last step, by about 20:05Z. That is about 3.8 h from creation at $0.72
  to $0.96 per hour, about $2.7 to $3.6, plus NAT.

## Run 7 SUCCEEDED (2026-11-24, the human's report)
- "Run 7 SUCCEEDED: pipeline-2f899a8e90c2-20261124T163400Z, PIPELINE-RECORD finalState=SUCCEEDED, RESULT:
  PASS, pipeline exit=0. Spark graph runs written: 1. Cluster: [already terminated / I terminated it]."
  The cluster sentence came as an unfilled template, so the cluster state is checked read-only before anything
  else.
- **K22 and K24 confirmed live**: the Spark stage completed inside its 9000 s limit. The measured round count
  comes from deploy-engineer's read.
- The human's next order: (1) read-only, for the deployment report: the run ID from `runIdsFound`, the per-job
  Spark timings, the k-core round count from the driver's `stdout.gz`, `job8.rounds` in the run manifest, and
  run 7's cluster hours for the cost log; (2) the analytics-off, runtime-on plan (plan 10) command with the
  expected counts, then the deploy and loader steps.
- Routed in parallel: deploy-engineer (item 1, plus whether the loader and K1 inputs exist) and infra-engineer
  (item 2, a read-only analysis of the Terraform and README: expected counts and command forms; no terraform
  command run).
- Results (`agent-report-deploy-engineer-run7-result.md`): graph run
  `sc-run-v1-eab9ab34e0ad26ebb7e4437d3afe1013702754daccef11ecfd292505ebd5f9e8`; Spark step 20 m 10 s; k-core
  136 s, 17 round lines (rounds 2 to 18, last 0 changed), `job8.rounds` = 18, consistent with the manifest's
  method text; `all invariants hold: true`. The cluster ended by USER_REQUEST at 17:21:16Z, 12 minutes after the
  last step, so it was terminated by hand rather than by the idle timeout (to confirm with the human).
- **Open (K26, input paths):** the graph run has `load-manifest.json` at its root, no `export/` prefix, and no
  `semantic-units/*.jsonl` (Parquet under `semantic-summaries/` instead). The loader `--manifest` path, the K1
  units path and the worker IAM prefix `graph/run=*/export/` (infra-engineer's reading) therefore do not match
  what was written. Routed read-only to spark-engineer (owner of the export) before any loader or embedding
  command goes to the human. Plan 10 itself does not depend on it.
- **K26 diagnosed (spark-engineer, `agent-report-spark-engineer-k26-paths.md`), stops for the human.** The run-7
  layout is what the committed `Main` produces; nothing failed. The Phase 7 export (`ExportsMain`, job 12: it
  writes `export/neptune`, `export/evidence`, `export/semantic-units/*.jsonl` and a schema-2 `load-manifest.json`
  at the run root) is not a stage in the state machine, the stage-argument files, `run-bounded-pipeline.sh`, or
  the infra README AP7 sequence. The loader accepts only a schema-2 manifest, so neither the load nor the K1
  embedding can run on run 7 as it stands. Also: `infra/terraform/README.md:598` names
  `export/load-manifest.json`, but the code writes the manifest at the run root. No storage or rag change is
  needed. Owners: infra-engineer (stage, stage args, script, README); spark-engineer only for the `Main`-flag
  alternative.
- infra-engineer's plan-10 analysis (`agent-report-infra-engineer-plan10-analysis.md`): expected 28 to add, 0 to
  change, 2 to destroy (range 28/0/1 to 28/0/3); 4 IAM creates (Neptune bulk-load role and policy, inline
  neptune-db policies on the api and loader roles); the only stateful create is the new Neptune cluster.

## K26 decided: option 1, an exports stage (2026-11-24, the human)
- The human: "Yes, I terminated run 7's cluster by hand (USER_REQUEST at 17:21Z), right after pipeline exit=0."
  So run 7's cluster was terminated by hand after the pipeline exit (the K20 order was kept).
- The human: "K26: option 1. Have infra-engineer add an `exports` stage after `spark` (ExportsMain), with
  stage-arg files for each profile, the variables.tf stage, and the infra/terraform/README.md loader-path fix;
  and check the loader role's S3 read on the export paths. Before writing it, tell me how the exports stage gets
  the --run root: the Spark graph run ID is computed inside Main, not known when the stage files are written.
  Say whether it needs --er, whether dblp-only passes --shuffle-partitions 64 to it too, and what timeout_seconds
  it gets. Then code-reviewer, my commit, package, plan 11, run 8 with the same flags as run 7
  (--timeout-seconds 10800 --poll-seconds 60 --stop-on-timeout). No new cost bound needed ($9 holds)."
- Step 1 is read-only design questions, with no file change. Routed in parallel:
  - infra-engineer: how a stage gets a value that exists only at run time, the stage timeout, and the loader
    role's S3 read;
  - spark-engineer: the ExportsMain arguments, `--er`, shuffle partitions, how the run ID is derived, and the
    expected runtime.
  The design goes to the human before infra-engineer writes anything.
- Guard note: an orchestrator `cat >> decisions.md` heredoc carrying this entry was blocked under X1, because
  heredoc bodies are read as commands and "($9 holds)" puts `$9` at the start of a segment. This is a documented
  false block; I did not retry it, and the entry was written with the Edit tool.
- Answers received (`agent-report-spark-engineer-k26-exports-args.md`, `agent-report-infra-engineer-k26-exports-design.md`):
  - `--run` is required and is ExportsMain's only way to locate the run. The graph run ID is a hash computed
    inside Spark. No placeholder carries it, and Step Functions cannot pass a step's output to the next state. A
    run can be matched exactly through `run-manifest.json` `inputs.j09Dir` and `inputs.erDir`, which contain
    this execution's `RUN_SEG`.
  - `--er` is optional, because the run manifest records `erDir`.
  - dblp-only passes `--shuffle-partitions 64`, mirroring spark.json; enriched passes none.
  - Timeout: 1800 s, explicit. Estimated runtime is 5 to 15 min.
  - Loader role IAM already covers the run-root manifest and `export/**`; worker IAM covers `export/`.
    `LoadService` takes the manifest's parent as the run root, so the README:598 fix is the run-root path. The
    same wrong path is also at run-bounded-pipeline.sh:521, :523 and :469.
  - Expected plan 11 (from the plan-9 state, plan 10 not applied): 2 to add, 1 to change, 1 to destroy; no IAM.
- Open for the human: Option A (spark-engineer adds run discovery to ExportsMain, with a test; then infra files)
  or Option B (an infra-only wrapper script resolves the run, then spark-submits). Orchestrator recommends A.

## K27: run discovery in ExportsMain (option A), decided 2026-11-24 by the human
- The human: "K26: option A. spark-engineer adds run discovery to ExportsMain (--out, --j09, --er pick the single
  run=* whose run-manifest inputs match both paths; refuse on zero or several matches, naming them; --run stays an
  explicit override), with a test; then infra-engineer writes exports.json for both profiles, the ExportsStage in
  variables.tf with timeout_seconds 1800, and the README and run-bounded-pipeline.sh path fixes you listed; then
  code-reviewer and sbt check, then my commit block. Run 8 will use --timeout-seconds 12600 so every stage limit
  is covered. Noted: check export-report.json notExported and export.mentions.* after run 8, and a failed export
  needs a new --run-label rather than a retry on the same graph run."
- Order:
  1. spark-engineer, `modules/spark/**` only, with `sbt check`;
  2. infra-engineer, `scripts/**` and `infra/terraform/**`, using the option names spark-engineer reports;
  3. code-reviewer on both;
  4. the human's commit, `package.sh`, plan 11 and run 8 (`--timeout-seconds 12600 --poll-seconds 60
     --stop-on-timeout`).
- Step 1 done (`agent-report-spark-engineer-k27-run-discovery.md`):
  - New `RunDiscovery.scala`; `ExportsMain` calls it. New `K27RunDiscoverySpec` (10 tests). README updated.
  - `sbt check` passed by the agent's report (14:16 local time, exit 0).
  - Final invocation: `ExportsMain <jar> --out <prefix> --j09 <uri> --er <uri> [--shuffle-partitions 64]`, with the
    same strings as the spark stage and no `--run`.
  - A run folder with no readable manifest is skipped and counted.
  - `--run` together with `--out` or `--j09` is refused.
  - Disclosed: one `python3` heredoc edit, which breaks the Write/Edit rule; the agent's stuck wait loops, which
    I stopped; and an orchestrator M1 block on my own `stat` of the marker, not retried.
- Step 2 routed to infra-engineer.
- Step 2 done (`agent-report-infra-engineer-k27-exports-stage.md`): the two `exports.json` files, the
  `ExportsStage` stage (1800 s), and the script and README fixes. I checked that check.sh gate 4 is consistent.
- Step 3, code-reviewer (`review-report-k27.md`): **APPROVE** with four MINOR findings.
  - 1 (spark-engineer): under discovery, the raw `--er` is passed through as the override, not the normalised
    value.
  - 2 (infra-engineer): the README's "stage limits sum to about 11700 s" is wrong; the limits sum to 46800 s,
    because 900 was a measured time, not a limit.
  - 3 (infra-engineer): the README step table has no exports row, and the shuffle-partitions text is wrong.
  - 4 (spark-engineer): the tests do not cover the ExportsMain entry path, the EMRFS marker files, or a manifest
    missing `erDir`.
- **Orchestrator correction**: finding 2 repeats my own claim to the human ("stage limits add up to 11700 s"). The
  human chose `--timeout-seconds 12600` "so every stage limit is covered" on that basis. Disclosed to the human:
  12600 s covers the expected run and the Spark and exports limits, not all twelve limits.
- Repair round before the commit (orchestrator's discretion; the reviewer says none blocks): findings 1 and 4 to
  spark-engineer, with `sbt check`; findings 2 and 3 to infra-engineer.
- Repairs done (`agent-report-spark-engineer-k27-repair.md`, `agent-report-infra-engineer-k27-repair.md`):
  - Under discovery the `--er` override is now None.
  - `ExportsMain.target` was added; the spec has 14 tests.
  - `sbt check` passed by the agent's report (15:03 local, exit 0).
  - The README gives the limits sum as 46800 s and adds the exports table row.
  - infra-engineer tried a Python edit script, against its order. The guard blocked it under X1, and it was not
    retried.
- Re-review (`review-report-k27-rereview.md`): **APPROVE**, with findings 1 to 4 closed and no new finding.
- Next: the human's commit of the ten paths, `package.sh`, plan 11 (`p14-ap7-analytics-on-11`, analytics on and
  runtime off; expected 2 to add, 1 to change, 1 to destroy), then run 8 (`ap7-tier-small-8`).
- Done:
  - commit `89712b4`, pushed;
  - package exit=0;
  - plan 11 approved (`human-approvals.md` row 11);
  - preflight 10 PASS (`agent-report-deploy-engineer-s3-preflight-10.md`).
  Run 8 was handed to the human. The cost log notes that run 8's worst case slightly exceeds the $9 bound (about
  $9.1 to $9.9); this was disclosed.

## K28: deadline extended (2026-11-24, the human)
- The human: "FYI: the instructor extended the deadline to Mon Nov 30, 8:00 PM CST. Nothing changes for tonight:
  I'm running run 8 now with the preflight-10 block. After Phase 14, plan for Phase 15 at the two approved scales
  without the cuts we planned for a Wednesday deadline, still within the $25 total, and aim to be
  submission-ready by Saturday Nov 28, with a fresh-clone build check in Phase 17."
- Phase 14 is unchanged: K3 still holds (toggles off at the end, nothing kept on for Phase 15). This decision goes
  into final-report.md and the human-gate notes as an input for planning Phase 15.
- The orchestrator's attempt to save this as a persistent session memory, under `~/.claude/projects/.../memory/`,
  was blocked by the guard (W3, a write outside the repository). It was not retried. This file is the record.

## Run 8 SUCCEEDED (2026-11-24, the human's report)
- The human: "Run 8 SUCCEEDED: pipeline-89712b4e3e39-20261124T233146Z, RESULT: PASS, pipeline exit=0.
  runIdsFound: sc-run-v1-9177977c448d5776ba4654f6dbf41e95b8244a404756de1bf298397a5de56f92
  runIdsWithoutPhase6Manifest: [] (no phase6 WARNING). Cluster j-00709103MF0AHK3SW79T terminated by me right after
  pipeline exit=0. Next: have deploy-engineer run the read-only after-run checks (discovered-run line, schema-2
  load-manifest.json at the run root, export-report.json notExported and export.mentions.*,
  collaboration-community.jsonl, cluster hours and cost). If those pass, give me the plan 10 command (analytics off,
  runtime on) with expected counts, then the deploy, loader and embedding steps."
- Routed in parallel, both read-only:
  - deploy-engineer: the after-run checks and the deployment report update;
  - infra-engineer: a refresh of the plan 10 analysis at HEAD `89712b4`. It covers run 8's graph run, the
    run-root manifest, and the K1 units path under `export/semantic-units/`.
  Plan 10 goes to the human only if the after-run checks pass.
- After-run checks: **all 7 PASS** (`agent-report-deploy-engineer-run8-result.md`). K26 and K27 are confirmed live:
  - exports discovered the right run and wrote 1043 files in 3 m 16 s; all invariants hold;
  - the schema-2 manifest is at the run root, with the phase-6 backup beside it;
  - `collaboration-community.jsonl` has 500 lines;
  - author mentions: 250,678 exported;
  - `notExported` (in the load manifest): Topic and HAS_TOPIC (no rows, dblp-only), and SUPPORTED_BY (needs
    TextChunk).
- Read-only answers that shape the runtime steps:
  - `/readyz` returns 503 GRAPH_UNAVAILABLE until a DatasetSnapshot vertex is loaded, so the plan-10 deploy will
    exit 5 (DEPLOYED-SMOKE-FAILED). That is expected and is not a rollback reason
    (`agent-report-service-engineer-readyz.md`).
  - `load-chunks` is optional: it adds Neptune provenance and is not needed for retrieval or the smoke test
    (`agent-report-storage-engineer-load-chunks.md`). storage-engineer's claim that the worker has no EmbedMain is
    wrong; the orchestrator checked runtime_compute/variables.tf:135-142.
  - Plan 10 refreshed: 28 to add, 0 to change, 2 to destroy (`agent-report-infra-engineer-plan10-refresh.md`).
- Disclosure: a deploy-engineer command printed the logs bucket name, which contains the account number, in its own
  tool output (a masking `sed` missed `s3n://`). It is not in any repository file or record.

## Plan 10 approved; preflight 11 PASS (2026-11-25)
- The approval is recorded in human-approvals.md row 12. The orchestrator's check matched: the sha256, the record,
  and the counts 28/0/0/2. The human skipped step 5 (`load-chunks`).
- Preflight 11 (`agent-report-deploy-engineer-s3-preflight-11.md`): PASS on all six items. Both secrets exist with
  an AWSCURRENT version, checked with `describe-secret` only and no value read; the content is unverified by design.
- **Second account-number exposure.** deploy-engineer printed unmasked ECR repository names, and a CDK bootstrap
  repository's name contains the account number. This went against an explicit `--query`-only order, and the agent
  then repeated the number in its report text. The archive copy is redacted to `<account-id>`. Disclosed to the
  human. For later deploy-engineer work orders: AWS listings only through `--query` projections that return counts or
  fixed fields, never names.

## K29: Neptune bulk load failed; Neptune SG egress fix (2026-11-25, the human)
- Numbering: the human labelled this K28, but K28 is the deadline extension, so it is recorded as K29.
- Human's report: loader `load` ran. The S3 and DynamoDB stages LOADED. `load#neptune#vertices` FAILED with
  "StartLoaderJob failed: Unable to execute HTTP request: Read timed out", and no load ID was returned.
- Human's read-only diagnosis: the Neptune security group has no egress rules, so Neptune cannot reach S3 for the
  bulk loader. The S3 gateway endpoint exists on the Neptune subnets' route table, the bulk-load role is ACTIVE on
  the cluster, and Neptune CPU is flat at about 14%, so no load job is running.
- Decision: infra-engineer adds one `aws_vpc_security_group_egress_rule` on the Neptune SG, tcp 443 to the S3
  gateway endpoint's prefix list only. Then code-reviewer (security), the human's commit, package, a runtime-on
  plan, preflight and deploy. storage-engineer answers read-only whether the rerun is `load` or `load --reload`.
- Fallback: if the fix can't be deployed within about 1.5 h, the runtime goes off with a toggles-off plan.
- Orchestrator correction to the human's expected counts: plan.sh and deploy.sh derive image_tag from HEAD
  (plan.sh:119, deploy.sh:170-174). A new commit therefore gives a new tag, so the plan will also replace the ECS
  task definitions and update the services, not only "1 to add". infra-engineer is asked for the exact expected counts.
- K29 results:
  - infra-engineer added `aws_vpc_security_group_egress_rule.neptune_to_s3`, tcp 443 to the S3 gateway endpoint's
    prefix list. One file changed, 13 insertions. fmt and validate pass.
  - code-reviewer: APPROVE, no findings. The data route table holds the endpoint, the objects are SSE-S3 (no KMS),
    there are no NACLs, and the rule works in all toggle states.
  - Expected plan: 5 to add, 2 to change, 4 to destroy (4 task-definition replacements, 2 service updates, 1 rule).
  - storage-engineer: the rerun must be `load --manifest M --stores neptune --reload`, because a plain `load`
    refuses the FAILED stage. The edge wait limit is 3600 s by default; raise it with the container env
    SCHOLARCHAIN_NEPTUNE_LOAD_TIMEOUT_SECONDS=10800 in the run-task override.
- K29 committed by the human as cd85ede, then packaged.
- The orchestrator's earlier K29 entry was appended with a quoted heredoc, which passed. A later heredoc whose body had
  backticks was blocked (X1, the known heredoc false block). It was not retried; the Edit tool is used instead.

## K30: plan 12 not approved; Cloud Map perpetual diff (2026-11-25 about 01:40Z, the human)
- Plan 12 (sha fb752217...): 6 to add, 3 to change, 5 to destroy, against the expected 5/2/4. The extras were
  `module.runtime_compute[0].aws_service_discovery_service.this["api"]` must be replaced
  (`+ health_check_custom_config {} # forces replacement`, the provider's perpetual diff on the deprecated custom
  health check) and `aws_apigatewayv2_integration.ingress` updated in place as a knock-on. AWS refuses to delete a
  Cloud Map service with a registered instance (the running api task), so the apply would likely fail halfway. The
  human did not approve plan 12.
- Orchestrator note: infra-engineer's K29 prediction (5/2/4) missed this read-diff, because it predicted from the
  code without a plan, and nothing in the code shows the diff.
- Decision: infra-engineer adds `lifecycle { ignore_changes = [health_check_custom_config] }` to
  `aws_service_discovery_service.this` (runtime_compute/main.tf:143-159) with a one-line why comment, and nothing
  else. Then code-reviewer, the human's commit, package, and plan 13, expected 5/2/4 (the egress rule, 4 task
  definitions, 2 services; no Cloud Map or API Gateway change). Then preflight and deploy.
- Time limit: if plan 13 isn't ready to deploy by about 22:00 local (04:00Z), the human gets the toggles-off plan
  and the work finishes tomorrow. Time at the decision: 19:44 local.
- K30 results: infra-engineer added the lifecycle block (5 insertions, one file; fmt and validate pass). code-reviewer:
  APPROVE, no findings. Plan 13 is expected at 5/2/4, with no change to the Cloud Map service or the API Gateway
  integration.
- Plan 13 (p14-k30-runtime-on-13, sha c171a770...7d93, 5/2/4) was approved by the human. Preflight 12 PASS, with the
  orchestrator closing the agent's stat, date and docker items. The human then deployed it.

## K31: Neptune bulk load out of memory (2026-11-25, the human)
- K29 works: the load now starts, and Neptune CPU rose to 98%.
- `load#neptune#vertices#attempt2` FAILED with LOAD_CANCELLED_DUE_TO_ERRORS / OUT_OF_MEMORY_ERROR on
  Researcher-00000.csv. The instance is db.t4g.medium and the loader parallelism was MEDIUM (the default,
  scholarchain-defaults.conf:40).
- The human is retrying with the same command, plus the container env SCHOLARCHAIN_NEPTUNE_LOADER_PARALLELISM=LOW
  (scholarchain.conf:41). That is attempt3, with `--stores neptune --reload` and timeout 10800.
- Decision: if LOW also runs out of memory, the orchestrator prepares the smallest change that loads the data for
  tomorrow (for example a temporary larger Neptune instance class). Tonight the runtime then goes off with a
  toggles-off plan.
- Orchestrator: infra-engineer is asked read-only now (no edits) for the options and their costs, so the change is
  ready if LOW fails. The Neptune module's `instance_class` (modules/neptune/variables.tf:52, default
  db.t4g.medium) is not exposed in envs/course. `neptune_capacity_mode` (provisioned or serverless) is.
- infra-engineer's read-only answer (`agent-report-infra-engineer-k31-neptune-sizing.md`) recommends option 2a for
  tomorrow, if LOW fails: expose `neptune_instance_class` (allowlist db.t4g.medium, db.r6g.large; default
  db.t4g.medium), pass it to the module, and add an allowlisted `plan.sh --neptune-instance-class` flag recorded in the
  signed plan record. db.r6g.large is orderable for 1.4.8.1 (count 2). The price, about $0.29/h, is unverified.
  Serverless (2b) needs more variables and scales too slowly for a bulk load. Nothing is edited until the human
  decides.
- Toggles-off prediction (from the code): NAT, EIP and the app default route, the Neptune module and runtime_compute
  are destroyed. The base stateful resources are kept. No final snapshot is taken, and deletion protection is off.
- **Attempt3 (parallelism LOW) also FAILED:** LOAD_CANCELLED_DUE_TO_ERRORS / OUT_OF_MEMORY_ERROR on
  Researcher-00000.csv, after only 92,976 records (about 1 min of load).
- **Evidence (the human's read-only checks):**
  - Researcher-00000.csv: 60 MB, 146,692 rows, longest row 643 characters, 56 properties per row. There are no long
    rows, so it is not a data-shape problem.
  - Neptune FreeableMemory on db.t4g.medium:
    - about 600 MB at idle before the load;
    - about 160 MB during attempt2;
    - about 240 MB after attempt2, never recovered.
  - attempt3 therefore started nearly out of memory. Conclusion: the instance is too small for the bulk loader.
- **Decision (the human): stop tonight.** The runtime goes off with the toggles-off plan p14-toggles-off-14.
- **Tomorrow:**
  1. infra-engineer implements K31 option 2a: `neptune_instance_class` with an allowlist of db.t4g.medium and
     db.r6g.large, wired to the module, plus a `plan.sh` flag that is recorded in the signed plan record.
  2. code-reviewer reviews it.
  3. A runtime-on plan with db.r6g.large, then deploy.
  4. A fresh Neptune load (the new cluster is empty).
- **Orchestrator correction to the load command.** The RunLedger is in DynamoDB (base) and survives the toggles-off.
  Its latest `load#neptune#vertices` attempt is FAILED, so a plain `load --stores s3,dynamodb,neptune` will refuse
  vertices. With `--reload` on all stores, it also redoes the S3 and DynamoDB stages: about 888k conditional
  EntityLinkCache puts, which cost writes and time. The right form is `--stores neptune --reload`.
- Open question sent to storage-engineer (read-only): attempt3 FAILED *with* a load ID. `reloadBlock` asks Neptune
  for that job's status before allowing a reload, and on a fresh cluster the ID is unknown. Does a status error
  block the reload (fail closed)?
- **Answer: yes, it blocks** (`agent-report-storage-engineer-k31-reload-fresh-cluster.md`). The code is
  NeptuneLoading.scala:137-155. Any GetLoaderJobStatus error becomes a refusal, and `--confirm-no-neptune-job` covers
  only a RUNNING attempt with no load ID.
- Proposed fix, for the human to decide (K32 candidate): in modules/storage, let `--confirm-no-neptune-job` also lift the
  "status cannot be read" case. Queued or InProgress still blocks. It needs three tests, `sbt check` and code-reviewer.
  It ships in the same commit as the K31 Terraform change. Tomorrow's command would then be
  `load --manifest M --stores neptune --reload --confirm-no-neptune-job`.

## K32: reload past an unknown load ID, narrowed (2026-11-25, the human)
- **Approved, with one narrowing.** `--confirm-no-neptune-job` may lift the reload block ONLY when Neptune answers
  that the load ID is unknown (load not found). It must not lift it on any other status-call error.
- **Still refused, even with the flag:** timeouts, network errors, auth errors, and Queued or InProgress. A live
  cluster could be hiding a running job.
- **Tests:** the three storage-engineer listed, plus one more: the confirm flag with a timeout still refuses.
- **Order:** the same commit as K31, tomorrow, in this order: infra-engineer (K31), storage-engineer (K32), `sbt check`,
  code-reviewer, the human's commit, package, runtime-on plan with db.r6g.large, preflight, deploy, loader, health
  smoke, embedding, full smoke, deployment report, toggles off.
- **No edits tonight.** The tree must stay clean for the toggles-off plan and deploy.
- **The error to match, from the AWS docs** (fetched by the orchestrator):
  - Neptune data API GetLoaderJobStatus lists `BulkLoadIdNotFoundException` with HTTP 404 for a bulk-load ID that
    cannot be found (https://docs.aws.amazon.com/neptune/latest/data-api/API_GetLoaderJobStatus.html, "Errors").
  - The same page family says Neptune keeps only the most recent 1,024 bulk load jobs. An ID that is not found on a
    live cluster is therefore one that is long finished, or one from another cluster, and both are safe.
  - storage-engineer must match the SDK's exception type for that error code, not the message text, and cite the SDK
    class it uses.

## Overnight 2026-11-25 (the human's five-item order; no AWS calls by agents, no commits)
- **Toggles off:** the human's deploy of plan 14 finished PASS, 31 destroyed, 02:31:05 to 02:42:28Z. Nothing is left
  on.
- **Item 1, K31 and K32:**
  - K31 (infra-engineer): `neptune_instance_class` with an allowlist of db.t4g.medium and db.r6g.large, an allowlisted
    `plan.sh --neptune-instance-class` flag recorded in the signed plan, and the README with the verified price.
  - K32 (storage-engineer): with `--confirm-no-neptune-job`, the reload block lifts only on
    `BulkLoadIdNotFoundException`, matched by SDK type from neptunedata 2.59.0. Timeouts, IO, access denied,
    throttling, other errors, and Queued or InProgress still refuse, with the flag too. 8 tests, then a 9th (case 6,
    fake mode).
  - First review: REQUEST_CHANGES with 1 major and 3 minor findings (the storage README contradicted K32; cleanup.sh
    didn't carry the class; the fakes threw MalformedItem; a misnamed test).
  - One repair round: storage-engineer fixed findings 1, 3 and 4. infra-engineer fixed finding 2: cleanup.sh reads the
    writer's class from state, read-only.
  - Re-review: APPROVE. One new minor finding is carried to the gate: cleanup.sh does not carry the serverless
    capacity mode. Serverless is not the chosen mode, and the behaviour predates K31.
  - `sbt check` passed twice, as observed by the orchestrator: 21:48 and 22:27 local on 2026-11-24, each with 9
    passing test tasks and the marker updated.
  - Process notes:
    - Claude Code reaped background shells under low memory, which killed two sbt runs.
    - Two concurrent sbt runs slowed each other, and the orchestrator's own run hit its 590 s limit.
    - A full check takes about 17 minutes. Run one at a time, with XDG_RUNTIME_DIR=/tmp/claude-1001.
    - The orchestrator named the test marker in a status command, and the guard blocked it (M1). Not retried; the
      orchestrator's mistake.
    - Two heredoc appends and one jq query were blocked by X1, the known false blocks. Not retried; the Edit and Read
      tools were used instead.
- **Item 2:** runbook-2026-11-25.md, a checked list from the commit to the gate. Expected plan: 31 to add, 0 to change,
  0 to destroy, with the writer at db.r6g.large. The loader override is `--stores neptune --reload
  --confirm-no-neptune-job` with a 10800 s timeout.
- **Item 3:** Neptune prices from the AWS Price List bulk file (us-east-1, publicationDate 2026-09-11), in
  cost-log.md. db.r6g.large is $0.3287 per hour, db.t4g.medium $0.0930, and serverless $0.1608 per NCU-hour.
- **Item 4:** phase-15-plan-draft.md, with open decisions D1 to D4:
  - D1: there is no 10k slice in the repository;
  - D2: enrichment coverage (A4) with the dblp-only profile;
  - D3: fixed EMR sizes for A6 need a plan.sh flag and new manifests;
  - D4: run IDs for the two A6 runs.
  The draft estimates Phase 15 at about $7.8 typical and about $15 worst case. The 38 WindowExec warnings are left as
  they are (agent-report-spark-engineer-window-audit.md).
- **Item 5:** the deployment report is updated (agent-report-deploy-engineer-runtime-window-1.md), including the NAT
  correction to 30.2 h. reports/deployments/ is in .git/info/exclude, so it goes in with the phase commit.

## K33: the fresh cluster reports an unknown load ID as HTTP 400, not 404 (2026-11-25, the human)

- Context: K31 and K32 committed as 0c8921f. Plan p14-k31-runtime-on-15 (31/0/0, writer db.r6g.large, sha
  9475b72c…8341) approved and deployed by the human (approval 15; preflight 14 PASS). The runtime is billing (the
  human's figure: about $0.45 per hour).
- Observed by the human: loader attempt 4 (`--stores neptune --reload --confirm-no-neptune-job`) was REFUSED and no
  job started. GetLoaderJobStatus for attempt 3's load ID on the new cluster answered "The load with id = <id> does not
  exist (Service: Neptunedata, Status Code: 400)", not the 404 BulkLoadIdNotFoundException that K32 maps. The K32 tests
  used constructed exceptions and fakes only; code-reviewer had listed this as an assumption ("no test unmarshals a real
  HTTP 404"). The refusal failed closed, as designed.
- Decision (the human's words, summarized): in NeptuneAdapters.status map to GraphLoadNotFound on
  BulkLoadIdNotFoundException, OR on a NeptunedataException with status 400 AND error code InvalidParameterException
  or BadRequestException AND a message containing exactly "The load with id = <this loadId> does not exist". The
  narrow message match is approved and must include this load ID. The "GetLoaderJobStatus failed" refusal text gains
  the exception class and error code. Tests: the 400 lifts with the flag; another load ID or other text refuses; the
  400 without the flag refuses. Then sbt check, code-reviewer and the commit block.
- The human's next steps: package, runtime-on plan with `--neptune-instance-class db.r6g.large` (expected: only task
  definition and service changes for the new image tag, no Neptune or network change), preflight, deploy, step 5 again.
- Routed to storage-engineer (modules/storage/**).
- Result: implemented (agent-report-storage-engineer-k33-unknown-load-400.md); sbt check passed 12:34:59 local (9
  passing test tasks, storage 427); code-reviewer APPROVE with 3 MINOR doc/diagnostic findings, deferred to the gate
  list (review-report-k33.md). Next plan name p14-k33-runtime-on-16; the evening toggles-off plan becomes
  p14-toggles-off-17.
- K33 committed as bc78a8f; plan 16 (4/2/4) approved (approval 16), preflight 15 PASS, deployed by the human, and
  the Neptune load then ran (the human proceeded to the full smoke, step 8).

## K34: full smoke checks 3 and 4 fail; curl SigV4 canonical URI (2026-11-25, the human)

- Observed by the human: full smoke checks 1, 2, 5, 6 PASS; 3 and 4 FAIL. POST /v1/query was accepted (202, job
  queued). Every poll GET /v1/jobs/sc-job%3Av1%3A.../result got 403 {"message":"Forbidden"} from API Gateway in about
  1 ms (36 in the apigw access log), none reached the api. Check 5's replay of the same POST got 200 with a 10100-byte
  body, so the query likely completed.
- Cause (the human's diagnosis): smoke-test.sh signs with `curl --aws-sigv4`; the local curl 7.81.0 does not
  double-encode the canonical URI as SigV4 requires for non-S3 services (execute-api), so a path with %3A fails the
  signature. Paths without reserved characters pass.
- Decision: fix only scripts/smoke-test.sh: sign --aws requests correctly for paths with reserved characters (a
  small SigV4 signer with openssl, no new dependency), covered by AWS's published SigV4 test vectors or an
  equivalent self-check. Credentials stay in memory only. No change to the app, IAM or the route. No redeploy: the
  script runs from the human's shell. Then the commit block; the human reruns step 8 against the live runtime.
- Routed to infra-engineer (scripts/**). The work order gives the get-vanilla and signing-key vectors as the
  orchestrator's unverified recollection and asks for a botocore cross-check if botocore is importable locally.
- Result: implemented (agent-report-infra-engineer-k34-sigv4-signer.md). `--self-test` observed by the orchestrator:
  6 PASS (RFC 4231 HMAC, get-vanilla, iam signing key, 3 canonical-URI cases), botocore cross-check SKIP (not
  importable). code-reviewer APPROVE with 5 MINOR findings, deferred (review-report-k34.md). The untracked botocore
  helper is recommended for deletion, not commit. The first live `--aws` run (step 8) is the acceptance test for
  the POST + content-type + session-token path.
- K34 committed as 066ef74 (the human). Step 8, the Phase 14 smoke gate, as reported by the human: --self-test
  exit 0; full smoke exit 0, checks 1 to 6 PASS, check 3 answerStatus=VERIFIED, check 4 evidence 200. Step 9 routed
  to deploy-engineer; the toggles-off plan is named p14-toggles-off-17.

## Close (2026-11-25 about 23:30Z)
- Toggles-off p14-toggles-off-17 (approval 17) applied by the human 23:05:52 to 23:16:17Z, PASS, deploy exit 0;
  verified read-only (agent-report-deploy-engineer-toggles-off-17-verify.md). Nothing is left on (K3).
- Cost estimate at the close: about $9.5 to $10.5 against the $9 bound (cost-log.md, runtime window 2).
- final-report.md written; the deployment report copied here. archive-evidence.sh is the human's (it refuses in an
  agent session). Stopped at the human gate.
