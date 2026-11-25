STATUS: BLOCKED-ON
OWNER: deploy-engineer
WORK ORDER: Phase 14 AP5 step 1, read-only verification of the p14-base base stack and report update. One unexpected finding needs a human decision, as you required: `Billing_Alarm` is in ALARM.
FILES CREATED: none
FILES MODIFIED:
- reports/deployments/2026-11-23-course.md (rewritten with Write; no Edit tool)
COMMANDS RUN (all read-only, scholarchain-ro, under timeout):
- Read of /tmp/claude-1001/phase-14-records/deploy-record.json
- git status --porcelain, git rev-parse HEAD
- terraform -chdir=infra/terraform/envs/course output -json, and output -json toggles
- aws secretsmanager describe-secret for the 2 secrets (Name and VersionIdsToStages only)
- aws ecr describe-repositories, aws ecr list-images (3 repositories)
- aws cloudwatch describe-alarms (all, ALARM state, and Billing_Alarm detail)
- aws ecs list-clusters, aws neptune describe-db-clusters, aws emr list-clusters --active
- aws sts get-caller-identity (Account only, used inline to call describe-budgets), aws budgets describe-budgets (names only)
- After my writes, `git status --porcelain` returned 0 lines (clean).
TEST RESULTS: smoke test not applicable (runtime off, no API).
VALIDATION RESULTS:
- deploy-record.json: result PASS, lastStep done, commit b29c6efdc866 tag (HEAD), planName p14-base, approved sha256 675f7bb5...4207, started 2026-11-23T20:04:53Z, ended 2026-11-23T20:06:50Z. images, services, cluster and apiUrl are empty, and smoke is NOT-APPLICABLE, as expected for --no-push.
- Toggles output: analytics_enabled false, nat_enabled false, runtime_enabled false.
- Secrets: both containers exist, `VersionIdsToStages` is null (no version). No value was read.
- ECR: scholarchain-course/api, /worker and /loader exist, 0 images each. Note: the repositories are `scholarchain-course/{api,worker,loader}`. deploy.sh's header names `IMAGE_REPO="scholarchain/services"`, so check at the next push that the script and Terraform agree. I did not investigate this.
- The four course alarms (api-cpu-high, embedding-work-dlq-not-empty, graph-load-dlq-not-empty, neptune-cpu-high) are OK.
- No ECS cluster, no Neptune cluster, no active EMR cluster. Budget `scholarchain-course-monthly` exists.
- Outputs are consistent with a toggles-off stack: 7 buckets, 5 DynamoDB tables, 2 SQS queues, 8 security groups, 11 pipeline stages. I read only the first part of `terraform output -json` and did not fully summarise the remainder.
UNEXPECTED (stop and decide):
- `Billing_Alarm` is in ALARM. It is an AWS/Billing EstimatedCharges alarm with threshold 5.0. It is not a ScholarChain resource (no scholarchain-course- prefix). It crossed to ALARM on 2026-11-22T06:48 local at an estimate of 11.72, before this deploy. It most likely belongs to the account's unrelated personal-project charges (K3). It is not caused by this phase.
- The spec gate says "No critical alarm remains active". The human should decide whether this pre-existing billing alarm counts (and whether to document it as unrelated), or whether to reset or delete it. I changed nothing. Both the human and the final report should note it.
- Redaction: my ECR listing printed one ECR repository from another project (a cdk-hnb... container-assets repo) whose name embeds the account number. It stayed out of the report and this message. It is only in my tool output.
ASSUMPTIONS:
- Terraform outputs were read with scholarchain-ro against the state without an apply or refresh.
- The 160 resources were not cross-checked one by one. Verification was by outputs, key resource families, and the absence of runtime resources.
RISKS:
- The billing alarm may be read as an active critical alarm at the spec gate if it is not documented.
- The $25 account-wide budget is already exceeded by the baseline, so alert emails are expected and the budget cannot guard November (orchestrator note).
- Possible ECR repository name mismatch with deploy.sh's IMAGE_REPO, noted above. It matters at step 3 (the push), not now.
MANUAL ACTION REQUIRED: none for the base stack. The human decides on Billing_Alarm.
BLOCKED-ON OWNER: human
BLOCKED-ON EVIDENCE: `Billing_Alarm` (AWS/Billing EstimatedCharges, threshold 5.0) in ALARM since 2026-11-22, not a course resource. A human ruling is needed on whether it is excluded from the "no critical alarm" gate. Any change to it is an AWS write.
NEXT GATE: AP5 step 1b (the human runs `SCHOLARCHAIN_AWS_IT=1 AWS_PROFILE=scholarchain sbt storageAwsIt` and saves the output), then step 2 (secret values in the AP4 form, then I confirm a version exists with describe-secret only). Also the Billing_Alarm ruling above.

Deployment record
- Commit SHA: b29c6efdc8662aa519fd832f6f750460d28b25c7
- Plan checksum: 675f7bb5281f5d512e9f53b746c3ffa2be9ccfad265bb6aa8e9149955f3b4207 (p14-base, 160/0/0, applied PASS)
- Account: matches bootstrap (yes), `<account-id>`
- Region: us-east-1
- Environment: course

Revisions and digests: none (--no-push; ECR repositories empty; no ECS service).
Health and smoke results: not applicable at this step (runtime off).
Alarms: four course alarms OK; Billing_Alarm in ALARM (unrelated, pre-existing, see above).
Rollback actions: none

For the cost log: the base stack came up when the apply ended at 2026-11-23T20:06:50Z (apply started 20:04:53Z). Estimated cost is about $0 per hour. Secrets Manager is $0.80 per month for the 2 secrets, plus pennies of S3 and CloudWatch. The toggles stay off.
