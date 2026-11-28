# Phase 15 — human approvals (plans and deploys)

## W1-P1. Plan p15-w1-analytics-on (2026-11-26)
- The human (verbatim): "Plan 1 done: plan exit=0, 6 to add / 0 change / 0 destroy, no replacements, no IAM changes,
  emr_core_nodes=2. sha256=748782864c2e62eed0088b881e7ff1c6183a8e103e111b4630340a573371e390. Second reviewer checked the
  saved plan: the 6 creates are the EMR cluster, scaling policy and security configuration, NAT, EIP and egress route;
  2 x m5.xlarge core, m5.xlarge primary, idle timeout 1800 s; scaling limits all 2 (min = max). I approve this sha256."
- Orchestrator check (read-only, 2026-11-26): `sha256sum` of the plan file matches the record and the approval; record
  commit ce133547e453b5350a17b857a99e521f59c02918, image_tag ce133547e453, trees clean, analytics on, runtime off,
  emr_core_nodes=2, created 16:19:42Z; action lines are exactly the 6 creates above; plan text: release emr-7.14.0,
  idle_timeout 1800, core 2 x m5.xlarge, primary 1 x m5.xlarge, scaling min 2 / max 2 / max core 2 / max on-demand 2
  (Instances). Step 1 records present: package-record (commit HEAD, tag ce133547e453, tree clean), upload-record, clock
  offset (local and STS Date agree to the second).
- Not yet reported by the human: the tier-tiny sha256 read-back from step 1.
- Preflight: agent-report-deploy-engineer-w1-preflight-1.md, all 6 checks PASS (nothing live; vCPU quota 16, plan
  needs 12). The orchestrator cleared the deploy.
- Deploy result (the human): deploy exit=4 at aws_emr_managed_scaling_policy: EMR PutManagedScalingPolicy 400
  ValidationException "The specified max capacity must be greater than min capacity". The cluster came up WAITING,
  MASTER 1 + CORE 2 m5.xlarge, no TASK group, no policy, idle timeout 1800 s; NAT, EIP and route created. No rollback
  hint run. Repair W1-K1 routed (decisions.md).

## W2-T. Plan p15-w2-toggles-off (2026-11-28)
- The human (verbatim): "Name p15-w2-toggles-off, sha256 d887224b0709b8ce5e1079da4308f41143be9b623e58e9174195ea83eb79b412,
  record /tmp/claude-1001/phase-15-w2-plans/p15-w2-toggles-off.record. terraform plan exit 2, tree clean, account
  matches. My check of the plan JSON: 31 delete, 0 create/update/replace, 163 no-op. Deletes: neptune[0] 9 (cluster,
  writer, parameter groups, subnet group, IAM roles/policies), network 3 (NAT, EIP, app_egress route),
  runtime_compute[0] 19 (api + worker services, API GW default route, …). No S3, DynamoDB, SQS or ECR deletes."
- The human asked first whether the demonstration video needs the live runtime (answered in decisions.md W2-T).
- Orchestrator check: `sha256sum` of the .tfplan matches the record and the human's value; record commit
  60cd923344d34b43970a589ba991d8bcc4400810 (HEAD), image_tag 60cd923344d3, trees clean, analytics false, runtime
  false, region us-east-1, account_matches_bootstrap=yes, "0 to add, 0 to change, 31 to destroy", created 03:43:47Z.
  Plan text, counted with a python3 -I script (a shell regex was blocked by K1, `.*`): 31 action lines, all
  "destroyed": module.neptune 9, module.network 3, module.runtime_compute 19. Among S3, DynamoDB, SQS, ECR, S3 Vectors,
  KMS, Secrets Manager, log groups and EMR, only module.runtime_compute[0].aws_cloudwatch_log_group.apigw is destroyed.
  Its F-api lines were captured before (exp-f-api-task-stop-extra/03-apigw-access-log.json, SHA256SUMS 03:42Z).
- Preflight routed to deploy-engineer (read-only, no HTTP calls to the API), run while the human decides on recording.
- Preflight: agent-report-deploy-engineer-w2-preflight-toggles-off.md, PASS (6 of 6). Neptune available, no deletion
  protection, skip_final_snapshot = true and no snapshot exists, so the graph data is not kept (rebuilt from the S3
  exports if needed); api 1/1, worker-service 0/0, queue empty, no active EMR cluster; no blocking drift. The record
  expires for deploy.sh after 12 h (about 15:43Z). The orchestrator cleared the deploy, to run after any live
  recording.
- Before the deploy (orchestrator, 04:33Z): HEAD 60cd923, tree clean, the .tfplan sha256 unchanged. Block C was
  recorded first (decisions.md W2-D).
- Deploy result (the human, verbatim): "Toggles-off deploy: exit 0, RESULT PASS (p15-w2-toggles-off, 60cd923). No ECS
  service or API left in the state, so the smoke was skipped as expected. Before deploying I backed up the runtime-on
  record to $R/deploy-record-p15-w2-runtime-on.json, since deploy.sh overwrites $R/deploy-record.json. Please use that
  copy in collections." Window 2's runtime is off. Post-deploy check (deploy-engineer) and the rest of the F-api
  collection (experiment-engineer) routed, both read-only, neither runs sbt.
- Post-deploy check: agent-report-deploy-engineer-w2-post-toggles-off.md, PASS 5/5. Apply 04:34:44Z-04:45:04Z, "0
  added, 0 changed, 31 destroyed"; Neptune, ECS cluster and services, the HTTP API, VPC link, Cloud Map namespace, NAT,
  EIP, egress route and the apigw log group are gone; S3 (8 buckets), DynamoDB (5 tables), SQS (4 queues, all empty),
  ECR (3), S3 Vectors (1 bucket, 5 indexes), both secrets, the app log groups and the dashboard are kept. Nothing bills
  by the hour (2 Gateway endpoints only, free). Notes: no customer-managed KMS key (AWS-managed defaults by design; gate
  question); the runtime-on backup record shows DEPLOYED-SMOKE-FAILED, not recorded in W2-P3 (the human confirms).
  Window 2 closed.

## W2-P2. Plan p15-w2-b4-on (2026-11-27)
- The human: B-2core running (j01 RUNNING). "B-4core plan ... sha256=3574d552762511b4870b5f534fb4ad675f343bd839b2cb84798aba0b54de3243
  ... Plan: 1 to add, 0 to change, 1 to destroy: only module.emr[0].aws_emr_cluster.this replaced, replace path
  os_release_label; new cluster core 4 ... no scaling policy; no IAM or stateful changes ... Please route the
  preflight now; I won't deploy it until exp-b2 exits and you send "collection done"."
- Orchestrator check: plan-file sha256 matches; record commit 69d41a6 (HEAD), image_tag 69d41a627267, trees clean,
  analytics on, runtime off, emr_core_nodes=4, created 15:11:35Z; the only action is the cluster replacement
  (os_release_label forces replacement; core instance_count 2 -> 4).
- B-2core preflight: agent-report-deploy-engineer-w2-preflight-b2.md PASS; the human deployed and started exp-b2.
- B-4core preflight routed (read-only, no file writes).
- Preflight: agent-report-deploy-engineer-w2-preflight-b4.md, PASS (deployable after exp-b2 exits and the collection is
  done; destroy-then-create, peak 20 vCPU of 24; deadline about 03:11Z 2026-11-28). Sent to the human as its own message
  with the verbatim warning.

## W2-B2. Experiment B-2core result (2026-11-27, the human)
- exp-b2 exit=0, run folder run-20261127T151033Z-69d41a627267; pipeline-record finalState SUCCEEDED, profile dblp-only,
  slice tier-small, commit 69d41a6272678060617ff7b56dc90823460e9497, runIdsFound
  ["sc-run-v1-de7347186012a2636e641d1f8ad57211d41b26210a37de93d7f32fc1d1f64af3"], runIdsWithoutPhase6Manifest [].
- EMR timeline (the human, CST converted to UTC): j01 about 15:11Z, ER done 15:28:51Z, Spark 15:29:55Z-16:02:41Z
  (about 33 min), exports 16:03:54Z-16:08:30Z; CORE 2/2 throughout.
- Read-only collection routed to experiment-engineer at 16:11Z (output
  /tmp/claude-1001/phase-15-w2-results/exp-b-scale-2core-extra/), with two indicative extras on B-2core's export: the
  researcher-profile sha256 against run 8 and the T keys, and the A/B paper overlap. The binding pre-E check and overlap
  measurement stay on B-4core's export.
- Collection: agent-report-experiment-engineer-exp-b2-collection.md, COMPLETE. "collection done" sent with the go for
  p15-w2-b4-on.

## W2-P3. Plan p15-w2-runtime-on (2026-11-27)
- The human: "Runtime-on plan made. PLAN-CHECKSUM sha256=0b6f982bb203b8d179c91d6523a716e64a40568ff341ef4e13c87e628854579a
  ... RESULT: PASS, exit 2. Plan: 28 to add, 0 to change, 2 to destroy: destroys only module.emr[0].aws_emr_cluster.this
  and aws_emr_security_configuration.this; creates Neptune (cluster, 1 writer db.r6g.large, ...), ECS cluster with 2
  services and 4 task definitions, ... Please route the preflight and send the PASS with the deploy command (with image
  push, no --no-push) and the B-4core load command (--skip-entity-links)."
- Orchestrator check: plan-file sha256 matches the record; record commit 69d41a6, image_tag 69d41a627267, trees clean,
  analytics off, runtime on, neptune_instance_class=db.r6g.large, emr_core_nodes=default, account match yes, created
  17:18:39Z; exactly 2 destroy lines (EMR cluster, security configuration), no replace or update lines; writer
  instance_class "db.r6g.large".
- Preflight routed (read-only, no file writes; compares the 28 creates and IAM content with W1-P3's plan).
- Preflight: agent-report-deploy-engineer-w2-preflight-runtime-on.md, PASS (28 creates and IAM documents identical to
  W1-P3; tag 69d41a627267 not yet in ECR, pushed by deploy.sh; deadline 2026-11-28T05:18:39Z). Sent to the human as its
  own message with the verbatim warning, the deploy command and the B-4core loader block.
- The human: deploy done (apply 28 added, 2 destroyed, ended about 17:39:43Z). Loader (task b240014d..., exit 0):
  manifest ok 1043 files; s3#evidence LOADED conflicts 0 skipped 1024 written 0; dynamodb#artifacts LOADED written
  1044; dynamodb#entity-links SKIPPED-BY-FLAG; vertices LOADED totalRecords 8,306,611; edges LOADED 19,796,466;
  verification 12/12 equal, 200/200 edges, 0 failures (18:50:53Z); health-only smoke PASS (healthz 200, readyz 200,
  invalid-json 400), health exit 0. Neptune stage about 62 min (17:48:37Z-18:50:53Z). The human asks for a cost recheck
  and confirmation of E-2rep (cost-log.md "Window 2 tracking after the B-4core load").
- Orchestrator read-only check before the embeds: researcher-profile-v1 holds 0 vectors; paper-abstract-v1 holds 2000,
  all A's runId.
- The human: researcher-profile embed exit 0 (4000 embedded and written, 0 rejected, notReached 0, tokens 1,544,946);
  count 4000, one runId (B), forGraphRun 4000. paper-abstract embed exit 3: units 4000, embedded 3000, written 3000,
  rejected 391, failedUnits 0, notReached 609, stopReason "unit cap reached: maxUnits=3000", tokens 559,242; count total
  5000, runIds A and B, forGraphRun 3000.
- Orchestrator confirmation (EmbeddingQueue.scala:117-125, 199-205): a key that exists with other text or another model
  is rejected "key reused with different text", never overwritten; units that are not sent do not count toward
  maxUnits; the cap alone gives exit 0, so the rejects make the run not-ok and the worker exits 3 (runbook: 3 =
  rejects). Expected for the 391 A-overlap keys, which the B overlap rule anticipated ("at most 1,000 after rejects").
  Accounting holds: 3000 + 391 + 609 = 4000. Carried to E and the report: those 391 paper-abstract vectors keep A's
  runId and A's rendered text (tier-tiny context); B has 3000 paper vectors of its own. Reject reasons to be read from
  the rejected-vectors report in the runtime collection.

## W2-B4. Deploy p15-w2-b4-on and experiment B-4core (2026-11-27, the human)
- The human: deploy exit=0, RESULT PASS; describe-cluster WAITING, CORE requested 4 running 4, MASTER 1/1,
  get-managed-scaling-policy empty. exp-b4 started (STEP 5/6, estimate 1.12, ceiling 3).
- Pre-E check corrected by the human (decisions.md "Pre-E check correction").
- The human: exp-b4 exit=0, run folder run-20261127T162519Z-69d41a627267; finalState SUCCEEDED, dblp-only, tier-small,
  commit 69d41a6, runIdsFound ["sc-run-v1-2966a78ff0e066035784d40f8b3e44fee6825eb6fa2c44d050e835fe1f4998fe"],
  runIdsWithoutPhase6Manifest []. Timeline (UTC): j01 16:25:51Z, Spark 16:41:57Z-16:55:59Z (14 min 02 s vs 32 min 46 s
  on 2 core), exports 16:56:02Z-16:59:14Z; j01 start to exports end 33 min 23 s vs 57 min 18 s. The human asks for the
  Spark/YARN evidence (spill, executor memory, GC) behind the 2.3x speed-up, reported as a hypothesis (single run).
- Read-only collection routed to experiment-engineer at 17:03Z (output
  /tmp/claude-1001/phase-15-w2-results/exp-b-scale-4core-extra/): items 01-09 and 12-14 as B-2core; 10 binding pre-E
  check (entityId set vs run 8, 8 T targets); 11 binding overlap; 15 B-2core/B-4core determinism; 16 Spark/YARN
  evidence. No more EMR runs in window 2, so W2-1's repo-write hold has ended.
- Runtime-on plan command sent (db.r6g.large); deploy waits for "collection done".
- Collection: agent-report-experiment-engineer-exp-b4-collection.md, COMPLETE. Pre-E check PASS (entityId sets equal to
  run 8, 4000/4000, 0/0 differences; 8/8 T targets once each, window "all"). B overlap PASS (391 <= 1000; 2609 new in
  the first 3000). B-2core and B-4core units identical with runId dropped. Spark hypothesis H1: 1 executor (4 slots) on
  2 core vs 3 executors (12 slots) on 4 core. "collection done" sent.

## W2-P1. Plan p15-w2-b2-on (2026-11-27)
- The human: package exit 0 (tag 69d41a627267, tree clean), upload exit 0, tier-small sha256 4f923f3a...5f128 matches;
  "Plan 1 done (B-2core). PLAN-CHECKSUM sha256=b04da0aefcc5ba22ef0b916aafa71c21ab27ff89f77091f8a893b757f3f93c39 ...
  Plan: 5 to add, 0 to change, 0 to destroy ... no aws_emr_managed_scaling_policy ... Please route the preflight". Also:
  the runtime-on plan for D/E/F must use db.r6g.large (this record shows db.t4g.medium, fine with runtime off).
- Orchestrator check: plan-file sha256 matches; record commit 69d41a6 (HEAD), image_tag 69d41a627267, trees clean,
  analytics on, runtime off, emr_core_nodes=2, created 15:00:11Z; exactly the 5 creates; core 2 x m5.xlarge, primary
  1 x m5.xlarge, idle 1800, emr-7.14.0; package record commit HEAD, tag 69d41a627267, clean.
- Preflight routed (read-only, no file writes).

## W1-T2. Toggles-off p15-w1-toggles-off — window 1 closed (2026-11-26)
- Plan sha256 c1cf4e96041970caede6ac4533d40fea7e39a95f6b70fe99d2409f3bd81bf5ef (31 destroys; approved by the human;
  orchestrator check; preflight PASS, agent-report-deploy-engineer-w1-preflight-toggles-off.md).
- The human: deploy exit=0, RESULT: PASS. Second reviewer at 19:58Z: 0 Neptune clusters/instances, 0 NAT, 0 EIP, 0 EC2,
  0 ECS clusters, 0 active EMR. HEAD fbe11ac, tree clean. Window 1 closed.

## W1-R. Window 1 runtime steps (2026-11-26, the human)
- Deploy p15-w1-runtime-on as expected (exit 5 before the load). First loader call (s3,dynamodb,neptune): s3#evidence
  LOADED (conflicts 0, skipped 1024, written 0); dynamodb#artifacts LOADED (written 1042); dynamodb#entity-links
  FAILED: EntityLinkCache holds Phase 14's ER run sc-run:v1:a50890b4..., A's is sc-run:v1:53576823...; refused
  (assignments 59841); task exit 1, Neptune not loaded.
- Orchestrator answer (LoadService.scala:244-253, 995-1063; no EntityLinkCache reader in rag, services, smoke,
  load-tests or manifests): rerun with --stores neptune; no effect on queries, smoke, D, E or the demo; for B the same
  two calls (s3,dynamodb with the expected entity-links refusal, then neptune); the cache stays on Phase 14's ER run
  (changing it is a destructive human data action, not needed).
- Second loader call (--stores neptune): exit 0; vertices LOADED 2,010,057 records, edges LOADED 3,920,243, verify
  LOADED (12/12 counts, 200/200 edges, 0 failures); health exit 0 (readyz 200).
- A embed: units 4000 lines; embedded 2000, written 2000, rejected 0, failedUnits 0, notReached 2000,
  unitCapOnly=true, stopReason "unit cap reached: maxUnits=2000", voyageCalls 16, tokens 366705, exit 0. Vectors:
  paper-abstract-v1 total 2000, one runId (A's), forGraphRun 2000.
- Smoke "Who has Masaki Adachi collaborated with on Bayesian optimization?": 6/6 PASS, VERIFIED ($R/smoke-p15-w1).
  A retrieval check: vector 3/3 HTTP 200 (p50 8.37 s), fused 3/3 (p50 23.84 s), 0 errors, 0 provider signals.
- The human's notes: paper-abstract units have no abstract field in dblp-only (title + metadata); the file has exactly
  4000 lines (cap?) — routed read-only to spark-engineer. One health smoke-record went to
  /tmp/claude-1001/phase-14-records (SCHOLARCHAIN_RECORDS_DIR); from now on every smoke gets --out-dir under $R.
- Read-only runtime collection (audit records, vector counts, RunLedger rows) routed to experiment-engineer.
- Carried: storage-engineer read-only check that s3#evidence skipped=1024 written=0 is content-addressed reuse.

## W1-A. Experiment A result (2026-11-26, the human)
- exp-a exit=0, RESULT: PASS, run folder run-20261126T175609Z-fbe11ac9839e; pipeline-record finalState SUCCEEDED,
  profile dblp-only, slice tier-tiny, commit fbe11ac9839e, runIdsFound
  ["sc-run-v1-29e274d2eb2fff0819f3f893ec64890abbe818a19e7a1aebe18c0ec63f63837e"], runIdsWithoutPhase6Manifest []; all 11
  EMR steps COMPLETED (spark about 15 min); fixed-size evidence no policy, CORE 2/2, MASTER 1/1; paper-abstract.jsonl
  4.7 MB. Local image Id matches the package record (sha256:7f7053dc...).
- Vector-count fix (the human, confirmed by the orchestrator): path run IDs use dashes (sc-run-v1-<hex>), vector
  metadata uses colons (sc-run:v1:<hex>); Configuration.scala:471-489 maps one to the other. The step-6 count compares
  against the colon form (runbook updated).
- Read-only collection routed to experiment-engineer (output /tmp/claude-1001/phase-15-results/exp-a-baseline-extra/).

## W1-P3. Plan p15-w1-runtime-on (2026-11-26)
- The human (verbatim): "Plan p15-w1-runtime-on: plan exit=0, 28 to add / 0 change / 2 to destroy
  sha256=d79d0a459aecd3af7aed386c45c5ac37938be21e4d83af2a387dca2795c5471b ... I approve this sha256. ... I won't
  deploy it until A reports exp-a exit=0 and your read-only collection is done. Experiment A is running (check
  exit=0)."
- Orchestrator check: plan-file sha256 matches; record commit fbe11ac9, image_tag fbe11ac9839e, trees clean, analytics
  off, runtime on, neptune db.r6g.large, created 17:58:44Z; destroys exactly the EMR cluster and security
  configuration; 28 creates = module.neptune 9 (incl. IAM role + 3 role policies) and module.runtime_compute 19; writer
  instance_class db.r6g.large.
- Preflight routed (read-only, no file writes; also compares the IAM creates with Phase 14's runtime-on plans).

## W1-P2. Plan p15-w1-analytics-on-2 (2026-11-26)
- The human: W1-K1 commit 403cf38e549becaf3a114d37c49c4d1ffbb9aef3; pin commit
  fbe11ac9839ee1d4b550376fa1e38c8ee6eb3539 (pin exit 0; validator PASS 9, 18.50 USD); pushed; status clean; EMR
  TERMINATED before the commit. Re-package exit 0 (tag fbe11ac9839e, tree clean), upload exit 0, tier-tiny sha256
  a37c46b7...8739 (matches).
- The human (verbatim): "Plan p15-w1-analytics-on-2: plan exit=0, 1 to add / 0 change / 0 destroy, emr_core_nodes=2
  sha256=6ab50e060e5c6ca3420f2b9d073fa2fbfafce845d3d2c82801dd60fbf59f42df ... I approve this sha256."
- Orchestrator check: plan-file sha256 matches; record commit fbe11ac9, image_tag fbe11ac9839e, trees clean,
  analytics on, runtime off, emr_core_nodes=2, created 17:41:18Z; the only action line is the cluster create; no
  managed-scaling policy; core 2 x m5.xlarge, primary 1 x m5.xlarge, idle 1800, emr-7.14.0. HEAD fbe11ac9, status clean.
- Preflight routed (read-only, no file writes; rule W1-P).
- Carried to the window-2 prep set (the human's second reviewer): on the real CLI, get-managed-scaling-policy on a
  no-policy cluster prints 0 bytes; add an empty-output case to experiments/tests/test-fixed-size.sh (the runner's
  check passes on it per the human's test). This differs from deploy-engineer's toggles-off-1 report
  ("ManagedScalingPolicy is null"), which was a --query projection, not the raw output.

## W1-T1. Plan p15-w1-toggles-off-1 (2026-11-26)
- The human (verbatim): "Toggles-off plan p15-w1-toggles-off-1: plan exit=0,
  sha256=24be44dea8b6b9099d239414dd82be411024209e01cf315279fcc85725464d1a. The second reviewer checked the saved plan: 5
  deletes only (EMR cluster, EMR security configuration, NAT, EIP, app egress route), 0 add, 0 change. I approve this
  sha256. Please route the preflight."
- Orchestrator check: plan-file sha256 matches; record commit ce13354, trees clean, analytics and runtime false, created
  16:32:22Z; exactly those 5 destroy lines.
- Preflight: agent-report-deploy-engineer-w1-preflight-toggles-off-1.md, all 5 checks PASS (cluster WAITING, CORE 2/2,
  no policy, no steps, not termination-protected, plan not tainted). The orchestrator cleared the deploy.
