STATUS: COMPLETE
OWNER: deploy-engineer
WORK ORDER: Phase 14 preflight 14, plan p14-k31-runtime-on-15 (K31, K32). Read-only, no files written.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: git rev-parse HEAD and origin/master; aws (scholarchain-ro) ecs list-clusters, neptune describe-db-clusters and describe-db-instances, ec2 describe-nat-gateways, emr list-clusters --active, ecr describe-repositories and describe-images, secretsmanager describe-secret, all with count or fixed-field --query; grep and sed -n on scripts/deploy.sh, scripts/smoke-test.sh and infra/terraform. The Grep tool was unavailable, so I used grep through Bash.
TEST RESULTS: none run (preflight only)
VALIDATION RESULTS:
1. PASS. HEAD and origin/master are both 0c8921f83930623b23dace2a8061cd092d033e24.
2. PASS. ECS cluster count is 0.
3. PASS. Neptune clusters 0, instances 0.
4. PASS. NAT gateways available or pending 0, EMR active clusters 0.
5. PASS, with a naming correction. The repositories are not `scholarchain/services`. There are 4 ECR repositories: three project repositories (`scholarchain-course/api`, `/worker`, `/loader`) and one CDK assets repository. All four are IMMUTABLE. Tag 0c8921f83930 is absent from api, worker and loader (ImageNotFoundException), so the push is fresh. A describe-images on the nonexistent `scholarchain/services` returned RepositoryNotFoundException, which is expected. deploy.sh also handles an existing tag. It calls describe-images first and, if the digest exists, prints "already present (tags are immutable); not pushed again" and skips the push (lines 271-277). The local image is tagged `scholarchain/services:<tag>`, and deploy.sh re-tags it for each repository.
6. PASS. The runtime secrets are the iam module's Secrets Manager containers, with the names `scholarchain/anthropic-api-key` and `scholarchain/voyage-api-key` (defaults in envs/course/variables.tf). Both were found by describe-secret, and DeletedDate is null for both (2 of 2, none scheduled for deletion). I did not call get-secret-value. I did not confirm that these two defaults are the only entries in the iam module's `secret_names`, but the plan adds 0 changes in iam, so the existing secrets stay as they are.
7. PASS. `--package-record` is at deploy.sh lines 89 and 116 (it defaults to out-dir/package-record.json). `--smoke-health-only` is at lines 103-104 and 331, and it passes `--health-only` to smoke-test.sh (checks 1, 2 and 6 only). A smoke /readyz 503 makes check 2 FAIL. smoke-test.sh then calls sc_fail, which gives a non-zero exit, and I did not trace the exact value. deploy.sh sets smoke_result=FAIL, writes the record as DEPLOYED-SMOKE-FAILED, and exits 5 (EXIT_SMOKE_FAILED). That is the case "deployed and stable, but the smoke test failed". The infrastructure stays applied, and the rollback hint printed is `scripts/rollback.sh --deploy-record ...`. The flag makes no difference to the exit code. It only skips the model-call checks.
8. SKIPPED. I did not check the Neptune quota or orderable db.r6g.large. It was optional, and I did not try a describe-orderable call.
ASSUMPTIONS: The ECR repository names come from the live account, and I did not cross-check them against the Terraform ecr module.
RISKS:
- One of my commands listed ECR repository names and printed the CDK repository name, which contains the 12-digit account number. This was my mistake, against your instruction not to print account numbers. Treat that output as exposed in this transcript.
- The first deploy.sh smoke run in this state may fail /readyz with 503 while Neptune has no data. The exit code 5 only means "deployed and stable, smoke failed", so it should not trigger a rollback on its own. I did not test this against a live system.
MANUAL ACTION REQUIRED: The human runs the approved deploy.sh command in a plain shell with the admin profile.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: The human runs deploy.sh. deploy-engineer then verifies read-only: ECR digests and task revisions, the Neptune instance class, and ECS service health.

---
Orchestrator notes (not part of the agent's report):
- PREFLIGHT PASS (items 1 to 7). Item 8 (optional Neptune orderable/quota check) skipped. db.r6g.large is a
  standard Neptune class in us-east-1 and is in the 2026-09-11 price list (cost-log.md); a create failure would show
  in deploy.sh's apply and stop it before any smoke.
- The orchestrator's local checks (2026-11-25 16:29Z): the plan record was 2 min old and the .tfplan 2 s older than
  it; the package record is at HEAD 0c8921f, tag 0c8921f83930, tree clean; the local image
  scholarchain/services:0c8921f83930 exists (ID 866e2d23e44d, built 16:26:47Z); the out-dir is writable.
- "scholarchain/services" in the orchestrator's work order was the local image name, not an ECR repository. The
  agent's describe-images against it was a harmless read that returned RepositoryNotFoundException.
- Disclosure: the agent's ECR listing printed the CDK assets repository name, which contains the account number,
  into the session transcript. It is not in this report or any repository file. It joins the account-number
  exposures already disclosed for the gate list. Cause: the work order allowed a repository-count query, and the
  agent listed names instead of a count projection.
