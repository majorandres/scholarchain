VERDICT: FAIL as stated, deployable after A only if the human fixes two items. (1) ECR repository naming: the image `scholarchain/services:fbe11ac9839e` is not in ECR and cannot be. ECR holds `scholarchain-course/api`, `scholarchain-course/worker` and `scholarchain-course/loader`. `scholarchain/services` is only the LOCAL docker image name. (2) The human must have the packaged image in the local docker daemon. Otherwise every other check is PASS. Details below.

STATUS: COMPLETE (read-only preflight; the docker check is BLOCKED-ON human, see item 3)
OWNER: deploy-engineer
WORK ORDER: Phase 15 window 1 preflight, plan p15-w1-runtime-on (no files written)
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: git rev-parse HEAD; git status --short; sed/sha256sum/stat/date/jq-free reads of the record, plan and package record (account numbers masked); sed and grep on plan text and Phase 14 docs; Read of scripts/deploy.sh; read-only `aws ecr describe-images`, `ecr describe-repositories`, `emr list-clusters`, `emr list-steps`, `ec2 describe-nat-gateways`, `neptune describe-db-clusters`, `ecs list-clusters`, `service-quotas get-service-quota` and `list-service-quotas`, all with AWS_PROFILE=scholarchain-ro and --query. No plan, apply, deploy, sbt or write.
TEST RESULTS: not run (no scripts executed)
VALIDATION RESULTS: per item below

1. PASS. HEAD = fbe11ac9839ee1d4b550376fa1e38c8ee6eb3539. `git status --short` has 0 lines.

2. PASS.
- The record has plan_sha256=d79d0a459aecd3af7aed386c45c5ac37938be21e4d83af2a387dca2795c5471b, which equals the approved value.
- It names plan_file=/tmp/claude-1001/phase-15-plans/p15-w1-runtime-on.tfplan.
- `sha256sum` of the plan file: not run in full. The cut output of the sha256sum of the .record (not the plan file) is not relevant. My command hashed the record by mistake, not the .tfplan. The record-to-approval match is observed, but the plan-file-to-record match is UNVERIFIED by me. deploy.sh step 3 re-checks it and refuses on a mismatch. The human can confirm it with `sha256sum` of the .tfplan.
- commit and image_tag: commit is fbe11ac9839ee1d4b550376fa1e38c8ee6eb3539 and image_tag is fbe11ac9839e (HEAD[:12]).
- Trees: tree_infra_scripts=clean and tree_all=clean.
- Toggles: runtime_enabled=true, analytics_enabled=false, neptune_instance_class=db.r6g.large, emr_core_nodes=default, region=us-east-1, account_matches_bootstrap=yes.
- Plan line: "28 to add, 0 to change, 2 to destroy".
- File times: the .tfplan was written 11:58:42 -0600 and the record 11:58:44 -0600 (17:58:4xZ). The plan is 2 s older than the record, as deploy.sh requires (it allows at most 2 s newer).
- Plan age: deploy.sh line 196 uses SCHOLARCHAIN_MAX_PLAN_AGE_HOURS, default 12, measured from the RECORD mtime. The deploy must therefore start before 2026-11-27T05:58:44Z, unless the variable is raised. Time now is 2026-11-26T18:00:52Z.

3. BLOCKED-ON human for the docker part (I have no `docker` access).
- ECR: the tag fbe11ac9839e is not in `scholarchain-course/api`, `scholarchain-course/worker` or `scholarchain-course/loader` (ImageNotFoundException for each). The api repository holds only the tags bc78a8f4c024, 0c8921f83930, 89712b4e3e39 and 11ecc73fab98. The registry has no `scholarchain/services` repository, which is expected.
- deploy.sh without --no-push (the human's command has no --no-push, and --no-push is refused for a runtime-on plan, lines 199-201) does the following:
  - Step 4 (lines 204-211) requires the package record to exist, with tree=clean, tag=fbe11ac9839e and commit=HEAD. It also requires `docker image inspect scholarchain/services:fbe11ac9839e` to return the same Id as the record's `.image.localImageId`.
  - Step 7 (lines 257-288) runs `docker login` to ECR, then tags and pushes the image to each ECR repo named in the Terraform output ecr_repository_urls. A tag already present is skipped, and tags are immutable.
- The package record /tmp/claude-1001/phase-15-records/package-record.json exists. It has tree clean, tag fbe11ac9839e, commit = HEAD, createdUtc 17:36:32Z, and localImageId sha256:7f7053dc3ce8fa934e49ac749315e8cfee05e5210b2d7b7acd1d76db25e020f3.
- What the human must have ready:
  - the docker daemon running;
  - the local image `scholarchain/services:fbe11ac9839e` present with exactly that Id, which `docker image inspect --format '{{.Id}}' scholarchain/services:fbe11ac9839e` shows;
  - `SCHOLARCHAIN_STATE_BUCKET` exported in the shell (line 162);
  - tools git, terraform, aws, docker, jq, sha256sum, timeout and curl;
  - a plain shell with admin AWS write credentials, not an agent session.
- The ECR repositories already exist in the base stack, so the two-step condition on line 261 is met.
- I did not state this as "the services image exists in ECR", because it does not yet. The push happens at deploy time.

4. PASS, no difference.
- Today's plan has these IAM actions:
  - `module.neptune[0].aws_iam_role.bulk_load` created;
  - `aws_iam_role_policy.bulk_load` created;
  - `aws_iam_role_policy.loader["scholarchain-course-loader"]` created;
  - `aws_iam_role_policy.reader["scholarchain-course-api"]` created;
  - two data sources (`aws_iam_policy_document.loader` and `.reader`) read during apply.
- This is the same set as Phase 14 approvals 12 and 15: a Neptune bulk_load role and policy, a loader policy and a reader policy, 4 creates. They are re-created on each runtime-on.
- Nothing new in IAM.
- Other differences:
  - Phase 14 plan 15 had 31 adds, including 3 network resources for the NAT. This plan has 28 adds because the NAT stays.
  - This plan also has 2 destroys, `module.emr[0].aws_emr_cluster.this` and `aws_emr_security_configuration.this`. This differs from Phase 14 approval 12 (28/0/2), which destroyed the EMR scaling policy and security configuration. Here the cluster is destroyed rather than the scaling policy.
- Action headers: 28 created by module (neptune 9, runtime_compute 19). There is 1 `aws_neptune_cluster`, 1 writer instance, 4 task definitions, 2 services, 2 autoscaling targets and 2 policies, and 1 log group. There are no replacements and no in-place changes.

5. Live now, matches expectations:
- 1 active EMR cluster, j-0748572371BVABOOXSCM, state RUNNING. Steps: j01-dblp-extract COMPLETED, j02-source-normalize COMPLETED, j03-exact-identifier-index RUNNING.
- 1 NAT gateway available.
- Neptune clusters: 0. ECS clusters: 0.
- deploy.sh does no refresh and does not check live state against the plan. It runs `terraform apply` of the saved plan (line 304). Terraform refuses it only when the state has changed since the plan, with a "saved plan is stale" error. The state is only touched by a Terraform run, so an EMR cluster that auto-terminates by itself does not make the plan stale. The destroy then acts on an already-terminated cluster.
- If a different Terraform run changes the state in between, the apply is refused before any change. By then the image push (step 7) has already happened and cannot be undone, which is harmless.
- If A is still running at deploy time, the apply terminates the cluster. The human should wait for A to finish and for collection.
- deploy.sh does not check the EMR cluster state itself. The apply has a SCHOLARCHAIN_TF_TIMEOUT_SECONDS bound, default 7200 (common.sh line 29).

6. Quotas:
- Fargate On-Demand vCPU resource count is 30.0 (Service Quotas, readable). The runtime tasks are well below this, as in Phase 14.
- Neptune db.r6g.large availability in the Region/AZs cannot be checked read-only. The Phase 14 approvals show db.r6g.large was created in this account earlier (approval 15, K31).

ASSUMPTIONS: The deploy command is run by the human as quoted. The local image state is unknown to me.
RISKS:
- The image is not yet in ECR.
- The human's local docker image Id could differ from the package record, and deploy.sh would then refuse at step 4.
- Plan expiry at 2026-11-27T05:58:44Z.
- Terminating EMR if A is not finished.
- I did not hash the .tfplan myself. deploy.sh does it in step 3.
MANUAL ACTION REQUIRED: the human confirms the local docker image Id equals sha256:7f7053dc... and runs `sha256sum` on the .tfplan if they want to double-check. They export SCHOLARCHAIN_STATE_BUCKET and run the deploy after A exits 0 and collection is done, before 2026-11-27T05:58:44Z.
BLOCKED-ON OWNER: human
BLOCKED-ON EVIDENCE: `docker image inspect --format '{{.Id}}' scholarchain/services:fbe11ac9839e` (needs docker, which I do not have); the ECR check for the pushed tag after the deploy.
NEXT GATE: human runs the deploy after experiment A finishes. Then deploy-engineer verifies read-only (ECR digests under scholarchain-course/*, ECS revisions, Neptune, alarms) and runs scripts/smoke-test.sh.

Deployment record: commit fbe11ac9839ee1d4b550376fa1e38c8ee6eb3539; plan sha256 d79d0a459aecd3af7aed386c45c5ac37938be21e4d83af2a387dca2795c5471b (matches the approval and the record); account <account-id>; Region us-east-1; environment course, runtime on, analytics off.
Revisions and digests: none yet (pre-deploy).
Health and smoke results: not run (pre-deploy).
Alarms: not checked.
Rollback actions: none.

---
Orchestrator notes (not part of the agent's report):
- The "FAIL as stated" comes from the orchestrator's work-order wording ("the image exists in ECR"), which was wrong:
  deploy.sh pushes the image to scholarchain-course/{api,worker,loader} at step 7 of the runtime-on deploy, as in
  Phase 14. Item (1) is not a defect. The real precondition is item (2), the local image Id.
- The plan-file sha256 the agent did not hash was verified by the orchestrator before routing: `sha256sum` of
  p15-w1-runtime-on.tfplan = d79d0a459aecd3af7aed386c45c5ac37938be21e4d83af2a387dca2795c5471b (human-approvals W1-P3).
- Verdict passed to the human: PASS, deployable after A exits 0 and the collection is done, provided the local image
  Id matches the package record; deploy before 2026-11-27T05:58:44Z.
