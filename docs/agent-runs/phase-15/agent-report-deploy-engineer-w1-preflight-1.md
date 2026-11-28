STATUS: COMPLETE (preflight, read-only; all 6 checks PASS)
OWNER: deploy-engineer
WORK ORDER: Phase 15, window 1, preflight for plan p15-w1-analytics-on

Results:
1. PASS. `git rev-parse HEAD` printed ce133547e453b5350a17b857a99e521f59c02918, which matches. `git status --short` printed nothing.
2. PASS. In the record, plan_sha256 is 748782864c2e62eed0088b881e7ff1c6183a8e103e111b4630340a573371e390, the approved value. `sha256sum` of plan_file (/tmp/claude-1001/phase-15-plans/p15-w1-analytics-on.tfplan) gives the same value. The record's commit and image_tag (ce133547e453) match HEAD. tree_infra_scripts=clean and tree_all=clean. The record also shows analytics_enabled=true, runtime_enabled=false, emr_core_nodes=2, primary m5.xlarge, region=us-east-1, and account_matches_bootstrap=yes. The plan line reads "6 to add, 0 to change, 0 to destroy". The record was created 2026-11-26T16:19:42Z. deploy.sh refuses records older than 12 hours by default (SCHOLARCHAIN_MAX_PLAN_AGE_HOURS), so run it soon.
3. PASS. The package record has commit ce133547e453b5350a17b857a99e521f59c02918, tag ce133547e453, tree clean. It lists the hadoop, entity-resolution and spark jars and the image scholarchain/services:ce133547e453.
4. PASS, nothing is in progress and nothing is deleting or creating. I ran these with us-east-1 and `--query` projections:
   - `aws emr list-clusters --active` returned 0 clusters.
   - `aws ec2 describe-nat-gateways` filtered to pending, available and deleting returned 0.
   - `aws neptune describe-db-clusters` returned 0 DB clusters.
   - `aws ecs list-clusters` returned 0 ECS clusters, so the api and worker-service services do not exist and there are no standalone tasks.
   - `aws ec2 describe-instances` filtered to pending and running returned 0 instances.
5. PASS. The deploy.sh header (line 8) documents `--no-push` with `--plan-record` and `--approved-sha256`. The `--no-push` option is parsed at lines 99-100. Lines 199-201 refuse `--no-push` only for a runtime-on plan, so a runtime-off plan is accepted. With `--no-push`, step 4 prints "skipped: --no-push" (lines 204-213). The package record and local docker image checks are skipped, so the `--package-record` argument is not validated. Step 8 sets the smoke result from the API endpoint. With runtime off there is no endpoint, so it prints "no API endpoint in the state (runtime is off): smoke test not applicable" and records smoke=NOT-APPLICABLE in deploy-record.json (lines 339-341). A smoke FAIL is possible only when an API URL exists, which is not the case here.
6. Checked read-only. Service Quotas L-1216C47A (Running On-Demand Standard vCPUs) in us-east-1 is 16. Current usage is 0 running or pending instances. The 12 vCPUs for 3 x m5.xlarge fit under the 16 limit with 4 vCPUs of headroom. I could not see account-level quota usage for other services, but no EC2 instances are running. I did not check EMR-specific limits or capacity availability.

ASSUMPTIONS: The orchestrator already verified the action lines in the plan file, so I did not re-parse it. I read the plan record and package record only through a sed that masks 12-digit numbers. Parts of the jar sha256 values in the package record show as <account-id> only because of that masking. No account numbers or ARNs are printed here.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: `git rev-parse HEAD`, `git status --short`, `sha256sum` on the plan file, `sed` (masking) on both records, `grep` and `sed -n` on scripts/deploy.sh, and read-only `aws emr`, `ec2`, `neptune`, `ecs` and `service-quotas` calls with `AWS_PROFILE=scholarchain-ro`.
TEST RESULTS: not run (smoke-test.sh was not run; no deployment exists yet)
VALIDATION RESULTS: checks 1-6 as above
RISKS: The plan record is time-limited to 12 hours. EMR capacity for m5.xlarge could still fail at apply time even though the quota fits. Once the human confirms the apply is done, check the NAT gateway and EMR cluster against the "nothing exists yet" assumptions.
MANUAL ACTION REQUIRED: The human runs the deploy.sh command in a plain shell with the admin profile.
BLOCKED-ON OWNER: human (the AWS write step, per decision F)
BLOCKED-ON EVIDENCE: the deploy.sh `--no-push` command in the work order
NEXT GATE: After the human reports the deploy done, run a read-only post-verify. It should check that the EMR cluster is WAITING with 2 core nodes and the managed scaling policy, that the NAT gateway is available, that deploy-record.json shows smoke NOT-APPLICABLE, and that no runtime resources exist. Then write the deployment report.

---
Orchestrator notes (not part of the agent's report):
- Check 6 finding for window 2: the Running On-Demand Standard vCPU quota is 16. The 4-core B run needs 1 primary +
  4 core m5.xlarge = 5 x 4 = 20 vCPU, which exceeds it; the 2-core runs (12 vCPU) fit. Recorded in orchestrator-notes.md
  and raised with the human (a quota increase request is an AWS write and the human's decision).
