# Phase 14 — human approvals (AP3)

One row per approved plan. The orchestrator recomputes each sha256 from the plan file and reads the
counts from the plan record; it never reads the raw plan text beyond counting lines.

| # | Plan record | Toggles (analytics / runtime) | EMR primary | Commit | Add / change / destroy | Replacements | sha256 (recomputed, matches) | Account check | Region | Cost bound | Approved (UTC) |
|---|---|---|---|---|---|---|---|---|---|---|---|
| 1 | `p14-base` | off / off | m5.large (unused) | `b29c6efdc866` | 160 / 0 / 0 | 0 | `675f7bb5281f5d512e9f53b746c3ffa2be9ccfad265bb6aa8e9149955f3b4207` | yes | us-east-1 | $3 (phase) | 2026-11-23, after the plan's `created_utc` 19:55:07Z |
| 2 | `p14-ap7-analytics-on` | on / off | m5.xlarge (J1) | `459e82147ada` (K6) | 6 / 0 / 0 | 0 | `8dee78e3cfc0a8e0fa056f233fcdbfb2bc052c6d704c40d6911767dfdc5c0b08` | yes | us-east-1 | $3 (phase) | 2026-11-23, after the plan's `created_utc` 20:27:14Z |
| 3 | `p14-ap7-analytics-on-2` | on / off | m5.xlarge (K9: primary and core) | `1e3952088fba` (K9) | 2 / 0 / 0 | 0 | `9c87df1d5b4287f1eee9966d3dc2d9e20132834053608357507bd5943f99db6d` | yes | us-east-1 | $3 (phase) | 2026-11-23, after the plan's `created_utc` 20:41:27Z |
| 4 | `p14-ap7-analytics-on-3` | on / off | m5.xlarge (K9) | `5bce77e7b5b5` (K11) | 2 / 0 / 0 | 0 | `2ebf02ed6c7cf7badca2039a871104216c062af655a6baa5e4c743306bb2d6d8` | yes | us-east-1 | $3 (phase) | 2026-11-23, after the plan's `created_utc` 20:51:07Z |
| 5 | `p14-ap7-analytics-on-4` | on / off | m5.xlarge (K9) | `eb0d885dd941` (K14, K15) | 4 / 0 / 1 | 1 (scaling policy of the terminated cluster) | `11f066e4077295b3a6aabb34984229b82a7a8c6eb86b950974703a077b179c1f` | yes | us-east-1 | $3 (phase) | 2026-11-23, after the plan's `created_utc` 21:44:26Z |
| 6 | `p14-ap7-analytics-on-5` | on / off | m5.xlarge (K9) | `aedb1ea00cd2` (K17) | 2 / 0 / 1 | 1 (scaling policy of the idled-out cluster) | `ea41cfd1caae7f08d642bc03c03ad7c63f66b07f78aaf3fb7e5416e77fadee6c` | yes | us-east-1 | $3 (phase) | 2026-11-24, after the plan's `created_utc` 00:56:48Z |
| 7 | `p14-ap7-analytics-on-6` | on / off | m5.xlarge (K9) | `a57926ac2127` (K18) | 2 / 0 / 1 | 1 (scaling policy of the cluster terminated after run 3) | `df005915afdf5a3cf000b4af6b72db97d3a6588e7881437600d81e4734c8ba37` | yes | us-east-1 | $5 (phase, K19) | 2026-11-24, after the plan's `created_utc` 02:15:11Z |
| 8 | `p14-ap7-analytics-on-7` | on / off | m5.xlarge (K9) | `a57926ac2127` (unchanged, K20) | 2 / 0 / 1 | 1 (scaling policy of the cluster terminated during run 4) | `bf2e69fd5e9c9d3e747b4de91efafc7010fa9b48fcdab5e3c24fbf2cc7fad278` | yes | us-east-1 | $5 (phase, K19) | 2026-11-24, after the plan's `created_utc` 02:39:39Z |
| 9 | `p14-ap7-analytics-on-8` | on / off | m5.xlarge (K9) | `3c833877596c` (K21) | 2 / 0 / 1 | 1 (scaling policy of the cluster terminated after run 5) | `2c790342ce43ca9c94504077c698e870fa90957ee98e9c91ea41fa478ac2a234` | yes | us-east-1 | $5 (phase, K19) | 2026-11-24, after the plan's `created_utc` 05:14:43Z |
| 10 | `p14-ap7-analytics-on-9` | on / off | m5.xlarge (K9) | `2f899a8e90c2` (K22, K24) | 2 / 1 / 1 | 1 (scaling policy of the cluster terminated after run 6) | `57e580f4a45f2492032d00d024d399992f73c7b4ac3dabfdd6f3881b0eb430c7` | yes | us-east-1 | $9 (phase, K25) | 2026-11-24, after the plan's `created_utc` 16:12:15Z |

## Notes per approval
1. **p14-base.** The human's words: "Account check yes, Region us-east-1, cost bound $3, no destroy or
   stateful replacement. I approve p14-base with sha256 675f7bb5…4207." Record: `tree_infra_scripts`
   and `tree_all` clean, image tag `b29c6efdc866`. Plan text: 0 lines "must be replaced", 0 lines "will
   be destroyed". Counts equal the Phase 13 gate's toggles-off plans (p13-off, p13-off-r1: 160/0/0).
   Applied with `deploy.sh --no-push` (two-step deploy, step one).
2. **p14-ap7-analytics-on.** The human's words: "6 to add, 0 to change, 0 to destroy; high-cost: EMR
   cluster, NAT gateway, Elastic IP only; EMR primary m5.xlarge; tree clean; account check yes, Region
   us-east-1, cost bound $3, no destroy or stateful replacement. I approve p14-ap7-analytics-on with
   sha256 8dee78e3…0b08." Made after K8 (the first run failed on a missing `s3vectors` read permission;
   its outputs were overwritten by the rerun). Record: commit `459e821` (HEAD), trees clean,
   `analytics_enabled=true`, `runtime_enabled=false`, `emr_primary_instance_type=m5.xlarge`. Plan text:
   0 "must be replaced", 0 "will be destroyed"; the six created resources are
   `module.emr[0].aws_emr_cluster.this`, `module.emr[0].aws_emr_managed_scaling_policy.this`,
   `module.emr[0].aws_emr_security_configuration.this`, `module.network.aws_eip.nat[0]`,
   `module.network.aws_nat_gateway.this[0]`, `module.network.aws_route.app_egress[0]`. No IAM change.
   No gate-signed counterpart: Phase 13 signed toggles off (160) and both on (194); this is the AP7 split
   (K2). Package record at the same commit: tag `459e82147ada`, tree clean. Applied with
   `deploy.sh --no-push` (runtime off). **The apply failed part-way** (K9: EMR rejects m5.large): 4 of
   6 created (security configuration, EIP, NAT gateway, route), no cluster, no scaling policy.
3. **p14-ap7-analytics-on-2.** The human's words: "2 to add, 0 to change, 0 to destroy; high-cost: the
   EMR cluster only; EMR primary m5.xlarge; tree clean; account check yes, Region us-east-1, cost bound
   $3, no destroy or stateful replacement. I approve p14-ap7-analytics-on-2 with sha256
   9c87df1d…db6d." Made from the partial state after the K9 commit `1e3952088fbadb4dde68f9c21bf2e7660bb82bca`
   (pushed; tree clean). Record: commit = HEAD, trees clean, analytics true, runtime false, primary
   m5.xlarge. Plan text: 0 "must be replaced", 0 "will be destroyed"; created:
   `module.emr[0].aws_emr_cluster.this` and `module.emr[0].aws_emr_managed_scaling_policy.this`; the two
   `instance_type` values are both `m5.xlarge`. Package record re-made at HEAD: tag `1e3952088fba`, clean,
   `RESULT: PASS`. Preflight done by the orchestrator, not deploy-engineer, at the human's request to run
   the deploy and AP7 steps 3 to 5 back to back (see orchestrator-notes); deploy-engineer verifies after
   the apply. **The apply failed** (K10: the cluster went TERMINATED_WITH_ERRORS, the EMR service role
   was denied EC2 actions for a missing request tag; no instances launched).
4. **p14-ap7-analytics-on-3.** The human's words: "2 to add, 0 to change, 0 to destroy; no replacement,
   destroy, stateful or IAM change; high-cost: the EMR cluster only (refresh saw the failed cluster
   deleted, and the plan creates a new one); EMR primary m5.xlarge; tree clean; account check yes, Region
   us-east-1, cost bound $3. I approve p14-ap7-analytics-on-3 with sha256 2ebf02ed…d6d8." Made after
   the K11 commit `5bce77e7b5b5e0b8f5c6f0d9a7e7a321c7215095` (pushed, tree clean). Orchestrator check:
   sha256 recomputed equal; record at HEAD, trees clean, analytics true, runtime false, primary
   m5.xlarge; created 20:51:07Z, checked 20:51:44Z; plan file (14:51:05 local) not newer than the record
   (14:51:07). Plan text: 0 "must be replaced", 0 "will be destroyed"; created
   `module.emr[0].aws_emr_cluster.this` and `module.emr[0].aws_emr_managed_scaling_policy.this`; both
   instance types m5.xlarge; the tag `for-use-with-amazon-emr-managed-policies = "true"` appears twice
   (`tags` and `tags_all`). The K11 "explained replacement" was not needed: the refresh dropped the
   terminated cluster. Package record re-made at HEAD: tag `5bce77e7b5b5`, clean. Preflight by the
   orchestrator, as for row 3 (disclosed deviation). Applied PASS; the cluster came up, but the run
   `ap7-tier-small-1` FAILED (K12: no TCP 9443 egress), and the human terminated the cluster (K13).
5. **p14-ap7-analytics-on-4.** The human's words: "4 to add, 0 to change, 1 to destroy. The one
   replacement is module.emr[0].aws_emr_managed_scaling_policy.this, which is attached to the terminated
   cluster; the adds are the new cluster, its scaling policy and the two 9443 egress rules. No stateful
   resource touched, no IAM change; high-cost: the EMR cluster only; EMR primary m5.xlarge; tree clean;
   account check yes, Region us-east-1, cost bound $3. ... I approve p14-ap7-analytics-on-4 with sha256
   11f066e4…c1f." Made after K16 (the first run of this plan failed on a missing read permission) at the
   K14/K15 commit `eb0d885dd941999e7633cedb0c586a835b4d380d` (pushed, clean). Orchestrator check: sha256
   recomputed equal; record at HEAD, trees clean, analytics true, runtime false, primary m5.xlarge; created
   21:44:26Z, checked 21:46:01Z; plan file (15:44:25 local) not newer than the record (15:44:26). Plan text:
   `module.emr[0].aws_emr_cluster.this` created; `module.emr[0].aws_emr_managed_scaling_policy.this` must be
   replaced (the one destroy: the policy of the terminated cluster `j-075061527YC3SAC0YT6J`, no data,
   explained by K13); `module.network.aws_vpc_security_group_egress_rule.emr_master_to_service` and
   `emr_core_to_service` created (both `from_port = 9443`). Both instance types m5.xlarge; K11 tag present.
   No "will be destroyed" line other than the replacement. Package record at HEAD: tag `eb0d885dd941`,
   clean. Preflight by the orchestrator (disclosed deviation, as rows 3 and 4).
6. **p14-ap7-analytics-on-5.** The human's words: "K17 committed and pushed. package.sh: RESULT: PASS,
   exit=0. Plan p14-ap7-analytics-on-5: Plan: 2 to add, 0 to change, 1 to destroy. replacements:
   module.emr[0].aws_emr_managed_scaling_policy.this (old cluster idled out, K13 pattern); destroyed: none;
   stateful touched: none; IAM: none; high-cost: module.emr[0].aws_emr_cluster.this deleted outside
   Terraform, will be created; PLAN-CHECKSUM sha256=ea41cfd1…ee6c; tree clean, account matches, RESULT: PASS.
   I approve this plan." Made at the K17 commit `aedb1ea00cd2bd118118cb8211c524f8ba2e92fe` (pushed, clean).
   The cluster `j-0040799MIPST95NE4F5` idled out at 22:43:44Z (auto-termination, 1800 s), so the cluster is
   recreated and its scaling policy replaced; no data. Preflight by deploy-engineer, as the human asked
   (`agent-report-deploy-engineer-s3-preflight-5.md`).
7. **p14-ap7-analytics-on-6.** The human's words: "K18 committed and pushed. package.sh: RESULT: PASS,
   tag=a57926ac2127, tree=clean, exit=0. Plan p14-ap7-analytics-on-6: Plan: 2 to add, 0 to change, 1 to
   destroy. replacements: module.emr[0].aws_emr_managed_scaling_policy.this (same K13 pattern as plan 5);
   destroyed: none; stateful touched: none; IAM: none; high-cost: module.emr[0].aws_emr_cluster.this will
   be created; PLAN-CHECKSUM sha256=df005915…ba37; tree clean, account matches, RESULT: PASS. I approve this
   plan." Made at the K18 commit `a57926ac21278f58f36499c9116f3ae4b413753a` (pushed, clean). Cost bound
   $5 (K19). Preflight by deploy-engineer (`agent-report-deploy-engineer-s3-preflight-6.md`).
8. **p14-ap7-analytics-on-7.** The human's words: "Plan p14-ap7-analytics-on-7: PLAN-SUMMARY Plan: 2 to add,
   0 to change, 1 to destroy. replacements: the EMR managed scaling policy (K13 pattern); destroyed: none;
   stateful: none; IAM: none; PLAN-CHECKSUM sha256=bf2e69fd…d278; RESULT: PASS, tree clean, account
   matches. I approve this plan; please preflight it. Yes, the denied read-only TerminateJobFlows at
   02:34:17Z was me (first try, wrong profile)." Same HEAD `a57926ac2127`, no repackage (K20). Preflight by
   deploy-engineer (`agent-report-deploy-engineer-s3-preflight-7.md`).
9. **p14-ap7-analytics-on-8.** The human's words: "K21 committed and pushed. package.sh: RESULT: PASS,
   exit=0. Plan p14-ap7-analytics-on-8: PLAN-SUMMARY Plan: 2 to add, 0 to change, 1 to destroy.
   replacements: the EMR managed scaling policy (K13 pattern); destroyed: none; stateful: none; IAM: none
   PLAN-CHECKSUM sha256=2c790342…a234 RESULT: PASS, tree clean, account matches. I approve this plan; please
   preflight it. K21 findings 1-4 go to the gate. Run 6 = RUN_LABEL ap7-tier-small-6, with --upload-only
   first." Made at the K21 commit `3c833877596c4cb3c477d7e016e2e65807a91563` (pushed, clean). Orchestrator
   check at 05:15:21Z: sha256 recomputed equal to the approved value and to the record's `plan_sha256`;
   record at HEAD, both trees clean, analytics true, runtime false, primary m5.xlarge, account matches;
   plan text 1 "will be created", 1 "must be replaced", 0 "will be destroyed". The .tfplan's mtime is
   about 1.3 s after the record's, the same order as plan 7, which deployed. Preflight by deploy-engineer.
10. **p14-ap7-analytics-on-9.** The human's words: "Plan 9: 2 to add, 1 to change, 1 to destroy. RESULT:
   PASS. sha256=57e580f4…30c7. Replacement: only the EMR managed scaling policy (K13 pattern). Destroyed:
   none. Stateful: none. IAM: none. The in-place change is module.workflow.aws_sfn_state_machine.pipeline,
   TimeoutSeconds 3600 -> 9000 only. I approve this sha256. Please run the deploy-engineer preflight. For
   run 7 I'll use the agent's block with two changes: --poll-seconds 60 --stop-on-timeout on the pipeline
   command, and an exit check after deploy, upload and pipeline (set -o pipefail; echo "... exit=$?").
   Record it that way." Made at the K22/K24 commit `2f899a8e90c2e858aff7773d2dd66efd523b5fc1` (HEAD equals
   origin/master, so it is pushed; tree clean). `package.sh` record: tag `2f899a8e90c2`, commit at HEAD.
   Orchestrator check: sha256 recomputed equal to the approved value and to the record's `plan_sha256`;
   record at HEAD, both trees clean, analytics true, runtime false, primary m5.xlarge; plan text 1 "will be
   created", 1 "must be replaced", 1 "will be updated in-place", 0 "will be destroyed". The .tfplan's mtime
   is 2 s before the record's (deploy.sh refuses only a plan file newer than its record by more than 2 s).
   Cost bound $9 (K25). Run 7 (`ap7-tier-small-7`) as the human recorded it: the run-7 block, with
   `--poll-seconds 60 --stop-on-timeout` added to the pipeline command and `set -o pipefail` plus an
   `exit=$?` echo after the deploy, the upload and the pipeline. `--stop-on-timeout` stops only the Step
   Functions execution at the 10800 s wait; the cluster stays up until its terminate command or the 1800 s
   idle timeout. Preflight by deploy-engineer.
11. **p14-ap7-analytics-on-11.** The human's words: "Commit 89712b4 pushed; package exit=0. Plan 11: 2 to add,
   1 to change, 1 to destroy. RESULT: PASS. sha256=dbe45dc8…2429. Replacement: only the EMR scaling policy
   (K13). Destroyed/stateful/IAM: none. In-place: the state machine gains ExportsStage (TimeoutSeconds 1800,
   Catch to PipelineFailed) and SparkStage Next changes PipelineSucceeded -> ExportsStage. I approve this sha256.
   Please run the preflight." Made at the K26/K27 commit `89712b4e3e3998966dddd40e5d2ebcb1e05fe818` (HEAD
   equals origin/master; tree clean). Orchestrator check at 23:17:27Z:
   - the sha256 recomputed from the .tfplan equals the approved value and the record's `plan_sha256`;
   - the record is at HEAD, both trees are clean, analytics true, runtime false, primary m5.xlarge, account
     matches, created_utc 23:16:23Z;
   - plan text: 1 "will be created", 1 "must be replaced", 1 "will be updated in-place", 0 "will be destroyed";
   - the .tfplan's mtime is about 1.7 s before the record's;
   - the package record is at HEAD: tag `89712b4e3e39`, clean;
   - run 7's package record was set aside as `package-record-2f899a8e90c2.json`.
   Cost bound $9 (K25). Run 8 (`ap7-tier-small-8`) uses `--timeout-seconds 12600 --poll-seconds 60
   --stop-on-timeout` (K27). Preflight by deploy-engineer.
12. **p14-ap7-runtime-on-10.** The human's words: "Plan 10: 28 to add, 0 to change, 2 to destroy. RESULT: PASS.
   sha256=d25b4cb6…c268. Destroys: only module.emr[0] scaling policy and security configuration. No in-place
   changes. IAM: 4 creates (neptune bulk_load role + policy with S3 read on the graph bucket only, reader policy on
   the api role, loader policy on the loader role). Stateful: the Neptune cluster create only. I approve this
   sha256. Please run the preflight. Also check with describe-secret only (never read the value) whether the
   Voyage secret already has a value, so step 4 won't fail. I'll skip step 5 (load-chunks) for now."
   Made at `89712b4e3e3998966dddd40e5d2ebcb1e05fe818`; HEAD unchanged; tree clean.
   Orchestrator check at 00:42:57Z:
   - the sha256 recomputed from the .tfplan equals the approved value and the record's `plan_sha256`;
   - the record is at HEAD, both trees are clean, analytics false, runtime true, image tag `89712b4e3e39`,
     account matches, created_utc 00:41:59Z;
   - plan text: 28 "will be created", 0 "must be replaced", 0 "will be updated in-place", 2 "will be destroyed";
   - the .tfplan's mtime is about 1.4 s before the record's.
   Step 5 (`plan-chunks` and `load-chunks`) is skipped by the human's choice, so SUPPORTED_BY stays not loaded.
   Preflight by deploy-engineer, including a metadata-only `describe-secret` on the Voyage and Anthropic secrets.
13. **p14-k30-runtime-on-13** (decisions K29 and K30), approved by the human on 2026-11-25 at about 01:50Z.
   - Commit 11ecc73fab9854e6c845d932c87881e84820ba25, image tag 11ecc73fab98, analytics off, runtime on.
   - sha256 c171a7703e2e9e91dd0b5f43273ad714e61aec346e255d89e79a8ef7326f7d93.
   - Plan: 5 to add, 2 to change, 4 to destroy.
   - Plan 12 (sha fb752217..., at cd85ede) was NOT approved, because of the Cloud Map perpetual replace diff (K30).
     It was never applied.
   - The orchestrator's check:
     - the sha256 recomputed equal to the record's and the approval;
     - the record is at HEAD with tree_infra_scripts and tree_all clean, created_utc 01:48:21Z;
     - action-line counts: 1 "will be created", 4 "must be replaced", 2 "will be updated in-place", 0 "will be
       destroyed";
     - the 1 create is `neptune_to_s3`, the 4 replacements are `aws_ecs_task_definition`, and the 2 in-place updates
       are `aws_ecs_service`;
     - 0 action lines for service_discovery, apigatewayv2, IAM or Neptune other than the egress rule.
14. **p14-toggles-off-14** (decision K31: stop tonight), approved by the human on 2026-11-25 at about 02:30Z.
   - Commit 11ecc73fab9854e6c845d932c87881e84820ba25, analytics off, runtime off.
   - sha256 40af5b2f216e5cb5b95a50dd749d448abc19b962bc507e03441745978a544260.
   - Plan: 0 to add, 0 to change, 31 to destroy.
   - The orchestrator's check:
     - the sha256 recomputed equal to the record's;
     - the record is at HEAD with both trees clean, created_utc 02:28:04Z, and the .tfplan is 2 s older than the record;
     - action lines: 0 created, 0 replaced, 0 in-place, 31 destroyed;
     - destroys by module: neptune 9, network 3 (NAT, EIP, app egress route), runtime_compute 19;
     - 0 destroy lines for S3, DynamoDB, S3 Vectors, ECR, Secrets Manager, KMS, VPC endpoints or CloudTrail.
     The guard blocked one combined check command (X1, command substitution in arithmetic). It was not retried in
     that form; the checks were run as plain separate commands.
15. **p14-k31-runtime-on-15** (decisions K31 and K32), approved by the human on 2026-11-25 at about 16:30Z.
   - The human's words: "plan p14-k31-runtime-on-15: Plan: 31 to add, 0 to change, 0 to destroy
     sha256=9475b72c3ee98ccc225ae1714c17c0d65d4f5cc558b3383c7d07fb8db8842341 approved, please route
     deploy-engineer's preflight".
   - Commit 0c8921f83930623b23dace2a8061cd092d033e24, image tag 0c8921f83930, analytics off, runtime on, Neptune
     writer db.r6g.large (K31). Cost bound: the $9 phase bound (K25); this window is estimated at about $1.4 to $1.6.
   - The orchestrator's check:
     - the sha256 of the .tfplan recomputed equal to the record's and the approval;
     - the record: tree_infra_scripts and tree_all clean, image_tag 0c8921f83930 (HEAD[:12]),
       neptune_instance_class=db.r6g.large, created_utc 16:27:55Z; the .tfplan is 2 s older than the record;
     - action lines: 31 created, 0 replaced, 0 in-place, 0 destroyed;
     - creates by module: neptune 9, network 3, runtime_compute 19 (the mirror of plan 14's destroys);
     - the writer line is `instance_class = "db.r6g.large"`; the cluster is storage_encrypted, engine 1.4.8.1;
     - IAM creates only the Neptune bulk_load role and policy and the loader and reader policies; Cloud Map and
       API Gateway lines are creates only.
16. **p14-k33-runtime-on-16** (decision K33), approved by the human on 2026-11-25 at about 21:18Z.
   - The human's words: "plan p14-k33-runtime-on-16: Plan: 4 to add, 2 to change, 4 to destroy
     sha256=9fe6b71101e818afe79f005557f7468edd1da28c37daa80d45d0f966b71399d2 approved, please route deploy-engineer's
     preflight".
   - Commit bc78a8f4c024362aa931ab3db5485313f0fe99c0, image tag bc78a8f4c024, analytics off, runtime on, Neptune
     writer db.r6g.large (unchanged). Cost bound: the $9 phase bound (K25).
   - The orchestrator's check:
     - the sha256 of the .tfplan recomputed equal to the record's and the approval;
     - the record: both trees clean, image_tag bc78a8f4c024 (HEAD[:12], pushed), neptune_instance_class=db.r6g.large,
       created_utc 21:16:55Z; the .tfplan is 3 s older than the record;
     - action lines: 0 created, 4 replaced (aws_ecs_task_definition api, loader, worker, worker-service), 2 in-place
       (aws_ecs_service api, worker-service), 0 destroyed;
     - 0 action lines for Neptune, network, IAM, Cloud Map or API Gateway;
     - the package record is at HEAD with a clean tree; the local image scholarchain/services:bc78a8f4c024 exists.
17. **p14-toggles-off-17** (runbook step 10), approved by the human on 2026-11-25 at about 22:55Z.
   - The human's words: "plan p14-toggles-off-17: Plan: 0 to add, 0 to change, 31 to destroy (Neptune 9, network 3,
     runtime 19) sha256=2e68da2647182d089edfa82f2de7b6da3e965bf63720364707e06a02a71d7321 commit 066ef74, tree clean.
     No keep-list types among the destroys (S3, DynamoDB, vectors, ECR, secrets, KMS, the egress rule). Approved,
     please route the preflight. Note: the apigw log group (with K34's 403 evidence lines) is among the destroys."
   - Commit 066ef7474d2f864748af9a68a6969b7a22508f30, analytics off, runtime off. The record's
     neptune_instance_class is the default db.t4g.medium (flag not passed; no effect with runtime off).
   - The orchestrator's check:
     - the sha256 recomputed equal to the record's and the approval;
     - the record: both trees clean, created_utc 22:53:21Z, the .tfplan 1 s older than the record;
     - action lines: 0 created, 0 replaced, 0 in-place, 31 destroyed; by module neptune 9, network 3 (EIP, NAT
       gateway, app egress route), runtime_compute 19;
     - 0 destroy lines for S3, DynamoDB, S3 Vectors, ECR, Secrets Manager, KMS, VPC endpoints, CloudTrail or
       neptune_to_s3; the only log group destroyed is /scholarchain-course/apigw.
