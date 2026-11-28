OVERALL: PASS (all 6 checks pass; no blocking drift)

STATUS: COMPLETE
OWNER: deploy-engineer
WORK ORDER: Phase 15 window 2, read-only preflight for plan p15-w2-toggles-off (no writes)
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: git rev-parse HEAD; git status --short; sha256sum of the .tfplan; Read of the .record, the .txt (all 1741 lines) and scripts/deploy.sh; AWS read-only calls with scholarchain-ro: neptune describe-db-clusters, describe-db-instances, describe-db-cluster-snapshots; ecs describe-services; sqs get-queue-url and get-queue-attributes; emr list-clusters --active. The Grep tool was not available in this session. I read the .txt with Read and counted by hand, not by shell regex. One first sqs call used a placeholder URL and failed with InvalidAddress. It changed nothing, and I re-ran it with the real URL.
TEST RESULTS: smoke-test.sh not run (not part of this preflight)
VALIDATION RESULTS:
1. PASS. HEAD is 60cd923344d34b43970a589ba991d8bcc4400810, equal to the record's commit. `git status --short` printed nothing, so the tree is clean.
2. PASS. The record's plan_sha256 is d887224b...b412, and sha256sum of the .tfplan gives the same value. It also equals the approved sha256. Record fields: commit 60cd923344d3..., image_tag 60cd923344d3, tree_infra_scripts clean, tree_all clean, analytics_enabled=false, runtime_enabled=false, region us-east-1, account_matches_bootstrap=yes, "Plan: 0 to add, 0 to change, 31 to destroy." The record is dated 2026-11-28T03:43:47Z (as written in the record).
3. PASS. The .txt has exactly 31 "will be destroyed" blocks and no create, update, replace, "must be replaced" or "tainted" lines.
   - module.neptune[0] has 9: bulk_load role, bulk_load policy, loader policy, reader policy, cluster, writer instance, cluster parameter group, parameter group, subnet group.
   - module.network has 3: eip.nat[0], nat_gateway.this[0], route.app_egress[0].
   - module.runtime_compute[0] has 19: apigw api, integration, route, stage, vpc_link; 2 autoscaling policies; 2 autoscaling targets; the apigw log group; the ECS cluster; 2 ECS services (api, worker-service); 4 task definitions (api, loader, worker, worker-service); the private DNS namespace; the discovery service.
   - No S3 bucket, DynamoDB table, SQS queue, ECR repository, S3 Vectors, KMS key or Secrets Manager secret is destroyed. The destroyed resources only reference them.
   - The only log group destroyed is /scholarchain-course/apigw. The module.observability log groups for api, worker, loader and sfn are only refreshed, so they stay.
   - The task definitions have skip_destroy = true. The destroy only removes them from state, and the revisions are not deregistered.
4. PASS.
   - Neptune cluster scholarchain-course-graph is available, with DeletionProtection false. It has one member, scholarchain-course-graph-1 (writer), status available, class db.r6g.large. The record says neptune_instance_class=db.t4g.medium, but the plan destroys the existing r6g.large instance, so this does not matter for a destroy.
   - ECS: api is ACTIVE, desired 1, running 1, pending 0, on task definition revision 6. worker-service is ACTIVE, desired 0, running 0, pending 0, on revision 6.
   - SQS embedding-work has 0 visible, 0 in flight and 0 delayed, so no queued work is lost.
   - EMR: no active cluster (list-clusters --active returned an empty list).
   - NEPTUNE DATA: the plan has skip_final_snapshot = true on aws_neptune_cluster.this, and describe-db-cluster-snapshots shows no existing manual or automated snapshot. The destroy therefore takes NO final snapshot, and the graph data in Neptune is gone for good. The only backup is the automated backup (retention 1 day), and automated backups are deleted with the cluster. The graph can be rebuilt only by reloading from the S3 graph exports, which this plan does not touch. Cluster storage is KMS-encrypted, and the KMS key is not destroyed.
5. PASS. scripts/deploy.sh accepts --no-push. Line 8 is the usage line with `--no-push`, line 30 is the header text for the two-step deploy, and line 33 says "--no-push is refused for a runtime-on plan". The argument parser is at lines 99 to 102 (`--no-push) no_push="yes"`), with the default `no_push="no"` at line 74. This plan is runtime-off, so --no-push applies. Lines 14 to 19 list the refusal checks (dirty tree, record commit not HEAD, record tree not clean, sha mismatch, plan newer than its record, record older than SCHOLARCHAIN_MAX_PLAN_AGE_HOURS (default 12), account mismatch).
6. Drift: none that blocks the destroy.
   - Neptune was stopped and started tonight, which Terraform does not track. The cluster is now available, so the destroy is not blocked.
   - The api task was replaced at 03:33Z by experiment F-api on the same task definition revision, 6. This matches the plan's task_definition ...api:6, so there is nothing to reconcile.
   - The plan's "Changes to Outputs" shows image_tag moving from 69d41a627267 to 60cd923344d3. This is cosmetic, because every task definition is destroyed.
   - The live api service is running one task. Destroying it ends the live API and the demo endpoint, because the API Gateway, VPC link and services are all destroyed. This is the plan's intent. Do not apply while the human is recording live demo segments.
   - Each ECS service is destroyed with desired_count and wait_for_steady_state=false. Terraform's aws_ecs_service destroy normally scales to 0 first. Be aware that a destroy can take a few minutes. The NAT, EIP and route destroy comes after the services.
   - Not checked: the live NAT gateway and EIP state. The plan refreshed them as present.
ASSUMPTIONS: Live state was read at the time of this check. "No S3 or other data resource destroyed" rests on my hand count of the 31 resource headers in the .txt, which matches the human's and the orchestrator's split.
RISKS: (a) The Neptune graph data is irrecoverable from the cluster after apply: no final snapshot, no existing snapshot, 1-day automated backup deleted with the cluster. The human must confirm that reloading from the S3 graph exports is acceptable. (b) The apply ends the live API endpoint. (c) The record is dated 2026-11-28T03:43Z. deploy.sh refuses a record older than 12 hours by default, so the apply must run in that window.
MANUAL ACTION REQUIRED: The human runs `scripts/deploy.sh --plan-record /tmp/claude-1001/phase-15-w2-plans/p15-w2-toggles-off.record --approved-sha256 d887224b0709b8ce5e1079da4308f41143be9b623e58e9174195ea83eb79b412 --no-push` in a plain shell with the admin profile, after accepting risk (a), and not during a demo recording. I did not run it.
BLOCKED-ON OWNER: none for the preflight. The apply is human-only (decision F).
BLOCKED-ON EVIDENCE: none
NEXT GATE: Human decision to apply the signed plan. After the human reports done, I verify read-only: the Neptune cluster is gone, the ECS cluster and services are gone, the NAT gateway is gone, and the S3, DynamoDB, SQS and ECR resources are intact.

Deployment record: commit 60cd923344d34b43970a589ba991d8bcc4400810; plan sha256 d887224b0709b8ce5e1079da4308f41143be9b623e58e9174195ea83eb79b412; account <account-id> (matches the bootstrap state bucket per the record); Region us-east-1; environment course, toggles analytics=false and runtime=false.
Revisions and digests: observed only task definition revision 6 for api and worker-service. No image digests were checked, because nothing is being pushed.
Health and smoke results: not run. No HTTP request was made to the API endpoint.
Alarms: not checked in this preflight.
Rollback actions: none.

---
Orchestrator notes (not part of the agent's report):
- Archived verbatim; only the harness's two-space indent was removed.
- Risk (a) is the same as in window 1 (skip_final_snapshot = true; the graph is rebuilt from the S3 exports by the
  loader). The B-4core exports stay in S3; this plan destroys no S3, DynamoDB, S3 Vectors or SQS resource.
- Risk (c): the record was created 03:43:47Z, so deploy.sh refuses it after about 15:43Z on 2026-11-28. A recording
  tonight fits inside that window.
- Sent to the human as its own message, with the recording question answered separately (decisions.md W2-T).
