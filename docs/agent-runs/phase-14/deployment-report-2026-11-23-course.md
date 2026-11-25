# Deployment report: course environment, 2026-11-23 (Phase 14)

Status: IN PROGRESS, runtime window 1 closed with the load not done. Base stack applied (PASS). Analytics-on stack (EMR cluster) applied on the eighth attempt (PASS, plan 8 `p14-ap7-analytics-on-8`, K21 Spark fix, verified read-only at 06:10Z). Run `ap7-tier-small-1` FAILED (K12); run 2 ran on the attempt-4 cluster; run 3 FAILED on the attempt-5 cluster; run `ap7-tier-small-4` was aborted when the human terminated the attempt-6 cluster by hand (K20); run `ap7-tier-small-5` ran on the attempt-7 cluster and FAILED (PipelineStageFailed), and the human terminated that cluster (USER_REQUEST). Run `ap7-tier-small-6` ran on the attempt-8 cluster: j01 to j09 and entity-resolution COMPLETED, the spark step started 05:44:34Z, and the pipeline record shows finalState FAILED (PipelineStageFailed) at 06:45:33Z; that cluster is TERMINATED (USER_REQUEST) at 07:02:13Z. Run 7 (plan 9 `p14-ap7-analytics-on-9`, commit `2f899a8e90c2`, cluster `j-01516653US0PWGNTJM53`): pipeline finalState SUCCEEDED (17:14:26Z), one Spark graph run written, cluster TERMINATED (USER_REQUEST) at 17:21:16.8Z; read-only verification is in "Run 7 (ap7-tier-small-7) result" below. Run 8 (plan 11 `p14-ap7-analytics-on-11`, commit `89712b4e3e39`, cluster `j-00709103MF0AHK3SW79T`): pipeline finalState SUCCEEDED (2026-11-25T00:11:07Z), all 12 EMR steps COMPLETED including the new `exports` step, one run (`sc-run-v1-9177977c...6f92`) has its Spark outputs and a schemaVersion 2 `load-manifest.json` under `export/`; cluster TERMINATED (USER_REQUEST) at 00:16:56.7Z; read-only verification is in "Run 8 (ap7-tier-small-8) result" below. Runtime window 1 (2026-11-25, added in this update from local files only, no AWS call by me): runtime-on plan 10 (`p14-ap7-runtime-on-10`, commit `89712b4e3e39`) deployed, DEPLOYED-SMOKE-FAILED as expected before any load (`/readyz` 503 GRAPH_UNAVAILABLE, `/healthz` pass); the first loader run failed at the Neptune vertices stage because the Neptune security group had no egress (K29, fixed in commit `cd85ede`); plan 12 was rejected and never applied (K30, Cloud Map perpetual replace diff); plan 13 (`p14-k30-runtime-on-13`, commit `11ecc73fab98`) deployed, DEPLOYED-SMOKE-FAILED for the same expected reason; loader attempts 2 and 3 both failed with OUT_OF_MEMORY_ERROR on `Researcher-00000.csv` on the db.t4g.medium instance (K31); the human stopped for the night and the toggles-off plan (`p14-toggles-off-14`, 31 destroyed) deployed PASS, 02:31:05Z to 02:42:28Z. Not reached: the Neptune load, embedding (K1), and the full smoke. Per the cost log nothing is left running. Next: K31 (Neptune instance class allowlist and a `plan.sh` flag) and K32 (reload past an unknown load ID) for the db.r6g.large load window on 2026-11-25 (tomorrow relative to the window). Written by deploy-engineer. Sections marked "pending" are filled as each later step is verified.

Status update (2026-11-25, runtime window 2, appended; the paragraph above is unchanged): the db.r6g.large runtime is ON and verified read-only (see "Runtime window 2 (2026-11-25)"). The Neptune load and K1 embedding were run by the human, and the full smoke PASSED (reported by the human and confirmed by me from the smoke record). The toggles-off plan (`p14-toggles-off-17`) is PENDING: the runtime (Neptune db.r6g.large, ECS, NAT) is still running and billing at the time of this update.

Closing status (2026-11-25, final update, appended; the two paragraphs above are unchanged and are superseded where they say PENDING): runtime window 2 is CLOSED. The human ran the approved toggles-off, `scripts/deploy.sh` with plan `p14-toggles-off-17` (0 / 0 / 31, `--no-push`): result PASS, lastStep done, deploy exit 0 (the exit code and result line are REPORTED by the human; the PASS result and lastStep are OBSERVED in the deploy record). My read-only verification found no ScholarChain runtime or analytics resource left on (see "Runtime window 2 closing"). The base stack stays, as designed. Nothing is left on for Phase 15 (K3). Phase 14's deployment work is complete from my side; no rollback was needed.

## Deployment record
| Item | Value |
|---|---|
| Commit SHA, plan p14-base | `b29c6efdc8662aa519fd832f6f750460d28b25c7` (tag `b29c6efdc866`) |
| Commit SHA, analytics attempt 1 | `459e82147ada440eedcc0e6b9c242bd5399a0296` (K6) |
| Commit SHA, analytics attempt 2 | `1e3952088fbadb4dde68f9c21bf2e7660bb82bca` (K9) |
| Commit SHA, analytics attempt 3 | `5bce77e7b5b5e0b8f5c6f0d9a7e7a321c7215095` (K11) |
| Commit SHA, analytics attempt 4 | `eb0d885dd941999e7633cedb0c586a835b4d380d` (tag `eb0d885dd941`; K14, K15) |
| Commit SHA, analytics attempt 5 | `aedb1ea00cd2bd118118cb8211c524f8ba2e92fe` (tag `aedb1ea00cd2`; K17) |
| Commit SHA, analytics attempts 6 and 7 | `a57926ac21278f58f36499c9116f3ae4b413753a` (tag `a57926ac2127`; K18) |
| Commit SHA, analytics attempt 8 | `3c833877596c4cb3c477d7e016e2e65807a91563` (tag `3c833877596c`; K21) |
| Commit SHA, analytics attempt 9 (run 7), and current HEAD | `2f899a8e90c2e858aff7773d2dd66efd523b5fc1` (tag `2f899a8e90c2`; K22, K24) |
| Commit SHA, analytics attempt 10 (run 8), and HEAD at run 8 (the row above is no longer HEAD) | `89712b4e3e3998966dddd40e5d2ebcb1e05fe818` (tag `89712b4e3e39`; K26, K27) |
| Commit SHA, runtime-on plan 10 (`p14-ap7-runtime-on-10`), runtime window 1 | `89712b4e3e3998966dddd40e5d2ebcb1e05fe818` (tag `89712b4e3e39`). Result DEPLOYED-SMOKE-FAILED (expected, pre-load), lastStep done, 2026-11-25T00:45:55Z to 01:06:06Z. Plan sha256 `d25b4cb679e50e50973957a9e3f3f520b8cea6de013ba60c9d8b43d7e3f5c268`, approved 28 to add, 0 to change, 0 replaced, 2 to destroy (the EMR scaling policy and EMR security configuration), human-approvals.md row 12. Images pushed by this run, all three repositories (`api`, `loader`, `worker`) at tag `89712b4e3e39` with digest `sha256:2f44308316df9e69157f0df8d78f881b8e4ef05f74b7f287d39348d201abffdb` (the record shows one identical digest for all three, so one image under three tags). Services after: `scholarchain-course-api:1` desired 1, running 1, rollout COMPLETED; `scholarchain-course-worker-service:1` desired 0, running 0, rollout COMPLETED. Smoke FAIL (health-only, see "Smoke results") |
| Commit SHA, plan 12 (K30), NOT approved, never applied | `cd85ede` (K29 egress fix; short SHA as in the repository log). Plan 12 sha256 begins `fb752217...` (full value not in the sources I read), 6 to add, 3 to change, 5 to destroy against the expected 5 / 2 / 4. Extra changes: the Cloud Map service `api` replacement (`health_check_custom_config {} # forces replacement`, the provider's perpetual diff) and the API Gateway integration updated in place. The human rejected it (decision K30). No deploy record exists. A package record named for `cd85edec59ee` exists in the records directory; I did not read it |
| Commit SHA, runtime-on plan 13 (`p14-k30-runtime-on-13`), runtime window 1 | `11ecc73fab9854e6c845d932c87881e84820ba25` (tag `11ecc73fab98`; K29 and K30). Result DEPLOYED-SMOKE-FAILED (expected, pre-load), lastStep done, 2026-11-25T01:51:43Z to 01:55:22Z. Plan sha256 `c171a7703e2e9e91dd0b5f43273ad714e61aec346e255d89e79a8ef7326f7d93`, approved 5 to add, 2 to change, 4 to destroy (1 egress rule created, 4 ECS task definitions replaced, 2 ECS services updated in place; human-approvals.md row 13). Images pushed by this run, `api`, `loader`, `worker` at tag `11ecc73fab98`, all three with digest `sha256:030ace35da1c8e409c57c8613696ff81d3289b60670c77bd11a06dbcd6b111ce`. Services before: `scholarchain-course-api:1`, `scholarchain-course-worker-service:1`. Services after: `scholarchain-course-api:2` desired 1, running 1, rollout IN_PROGRESS at record time (I did not observe it complete); `scholarchain-course-worker-service:2` desired 0, running 0, COMPLETED. Smoke FAIL (health-only) |
| Commit SHA, toggles-off plan 14 (`p14-toggles-off-14`), runtime window 1 | `11ecc73fab9854e6c845d932c87881e84820ba25` (tag `11ecc73fab98`; decision K31, stop for the night). Result PASS, lastStep done, 2026-11-25T02:31:05Z to 02:42:28Z. Plan sha256 `40af5b2f216e5cb5b95a50dd749d448abc19b962bc507e03441745978a544260`, 0 to add, 0 to change, 31 to destroy (neptune 9, network 3 [NAT gateway, Elastic IP, app default route], runtime_compute 19; no S3, DynamoDB, S3 Vectors, ECR, Secrets Manager, KMS, VPC endpoint or CloudTrail destroy; human-approvals.md row 14). Images empty, cluster empty. Services before: `scholarchain-course-api:2` and `scholarchain-course-worker-service:2`, both COMPLETED; services after: none. Smoke NOT-APPLICABLE (runtime off) |
| Commit SHA, toggles-off plan 17 (`p14-toggles-off-17`), runtime window 2 (closing update) | `066ef7474d2f864748af9a68a6969b7a22508f30` (tag `066ef7474d2f`; K34 script commit, HEAD). Result PASS, lastStep done, OBSERVED in `deploy-record.json`: startedUtc 2026-11-25T23:05:52Z, endedUtc 2026-11-25T23:16:17Z (about 10 m 25 s). The record's `finishedUtc` key does not exist; the end time field is `endedUtc`. Approved plan sha256 in the record (`approvedPlanSha256`, not printed here): the human's relay is `2e68da2647182d089edfa82f2de7b6da3e965bf63720364707e06a02a71d7321`, 0 to add, 0 to change, 31 to destroy, `--no-push`. I did not re-hash the plan file in this update. Services before: `scholarchain-course-api:4` desired 1, running 1, COMPLETED; `scholarchain-course-worker-service:4` desired 0, running 0, COMPLETED. Services after: none. Cluster empty, images empty. Smoke NOT-APPLICABLE (runtime off). Deploy exit 0 (REPORTED by the human) |
| Working tree | clean (`git status --porcelain` empty; `docs/agent-runs/phase-14/` and `reports/deployments/` are excluded by `.git/info/exclude`, J11 and K4). The runtime window rows above rest on the preflight reports and the human's and orchestrator's records; I ran no command in this update |
| Account check (matches bootstrap state bucket) | yes (account number not recorded: `<account-id>`) |
| Region | us-east-1 |
| Environment | course |
| Cost bound | $9 for the phase (decision K25, replacing $5 of K19 and the earlier $3). Baseline $32.07 November to date (K3). The unrelated personal-project Neptune charge ($27.86, plus most of the $4.18 tax) is excluded from the course total. |

Runtime window 2 rows (plans 15 and 16, commits `0c8921f` and `bc78a8f`, current HEAD `066ef74`) are in the "Runtime window 2 (2026-11-25)" section below.

### Plans
| # | Plan record | Toggles (analytics / runtime) | add / change / destroy | sha256 | Applied |
|---|---|---|---|---|---|
| 1 | `p14-base` | off / off | 160 / 0 / 0 | `675f7bb5281f5d512e9f53b746c3ffa2be9ccfad265bb6aa8e9149955f3b4207` | `deploy.sh --no-push` PASS, 20:04:53Z to 20:06:50Z (first attempt refused at the clean-tree check, nothing changed; K4) |
| 2 | `p14-ap7-analytics-on` | on / off | 6 / 0 / 0 | `8dee78e3cfc0a8e0fa056f233fcdbfb2bc052c6d704c40d6911767dfdc5c0b08` | FAIL (exit 4, lastStep apply), 20:31:57Z to 20:34:08Z; 4 of 6 created |
| 3 | `p14-ap7-analytics-on-2` | on / off | 2 / 0 / 0 | `9c87df1d5b4287f1eee9966d3dc2d9e20132834053608357507bd5943f99db6d` | FAIL, lastStep apply, 20:43:58Z to 20:44:58Z |
| 4 | `p14-ap7-analytics-on-3` | on / off | 2 / 0 / 0 | `2ebf02ed6c7cf7badca2039a871104216c062af655a6baa5e4c743306bb2d6d8` | PASS, 20:52:43Z to 20:57:53Z (the cluster later failed its bootstrap, K12) |
| 5 | `p14-ap7-analytics-on-4` | on / off | 4 / 0 / 1 (the destroy is the scaling policy of the terminated cluster) | `11f066e4077295b3a6aabb34984229b82a7a8c6eb86b950974703a077b179c1f` | PASS, lastStep done, 21:47:41Z to 21:52:48Z |
| 6 | `p14-ap7-analytics-on-5` | on / off | 2 / 0 / 1 | `ea41cfd1caae7f08d642bc03c03ad7c63f66b07f78aaf3fb7e5416e77fadee6c` | PASS, lastStep done, 2026-11-24T01:02:04Z to 01:07:16Z |
| 7 | `p14-ap7-analytics-on-6` | on / off | 2 / 0 / 1 | `df005915afdf5a3cf000b4af6b72db97d3a6588e7881437600d81e4734c8ba37` | PASS, lastStep done, 2026-11-24T02:19:20Z to 02:24:35Z |
| 8 | `p14-ap7-analytics-on-7` | on / off | 2 / 0 / 1 | `bf2e69fd5e9c9d3e747b4de91efafc7010fa9b48fcdab5e3c24fbf2cc7fad278` | PASS, lastStep done, 2026-11-24T02:42:49Z to 02:48:02Z (deploy-record.json as observed in the attempt-8 preflight) |
| 9 | `p14-ap7-analytics-on-8` | on / off | 2 / 0 / 1 | `2c790342ce43ca9c94504077c698e870fa90957ee98e9c91ea41fa478ac2a234` | PASS, lastStep done, 2026-11-24T05:21:14Z to 05:26:30Z (observed in the attempt-8 cluster verification below) |
| 10 | `p14-ap7-analytics-on-9` | on / off | 2 / 1 / 1 | `57e580f4a45f2492032d00d024d399992f73c7b4ac3dabfdd6f3881b0eb430c7` | preflight PASS 2026-11-24T16:14Z; the human applied it (cluster `j-01516653US0PWGNTJM53` created 16:19:25.7Z, as observed in "Run 7 result" below; I did not re-read the deploy record) |
| 11 | `p14-ap7-analytics-on-11` | on / off | 2 / 1 / 1 (preflight-10 record line "Plan: 2 to add, 1 to change, 1 to destroy."; the one in-place change is the state machine gaining ExportsStage, observed live below) | `dbe45dc896dea6114caecf13a0e6d84b8e2653b4ffde8602a55bf6e8ad9c2429` | PASS, lastStep done, 2026-11-24T23:22:41Z to 23:27:31Z, commit `89712b4e3e3998966dddd40e5d2ebcb1e05fe818`, imageTag `89712b4e3e39`, images empty, smoke NOT-APPLICABLE (deploy-record.json as read in the run 8 after-run verification; cluster `j-00709103MF0AHK3SW79T` created 23:22:52.6Z) |
| 12 (runtime window 1) | `p14-ap7-runtime-on-10` | off / on | 28 / 0 / 2 | `d25b4cb679e50e50973957a9e3f3f520b8cea6de013ba60c9d8b43d7e3f5c268` | DEPLOYED-SMOKE-FAILED (expected pre-load), lastStep done, 2026-11-25T00:45:55Z to 01:06:06Z, commit `89712b4e3e39`, deploy-record read by me in this update |
| 13 (runtime window 1) | plan 12 (K30; the record name is not in the sources I read) | off / on | 6 / 3 / 5 | begins `fb752217...` (rest not read) | NOT approved, never applied. Cloud Map service replacement and API Gateway integration update on top of the expected 5 / 2 / 4 |
| 14 (runtime window 1) | `p14-k30-runtime-on-13` | off / on | 5 / 2 / 4 | `c171a7703e2e9e91dd0b5f43273ad714e61aec346e255d89e79a8ef7326f7d93` | DEPLOYED-SMOKE-FAILED (expected pre-load), lastStep done, 2026-11-25T01:51:43Z to 01:55:22Z, commit `11ecc73fab98`, deploy-record read by me in this update |
| 15 (runtime window 1) | `p14-toggles-off-14` | off / off | 0 / 0 / 31 | `40af5b2f216e5cb5b95a50dd749d448abc19b962bc507e03441745978a544260` | PASS, lastStep done, 2026-11-25T02:31:05Z to 02:42:28Z, commit `11ecc73fab98`, deploy-record.json read by me in this update |
| 16 (runtime window 2) | `p14-k31-runtime-on-15` | off / on, Neptune db.r6g.large | 31 / 0 / 0 | `9475b72c3ee98ccc225ae1714c17c0d65d4f5cc558b3383c7d07fb8db8842341` | deployed by the human with `--smoke-health-only`; reported by the human, not observed by me (see "Runtime window 2") |
| 17 (runtime window 2) | `p14-k33-runtime-on-16` | off / on, Neptune db.r6g.large | 4 / 2 / 4 | `9fe6b71101e818afe79f005557f7468edd1da28c37daa80d45d0f966b71399d2` | deployed by the human; reported by the human, not observed by me (see "Runtime window 2") |
| 18 (runtime window 2) | `p14-toggles-off-17` | off / off | 0 / 0 / 31 (as relayed by the human) | `2e68da2647182d089edfa82f2de7b6da3e965bf63720364707e06a02a71d7321` (as relayed by the human; not re-hashed by me) | PASS, lastStep done, 2026-11-25T23:05:52Z to 23:16:17Z (deploy-record.json, OBSERVED), commit `066ef7474d2f`, `--no-push`, deploy exit 0 (REPORTED). Closing update: this row said "PENDING" and "not yet known" before; those two cells and this one are the only cells I changed in this table |

Plan numbering in this table is by order of appearance in this report. The human's own numbering (plan 10, plan 12, plan 13, plan 14, as in the plan names) differs from the row numbers above for the runtime window rows.

Later plans (analytics off / runtime on, then toggles off): the runtime-on and toggles-off plans of runtime window 1 are rows 12 to 15 above. A db.r6g.large runtime-on plan is pending (K31, K32). Rows 3 to 5 were preflighted by the orchestrator at the human's request, not by me (disclosed deviation; docs/agent-runs/phase-14/human-approvals.md rows 3 to 5). Rows 1 and 2 and rows 6 to 11 were preflighted by me (all PASS). Row 5: the one destroy is explained (a scaling policy whose cluster the human terminated, K13), 0 stateful replacement. Row 10: the one in-place change is the Step Functions state machine (TimeoutSeconds 3600 to 9000, per the human's summary), the one replacement is the EMR managed scaling policy; no IAM and no stateful resource. Rows 12 to 15 were preflighted by me as preflights 11, 12 and 13 (see "Runtime window 1 (2026-11-25)"); the preflight 12 report was BLOCKED-ON for items the role cannot check (stat, date, docker inspect), which the orchestrator closed (decision K30).

## Decisions K9 to K25 (one line each)
- K9: EMR rejected `m5.large`; EMR primary and core types changed to `m5.xlarge` (commit `1e3952088fba`).
- K10: attempt 2's cluster went TERMINATED_WITH_ERRORS (service role denied `ec2:CreateNetworkInterface` for a missing request tag).
- K11: tag `for-use-with-amazon-emr-managed-policies=true` added to the cluster (commit `5bce77e7b5b5`); attempt 3 created a cluster.
- K12: run `ap7-tier-small-1` FAILED: emr-master had no TCP 9443 egress to emr-service, so the primary failed EMR bootstrap action 1 and never ran the step (infrastructure cause).
- K13: the human cancelled the step and terminated cluster `j-075061527YC3SAC0YT6J` with the admin CLI (disclosed manual action).
- K14: fix, two 9443 egress rules (emr_master_to_service and emr_core_to_service), plus an audit of the EMR private-subnet rules.
- K15: jq `label` keyword defect in the pipeline and archive record writers fixed. K14 and K15 were reviewed by code-reviewer (APPROVE) and committed as `eb0d885dd941`.
- K16: `scholarchain-ro` gained read-only `GetManagedScalingPolicy` and `GetAutoTerminationPolicy` on the operator user, outside Terraform (disclosed manual change), so the cluster limits can be read.
- K17: er-resolve picks Java 17 and fails fast below major 17 (commit `aedb1ea00cd2`).
- K18: spark module Inputs accepts an ER summary with no adjudication cache (commit `a57926ac2127`).
- K20: run 4 was aborted by a manual terminate of cluster `j-07263152U8FLAT14MBPH` by the human during the run, not by a code failure.
- K21: spark module Inputs loads J09 datasets with records 0 as empty frames (commit `3c833877596c`).
- K22 and K24 (as given in the run-7 work order): k-core by distributed h-index iteration; spark stage timeout 9000 s; dblp-only shuffle partitions 64 (commit `2f899a8e90c2`). K25: phase cost bound $9. I did not read the decision records for these.

## Decisions K26 to K32 (runtime window 1, from decisions.md "K28: deadline extended" to the end)
- K26 and K27: an `exports` EMR stage after `spark`, and `ExportsMain` finding its run through run-manifest inputs (commit `89712b4e3e39`); confirmed live by run 8 (see "Run 8 result").
- K28: the instructor extended the deadline to Monday 2026-11-30, 8:00 PM CST. Phase 14 is unchanged (K3 still holds: toggles off at the end, nothing kept on for Phase 15). The human aims to be submission-ready by Saturday 2026-11-28, with a fresh-clone build check in Phase 17.
- K29 (the human labelled it K28; recorded as K29): the first loader run's Neptune vertices stage FAILED because the Neptune security group had no egress rules. Fix: one `aws_vpc_security_group_egress_rule` on the Neptune security group, tcp 443 to the S3 gateway endpoint's prefix list only (one file, 13 insertions; `fmt` and `validate` pass). code-reviewer: APPROVE, no findings (review-report-k29.md; it did not run Terraform and expected 1 to add). Committed by the human as `cd85ede`. The orchestrator's later correction: a new commit gives a new image tag, so the plan also replaces the ECS task definitions and updates the services (expected 5 / 2 / 4). The rerun must be `load --manifest M --stores neptune --reload` (a plain `load` refuses the FAILED stage), with the edge wait limit raised through the container environment (10800 s).
- K30: plan 12 not approved (see the Deployment record). Fix: `lifecycle { ignore_changes = [health_check_custom_config] }` on the Cloud Map service in `runtime_compute` (5 insertions, one file). code-reviewer: APPROVE, no findings (review-report-k30.md; checked against documented Terraform semantics, not by a plan). Committed as `11ecc73fab98`. Plan 13 matched the expected 5 / 2 / 4. The orchestrator noted that infra-engineer's K29 prediction missed the diff because it was made from code without a plan.
- K31: the Neptune bulk load ran out of memory twice on the db.t4g.medium instance (see "Runtime window 1"). Decision (the human): stop for the night; toggles-off plan 14. Tomorrow: infra-engineer exposes `neptune_instance_class` (allowlist db.t4g.medium and db.r6g.large, default db.t4g.medium) and an allowlisted `plan.sh --neptune-instance-class` flag recorded in the signed plan record (option 2a of agent-report-infra-engineer-k31-neptune-sizing.md; db.r6g.large is orderable for the cluster's engine version), code-reviewer reviews it, a runtime-on plan with db.r6g.large, deploy, and a fresh Neptune load (the new cluster is empty).
- K32: storage-engineer lets `--confirm-no-neptune-job` lift the reload block ONLY when Neptune answers that the load ID is unknown (SDK exception type for `BulkLoadIdNotFoundException`, HTTP 404, matched by type, not message text). Still refused with the flag: timeouts, network errors, auth errors, Queued and InProgress. Tests: the three storage-engineer listed plus the flag-with-timeout refusal. It ships in the same commit as K31. Reason: `reloadBlock` asks Neptune for the old load's status, and a fresh cluster does not know the ID, so without K32 the reload fails closed (agent-report-storage-engineer-k31-reload-fresh-cluster.md, NeptuneLoading.scala:137-155). Tomorrow's command form: `load --manifest M --stores neptune --reload --confirm-no-neptune-job`. No edits were made on the night of the window, so the tree stayed clean for the toggles-off plan and deploy. The working tree at the start of this task already shows modified Terraform, storage and `plan.sh` files and one new storage test (the K31 and K32 work in progress); I did not inspect them.

## Secrets (read-only `describe-secret`, no value read)
`scholarchain/anthropic-api-key` and `scholarchain/voyage-api-key`: each holds one version with stage AWSCURRENT (observed 20:29 UTC). Preflight 11 (2026-11-25, read in this update from its report as recorded in decisions.md) found both secrets present with an AWSCURRENT version, again by `describe-secret` only, no value read; their content is unverified by design.

Update (closing, 2026-11-25, OBSERVED): `describe-secret` on both secrets returned DeletedDate `None` (not scheduled for deletion) and one version each. No value was read.

## Package
Current package record is for tag `2f899a8e90c2` (K22, K24), commit equals HEAD, tree clean, createdUtc 2026-11-24T16:11:49Z, three jars named by repository-relative path with sha256 (hadoop `dc5a22c4...19df`, entity-resolution `60ef7cf9...c746`, spark `3ab5c527...c209`; the spark jar changed), image repository `scholarchain/services` tag `2f899a8e90c2`. Nothing pushed. Earlier packages: tag `3c833877596c`, tag `a57926ac2127`.

Runtime window 1 packages (from the deploy records and the preflight 12 report; I did not read the package records): tag `89712b4e3e39` (commit `89712b4e3e39...`, pushed by plan 10's deploy), tag `11ecc73fab98` (commit `11ecc73fab98...`, record createdUtc 2026-11-25T01:47:56Z per preflight 12, local image id ending `...6b111ce`, which matches the pushed digest `sha256:030ace35...6b111ce` in plan 13's deploy record).

## Step 2 failed applies (attempts 1 and 2)
- Attempt 1: `RunJobFlow` 400, `Instance type 'm5.large' is not supported`. Created: EMR security configuration, Elastic IP, NAT gateway (available since 2026-11-23T20:32:09Z), app egress route.
- Attempt 2 (`deploy-record-p14-ap7-analytics-on-2-failed.json`): cluster `j-0715227LKAHBNSXYMF` created 20:44:07Z, ended 20:44:54Z, TERMINATED_WITH_ERRORS, VALIDATION_ERROR ("Service role `scholarchain-course-emr-service` has insufficient EC2 permissions"), 0 instances, no EMR charge.

## Run ap7-tier-small-1 (FAILED) and the old cluster
- Cluster `j-075061527YC3SAC0YT6J` (attempt 3): created 20:52:55Z, ready 20:57:41Z, ended 2026-11-23T21:28:57Z, state TERMINATED, reason USER_REQUEST (K13). EMR billed about 31 minutes, 3 x m5.xlarge, about $0.37. The run produced no output (K12).

## Cluster verification, attempt 4 (read-only, `scholarchain-ro`)
Cluster `j-0040799MIPST95NE4F5`, emr-7.14.0, created 21:47:51Z, ready 21:52:38Z, MASTER 1 and CORE 2 x m5.xlarge, K11 tag true, IdleTimeout 1800, scaling 2 / 4 / 4 / 2. Used by run 2 (not monitored by me); ended by idle auto-termination at 2026-11-23T22:43:44.5Z (source: experiment-engineer's run 2 record). Billed about 0.931 h, about $0.67.

## Attempt 5 (summary)
Plan `p14-ap7-analytics-on-5` PASS at `aedb1ea00cd2`. Cluster `j-029330611UKGM3EJPCIQ`, ready 2026-11-24T01:07:02Z, same shape and limits as attempt 4, K11 tag true, IdleTimeout 1800. Run 3 pipeline `pipeline-aedb1ea00cd2-20261124T010914Z` finalState FAILED (PipelineStageFailed), ended 01:27:54Z. Cluster terminated USER_REQUEST at 2026-11-24T01:32:11.7Z, billed 0.419 h, about $0.30 (about $0.35 with NAT and EBS).

## Attempt 6 preflight (plan `p14-ap7-analytics-on-6`, read-only, 2026-11-24T02:16Z)
Result: PASS on every check. Plan sha256 equals the approved `df005915...ba37`. Commit equals HEAD `a57926ac21278f58f36499c9116f3ae4b413753a`, image_tag `a57926ac2127`, analytics true, runtime false, m5.xlarge, us-east-1, counts 2 / 0 / 1 (1 created cluster, 1 replaced scaling policy, 0 destroyed outright, no IAM, KMS, security group, S3, DynamoDB, Neptune or S3 Vectors addresses). Live state then: 0 active clusters, 0 ECS, 0 Neptune. Phase cost bound was $5 (K19).

## Attempt 6 deploy (read-only verification, `scholarchain-ro`, about 02:30 UTC 2026-11-24)
| Check | Result | Observed |
|---|---|---|
| 1. `deploy-record.json` | PASS | result PASS, lastStep done, planName `p14-ap7-analytics-on-6`, commit `a57926ac21278f58f36499c9116f3ae4b413753a` (equals HEAD), imageTag `a57926ac2127`, approved sha256 `df005915afdf5a3cf000b4af6b72db97d3a6588e7881437600d81e4734c8ba37`, 2026-11-24T02:19:20Z to 02:24:35Z, images empty, smoke NOT-APPLICABLE. Set-aside records `deploy-record-p14-ap7-analytics-on-5.json`, `pipeline-record-ap7-tier-small-3.json` and `upload-record-aedb1ea00cd2.json` all exist in `/tmp/claude-1001/phase-14-records/` |
| 2. `upload-record.json` | PASS | tag `a57926ac2127`, commit equals HEAD, created 02:26:16Z. Spark jar sha256 `e98f1383ff8a16501325f0c1a468661206ab0e89683778fea359917b4bd322f5` (matches expected). er-resolve.sh `e9f6807978f5b6d754f14281642f91247e91ae39d9addfd5c9c98a6c21248aca` (matches expected, unchanged). hadoop-job.sh `8d822e4a9e5cc5d137c2458cb6b5c403e4d7e5e125e4f32e73a79bbecaec02d7` (unchanged). Other jars: hadoop `dc5a22c4...19df`, entityResolution `60ef7cf9...c746`. Prefixes `jars/a57926ac2127/`, `wrappers/a57926ac2127/` |
| 3. New cluster | PASS | `j-07263152U8FLAT14MBPH`, `scholarchain-course-analytics`, state RUNNING at observation (pipeline running), emr-7.14.0. Created 2026-11-24T02:19:31.5Z, ready 02:24:20.1Z (AWS printed -06:00 local: 20:19:31 and 20:24:20). MASTER 1 and CORE 2, all m5.xlarge RUNNING. K11 tag `for-use-with-amazon-emr-managed-policies` = true. IdleTimeout 1800 (get-auto-termination-policy). Managed scaling UnitType Instances, min 2, max 4, max on-demand 4, max core 2. Exactly one active cluster |
| 4. 9443 egress | PASS | `scholarchain-course-emr-master` and `scholarchain-course-emr-core` each have one egress rule, TCP 9443 to 9443. The rule description was not returned by this query (it was seen in attempt 5); the two rules are live |
| 5. Toggles and services | PASS | toggles analytics true, NAT true, runtime false. 0 ECS clusters, 0 Neptune clusters. Course alarms `api-cpu-high`, `embedding-work-dlq-not-empty`, `graph-load-dlq-not-empty`, `neptune-cpu-high` all OK. `Billing_Alarm` ALARM, pre-existing (K5) |
| 6. Cost log | done | cluster ready 2026-11-24T02:24:20Z (EMR billing start), about $0.72 per hour (about $0.83 with NAT and EBS) |

The human reports pipeline execution `pipeline-a57926ac2127-20261124T022643Z` started about 02:26:43Z (not observed by me). Steps were not read this time. `git status --porcelain` showed 0 lines before my write.

## Attempt 7 preflight (plan `p14-ap7-analytics-on-7`, read-only, 2026-11-24T02:40Z)
K20: run 4 was aborted by a manual terminate (the human, cluster `j-07263152U8FLAT14MBPH`), not by a code failure.

Result: PASS on all 7 checks.
1. Plan sha256 PASS: `bf2e69fd5e9c9d3e747b4de91efafc7010fa9b48fcdab5e3c24fbf2cc7fad278` equals the approved value.
2. `.record` PASS: name `p14-ap7-analytics-on-7`, commit `a57926ac21278f58f36499c9116f3ae4b413753a` (equals HEAD), analytics true, runtime false, m5.xlarge, us-east-1, both trees clean, account matches, counts 2 / 0 / 1, created 2026-11-24T02:39:39Z (about 1 minute before the check).
3. `.txt` PASS (grep counts): 1 "will be created" (`module.emr[0].aws_emr_cluster.this`), 1 "must be replaced" (`module.emr[0].aws_emr_managed_scaling_policy.this`), 0 "will be destroyed", m5.xlarge 2, K11 tag 3, 0 IAM, KMS, security group, S3, DynamoDB, Neptune or S3 Vectors addresses. Plan line "2 to add, 0 to change, 1 to destroy."
4. `package-record.json` PASS: tag `a57926ac2127`, commit equals HEAD, tree clean, created 02:14:40Z (unchanged since attempt 6).
5. `git status --porcelain` PASS: 0 lines.
6. Records dir PASS: `deploy-record.json` is attempt 6's PASS (planName `p14-ap7-analytics-on-6`, lastStep done). `pipeline-record.json` is run 4's: runLabel `ap7-tier-small-4`, finalState FAILED, error PipelineStageFailed (consistent with the K20 abort). `upload-record.json` has tag `a57926ac2127` (created 02:26:16Z); the run-5 block reuses it. The human's block should set the deploy, pipeline and upload records aside first.
7. Live state PASS: 0 active EMR clusters, 0 ECS clusters, 0 Neptune clusters. Cluster `j-07263152U8FLAT14MBPH` is TERMINATED, reason USER_REQUEST ("Terminated by user request"), ready 2026-11-24T02:24:20.1Z, EndDateTime 2026-11-24T02:36:23.2Z (AWS printed 2026-11-23T20:36:23.231-06:00). Billed about 12 minutes (0.201 h), about $0.14 (about $0.17 with NAT and EBS).

## Attempt 8 preflight (plan `p14-ap7-analytics-on-8`, read-only, 2026-11-24T05:16Z)
- Plan row 9: `p14-ap7-analytics-on-8`, analytics on / runtime off, 2 / 0 / 1, sha256 `2c790342ce43ca9c94504077c698e870fa90957ee98e9c91ea41fa478ac2a234`.
- K21: the spark module Inputs loads J09 datasets with records 0 as empty frames (commit `3c833877596c`), the fix for run 5's Spark-stage failure.
- Attempt-7 (run 5) cluster `j-00192681NMHWK931VINO` (`scholarchain-course-analytics`, created by plan 7): TERMINATED, reason USER_REQUEST. Created 2026-11-24T02:42:59.7Z, ready 02:47:48.1Z, ended 03:12:12.3Z (AWS printed 20:42:59, 20:47:48 and 21:12:12 at -06:00). Hours from creation 0.487 h (29 min 13 s), about $0.35 at $0.72 per hour. Hours from ready 0.407 h (24 min 24 s), about $0.29 (about $0.34 with NAT and EBS). Run 5 pipeline record: ap7-tier-small-5, FAILED, PipelineStageFailed, 02:48:28Z to 03:09:55Z.
- Run 6 (RUN_LABEL `ap7-tier-small-6`) uploads the new jars with `--upload-only` first (the human's choice).

Result: PASS on all 7 checks.
1. Plan sha256 PASS: `.tfplan` equals the approved value and the record's `plan_sha256` (the approved value is the same string as above).
2. `.record` PASS: name `p14-ap7-analytics-on-8`, commit `3c833877596c4cb3c477d7e016e2e65807a91563` (equals HEAD), image_tag `3c833877596c`, analytics true, runtime false, m5.xlarge, us-east-1, `tree_infra_scripts` and `tree_all` clean, account matches bootstrap, counts 2 / 0 / 1, created_utc 2026-11-24T05:14:43Z (about 2 minutes before my check at 05:16:37Z, inside 12 h).
   - deploy.sh "plan file is newer than its record" (scripts/deploy.sh lines 193 to 195): `plan_mtime=$(stat -c %Y plan)` and `rec_mtime=$(stat -c %Y record)` are whole epoch seconds (fractions truncated), and the check is `plan_mtime -le rec_mtime + 2`, else refuse. Observed: record 1795497283, plan 1795497285. 1795497285 <= 1795497285 is true, so it will not refuse. The margin is zero: a plan file 3 whole seconds newer than the record would refuse. Plan 7 had the same order and passed. The age check (line 197) is `now - rec_mtime <= 12 h`, which passes (about 2 minutes).
3. `.txt` PASS (grep counts): "will be created" 1 (`module.emr[0].aws_emr_cluster.this`), "must be replaced" 1 (`module.emr[0].aws_emr_managed_scaling_policy.this`), "will be destroyed" 0, m5.xlarge 2, K11 tag lines 1 (this plan's grep pattern differs from attempt 7's, which counted 3), 0 IAM, KMS, security group, S3, DynamoDB, Neptune or S3 Vectors action addresses. Plan line "2 to add, 0 to change, 1 to destroy."
4. `package-record.json` PASS: tag `3c833877596c`, commit equals HEAD, tree clean, createdUtc 2026-11-24T05:14:09Z. Spark jar sha256 `16b9e1d67b890634f988b3ecab9ffc2e3a65f9e05024b4011d4a73e70a5bfdcf` (new; the attempt-6 upload held `e98f1383...`), hadoop jar `dc5a22c4...19df` and entity-resolution jar `60ef7cf9...c746` (unchanged).
5. `git status --porcelain` PASS: 0 lines.
6. Records dir PASS (current names): `deploy-record.json` is plan 7's PASS (planName `p14-ap7-analytics-on-7`, lastStep done, 02:42:49Z to 02:48:02Z, commit `a57926ac2127...`). `pipeline-record.json` is run `ap7-tier-small-5`, commit `a57926ac2127...`, finalState FAILED, error PipelineStageFailed, 02:48:28Z to 03:09:55Z. `upload-record.json` is tag `a57926ac2127`, created 02:26:16Z. None of `deploy-record-p14-ap7-analytics-on-7.json`, `pipeline-record-ap7-tier-small-5.json` or `upload-record-a57926ac2127.json` exists yet. The human's block sets all three aside before the deploy.
7. Live state PASS: 0 active EMR clusters, 0 ECS clusters, 0 Neptune clusters. Run 5's cluster as above.

## Attempt 8 cluster (read-only verification, `scholarchain-ro`, observed 2026-11-24T06:10:40Z)
Result: PASS on all checks. No AWS write. The cluster and the execution were not touched.

1. Records dir `/tmp/claude-1001/phase-14-records`:
   - `deploy-record.json`: result PASS, lastStep done, planName `p14-ap7-analytics-on-8`, commit `3c833877596c4cb3c477d7e016e2e65807a91563` (equals HEAD), imageTag `3c833877596c`, approved sha256 `2c790342...a234`, 2026-11-24T05:21:14Z to 05:26:30Z, images empty, smoke NOT-APPLICABLE.
   - `upload-record.json`: tag `3c833877596c`, commit equals HEAD, createdUtc 2026-11-24T05:28:00Z. grep -c counts: `16b9e1d6` 1 (expected 1), `e98f1383` 0 (expected 0), `e9f68079` 1 (expected 1). Prefixes `jars/3c833877596c/` and `wrappers/3c833877596c/`.
   - Set-aside files all exist: `deploy-record-p14-ap7-analytics-on-7.json`, `pipeline-record-ap7-tier-small-5.json`, `upload-record-a57926ac2127.json`.
2. Active cluster `j-07482151A3V1VIUL16XD`, name `scholarchain-course-analytics`, state RUNNING. Created 2026-11-24T05:21:27.7Z, ready 05:26:15.5Z (AWS printed 23:21:27.7 and 23:26:15.5 at -06:00). Release label emr-7.14.0. Instance groups (describe-cluster): MASTER 1 and CORE 2, all m5.xlarge, as expected. A third group, TASK, m5.xlarge, 1 running, was also present, so list-instances shows 4 m5.xlarge instances RUNNING in total (managed scaling min 2, max 4). This is not the expected shape of 1 MASTER and 2 CORE. The extra TASK instance is probably managed scaling. It adds about $0.24 per hour if priced at the $0.72 per 3 instances rate used in this report, which I did not re-derive. Idle auto-termination timeout 1800 s (get-auto-termination-policy). K11 tag `for-use-with-amazon-emr-managed-policies` = true.
3. Steps of the active cluster (UTC only):

| Step | State | Start (UTC) | End (UTC) |
|---|---|---|---|
| j01-dblp-extract | COMPLETED | 05:28:25.5Z | 05:30:20.0Z |
| j02-source-normalize | COMPLETED | 05:30:24.5Z | 05:30:26.7Z |
| j03-exact-identifier-index | COMPLETED | 05:31:23.8Z | 05:32:33.9Z |
| j04-exact-identifier-join | COMPLETED | 05:33:23.0Z | 05:34:23.2Z |
| j07-publication-team | COMPLETED | 05:34:24.7Z | 05:35:22.9Z |
| j08-coauthor-pair-expansion | COMPLETED | 05:35:23.9Z | 05:36:26.0Z |
| j05-blocking-key | COMPLETED | 05:37:24.1Z | 05:39:20.3Z |
| j06-candidate-join | COMPLETED | 05:39:22.8Z | 05:40:06.9Z |
| j09-graph-candidate-export | COMPLETED | 05:40:24.9Z | 05:42:49.0Z |
| entity-resolution | COMPLETED | 05:43:37.6Z | 05:44:33.6Z |
| spark | RUNNING | 05:44:34.6Z | none yet |

   Spark step: RUNNING, started 2026-11-24T05:44:34.6Z (about 26 minutes before observation). Run 5's Spark stage failed; this run has passed J09 and entity-resolution with the K21 build.
4. Live counts: exactly 1 active EMR cluster (the one above), 0 ECS clusters, 0 Neptune clusters.
5. Cost so far, from creation at $0.72 per hour: 05:21:27.7Z to 06:10:40Z is 49 min 12 s, 0.820 h, about $0.59. From ready (05:26:15.5Z) it is 0.74 h, about $0.53. With NAT and EBS about 15 percent higher. The EMR cost of attempts 3 to 7 was about $1.77, so the running total was about $2.36 against the $5 bound (K19), plus NAT. The $0.72 per hour figure is the human's rate and I did not re-derive it for 4 instances.

`git status --porcelain` is 0 lines (checked before my write; rechecked after, see my report).

## Run-6 cluster final state (read-only, `scholarchain-ro`, observed 2026-11-24T16:14Z)
Cluster `j-07482151A3V1VIUL16XD` (attempt 8, run 6): TERMINATED, state change reason USER_REQUEST ("Terminated by user request"). Timeline (AWS printed -06:00, converted to UTC): created 2026-11-24T05:21:27.7Z, ready 05:26:15.5Z, ended 07:02:13.1Z. From creation 1 h 40 m 45 s (1.679 h); from ready 1 h 35 m 58 s (1.599 h). Run 6 pipeline record: runLabel `ap7-tier-small-6`, execution `pipeline-3c833877596c-20261124T052823Z`, 05:28:23Z to 06:45:33Z, finalState FAILED, error PipelineStageFailed, stoppedByScript false.

Instance groups at the end (describe-cluster; all TERMINATED, running 0): MASTER requested 1, CORE requested 2, TASK requested 0, all m5.xlarge. The TASK group is the managed-scaling node. `list-instances` shows four m5.xlarge ON_DEMAND instances (times converted to UTC):

| Group | Count | Created | Ready | Ended | Hours from created | Hours from ready |
|---|---|---|---|---|---|---|
| MASTER `ig-084114037WN2GAXNOTB4` | 1 | 05:21:35.9Z | 05:25:28.5Z | 07:01:09.8Z | 1.659 | 1.595 |
| CORE `ig-04605341NB8UNQWJIXWY` | 2 | 05:21:35.9Z | 05:26:02.3Z | 07:01:09.8Z | 1.659 each | 1.585 each |
| TASK `ig-2MCK6NWCSBPJB` | 1 | 05:42:52.3Z | 05:44:59.7Z | 06:47:36.0Z | 1.079 | 1.044 |

Instance-hours: 6.06 from created (4.98 for MASTER and CORE, 1.08 for TASK), 5.81 from ready. Estimated cost for run 6's cluster: at $0.24 per m5.xlarge-hour (the $0.72 per 3 instances rate used earlier in this report, an estimate I did not re-derive) about $1.45 from created, about $1.39 from ready. The TASK node alone is about $0.26. NAT and EBS are extra and not computed per cluster.

## Image digests and task-definition revisions
None yet. All applies are `--no-push`. ECR repositories `scholarchain-course/{api,worker,loader}` held 0 images at the last check (attempt 4). The package record's local image repository is `scholarchain/services`; check at the push step that deploy.sh maps it to the ECR repositories.

Update (runtime window 1, 2026-11-25; from the deploy records, not re-observed in AWS by me). The runtime-on deploys pushed images. Plan 10 (tag `89712b4e3e39`): `api`, `loader` and `worker` all at digest `sha256:2f44308316df9e69157f0df8d78f881b8e4ef05f74b7f287d39348d201abffdb`. Plan 13 (tag `11ecc73fab98`): all three at digest `sha256:030ace35da1c8e409c57c8613696ff81d3289b60670c77bd11a06dbcd6b111ce`, which equals the local image id recorded in preflight 12. Task-definition revisions: after plan 10, `scholarchain-course-api:1` and `scholarchain-course-worker-service:1`; after plan 13, `scholarchain-course-api:2` and `scholarchain-course-worker-service:2`; the toggles-off deploy record lists revision 2 of both as the "before" state and none after. The loader task definition revisions are not in the records I read. The earlier statement "ECR held 0 images" is superseded for those two tags; I did not re-list ECR (no AWS calls in this update), and I have not verified that the digests in AWS still equal the recorded ones. The toggles-off plan did not destroy ECR (no ECR destroy line, human-approvals.md row 14), so the images should remain; unverified.

Update (runtime window 2, 2026-11-25; observed by me, read-only): tag `bc78a8f4c024` resolves to digest `sha256:c12349c7fb6411ca7112d93ce447c9543bbcd9378800447993e06d47cb84b04f` in all three repositories (`scholarchain-course/api`, `/worker`, `/loader`); the services `api` and `worker-service` run task definitions `scholarchain-course-api:4` and `scholarchain-course-worker-service:4`, and the image tag in each is `bc78a8f4c024`. See "Runtime window 2 (2026-11-25)".

Update (closing, 2026-11-25, OBSERVED): the three ECR repositories, queried by exact name, all still exist (3 of 3). Image counts by `list-images`: `scholarchain-course/api` 11, `/worker` 11, `/loader` 11 (an `imageIds` entry is one tag or digest, so these counts include tag entries and untagged digests; I did not break them down). The toggles-off deploy (`p14-toggles-off-17`) pushed nothing (`--no-push`, images empty in the record). The final task-definition revisions in use before the toggles-off were `scholarchain-course-api:4` and `scholarchain-course-worker-service:4` (deploy record, services before); after the toggles-off no service exists.

## Attempt 9 preflight (plan `p14-ap7-analytics-on-9`, run 7, read-only, 2026-11-24T16:14Z)
Approval: human-approvals.md row 10 (as relayed by the orchestrator): sha256 `57e580f4a45f2492032d00d024d399992f73c7b4ac3dabfdd6f3881b0eb430c7`, commit `2f899a8e90c2e858aff7773d2dd66efd523b5fc1`, region us-east-1, cost bound $9 (K25). Human's summary: 2 to add, 1 to change, 1 to destroy.

Result: PASS on all checks. No AWS write.
1. Tree and commit PASS: `git status --porcelain` empty (0 lines); HEAD `2f899a8e90c2e858aff7773d2dd66efd523b5fc1` equals the approved commit and equals `origin/master` (local ref).
2. Plan and record PASS: sha256 of the `.tfplan` equals the approved value and the record's `plan_sha256`. Record: name `p14-ap7-analytics-on-9`, commit equals HEAD, image_tag `2f899a8e90c2`, `tree_infra_scripts` clean, `tree_all` clean, analytics true, runtime false, m5.xlarge, us-east-1, `account_matches_bootstrap=yes`, line "Plan: 2 to add, 1 to change, 1 to destroy.", created_utc 2026-11-24T16:12:15Z (about 2 minutes old at 16:14:22Z, inside 12 h). deploy.sh mtime rule: record epoch 1795536735, plan epoch 1795536733 (plan 2 s older than the record), so `plan_mtime <= rec_mtime + 2` holds with margin.
3. Plan text grep counts PASS: "will be created" 1, "must be replaced" 1, "will be updated in-place" 1, "will be destroyed" 0, the "Plan: 2 to add, 1 to change, 1 to destroy" line 1, m5.xlarge 2. Resource addresses: created `module.emr[0].aws_emr_cluster.this`; replaced `module.emr[0].aws_emr_managed_scaling_policy.this`; updated in-place `module.workflow.aws_sfn_state_machine.pipeline`. 0 action-header addresses for IAM, KMS, security group, S3, DynamoDB, Neptune or S3 Vectors. (A looser pattern count over the whole text returns 165 lines, which are attribute and reference text, not action headers.) I did not read the in-place diff, so TimeoutSeconds 3600 to 9000 is the human's summary, not observed by me.
4. Live state PASS: caller identity returned a well-formed 12-digit account (`<account-id>`); match with the record's bootstrap account is as the record states (`yes`); I did not compare it against the bootstrap state independently. Active EMR clusters (STARTING, BOOTSTRAPPING, RUNNING, WAITING): none. The state machine `scholarchain-course-pipeline` has 0 RUNNING executions.
5. Run-6 cluster read for the cost log: see "Run-6 cluster final state" above.
6. Package record PASS: tag `2f899a8e90c2` equals the short commit SHA, commit equals HEAD, tree clean, createdUtc 2026-11-24T16:11:49Z, jars named by repository-relative path (hadoop, entity-resolution, spark), no bucket names.
7. Records dir PASS: `deploy-record.json` is plan 8's PASS (planName `p14-ap7-analytics-on-8`, 05:21:14Z to 05:26:30Z, commit `3c833877596c`); `pipeline-record.json` is run `ap7-tier-small-6` (commit `3c833877596c`, FAILED); `upload-record.json` is tag `3c833877596c` (created 05:28:00Z). None of `deploy-record-p14-ap7-analytics-on-8.json`, `pipeline-record-ap7-tier-small-6.json` or `upload-record-3c833877596c.json` exists yet, so the human's `cp -n` lines will create them.

AP7 does not exercise ER fuzzy matching (dblp-only, no enrichment sources).

## Run 7 (ap7-tier-small-7) result (read-only, `scholarchain-ro`, observed 2026-11-24, about 17:2x UTC onward)
No AWS write. Bucket names, `s3://` paths and the account number are redacted (`<account-id>`, `s3://<graph>/...`, `s3://<logs>/...`). The human's report said "RESULT: PASS, pipeline exit=0, Spark graph runs written: 1"; its cluster sentence was an unfilled template, so I checked the cluster first.

### 1. Cluster `j-01516653US0PWGNTJM53`
TERMINATED (checked first). State change reason: code `USER_REQUEST`, message "Terminated by user request". Timeline (AWS printed -06:00; converted to UTC): created 2026-11-24T16:19:25.7Z, ready 16:24:10.9Z, ended 17:21:16.8Z. From creation 1 h 01 m 51 s (1.031 h); from ready 0 h 57 m 06 s (0.952 h). Active EMR clusters (`list-clusters --active`): none (empty list). Idle time: the spark step ended 17:09:33Z, the cluster ended 17:21:16.8Z (about 11.7 minutes with no step).

### 2. Instances and cost
`list-instance-groups` is not a subcommand of this CLI; per-group data comes from `list-instances` (group IDs only). All four are m5.xlarge ON_DEMAND, all TERMINATED. TASK node present: yes (managed scaling). Times in UTC.

| Instance group (role inferred from instance count) | Count | Created | Ready | Ended | Hours from created | Hours from ready |
|---|---|---|---|---|---|---|
| `ig-0250498LURF6MLG4KX1` (MASTER) | 1 | 16:19:34.9Z | 16:23:15.2Z | 17:20:14.1Z | 1.011 | 0.950 |
| `ig-0987380383M84TH5PGBH` (CORE) | 2 | 16:19:34.9Z | 16:23:49.1Z | 17:20:14.1Z | 1.011 each | 0.940 each |
| `ig-2QEFE8OMRF0CL` (TASK) | 1 | 16:47:54.1Z | 16:50:01.0Z | 17:12:46.5Z | 0.415 | 0.379 |

Instance-hours: 3.45 from created (3.03 for MASTER and CORE, 0.41 for TASK), 3.21 from ready. Estimated cost at $0.24 per m5.xlarge-hour (estimate, rate not re-derived): about $0.83 from created, about $0.77 from ready. NAT and EBS are extra.

### 3. Pipeline record and EMR steps
`/tmp/claude-1001/phase-14-records/pipeline-record.json`: schema `pipeline-record@2`, commit `2f899a8e90c2e858aff7773d2dd66efd523b5fc1`, imageTag `2f899a8e90c2`, runLabel `ap7-tier-small-7`, profile `dblp-only`, slice `tier-small`, executionName `pipeline-2f899a8e90c2-20261124T163400Z`, startedUtc 2026-11-24T16:34:00Z, endedUtc 2026-11-24T17:14:26Z (40 m 26 s), finalState SUCCEEDED, stoppedByScript false, error and cause empty. `pipelineRunId` `sc-run:v1:0d87609f6ecf994b3a82e9cda7a160bb2104b65ec4f4b197ce2c09e03190eb1b` (the J09 run). `runIdsFound` holds one ID, the Spark graph run: `sc-run-v1-eab9ab34e0ad26ebb7e4437d3afe1013702754daccef11ecfd292505ebd5f9e8` (one `graphPrefixes` entry, `graph/run=<that ID>/`). `nextStep` in the record: human runs the loader ECS task (storage LoadMain) with the runtime toggle on. The record holds no per-stage step times; those come from EMR `list-steps` (UTC):

| Step | State | Start (UTC) | End (UTC) |
|---|---|---|---|
| j01-dblp-extract | COMPLETED | 16:34:00.4Z | 16:35:55.1Z |
| j02-source-normalize | COMPLETED | 16:35:59.1Z | 16:36:01.2Z |
| j03-exact-identifier-index | COMPLETED | 16:36:59.3Z | 16:38:05.4Z |
| j04-exact-identifier-join | COMPLETED | 16:38:58.5Z | 16:39:54.7Z |
| j07-publication-team | COMPLETED | 16:39:55.7Z | 16:40:51.8Z |
| j08-coauthor-pair-expansion | COMPLETED | 16:40:59.3Z | 16:42:01.4Z |
| j05-blocking-key | COMPLETED | 16:42:02.4Z | 16:44:00.5Z |
| j06-candidate-join | COMPLETED | 16:44:05.0Z | 16:44:45.1Z |
| j09-graph-candidate-export | COMPLETED | 16:45:10.2Z | 16:47:52.2Z |
| entity-resolution | COMPLETED | 16:48:16.8Z | 16:49:12.9Z |
| spark | COMPLETED | 16:49:22.9Z | 17:09:33.0Z (20 m 10 s) |

### 4. Spark per-job timings
The driver `stdout.gz` and `stderr.gz` (application `..._0011`, container `..._000001`, under the cluster's log prefix) hold no per-job duration lines (stdout is 17 `kcore round` lines plus the invariants line; stderr, 223,830 lines, has no `kcore round` or job-name timing lines, only Spark INFO text). The per-job durations are in the run manifest, `timingsMillis`, which is the source below. Run 6's figures are the work order's (the run 6 failed at its k-core job, which was cancelled).

| Job | Run 7 ms | Run 7 s | Run 6 (work order) |
|---|---|---|---|
| job1-canonical | 99,200 | 99.2 | 3 min |
| job2-coauthor-graph | 52,201 | 52.2 | 2 min |
| job3-collaboration-metrics | 15,827 | 15.8 | 1 min |
| job4-components | 218,675 | 218.7 | 18 min |
| job6-communities | 154,638 | 154.6 | 5 min |
| job7-bridges | 12,090 | 12.1 | 1 min |
| job8-kcore | 136,108 | 136.1 | cancelled |
| job5-paths | 346,195 | 346.2 | not given |
| job9-temporal-comparison | 13,981 | 14.0 | not given |
| job10-semantic-summaries | 27,432 | 27.4 | not given |
| job11-exports | 94,885 | 94.9 | not given |

The eleven jobs sum to 1,171,234 ms (about 19.5 min), against the 20 m 10 s spark step. Components dropped from 18 min to 3.6 min, communities from 5 min to 2.6 min, canonical from 3 min to 1.7 min. I do not know why; no cause assessed.

### 5. `kcore round` lines (driver stdout)
17 lines, rounds 2 to 18 (no line for round 1). Rows changed: 78572, 27348, 11878, 5568, 2738, 1340, 716, 458, 286, 182, 112, 58, 26, 14, 8, 4, 0. First three: round 2 78572, round 3 27348, round 4 11878. Last three: round 16 8, round 17 4, round 18 0. The trend falls monotonically, roughly halving each round from round 5 on. Last line: `kcore round 18: 0 rows changed`. The stdout also ends with `run sc-run:v1:eab9ab34...5f9e8, all invariants hold: true`.

### 6. Run manifest (`run-manifest.json`, 37,407 bytes, under `s3://<graph>/graph/run=<graph run ID>/`)
- `job8.rounds` = 18.
- `methods.kcore.method` = "distributed h-index iteration (Lu et al. 2016), checkpointed each round; job8.rounds counts the degree pass plus the h-index sweeps, including the final sweep that changes nothing".
- `metricVersion` `spark-metrics-v1`, `graphVersion` `spark-graph-v1`, `sparkVersion` `3.5.8-amzn-0`, `commitSha` `2f899a8e90c2e858aff7773d2dd66efd523b5fc1`, `stage` `spark-graph`, `runId` equals the graph run ID above. There is no key literally named `SparkVersions`; the field is `sparkVersion`. Inputs: dataset snapshot `dblp.xml.2026-11-01`, J09 run ID equals the record's `pipelineRunId`, ER run ID `sc-run:v1:a396adf187caba223f90b1c3bad537ec5a2bdf479381774c6f37f1fee8a5c657`, `erPolicyVersion` `er-policy-v2`, adjudication cache empty.
- Per-job timings: `timingsMillis`, table above.
- Other observed counters: `job8.maxCoreness[window=2024]` 48, `[window=all]` 48, `job8.rows[window=all]` 146,692.
- Relation check: the manifest defines `job8.rounds` as the degree pass plus the h-index sweeps, including the final sweep that changes nothing. The expected relation is therefore `kcore round` lines + 1 = `job8.rounds`, if the degree pass prints no line and the final no-change sweep prints one. Observed: 17 lines + 1 = 18 = `job8.rounds`. The first line is "round 2", and the last is "round 18: 0 rows changed", which is consistent with that reading. No mismatch. I did not read the source to confirm the degree pass is round 1.

### 7. Next-step inputs
- `load-manifest.json`: exists at the graph run root (`s3://<graph>/graph/run=<graph run ID>/load-manifest.json`), 20,356 bytes, last modified 11:09:31 local (-06:00), i.e. 17:09:31Z. It does NOT exist at `export/load-manifest.json`: the run prefix has no `export/` key at all.
- `semantic-units/collaboration-community.jsonl`: does NOT exist. Of the 2,750 keys under the graph run prefix, 0 contain `jsonl`, and there is no `semantic-units/` prefix. Semantic output is `semantic-summaries/` (Parquet; `_SUCCESS` plus part files for `summaryType=community`, `path`, `researcher` and `work`; 64, 24, 64 and 64 part files). So the K1 embedding input path in the work order does not match what the Spark run wrote. I do not know whether a later step is expected to produce the jsonl; I did not read the loader or embedding code. Line count: not applicable (no file).
- Other run-prefix contents: `run-manifest.json` (37,407 bytes), `load-manifest.json`, and prefixes `communities/`, `components/`, `edges/`, `metrics/`, `neptune/`, `nodes/`, `path-evidence/`, `rejects/`, `semantic-summaries/`.

### Cost row, run 7
See the cost table: about $0.83 EMR (estimate, 3.45 instance-hours from created). Cumulative EMR estimate after run 7: about $3.2 (attempts 3 to 8) plus $0.83, about $4.0, plus NAT (about $1.2 by 17:21Z, estimate), against the $9 bound (K25). Billed delta against the $32.07 baseline: pending.

### Tool and guard notes
- Two guard blocks occurred and I did not work around them: a `grep -E` whose pattern held `.*` as a whole segment (K1 false block) and a command that mentioned `export` after a `|` in a grep pattern (K2 false block). I re-ran the reads with different literal commands. The Grep tool is not available in this session, so I used Bash `grep`.
- Log files were streamed with `aws s3 cp ... -` to `zcat` and written to the session scratchpad by shell redirection, which is a shell write outside the repository; no file under the repository was written through the shell.

## Run 8 (ap7-tier-small-8) result (read-only, `scholarchain-ro`, observed 2026-11-25T00:12Z to 00:19Z)
No AWS write. Bucket names, `s3://` paths and the account number are redacted (`<account-id>`, `s3://<graph>/...`, `s3://<logs>/...`). The human reported: run 8 SUCCEEDED, execution `pipeline-89712b4e3e39-20261124T233146Z`, RESULT PASS, pipeline exit 0, `runIdsFound` one run, `runIdsWithoutPhase6Manifest` empty, and that they terminated cluster `j-00709103MF0AHK3SW79T` right after exit 0. Commit `89712b4e3e3998966dddd40e5d2ebcb1e05fe818` equals HEAD, and `git status --porcelain` showed 0 lines. K26 (an `exports` EMR stage after `spark`; `ExportsMain` writes the load manifest at the run root) and K27 (`ExportsMain` discovers its run through run-manifest inputs, option A) are the decisions behind this run; I did not review them. AFTER-RUN CHECKS 1 to 7 follow. All PASS.

### 1. Cluster `j-00709103MF0AHK3SW79T` (PASS)
State TERMINATED (first read at 00:13Z showed TERMINATING with all instances already TERMINATED; I re-read it at 00:18Z). State change reason code `USER_REQUEST` ("Terminated by user request"). Timeline (AWS printed -06:00; converted to UTC): created 2026-11-24T23:22:52.6Z, ready 23:27:12.4Z, ended 2026-11-25T00:16:56.7Z. From creation 54 m 04 s (0.901 h); from ready 49 m 44 s (0.829 h). Pipeline ended 00:11:07Z, so the cluster ran about 5.8 minutes after it. Active EMR clusters (`list-clusters --active`) after termination: none (empty).

`list-instances` (list-instance-groups is not available; roles inferred from instance count, as before). Four m5.xlarge ON_DEMAND, all TERMINATED, TASK node present (managed scaling):

| Group (role inferred) | Count | Created | Ready | Ended | Hours from created | Hours from ready |
|---|---|---|---|---|---|---|
| `ig-0480425GBXMFEKB1S83` (MASTER) | 1 | 23:23:02.6Z | 23:26:42.5Z | 00:15:53.4Z | 0.881 | 0.820 |
| `ig-03882512U7H3871RNZ2O` (CORE) | 2 | 23:23:02.6Z | 23:26:49.1Z | 00:15:53.4Z | 0.881 each | 0.818 each |
| `ig-YA98VCRX06UC` (TASK) | 1 | 23:46:23.7Z | 23:48:30.5Z | 00:14:21.1Z | 0.466 | 0.431 |

Instance-hours: 3.11 from created (2.64 for MASTER and CORE, 0.47 for TASK), 2.89 from ready. Estimated cost at $0.24 per m5.xlarge-hour (estimate, rate not re-derived): about $0.75 from created, about $0.69 from ready. The TASK node alone is about $0.11. NAT and EBS are extra.

### 2. Pipeline record and EMR steps (PASS)
`/tmp/claude-1001/phase-14-records/pipeline-record.json` (run 8's; run 7's is set aside as `pipeline-record-ap7-tier-small-7.json`): schema `pipeline-record@2`, commit `89712b4e...e818`, imageTag `89712b4e3e39`, runLabel `ap7-tier-small-8`, profile `dblp-only`, slice `tier-small`, executionName `pipeline-89712b4e3e39-20261124T233146Z`, startedUtc 2026-11-24T23:31:46Z, endedUtc 2026-11-25T00:11:07Z (39 m 21 s), finalState SUCCEEDED, stoppedByScript false, error and cause empty. `pipelineRunId` (J09 run) `sc-run:v1:4ea6eb3c736a74eee6825504f2694fef27efdcc5af7b189ccb2aaa1f548cb367`. The stage list in the record has 12 entries, ending `spark`, `exports`. `runIdsFound` holds exactly one ID, `sc-run-v1-9177977c448d5776ba4654f6dbf41e95b8244a404756de1bf298397a5de56f92`. `runIdsWithoutPhase6Manifest` is empty. `graphPrefixes` has 2 entries: this run's `graph/run=sc-run-v1-9177977c...6f92/` and run 7's `graph/run=sc-run-v1-eab9ab34...f9e8/`; only the first is in `runIdsFound`, so discovery selected run 8's run (run 7's graph run still has no `export/`). The record's `nextStep`: the human checks `export/export-report.json` (notExported, export.mentions.*), then runs the loader ECS task with the runtime toggle on.

EMR steps (`list-steps`, UTC; AWS printed -06:00, 6 h added):

| Step | State | Start (UTC) | End (UTC) |
|---|---|---|---|
| j01-dblp-extract | COMPLETED | 23:31:47.7Z | 23:33:34.3Z |
| j02-source-normalize | COMPLETED | 23:33:46.8Z | 23:33:48.9Z |
| j03-exact-identifier-index | COMPLETED | 23:34:49.6Z | 23:35:59.8Z |
| j04-exact-identifier-join | COMPLETED | 23:36:55.9Z | 23:37:54.0Z |
| j07-publication-team | COMPLETED | 23:38:02.0Z | 23:38:56.1Z |
| j08-coauthor-pair-expansion | COMPLETED | 23:39:07.7Z | 23:40:11.8Z |
| j05-blocking-key | COMPLETED | 23:40:55.8Z | 23:42:53.9Z |
| j06-candidate-join | COMPLETED | 23:42:59.4Z | 23:43:41.5Z |
| j09-graph-candidate-export | COMPLETED | 23:44:03.6Z | 23:46:23.6Z |
| entity-resolution | COMPLETED | 23:46:58.2Z | 23:47:54.3Z |
| spark | COMPLETED | 23:48:00.8Z | 00:06:44.9Z (18 m 44 s) |
| exports | COMPLETED | 00:06:49.9Z | 00:10:06.0Z (3 m 16 s) |

All 12 steps COMPLETED. The exports step ran 3 m 16 s, and the driver reported 175,207 ms of work.

### 3. State machine (PASS)
State machine `scholarchain-course-pipeline` (ARN not printed) now has 14 states, StartAt `J01DblpExtract`: `J01DblpExtract`, `J02SourceNormalize`, `J03ExactIdentifierIndex`, `J04ExactIdentifierJoin`, `J07PublicationTeam`, `J08CoauthorPairExpansion`, `J05BlockingKey`, `J06CandidateJoin`, `J09GraphCandidateExport`, `EntityResolutionStage`, `SparkStage`, `ExportsStage`, `PipelineSucceeded`, `PipelineFailed`. `EntityResolutionStage.Next` = `SparkStage`. `SparkStage`: TimeoutSeconds 9000, `Next` = `ExportsStage`. `ExportsStage`: Task, TimeoutSeconds 1800, `Next` = `PipelineSucceeded`. Every other Task state has TimeoutSeconds 3600.

### 4. Exports step driver stdout (PASS)
The step's own log prefix holds only `controller.gz` and `stderr.gz` (no `stdout.gz`), because the step submits in YARN cluster mode. The driver output is in application `application_..._0012`, container `..._000001`, `stdout.gz` (application 0011 is the spark step). Its full content is two lines:
- `exports: discovered run root s3://<graph>/graph/run=sc-run-v1-9177977c448d5776ba4654f6dbf41e95b8244a404756de1bf298397a5de56f92`
- `exports of run sc-run:v1:9177977c448d5776ba4654f6dbf41e95b8244a404756de1bf298397a5de56f92: 1043 files, all invariants hold: true, 175207 ms`

The discovered run is the expected `sc-run-v1-9177977c...6f92`. Error and warning lines: 0 in stdout. The driver container's `stderr.gz` has 0 ERROR or Exception lines and 41 WARN lines: 38 `WindowExec: No Partition Defined for Window operation! Moving all data to a single partition`, 1 `YarnSchedulerEndpoint: Attempted to request executors before the AM has registered`, 1 `SparkStringUtils: Truncated the string representation of a plan since it was too large`, 1 `DAGScheduler: Broadcasting large task binary`. The step-level `stderr.gz` shows the spark-submit client with a WARN `OpensslCipher: Failed to load OpenSSL Cipher` and its stack trace (`UnsatisfiedLinkError` on `NativeCodeLoader.buildSupportsOpenssl`, a Hadoop native-library warning that did not stop the step). The 38 WindowExec warnings mean a Window without a partition key moves all its data to one task; the export did not fail on it, and I did not locate which window.

### 5. Spark step and run manifest (PASS)
`run-manifest.json` (37,408 bytes) of run `sc-run:v1:9177977c448d5776ba4654f6dbf41e95b8244a404756de1bf298397a5de56f92`: schemaVersion 1, stage `spark-graph`, `job8.rounds` = 18, `metricVersion` `spark-metrics-v1`, `graphVersion` `spark-graph-v1`, `sparkVersion` `3.5.8-amzn-0`, `commitSha` `89712b4e3e3998966dddd40e5d2ebcb1e05fe818` (equals HEAD), `allInvariantsHold` true, `invariantFailures` has no nonzero entry (`job8.corenessAboveDegree` 0, `job8.nodesWithoutCoreness` 0). The driver stdout of the spark step (application 0011) has 17 `kcore round` lines (round 2 78572, round 3 27348, round 4 11878, ..., last `kcore round 18: 0 rows changed`), so 17 + 1 = 18 = `job8.rounds`, as in run 7 (identical first three values). It ends with `run sc-run:v1:9177977c...6f92, all invariants hold: true`. `job8.maxCoreness` 48 for windows 2024 and all; `job8.rows[window=all]` 146,692.

`timingsMillis` (ms and s), with run 7 for comparison:

| Job | Run 8 ms | Run 8 s | Run 7 s |
|---|---|---|---|
| job1-canonical | 102,856 | 102.9 | 99.2 |
| job2-coauthor-graph | 52,668 | 52.7 | 52.2 |
| job3-collaboration-metrics | 14,661 | 14.7 | 15.8 |
| job4-components | 195,287 | 195.3 | 218.7 |
| job6-communities | 135,975 | 136.0 | 154.6 |
| job7-bridges | 10,422 | 10.4 | 12.1 |
| job8-kcore | 124,081 | 124.1 | 136.1 |
| job5-paths | 320,860 | 320.9 | 346.2 |
| job9-temporal-comparison | 13,558 | 13.6 | 14.0 |
| job10-semantic-summaries | 23,504 | 23.5 | 27.4 |
| job11-exports | 91,512 | 91.5 | 94.9 |

The eleven jobs sum to 1,085,384 ms (18.1 min), against the 18 m 44 s spark step.

### 6. Run root contents (PASS, two notes)
Run root (`s3://<graph>/graph/run=sc-run-v1-9177977c...6f92/`): prefixes `communities/`, `components/`, `edges/`, `export/`, `metrics/`, `neptune/`, `nodes/`, `path-evidence/`, `rejects/`, `semantic-summaries/`; objects `load-manifest.json` (337,872 bytes), `load-manifest.phase6.json` (20,356 bytes, the same size as run 7's former `load-manifest.json`), `run-manifest.json`. `export/` holds `evidence/`, `neptune/`, `semantic-units/` and `export-report.json` (3,475 bytes); 1,044 objects, 1,200,245,350 bytes in total.

- `load-manifest.json`: schemaVersion 2 (as required), `runId` and `derivedFromRunId` both `sc-run:v1:9177977c...6f92`, `exportVersion` `spark-exports-v1`, `graphVersion` `spark-graph-v1`, `metricVersion` `spark-metrics-v1`, snapshot `dblp.xml.2026-11-01`, `allInvariantsHold` true, 23 export invariant counters all 0. Entries per store: `neptune` 14 (loadOrder `vertices`, `edges`), `dynamodb` 0 (a note: Spark writes no file; EntityLinkCache loads the Phase 5 assignments), `s3` 1024 (evidence shards), `s3Vectors` 5; 1,043 entries in total (the exports step's "1043 files"). Every one of the 1,043 entry paths starts with `export/` (checked per store). The only other path-like field is `phase6Manifest.path` = `load-manifest.phase6.json`, by design.
- `load-manifest.phase6.json`: exists, schemaVersion 1, runId equals the run ID. `load-manifest.json` records its sha256 (`13c60d04...ba69`) and schemaVersion 1; I did not recompute the hash.
- Note 1: `notExported` is in `load-manifest.json` (3 entries), not in `export/export-report.json`, whose keys are `runId`, `exportVersion`, `sparkVersion`, `counters`, `invariantFailures`, `allInvariantsHold`, `timingsMillis` (no `notExported` key). The three `notExported` entries, in full: label `HAS_TOPIC`, kind edge, reason "the run's table has no rows", evidence `edges/type=has-topic`; label `Topic`, kind vertex, reason "the run's table has no rows", evidence `nodes/type=topic`; label `SUPPORTED_BY`, kind edge, reason "needs TextChunk nodes, which Phase 8 creates", evidence "Phase 7 decision L6".
- `export/export-report.json`: runId equals the run ID, `exportVersion` `spark-exports-v1`, `allInvariantsHold` true, 23 invariant keys all 0. `export.mentions`: `exported` 250,678; `inAssignments` 281,190; `notExportedBecauseTheyAreTheirOwnResearcherVertex` 30,512; `withoutNameKey` 0 (250,678 + 30,512 = 281,190). Other counts: `export.evidence.files` 1,024; `export.publishedIn.worksWithVenueIdNotInVenueTable` 0; `export.units.idsWithoutVertex[type=paper-abstract,column=venueId]` 0; `export.units.total` 9,550 (`collaboration-community` 500, `collaboration-path` 50, `paper-abstract` 4,000, `researcher-profile` 4,000, `topic-institution-summary` 1,000). The load manifest's counters add vertices (AuthorMention 250,678; DatasetSnapshot 1; Institution 19,264; Researcher 146,692; Venue 362; Work 56,345) and edges (AFFILIATED_WITH 43,316; AUTHORED 281,190; COAUTHORED_WITH 1,254,930; DERIVED_FROM 56,345; PUBLISHED_IN 56,345; RESOLVES_TO 250,678). `timingsMillis` (ms): export-build 3,847; export-count 37,830; export-csv 30,502; export-evidence 19,522; export-invariants 9,840; export-mentions 12,318; export-units 22,729; export-units-build 1,150; export-units-invariants 11,485.
- Note 2 (comparison with run 7): the Run 7 section above reports that run's `load-manifest.json` as schemaVersion not checked and size 20,356 bytes, at the run root with no `export/`. Run 8's `load-manifest.phase6.json` has the same size (20,356), consistent with the phase 6 manifest being kept under its new name; I did not compare content.

`export/semantic-units/` (the objects, bytes and line counts, counted by streaming each file through `wc -l`):

| File | Bytes | Lines |
|---|---|---|
| `collaboration-community.jsonl` | 719,702 | 500 |
| `collaboration-path.jsonl` | 142,278 | 50 |
| `paper-abstract.jsonl` | 4,700,479 | 4,000 |
| `researcher-profile.jsonl` | 10,399,785 | 4,000 |
| `topic-institution-summary.jsonl` | 1,605,302 | 1,000 |

`collaboration-community.jsonl` exists with 500 lines (it matches `export.units[type=collaboration-community]` 500; the K1 embedding input path that was missing in run 7 now exists). `export/neptune/vertices`: 6 files, 140,720,757 bytes. `export/neptune/edges`: 8 files, 732,903,283 bytes (14 in all, matching the load manifest). `export/evidence/coauthor`: 1,024 shard files (`shard=0000.jsonl` and on), 309,050,289 bytes.

### 7. Cost (PASS, estimates)
- Run 8 cluster: about $0.75 from created (3.11 instance-hours), about $0.69 from ready (2.89), at $0.24 per instance-hour (rate not re-derived).
- NAT and Elastic IP: about $0.05 per hour. The orchestrator's cost log (read only) says about $5.6 before run 8 (line 43: "$5.36 after run 7, plus NAT since 18:00Z", as of about 23:20Z). From 23:20Z to the cluster end at 00:17Z NAT adds about $0.05. NAT since 2026-11-24T18:00Z to 00:17Z is about 6.3 h, about $0.31; this and the earlier $5.36 are the orchestrator's figures. NAT is still on (no plan has removed it).
- Estimated phase total after run 8: about $5.6 + $0.75 + $0.05 = about $6.4 of the $9 bound (K25), or about $6.3 using the from-ready figure. NAT keeps costing about $0.05 per hour until a plan removes it. Billed delta against the $32.07 baseline: not measured.

### Tool and guard notes (run 8)
- No guard block occurred. One command of mine echoed the `LogUri` with an `s3n://` scheme that my `sed` did not mask, so the logs bucket name (with the account number in it) appeared once in my own tool output. Nothing was written to a file, and it is not recorded here.
- Bucket names were held in shell variables and masked in output. Logs and manifests were streamed with `aws s3 cp ... -` to `zcat` or a Python reader (no shell write, no scratchpad file this time). No `scholarchain` profile, `~/.aws` read or raw plan `.txt` read.
- The arithmetic (instance-hours, durations) was done by hand and not by a tool; the 0.01 level could differ.

## Runtime window 1 (2026-11-25)
Source and limits. Everything in this section comes from local files: the deploy and smoke records in `/tmp/claude-1001/phase-14-records/` (read by me), the phase-14 decision, approval and cost logs, and the agent and review reports listed in the work order. By the overnight work order I made no AWS call, ran no deploy, no smoke and no script in this update, so I did not re-observe anything below in AWS. Items the records do not show are marked "not read" or "unverified". Bucket names, endpoints, ARNs, the API URL and the account number are not recorded (`<account-id>`).

### Sequence
1. Run 8 finished at 00:11:07Z (cluster ended 00:16:56.7Z). Plan 10 (`p14-ap7-runtime-on-10`, analytics off, runtime on; sha256 `d25b4cb6...c268`; 28 to add, 0 to change, 2 to destroy) was approved by the human (human-approvals.md row 12) at `89712b4e3e39`. The orchestrator's check matched the sha256, the record (HEAD, both trees clean, analytics false, runtime true, created 00:41:59Z) and the plan text counts (28 created, 0 replaced, 0 in-place, 2 destroyed). The human skipped step 5 (`plan-chunks` and `load-chunks`), so SUPPORTED_BY stays not loaded.
2. Preflight 11 (my report, summarised from decisions.md): PASS on all six items, including the two secrets present with an AWSCURRENT version (`describe-secret` only, no value read). Disclosure: in that preflight I printed unmasked ECR repository names, one of which (a CDK bootstrap repository) contains the account number, against an explicit order to use `--query` projections only, and I repeated the number in my report text. The archive copy is redacted to `<account-id>`. Nothing in this report carries it. The rule for later work orders: AWS listings only through `--query` projections that return counts or fixed fields, never names.
3. Plan 10 deploy (human, `deploy.sh`, 00:45:55Z to 01:06:06Z): result DEPLOYED-SMOKE-FAILED (deploy exit 5 as predicted), lastStep done. Images pushed (digest `sha256:2f443083...bffdb`), services `api:1` (desired 1, running 1) and `worker-service:1` (desired 0, running 0), both rollout COMPLETED. Smoke (health-only, record createdUtc 01:06:06Z): `healthz` PASS (status 200); `readyz` FAIL (status 503, reason code `GRAPH_UNAVAILABLE`); checks 3 to 5 (query, evidence, idempotency) SKIP (health-only); `invalid-json` PASS (status 400, code `INVALID_JSON`). This is the expected pre-load state: `/readyz` returns 503 GRAPH_UNAVAILABLE until a DatasetSnapshot vertex is loaded (agent-report-service-engineer-readyz.md, via decisions.md). It was not a rollback reason.
4. Loader attempt 1 (human, ECS task, `load`; time of day not in the sources I read): the S3 and DynamoDB stages LOADED. `load#neptune#vertices` FAILED with "StartLoaderJob failed: Unable to execute HTTP request: Read timed out", and no load ID came back.
5. Cause (the human's read-only diagnosis, decision K29): the Neptune security group had no egress rules, so Neptune could not reach S3 for the bulk loader. The S3 gateway endpoint was on the Neptune subnets' route table, the bulk-load role was ACTIVE on the cluster, and Neptune CPU was flat at about 14 percent, so no load job was running. Fix: `aws_vpc_security_group_egress_rule.neptune_to_s3`, tcp 443 to the S3 gateway endpoint's prefix list only. code-reviewer: APPROVE, no findings (review-report-k29.md). Committed by the human as `cd85ede` and packaged. Fallback if the fix could not be deployed within about 1.5 hours: toggles-off.
6. Plan 12 (at `cd85ede`; sha256 begins `fb752217...`): 6 to add, 3 to change, 5 to destroy against the expected 5 / 2 / 4. The extras were a Cloud Map service replacement (the provider's perpetual `health_check_custom_config` diff, `# forces replacement`) and an in-place update of the API Gateway integration. AWS refuses to delete a Cloud Map service that has a registered instance (the running api task), so the apply would likely have failed partway. The human did not approve plan 12 (K30, about 01:40Z, 19:44 local). It was never applied and produced no deploy record. Fix: `lifecycle { ignore_changes = [health_check_custom_config] }` (one file, 5 insertions), code-reviewer APPROVE with no findings (review-report-k30.md), committed as `11ecc73fab98`. Time limit set by the human: if plan 13 was not ready by about 04:00Z (22:00 local), switch to toggles-off. It was ready in time.
7. Plan 13 (`p14-k30-runtime-on-13`, sha256 `c171a770...7d93`, 5 / 2 / 4) approved by the human at about 01:50Z (row 13). The orchestrator's check: sha256 equal, record at HEAD with both trees clean, created 01:48:21Z, action lines 1 created (`neptune_to_s3`), 4 "must be replaced" (ECS task definitions), 2 updated in place (ECS services), 0 for Cloud Map, API Gateway, IAM or any other Neptune item. Preflight 12 (my report): BLOCKED-ON for items my role cannot run (record age and file times need `stat` and `date`, local image comparison needs `docker`, grep counts on the plan text); everything else PASS (sha256 equals the approval and the record, commit, HEAD and origin/master all `11ecc73fab98...`, tree 0 lines, runtime true, 5 / 2 / 4; ECS 1 cluster and 2 services, api 1/1 and worker 0/0; Neptune 1 cluster available; 0 active EMR; 1 NAT available; all five `deploy.sh` flags exist). I also flagged that `SCHOLARCHAIN_STATE_BUCKET` had to be exported in the human's shell. The orchestrator closed the open items and the human deployed.
8. Plan 13 deploy (human, 01:51:43Z to 01:55:22Z): DEPLOYED-SMOKE-FAILED, lastStep done. Images pushed (digest `sha256:030ace35...11ce`), services `api:2` (desired 1, running 1, rollout IN_PROGRESS at record time) and `worker-service:2` (desired 0, running 0, COMPLETED). Smoke (health-only, record createdUtc 01:55:22Z): identical to plan 10's: `healthz` PASS 200; `readyz` FAIL 503 GRAPH_UNAVAILABLE; 3 SKIP; `invalid-json` PASS 400 `INVALID_JSON`. Same expected reason (no graph loaded yet); not a rollback reason.
9. Loader attempt 2 (human, `load --manifest M --stores neptune --reload`, edge wait raised to 10800 s through the container environment; ledger stage `load#neptune#vertices#attempt2`): K29 worked, the load started and Neptune CPU rose to 98 percent. It FAILED with LOAD_CANCELLED_DUE_TO_ERRORS and OUT_OF_MEMORY_ERROR on `Researcher-00000.csv`. The instance is db.t4g.medium and the loader parallelism was MEDIUM (the default).
10. Loader attempt 3 (human, same command with the container environment `SCHOLARCHAIN_NEPTUNE_LOADER_PARALLELISM=LOW`): FAILED the same way, with OUT_OF_MEMORY_ERROR on `Researcher-00000.csv` after only 92,976 records (about 1 minute of load).
11. Evidence (the human's read-only checks, decision K31): `Researcher-00000.csv` is 60 MB, 146,692 rows, longest row 643 characters, 56 properties per row, so it is not a data-shape problem. Neptune FreeableMemory on db.t4g.medium: about 600 MB idle before the load, about 160 MB during attempt 2, about 240 MB after attempt 2 and never recovered. Attempt 3 therefore started nearly out of memory. Conclusion: the instance is too small for the bulk loader.
12. Decision K31 (the human): stop tonight. Plan 14 (`p14-toggles-off-14`, sha256 `40af5b2f...4260`, 0 / 0 / 31) was approved at about 02:30Z (row 14). The orchestrator's check: sha256 equal, record at HEAD with both trees clean, created 02:28:04Z, tfplan 2 s older than the record, 0 created, 0 replaced, 0 in place, 31 destroyed (neptune 9, network 3, runtime_compute 19), no destroy for S3, DynamoDB, S3 Vectors, ECR, Secrets Manager, KMS, VPC endpoints or CloudTrail. Preflight 13 (my report, AWS state check only, COMPLETE): 1 ECS cluster, 1 RUNNING task (service-owned, the api), 0 standalone tasks, 2 services (one 1/1, one 0/0), 1 Neptune cluster available with DeletionProtection False, 0 active EMR, 1 NAT available, `--no-push` allowed for a runtime-off plan, and a runtime-off deploy does not fail on smoke. I flagged that destroying the Neptune cluster is irreversible and that I had not checked whether a final snapshot is taken. The orchestrator's prediction from the code: no final snapshot, deletion protection off. The base stateful resources are kept.
13. Toggles-off deploy (human): PASS, lastStep done, 02:31:05Z to 02:42:28Z, 31 destroyed, services before `api:2` and `worker-service:2` (COMPLETED), after none, images empty, smoke NOT-APPLICABLE. The records directory's `deploy-record.json` (which I read) is this record.

### Steps not reached
- The Neptune load (vertices and edges); the new `Researcher-00000.csv` problem blocks vertices. No vertex or edge loaded; the Neptune cluster that held the partial load was destroyed by the toggles-off.
- Embedding (K1): needs the graph loaded first.
- The full smoke (query, evidence, idempotency): skipped by design in both health-only smokes, and impossible with no graph.
- Step 5 `load-chunks`: skipped by the human's choice (optional; adds Neptune provenance; not needed for retrieval or the smoke).

### State at the end of the window
Per the cost log (about 02:45Z) and the toggles-off deploy record, nothing is left running: no EMR cluster, no NAT or Elastic IP, no Neptune, no ECS. I did not re-check this in AWS. What remains is the base stack (buckets, tables, ECR, IAM, S3 Vectors, queues, observability, budget, two secrets). The RunLedger is in DynamoDB (base) and survived the toggles-off; its latest `load#neptune#vertices` attempt is FAILED, so the next load needs `--reload` for the neptune store only (a plain `load --stores s3,dynamodb,neptune` would refuse vertices, and `--reload` on all stores would redo about 888k conditional EntityLinkCache puts).

### Cost, runtime window 1 (estimates from the cost log, not billed)
Runtime window about 1.95 h (plan 10 deploy start 00:45:55Z to toggles-off end 02:42:28Z). No EMR cluster ran in the window.

| Item | Estimate |
|---|---|
| Neptune instance db.t4g.medium, 1.95 h at $0.0930 | about $0.18 |
| T4g CPU credits at $0.15 per vCPU-hour (two loads at about 98 percent CPU) | about $0.05 to $0.10 |
| Neptune storage and I/O for the partial loads | about $0.05 to $0.10 |
| Fargate (api and three loader tasks) | about $0.10 |
| NAT and Elastic IP, about 00:30Z to 02:42Z | about $0.11 |
| API Gateway | negligible |
| Window total | about $0.5 to $0.6 |

Running total after runtime window 1 (estimates, about 02:45Z on 2026-11-25): about $6.9 to $7.0 of the $9 bound (K25). That is the $6.4 after run 8 plus about $0.55. The billed delta against the $32.07 baseline is not measured.

Neptune prices, us-east-1, on-demand, from the AWS Price List bulk file for Amazon Neptune (publicationDate 2026-09-11T12:44:56Z), read by the orchestrator, not by me:

| Item | Standard storage | I/O-Optimized | SKU (Standard) |
|---|---|---|---|
| db.t4g.medium | $0.0930 per hour | $0.125 per hour | CH3E3XZENXTF7AHY |
| db.r6g.large | $0.3287 per hour | $0.443 per hour | RVRXTXGRCHV39AZZ |
| db.r6g.xlarge | $0.6574 per hour | $0.887 per hour | W38MRFKT79RH7B3Y |
| db.r5.large | $0.348 per hour | n/a | 77XZSBWY6ZNKFUCD |
| Serverless | $0.1608 per NCU-hour | (not read) | SF9ZZCJF4JWET3V5 |
| T4g CPU credits | $0.15 per vCPU-hour | | HHNN6DNEKSZWXSB6 |

Storage is $0.10 per GB-month and I/O $0.20 per million requests for Standard (Neptune pricing page examples). Corrections recorded in the cost log: earlier estimates used about $0.07 per hour for db.t4g.medium (it is $0.093) and about $0.29 per hour for db.r6g.large (it is $0.3287); the $0.29 in agent-report-infra-engineer-k31-neptune-sizing.md was marked unverified there.

Tomorrow's load window on db.r6g.large (about 3 h of runtime: deploy, load, embedding, smoke, toggles off): Neptune about $1.0, plus NAT, Fargate and I/O about $0.4, about $1.4. The phase would then end at about $8.3 to $8.5 of the $9 bound.

### Next (tomorrow's db.r6g.large load window)
Order set by the human (K31, K32), no edits were made tonight:
1. infra-engineer (K31): expose `neptune_instance_class` (allowlist db.t4g.medium and db.r6g.large, default db.t4g.medium), wire it to the Neptune module, and add an allowlisted `plan.sh --neptune-instance-class` flag recorded in the signed plan record.
2. storage-engineer (K32): `--confirm-no-neptune-job` lifts the reload block only for an unknown load ID (`BulkLoadIdNotFoundException`, HTTP 404, matched by SDK exception type), never for timeouts, network or auth errors, Queued or InProgress; four tests.
3. `sbt check`, code-reviewer review, the human's commit, package.
4. A runtime-on plan with db.r6g.large, then my preflight (read-only, the same checks as preflights 11 to 13) and the human's deploy. The deploy will end DEPLOYED-SMOKE-FAILED again (exit 5) until a DatasetSnapshot vertex is loaded.
5. Loader: `load --manifest M --stores neptune --reload --confirm-no-neptune-job` (a fresh cluster is empty, and the ledger's latest vertices attempt is FAILED), with the loader parallelism and edge wait environment as the human decides.
6. Health smoke, embedding (K1), full smoke, this report, then toggles off.

Open items for the preflight next time: whether the new work-in-progress changes are in a clean committed tree (the tree must be clean; at the start of this task `git status` listed modified Terraform, storage and `plan.sh` files and a new storage test, which is the K31 and K32 work I did not inspect); the final-snapshot behaviour of a Neptune destroy; and which `plan.sh` flag value the human approves.

## Runtime window 2 (2026-11-25)
Source and limits. Marked per item as OBSERVED (I ran a read-only call or read a file in this update, `AWS_PROFILE=scholarchain-ro`) or REPORTED (the human's or orchestrator's statement in the work order; I did not see the command output). The human ran every AWS write. The human did not paste the deploy outputs to the orchestrator, so the deploy exit codes below are "not reported" unless stated. Account number, bucket names, ARNs, endpoints and the API URL are not recorded. I did not re-read the decision, approval or preflight files for this update beyond the work order's summary; their contents are as relayed by the orchestrator.

### Commits (REPORTED, HEAD OBSERVED)
| Commit | Content |
|---|---|
| `0c8921f` | K31 (Neptune instance class allowlist, `plan.sh` flag, cleanup keeps the live class) and K32 (reload lifts only on `BulkLoadIdNotFoundException` with `--confirm-no-neptune-job`) |
| `bc78a8f` | K33 (storage-engineer): Neptune's HTTP 400 "The load with id = <id> does not exist" (`InvalidParameterException` or `BadRequestException`) mapped to `GraphLoadNotFound`; refusal text names class, status and error code. Image tag `bc78a8f4c024` is this commit |
| `066ef74` | K34 (infra-engineer): `scripts/smoke-test.sh --aws` signs with an in-script SigV4 signer; offline `--self-test`. Script only, no redeploy. OBSERVED: `git rev-parse HEAD` = `066ef7474d2f864748af9a68a6969b7a22508f30`, `git status --porcelain` empty at the start of this update |

### Plans and deploys (REPORTED)
| Plan | Approval and preflight | add / change / destroy | sha256 | Deploy outcome |
|---|---|---|---|---|
| `p14-k31-runtime-on-15`, commit `0c8921f`, writer db.r6g.large | approval 15, preflight 14 PASS | 31 / 0 / 0 | `9475b72c3ee98ccc225ae1714c17c0d65d4f5cc558b3383c7d07fb8db8842341` | deployed with `--smoke-health-only`. Expected exit 5 (`/readyz` 503 with an empty graph). Exit code: not reported (deploy output not pasted) |
| `p14-k33-runtime-on-16`, commit `bc78a8f` | approval 16, preflight 15 PASS | 4 / 2 / 4 (task definitions replaced; `api` and `worker-service` updated in place) | `9fe6b71101e818afe79f005557f7468edd1da28c37daa80d45d0f966b71399d2` | deployed. Expected exit 5 per the work order. Exit code: not reported. I did not read the deploy records |
| `p14-toggles-off-17` | not yet | not yet known | not yet known | PENDING |

I did not run the preflights 14 and 15 recorded here as PASS; they are in `agent-report-deploy-engineer-s3-preflight-14.md` and `-15.md` as relayed by the orchestrator (REPORTED). I did not verify the sha256 values above against plan files in this update.

Update (closing): `p14-toggles-off-17` is no longer pending. Its outcome is PASS, see "Runtime window 2 closing" below. The "not yet" and "PENDING" cells in the table above are left as originally written.

### K33 and K34 (REPORTED)
- K33: loader attempt 4 (the first on the fresh db.r6g.large cluster) was REFUSED. The fresh cluster answered the old load ID with HTTP 400 "does not exist", not the 404 that the K32 matcher expected, so the reload block was not lifted. Cause: a gap in the K32 matcher against Neptune's real answer. Fix: K33 in `bc78a8f` (map the 400 "load with id = <id> does not exist" to `GraphLoadNotFound`, refusal text names class, status and error code). Plan 16 rolled the new image to the services; the loader task definition was also replaced (4 task definitions).
- K34: full smoke checks 3 (query) and 4 (evidence) failed with HTTP 403 from API Gateway, because curl 7.81 `--aws-sigv4` mis-signed paths containing `%3A`. Fix: an in-script SigV4 signer in `scripts/smoke-test.sh` (double-encoded canonical URI for execute-api), committed as `066ef74`, script only, no redeploy. The human reports `--self-test` exit 0.

### Load and embedding (REPORTED)
The human ran the Neptune load (runbook step 5, work order wording) and K1 embedding (step 7) after plan 16. I have no logs of them: item 6 of this work order (the loader log lines) was NOT run, see "Loader log check" below. So the loader attempt number, the LOADED or FAILED states and the verification counts line are NOT verified by me and not reported to me. Indirect evidence only: `/readyz` returns 200 in the smoke record below, and the report's earlier contract is that `/readyz` stays 503 until a DatasetSnapshot vertex is loaded, so a DatasetSnapshot vertex is reachable by the API. That is an inference, not a load verification.

Update (closing): the load and embedding lines below were supplied by the orchestrator in the closing work order. They are OBSERVED BY THE ORCHESTRATOR (read-only, bucket hosts masked) on 2026-11-25 from the loader and worker CloudWatch log groups. I did not read these log groups and have not verified the lines; I record them as given. They supersede the "NOT verified" sentence above as the load and embedding record, with the source attribution stated.
- 17:48:59Z `load#neptune#vertices`: REFUSED (K32 rule; GetLoaderJobStatus answered HTTP 400 "The load with id = 8ce78e1c-... does not exist"). This is the K33 trigger.
- 21:29:21Z manifest ok (run `sc-run:v1:9177977c448d5776ba4654f6dbf41e95b8244a404756de1bf298397a5de56f92`; 1043 files checked).
- 22:27:22Z `load#neptune#vertices#attempt4`: LOADED, load `fac150e9-5003-47c8-8864-5d626f614a07`, totalRecords=8306611. `load#neptune#edges`: LOADED, load `5b6a4038-b4aa-40ef-a3d4-95544b8fcc46`, totalRecords=19796466. Verification: counts 12/12 equal, edges sampled 200, checked 200, failures 0. `load#neptune#verify`: LOADED. About 58 minutes on db.r6g.large, no OUT_OF_MEMORY.
- 22:34:25Z worker embed run (K1, `collaboration-community.jsonl` only): index `collaboration-community-v1` units=500 embedded=500 written=500 rejected=0 failedUnits=0 notReached=0 tokens=117882, elapsed 46 s, result: OK (exit 0).
- The API Gateway access log group (`/scholarchain-course/apigw`) with K34's 403 lines was destroyed by the toggles-off; those lines are not preserved.

### Smoke (OBSERVED from the record; the run itself REPORTED)
The human reports step 8 full smoke PASS, smoke exit 0. I read `/tmp/claude-1001/phase-14-records/smoke-record.json` (newest of `smoke-record*.json`; `/tmp/scholarchain-records` has none; file mtime 2026-11-25 16:51:39 local, createdUtc below). Fields printed only; the URL field was not printed.
- schema `smoke-record@1`, mode `aws`, healthOnly false, commit `066ef7474d2f864748af9a68a6969b7a22508f30` (equals HEAD, so the K34 script), createdUtc 2026-11-25T22:51:39Z, overall result PASS.
- Check 1 `healthz` PASS (status=200). Check 2 `readyz` PASS (status=200). Check 3 `query` PASS (status=200, answerStatus=VERIFIED). Check 4 `evidence` PASS (status=200). Check 5 `idempotency` PASS (status=200, `Idempotent-Replayed=true`). Check 6 `invalid-json` PASS (status=400, code=INVALID_JSON). 6 of 6 PASS.
- I did not run `scripts/smoke-test.sh` or its `--self-test`; the exit 0 of both is REPORTED.

### Live verification (OBSERVED, `AWS_PROFILE=scholarchain-ro`, 2026-11-25 after the 22:51Z smoke)
1. ECR (repositories `scholarchain-course/api`, `/worker`, `/loader` queried by exact name): image tag `bc78a8f4c024` resolves to digest `sha256:c12349c7fb6411ca7112d93ce447c9543bbcd9378800447993e06d47cb84b04f` in all three repositories (one image, three tags; same pattern as earlier windows). The tag equals the commit `bc78a8f` that K33 shipped. The digest was not compared to a local build in this update.
2. Task definitions in use: service `api` runs `scholarchain-course-api:4`, service `worker-service` runs `scholarchain-course-worker-service:4`. The image tag in the one container of each task definition (projection cut after the last colon) is `bc78a8f4c024` in both. Revision 3 for each is presumably plan 15's (inference; not looked up).
3. ECS, cluster `scholarchain-course-cluster` (the only cluster; the work order's "cluster 1" is its single cluster):

| Service | Desired | Running | Pending | Rollout | Deployments | Task definition |
|---|---|---|---|---|---|---|
| `api` | 1 | 1 | 0 | COMPLETED | 1 | `scholarchain-course-api:4` |
| `worker-service` | 0 | 0 | 0 | COMPLETED | 1 | `scholarchain-course-worker-service:4` |

   RUNNING tasks in the cluster: 1, whose group is `service:api` (service-owned). Standalone RUNNING tasks (group starting `family:`): 0. No lingering loader or worker task.
4. Neptune: 1 cluster, status `available`; 1 instance, class `db.r6g.large`, status `available`. As expected.
5. CloudWatch alarms in ALARM: 3. `Billing_Alarm` (pre-existing, K5, not a ScholarChain resource); and two autoscaling target-tracking low alarms, `TargetTracking-service/scholarchain-course-cluster/api-AlarmLow-...` and `.../worker-service-AlarmLow-...`. The AlarmLow alarms are the scale-in side of the ECS target-tracking policies and are in ALARM when load is below the target (here, an idle service), which is the normal idle state; I did not read the alarm definitions to confirm. The four course alarms (`api-cpu-high`, `embedding-work-dlq-not-empty`, `graph-load-dlq-not-empty`, `neptune-cpu-high`) are NOT in ALARM. I did not read their history, so whether any fired during the load is unknown.
6. Smoke record: see "Smoke" above.

### Loader log check (item 6, NOT RUN)
I ran one command to find the loader's log group through `describe-task-definition` and filter the last 6 hours of events for `load#neptune`, `verification` and `REFUSED`, with a `sed` mask for `s3://` hosts. The guard blocked it before it ran (class X1 indirect-execution, "command substitution in command position hides what runs"), because I used `$(...)` for the log group name and the start time. The block is a guard rule, not a failure of the AWS call, and I did not retry or work around it. The log lines (attempt number, LOADED and FAILED states, verification counts) are therefore NOT observed. If the orchestrator wants them, the human or a later run can issue the same calls with literal values, one call at a time (log group name first, then the filter).

Update (closing): the orchestrator later read those log lines and supplied them (see "Load and embedding" above, closing update).

### Rollback and state (OBSERVED and REPORTED)
- Rollback actions: none. No `scripts/rollback.sh` run, no task definition reverted. The K33 refusal and the K34 smoke 403s were fixed forward (K33 by a new image and plan 16, K34 by a script change).
- Toggles-off (`p14-toggles-off-17`) is PENDING. At the time of this update the runtime is still ON: Neptune db.r6g.large (about $0.3287 per hour), 1 api task, NAT and Elastic IP (about $0.05 per hour), API Gateway, VPC resources. It must be turned off by the human's signed plan; I have not seen that plan.
- Cost: not computed in this update (the cost log is the orchestrator's). Time on, from the first plan 15 deploy to now, is not in the sources I read.
- Working tree: `git status --porcelain` empty at the start of this update. My only write is this file, which is excluded from git by `.git/info/exclude`.

### Tool and guard notes (window 2)
- One guard block (X1, command substitution; see "Loader log check"). No `scholarchain` profile, no `~/.aws` read, no write through the shell. No account number, bucket name or ARN was printed: the cluster name came from `list-clusters` through a `${C##*/}` strip and a 12-digit mask, the ECS ARNs were stripped with `sed`, and the alarm names printed contain no account number.

## Runtime window 2 closing (2026-11-25, toggles-off `p14-toggles-off-17`, runbook step 10 verification)
Source and limits. The deploy itself was run by the human with the admin profile in a separate terminal (decision F). The human's pasted output, REPORTED (I did not see the command output): "no ECS service in the state: nothing to wait for / no API endpoint in the state (runtime is off): smoke test not applicable / DEPLOY-RECORD .../deploy-record.json result=PASS lastStep=done / RESULT: PASS deployed 066ef7474d2f with the approved plan p14-toggles-off-17 / deploy exit=0". The human states the approved plan was `p14-toggles-off-17`, 0 / 0 / 31, sha256 `2e68da2647182d089edfa82f2de7b6da3e965bf63720364707e06a02a71d7321`, commit `066ef7474d2f`, `--no-push`. Everything under "Verification" is OBSERVED by me, read-only, `AWS_PROFILE=scholarchain-ro`, literal values, `--query` projections returning counts or fixed fields only, no command substitution.

### Process note (not drift)
My preflight 16 ran while this deploy was already in progress: the human had started `deploy.sh` before the preflight result came back. What that preflight saw (the NAT gateway in "deleting", services at 0/0) was this apply working, not drift and not a fault of the plan. The record agrees: the deploy started at 2026-11-25T23:05:52Z. I did not re-run that preflight's checks against the plan file after the fact, so I cannot say whether the preflight would have passed on a quiet state; the deploy result is PASS in the record regardless.

### Deploy record (OBSERVED, `/tmp/claude-1001/phase-14-records/deploy-record.json`, jq field projections only)
| Field | Value |
|---|---|
| result | PASS |
| lastStep | done |
| planName | `p14-toggles-off-17` |
| commit | `066ef7474d2f864748af9a68a6969b7a22508f30` (equals HEAD, observed at the start of this update) |
| startedUtc | 2026-11-25T23:05:52Z |
| endedUtc | 2026-11-25T23:16:17Z (the record has no `finishedUtc` key; its end-time key is `endedUtc`. Duration about 10 m 25 s) |
| smoke | NOT-APPLICABLE |
| images | empty (nothing pushed, `--no-push`) |
| cluster | empty |
| services before | `api` revision `scholarchain-course-api:4`, desired 1, running 1, COMPLETED; `worker-service` revision `scholarchain-course-worker-service:4`, desired 0, running 0, COMPLETED |
| services after | none |

The deploy exit code 0 is REPORTED by the human; the record does not carry it in the keys I projected. The plan sha256 and the 0 / 0 / 31 counts are the human's; the record's `approvedPlanSha256` key exists, and I did not print or compare it, and I did not re-hash the plan file.

### Verification (OBSERVED)
| Check | Expected | Observed |
|---|---|---|
| ECS clusters (`list-clusters`, count) | 0 (or an empty cluster if deletion is settling) | 0 (so no cluster, no services and no tasks to count; deletion is not settling) |
| Neptune DB clusters | 0 | 0 |
| Neptune DB instances | 0 | 0 |
| Neptune cluster snapshots with SnapshotCreateTime starting 2026-11-25 | 0 (skip_final_snapshot=true) | 0 |
| NAT gateways in state available or pending | 0 | 0 (NAT gateways in other states, such as deleted, were not counted) |
| Elastic IPs with a Name tag containing `scholarchain` | 0 | 0 |
| EMR active clusters | 0 | 0 |
| API Gateway v2 APIs, ScholarChain | 0 | The `get-apis` count is 2, not 0. I then listed Name, ProtocolType and CreatedDate for both: two APIs of other projects (names withheld). Neither is a ScholarChain API and both predate this phase by months: they belong to other projects in the same account. ScholarChain APIs: 0. Not a deviation of the toggles-off, but the raw count of 2 is stated so the number is not misread |

Keep-list (count only, still present):
| Item | Observed |
|---|---|
| S3 buckets whose name starts with `scholarchain` | 8 (count only, names not printed) |
| DynamoDB tables whose name starts with `scholarchain` | 5 (count only) |
| ECR repositories by exact name `scholarchain-course/api`, `/worker`, `/loader` | 3 of 3 exist; `list-images` counts 11, 11 and 11 |
| Secret `scholarchain/anthropic-api-key` | DeletedDate `None`, 1 version |
| Secret `scholarchain/voyage-api-key` | DeletedDate `None`, 1 version |

I did not query alarms, S3 Vectors, CloudTrail, KMS or the budget in this update, and I did not check the VPC endpoints, Cloud Map, API Gateway (ScholarChain) log groups or the Neptune subnet group beyond the counts above. The 8 buckets and 5 tables are the counts the keep-list returned; I did not compare them to an earlier expected number because this report holds none for buckets (it records 5 DynamoDB tables in "Step 1b storageAwsIt", which matches).

### What was left running
Nothing of the runtime or analytics toggles: no ECS cluster, service or task, no Neptune cluster or instance, no NAT gateway in available or pending state, no ScholarChain Elastic IP, no active EMR cluster, no ScholarChain API Gateway API. The base stack stays, as designed: S3, DynamoDB, S3 Vectors, ECR, Secrets Manager, KMS, the VPC with its endpoints, CloudTrail and the budget. Nothing is left on for Phase 15 (K3). Where I did not query a base item (S3 Vectors, KMS, VPC endpoints, CloudTrail, budget), its presence is by the plan's design, not by my observation in this update.

### Rollback
None. The toggles-off is a planned, signed forward change; `scripts/rollback.sh` was not run, and there was no failure to roll back from.

### Cost
Not computed here. The orchestrator owns `cost-log.md`. For the time on, the record gives the deploy start 23:05:52Z and end 23:16:17Z; the runtime window's start (plan 15 deploy) is not in the sources I read.

### Guard and tool notes (closing)
No guard block occurred. All AWS calls were single literal commands with `--query` projections; the only `export` was `AWS_PROFILE=scholarchain-ro`. No `scholarchain` profile, no `~/.aws` read, no write through the shell, no commit. The one write is this file, via the Write tool (it has no Edit, so I rewrote the whole file). Beyond the closing additions, I changed only the cells and paragraphs flagged above; every other section is as it was.

## Step 1b storageAwsIt (closed)
- Run by the human. As reported: Total 25, Failed 3, Passed 22 (not observed by me). Failures 1 and 2: Neptune graph tests, `UnknownHostException` on the `.invalid` placeholder (no Neptune: expected). Failure 3: harness bug in `AwsStoreHarness.cleanup` (modules/storage/src/test/scala/org/scholarchain/storage/StoreHarness.scala line 311), "refusing to remove a//b" (storage-engineer finding, K7).
- Leftover check: DynamoDB (5 tables) 0 items; S3 Vectors (5 indexes) 0 vectors (observed by me); reports and graph buckets 0 objects (orchestrator). No `it-` item remains.
- K8: read-only inline policy `s3vectors:Get*` and `List*` added by the human outside Terraform.

## Service health
Not applicable yet: no ECS service. pending.

Update (runtime window 1): ECS services existed from 01:06:06Z (plan 10) until the toggles-off at 02:42:28Z. Health at the two runtime deploys, from the smoke records: `/healthz` 200 at 01:06:06Z (plan 10) and at 01:55:22Z (plan 13); `/readyz` 503 `GRAPH_UNAVAILABLE` both times (expected, no DatasetSnapshot vertex loaded). `api` desired 1, running 1 in both deploy records (rollout COMPLETED after plan 10; IN_PROGRESS at the plan 13 record time, not later verified by me); `worker-service` desired 0, running 0 by design. Readiness was never green. No ECS service exists now (per the toggles-off record).

Update (runtime window 2, OBSERVED): `api` desired 1, running 1, pending 0, rollout COMPLETED on `scholarchain-course-api:4`; `worker-service` desired 0, running 0, COMPLETED on `scholarchain-course-worker-service:4`. The smoke record (createdUtc 2026-11-25T22:51:39Z) shows `/healthz` 200 and `/readyz` 200: readiness is green for the first time. Neptune db.r6g.large available.

Update (closing, OBSERVED): after the toggles-off there is no ECS cluster (count 0), hence no service and no task. Service health is not applicable (runtime off). The deploy record's smoke is NOT-APPLICABLE.

## AP7 run (small real-DBLP slice, load, embedding)
Run 1 `ap7-tier-small-1`: FAILED (K12), no output. Run 2: record set aside as `pipeline-record-ap7-tier-small-2.json` (result not assessed by me). Run 3: FAILED (PipelineStageFailed) at 01:27:54Z. Run 4 `ap7-tier-small-4`: started about 02:26:43Z, aborted by the human's manual cluster terminate at 02:36:23Z (K20); record finalState FAILED. Run 5 `ap7-tier-small-5`: 02:48:28Z to 03:09:55Z, finalState FAILED (PipelineStageFailed), the cluster then terminated by the human at 03:12:12Z (cause not assessed by me; K21 is the fix for the Spark stage). Run 6 `ap7-tier-small-6`: on cluster `j-07482151A3V1VIUL16XD`, j01 to j09 and entity-resolution COMPLETED, spark started 05:44:34.6Z; record finalState FAILED (PipelineStageFailed) at 06:45:33Z; cluster ended USER_REQUEST at 07:02:13.1Z (cause of the spark failure not assessed by me; K22 and K24 are the follow-up fixes). Run 7 `ap7-tier-small-7`: pipeline `pipeline-2f899a8e90c2-20261124T163400Z` SUCCEEDED, 16:34:00Z to 17:14:26Z, one Spark graph run written; cluster `j-01516653US0PWGNTJM53` TERMINATED (USER_REQUEST) 17:21:16.8Z. Details in "Run 7 (ap7-tier-small-7) result". Run 8 `ap7-tier-small-8`: pipeline `pipeline-89712b4e3e39-20261124T233146Z` SUCCEEDED, 23:31:46Z to 00:11:07Z, all 12 steps COMPLETED including `exports`, one run with `export/` outputs and a schemaVersion 2 load manifest; cluster `j-00709103MF0AHK3SW79T` TERMINATED (USER_REQUEST) 00:16:56.7Z. Details in "Run 8 (ap7-tier-small-8) result". Load and embedding: pending (human).

Update (runtime window 1): the load was attempted three times and did not complete. Attempt 1: S3 and DynamoDB LOADED, Neptune vertices FAILED (read timeout on StartLoaderJob, no load ID; cause K29). Attempts 2 and 3: Neptune vertices FAILED with OUT_OF_MEMORY_ERROR on `Researcher-00000.csv` (MEDIUM then LOW parallelism; cause K31, db.t4g.medium too small). Neptune edges never ran. Embedding (K1) not run. Load and embedding: still pending (human), planned for the db.r6g.large window. Details in "Runtime window 1 (2026-11-25)".

Update (runtime window 2): attempt 4 (fresh db.r6g.large cluster) was REFUSED (K33, REPORTED). After K33's fix and plan 16, the human ran the Neptune load and K1 embedding (REPORTED, no output seen by me). The full smoke then passed with `answerStatus=VERIFIED`, which needs a loaded graph (OBSERVED in the smoke record). The load logs and the embedding result were not verified by me. Details in "Runtime window 2 (2026-11-25)".

Update (closing): the load and embedding are DONE, as recorded by the orchestrator from the CloudWatch log groups (see "Load and embedding", closing update, in "Runtime window 2"): Neptune vertices (`#attempt4`) and edges LOADED, verification counts 12/12 equal, edges sampled 200 with 0 failures, `load#neptune#verify` LOADED, about 58 minutes on db.r6g.large without OUT_OF_MEMORY; K1 embedding of `collaboration-community.jsonl` OK (500 of 500 units embedded and written, 0 rejected, 117,882 tokens, 46 s). Those lines are the orchestrator's observation, not mine.

## Smoke results
pending (health only at the runtime deploy, full smoke after the load; both run by the human)

Update (runtime window 1): two health-only smokes ran inside the runtime deploys (by `deploy.sh`, run by the human; I read the two smoke records and ran nothing). Both are FAIL, expected: plan 10 at 01:06:06Z and plan 13 at 01:55:22Z. In each: check 1 `healthz` PASS (status 200); check 2 `readyz` FAIL (status 503, reason code `GRAPH_UNAVAILABLE`, no subjects); checks 3 to 5 (query, evidence, idempotency) SKIP (health-only); check 6 `invalid-json` PASS (status 400, code `INVALID_JSON`). The expected reason is that `/readyz` stays 503 until a DatasetSnapshot vertex is loaded. The full smoke (`scripts/smoke-test.sh` without health-only) has not run. The toggles-off deploy's smoke is NOT-APPLICABLE (runtime off).

Update (runtime window 2): the full smoke ran (by the human, K34 script at `066ef74`) and the record (OBSERVED) shows overall PASS, 6 of 6: `healthz` 200, `readyz` 200, `query` 200 with `answerStatus=VERIFIED`, `evidence` 200, `idempotency` 200 with `Idempotent-Replayed=true`, `invalid-json` 400 `INVALID_JSON`; createdUtc 2026-11-25T22:51:39Z, mode `aws`. An earlier full-smoke attempt failed checks 3 and 4 with 403 (K34, REPORTED). The two health-only smokes of the window 2 deploys are not in the records I read (the work order says exit 5 was expected; the exit codes were not reported). See "Runtime window 2 (2026-11-25)".

Update (closing): the toggles-off deploy's smoke is NOT-APPLICABLE (runtime off; the human's output says "no API endpoint in the state (runtime is off): smoke test not applicable", and the record agrees). The last full smoke is the 22:51:39Z PASS above.

## Alarms
Course alarms OK at attempt 6. `Billing_Alarm` ALARM is not a ScholarChain resource (`AWS/Billing` `EstimatedCharges`, threshold 5.0), pre-existing; per K5 left as is. The account-wide $25 monthly budget is already past its thresholds because of the $32.07 baseline. Alarms not re-checked at the attempt 7, 8 or 9 preflight, the attempt 8 cluster verification or the run 7 verification. Not re-checked in the run 8 verification either.

Update (runtime window 1): alarms were not checked during the window (the work order allowed no AWS call, and preflights 11 to 13 did not read alarms). The Neptune CPU alarm (`neptune-cpu-high`) and the other course alarms were not read while Neptune ran at about 98 percent CPU, so whether `neptune-cpu-high` fired is unknown to me. The human read Neptune CPU and FreeableMemory (metrics, not alarms) as evidence for K29 and K31. Not checked after the toggles-off either.

Update (runtime window 2, OBSERVED): 3 alarms in ALARM state: `Billing_Alarm` (pre-existing, K5), and the two ECS target-tracking scale-in alarms `TargetTracking-service/scholarchain-course-cluster/api-AlarmLow-...` and `.../worker-service-AlarmLow-...` (idle services; I did not read their definitions). The four course alarms are not in ALARM. History during the load was not read.

Update (closing): alarms were not queried after the toggles-off (not in the closing work order's checks). The last alarm reading is the runtime window 2 one above, taken while the runtime was on. Alarms whose resources were destroyed by the toggles-off (for example `neptune-cpu-high`, the ECS target-tracking alarms) may now be missing or in INSUFFICIENT_DATA; I did not check.

## Rollback actions
none (no service or data to roll back in any attempt; the K13 cluster terminations, the K20 terminate and the run-5, run-6 and run-7 cluster terminates were human actions, not rollbacks of a deployed service; the run-8 cluster terminate was also a human action)

Update (runtime window 1): none. The two DEPLOYED-SMOKE-FAILED results (plans 10 and 13) were the expected pre-load state (`/readyz` 503 GRAPH_UNAVAILABLE with no graph loaded), not faults of the deployed revision, so the deploy script's rollback hint was deliberately not used and `scripts/rollback.sh` was not run. Plan 12 was never applied, so there was nothing to roll back from it. The plan 13 task-definition revisions (`api:2`, `worker-service:2`) were not reverted. The toggles-off deploy (31 destroyed) was a planned, signed forward change at the human's decision K31, not a rollback.

Update (runtime window 2): none. `scripts/rollback.sh` was not run; the K33 refusal and the K34 smoke 403s were fixed forward. The services run revision 4 of both task definitions, the newest observed.

Update (closing): none. The toggles-off `p14-toggles-off-17` was a planned, signed forward change (PASS); `scripts/rollback.sh` was not run.

## Time and estimated cost per resource turned on
| Step | Toggle state | On at (UTC) | Off at (UTC) | Estimated cost |
|---|---|---|---|---|
| Base stack (buckets, tables, ECR, IAM, S3 Vectors, queues, observability, budget, 2 secrets) | off / off | 2026-11-23T20:06:50Z | stays | about $0 per hour; Secrets Manager $0.80 per month for 2 secrets |
| NAT gateway and Elastic IP | analytics on | 2026-11-23T20:32:09Z | pending | about $0.05 per hour |
| EMR cluster of attempt 3 (3 x m5.xlarge) | analytics on | ready 20:57:41Z | 21:28:57Z (terminated by the human, K13) | about 31 minutes, about $0.37 |
| EMR cluster of attempt 4 `j-0040799MIPST95NE4F5` | analytics on | ready 21:52:38Z | 22:43:44.5Z (idle auto-termination) | 0.931 h, about $0.67 |
| EMR cluster of attempt 5 `j-029330611UKGM3EJPCIQ` | analytics on | ready 2026-11-24T01:07:02Z | 01:32:11.7Z (USER_REQUEST) | 0.419 h, about $0.30 (about $0.35 with NAT and EBS) |
| EMR cluster of attempt 6 `j-07263152U8FLAT14MBPH` | analytics on | ready 2026-11-24T02:24:20Z | 02:36:23.2Z (USER_REQUEST, manual terminate, K20) | 0.201 h, about $0.14 (about $0.17 with NAT and EBS) |
| EMR cluster of attempt 7 `j-00192681NMHWK931VINO` (run 5) | analytics on | created 02:42:59.7Z, ready 02:47:48.1Z | 03:12:12.3Z (USER_REQUEST) | 0.407 h from ready, about $0.29 (about $0.34 with NAT and EBS); 0.487 h from creation, about $0.35 |
| EMR cluster of attempt 8 `j-07482151A3V1VIUL16XD` (run 6) | analytics on | created 05:21:27.7Z, ready 05:26:15.5Z | 07:02:13.1Z (USER_REQUEST) | 4 instances over time (MASTER, 2 CORE, 1 TASK 05:42:52Z to 06:47:36Z): 6.06 instance-hours from created, about $1.45 at $0.24 per instance-hour (estimate); 5.81 from ready, about $1.39 |
| EMR cluster of attempt 9 `j-01516653US0PWGNTJM53` (run 7) | analytics on | created 2026-11-24T16:19:25.7Z, ready 16:24:10.9Z | 17:21:16.8Z (USER_REQUEST) | 4 instances (MASTER, 2 CORE, 1 TASK 16:47:54Z to 17:12:46.5Z): 3.45 instance-hours from created, about $0.83 at $0.24 per instance-hour (estimate); 3.21 from ready, about $0.77 |
| EMR cluster of attempt 10 `j-00709103MF0AHK3SW79T` (run 8) | analytics on | created 2026-11-24T23:22:52.6Z, ready 23:27:12.4Z | 2026-11-25T00:16:56.7Z (USER_REQUEST) | 4 instances (MASTER, 2 CORE, 1 TASK 23:46:23.7Z to 00:14:21.1Z): 3.11 instance-hours from created, about $0.75 at $0.24 per instance-hour (estimate); 2.89 from ready, about $0.69 |
| Failed cluster of attempt 2 | n/a | 20:44:07Z | 20:44:54Z | $0 (no instances) |
| Runtime window 1: Neptune db.t4g.medium, ECS (api and loader tasks), API Gateway, Cloud Map | runtime on | 2026-11-25T00:45:55Z (plan 10 deploy start) | 02:42:28Z (toggles-off deploy end) | about 1.95 h; about $0.5 to $0.6 in all (see "Runtime window 1"), estimate from the cost log |
| NAT gateway and Elastic IP (analytics-on stack) | analytics on | 2026-11-23T20:32:09Z | by 2026-11-25T02:42:28Z (destroyed by the toggles-off plan, 3 network destroys incl. NAT, EIP, app default route) | about 30.2 h in all (2026-11-23T20:32:09Z to about 2026-11-25T02:42Z) at about $0.05 per hour, roughly $1.5 (my arithmetic from the stated rate; an estimate) |
| Runtime window 2: Neptune db.r6g.large, ECS (api, loader, embedding tasks), API Gateway, Cloud Map, NAT and Elastic IP | runtime on | not in the sources I read (plan 15 deploy start) | PENDING (`p14-toggles-off-17`) | Neptune about $0.3287 per hour plus NAT about $0.05 per hour while on; total not computed here (the cost log is the orchestrator's) |

Update (closing): the runtime window 2 row's "PENDING" is resolved. The toggles-off `p14-toggles-off-17` deploy ran 2026-11-25T23:05:52Z to 23:16:17Z (record, OBSERVED) and its end is the off time for the runtime window 2 resources. By my read-only check after it, no Neptune, ECS, NAT gateway in available or pending state, ScholarChain Elastic IP or EMR cluster remains. The NAT row's "pending" off time in the analytics-on row above is superseded in the same way (the first NAT was destroyed by the window 1 toggles-off per the record; the window 2 NAT by this one). Per instruction, I compute no cost; the orchestrator's cost log is the source.

NAT has run since 2026-11-23T20:32:09Z, about $0.05 per hour, until a plan removes it (about 21 h to 17:21Z on 2026-11-24, roughly $1.1, an estimate). Costed so far (EMR only, attempts 3 to 9): about $1.77 for attempts 3 to 7, plus about $1.45 for attempt 8, plus about $0.83 for attempt 9, about $4.0, plus NAT. The phase bound is $9 (K25). Billed delta against the $32.07 baseline: pending.

After run 8 (attempt 10): EMR only, attempts 3 to 10, about $4.0 + $0.75 = about $4.8, plus NAT (about 28 h to 00:17Z on 2026-11-25, roughly $1.4, an estimate). The orchestrator's cost log gives about $5.6 before run 8 (including NAT to about 23:20Z), so about $6.4 after run 8 against the $9 bound (K25). Billed delta against the $32.07 baseline: pending.

After runtime window 1 (2026-11-25, about 02:45Z): the cost log gives about $6.9 to $7.0 of the $9 bound (the $6.4 above plus about $0.55 for the window, including NAT to 02:42Z). Tomorrow's db.r6g.large load window is estimated at about $1.4, ending the phase at about $8.3 to $8.5. Billed delta against the $32.07 baseline: pending (not measured). The cost log's running total is the figure to use.
