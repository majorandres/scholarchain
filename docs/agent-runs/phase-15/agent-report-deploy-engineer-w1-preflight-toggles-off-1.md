STATUS: COMPLETE
OWNER: deploy-engineer
WORK ORDER: Phase 15 window 1 read-only preflight for plan p15-w1-toggles-off-1
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: git rev-parse HEAD; git status --short; sed of the record file (12-digit numbers masked); sha256sum of the plan file; grep of the plan text; read-only AWS calls with scholarchain-ro (emr list-clusters --active, describe-cluster, list-instances, get-managed-scaling-policy, list-steps; ec2 describe-nat-gateways; neptune describe-db-clusters; ecs list-clusters). Two calls failed with ParamValidation because I used the nonexistent `aws emr list-instance-groups`. I read the groups from describe-cluster instead.
TEST RESULTS: not run (not requested)
VALIDATION RESULTS:
1. PASS. HEAD is ce133547e453b5350a17b857a99e521f59c02918 and `git status --short` is empty.
2. PASS. The record has plan_sha256=24be44dea8b6b9099d239414dd82be411024209e01cf315279fcc85725464d1a, which equals the approved value. `sha256sum` of the plan_file (.tfplan) gives the same hash. commit is ce133547e453b5350a17b857a99e521f59c02918 and image_tag is ce133547e453. tree_infra_scripts=clean and tree_all=clean. analytics_enabled=false and runtime_enabled=false. The record shows region us-east-1, account_matches_bootstrap=yes, emr_core_nodes=default, and "0 to add, 0 to change, 5 to destroy".
3. PASS.
   - There is exactly one active EMR cluster, j-02387111ENLC73P81WRN, in state WAITING.
   - Its groups are MASTER m5.xlarge requested 1 and running 1 (RUNNING), and CORE m5.xlarge requested 2 and running 2 (RUNNING). There is no TASK group.
   - `get-managed-scaling-policy` returned no policy (ManagedScalingPolicy is null).
   - `list-steps` returned no steps.
   - ec2 describe-nat-gateways returned one NAT gateway, state available.
   - Neptune describe-db-clusters returned no clusters.
   - ecs list-clusters returned none.
   - Nothing is terminating or deleting, so I saw no sign of a deploy in progress.
4. PASS. The plan text (430 lines) has no occurrence of "tainted" and no occurrence of aws_emr_managed_scaling_policy. The cluster is not marked tainted. The destroy lines are 228 (emr cluster, "because module.emr[0] is not in configuration"), 317 (security configuration), 340 (eip), 370 (nat gateway) and 401 (route). They match the 5 expected destroys. The plan does not depend on the failed scaling-policy resource.
5. PASS. TerminationProtected is False, so the destroy will not fail on protection.
ASSUMPTIONS: The count of 5 destroys comes from the record line and the five "will be destroyed" lines. I did not read the full plan text. I found no unresolved-secret or account-number exposure and masked none in output.
RISKS: The cluster (2 core m5.xlarge) and the NAT gateway are billing now. The plan is only 5 destroys, and the cluster destroy is the long step, so the deploy should run with a bounded wait.
MANUAL ACTION REQUIRED: The human runs the deploy.sh command as given with the admin profile in a separate terminal.
BLOCKED-ON OWNER: human
BLOCKED-ON EVIDENCE: The AWS-write step (the destroy) is human-only under decision F. Command: AWS_PROFILE=scholarchain bash scripts/deploy.sh --plan-record /tmp/claude-1001/phase-15-plans/p15-w1-toggles-off-1.record --approved-sha256 24be44dea8b6b9099d239414dd82be411024209e01cf315279fcc85725464d1a --package-record /tmp/claude-1001/phase-15-records/package-record.json --out-dir /tmp/claude-1001/phase-15-records --no-push
NEXT GATE: The human runs the deploy. Then re-verify read-only that there are no active EMR clusters, no NAT gateway and no EIP.

Deployment record: commit ce133547e453b5350a17b857a99e521f59c02918; plan checksum 24be44dea8b6b9099d239414dd82be411024209e01cf315279fcc85725464d1a; account <account-id> (record says it matches bootstrap); Region us-east-1; environment toggles-off (analytics and runtime false).
Revisions and digests: not applicable (no images or task revisions in this plan).
Health and smoke results: smoke test not run (preflight only).
Alarms: not checked.
Rollback actions: none.

---
Orchestrator notes (not part of the agent's report):
- The orchestrator checked the plan independently before routing: sha256 of the plan file equals the approved value;
  record created 2026-11-26T16:32:22Z; exactly the 5 destroy lines above.
- `aws emr list-instance-groups` does not exist in the installed CLI (aws-cli/2.39.3; `aws emr list-instance-groups help`
  -> "Found invalid choice", observed by the orchestrator). It is used in experiments/runners/emr-pipeline.sh:124 with
  stderr discarded and a null fallback, so the runner's instance-group samples and the node-hour sum built from them are
  null/0. Sent to experiment-engineer as part of W1-K1. runbook-window1.md step 2 used it too; corrected there.
