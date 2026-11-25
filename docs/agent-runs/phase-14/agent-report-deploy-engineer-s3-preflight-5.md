STATUS: COMPLETE
OWNER: deploy-engineer
WORK ORDER: Phase 14 AP7 attempt 5, read-only preflight of signed plan p14-ap7-analytics-on-5. No deploy, no AWS write.
FILES CREATED: none
FILES MODIFIED: /home/majorandres/scholarchain/reports/deployments/2026-11-23-course.md (added the "Attempt 5 preflight" section at the end; git-excluded, so the tree is still clean)
COMMANDS RUN:
- sha256sum on the .tfplan
- git rev-parse HEAD
- git status --porcelain, run twice (before and after the report write; 0 lines both times)
- ls of the plans and records directories
- date -u
- grep -c on the .txt for 'will be created', 'will be destroyed', 'must be replaced', 'm5.xlarge' and the K11 tag
- grep for the Plan line and for the action address lines (addresses only, no values)
- grep of package-record.json and deploy-record.json, filtered to exclude bucket and ARN lines
- timeout 60 aws emr list-clusters --active
- timeout 60 aws ecs list-clusters
- timeout 60 aws neptune describe-db-clusters, all on the default scholarchain-ro profile
- A first combined Bash command was blocked by the guard (Class X1 indirect-execution, a variable used as the command word). I did not work around it. I re-ran the same checks as separate commands with literal filenames. The Grep tool was not available in this session.
TEST RESULTS: not applicable (smoke-test.sh not run; no deploy yet)
VALIDATION RESULTS:
1. Plan sha256: PASS. It is ea41cfd1caae7f08d642bc03c03ad7c63f66b07f78aaf3fb7e5416e77fadee6c, equal to the approved value.
2. .record: PASS.
   - Name is p14-ap7-analytics-on-5.
   - Commit is aedb1ea00cd2bd118118cb8211c524f8ba2e92fe, equal to HEAD, and image_tag is aedb1ea00cd2.
   - analytics is true, runtime is false, and the instance type is m5.xlarge.
   - Region is us-east-1, the account matches the bootstrap, and the tree is clean.
   - Counts are 2 add, 0 change, 1 destroy.
   - Created 2026-11-24T00:56:48Z, about 1 minute before my check at 00:57:53Z, so inside 12 h.
3. .txt: PASS, with one note on the expected count.
   - "will be created" is 1, not 2. That line is the cluster. The scaling policy shows as "must be replaced" (1), which accounts for the second add and the one destroy.
   - "will be destroyed" is 0.
   - m5.xlarge appears 2 times.
   - The K11 tag appears 3 times.
   - The only action addresses are module.emr[0].aws_emr_cluster.this (create) and module.emr[0].aws_emr_managed_scaling_policy.this (replace).
   - There are no IAM, KMS, security group, S3, DynamoDB, Neptune or S3 Vectors resource addresses among the changes (0).
   - The Plan line reads "Plan: 2 to add, 0 to change, 1 to destroy."
4. package-record.json: PASS on the checks I could make. Commit equals HEAD, tag is aedb1ea00cd2 (the first 12 characters of HEAD), tree is "clean", and createdUtc is 00:56:05Z. The file has no RESULT or exit-code key, so PASS and exit 0 rest on your report, which I did not observe.
5. Tree: PASS. git status --porcelain shows 0 lines.
6. Records directory: PASS. deploy-record.json is still attempt 4's PASS (result PASS, lastStep done, planName p14-ap7-analytics-on-4, commit eb0d885dd941..., approved sha 11f066e4...). Older records are intact: deploy-record-p14-ap7-analytics-on-3.json, the -2-failed record, and the p14-base record. package-record.json and upload-record.json are also present.
7. Live state: PASS. There are 0 active EMR clusters, 0 ECS clusters and 0 Neptune clusters. I did not check toggles via terraform output. The NAT gateway should still be on from earlier attempts, but I did not observe it this run.
ASSUMPTIONS:
- The count of 2 for "will be created" in the work order was read as 2 adds in total (cluster create plus scaling-policy replace). The textual counts are 1 created and 1 replaced.
- Package.sh exit 0 and RESULT: PASS come from the human's output.
RISKS:
- The deploy-record.json from attempt 4 will be overwritten by deploy.sh. Copy it aside first, as you planned.
- The cluster is recreated, so the NAT stays on and the cost is about $0.72 to $0.83 per hour from the moment the cluster is ready. The idle-timeout is 30 minutes.
- K12 and K14 are untested live: the 9443 egress rules exist, but the first run on the new cluster will confirm the fix.
MANUAL ACTION REQUIRED: The human runs the approved deploy of p14-ap7-analytics-on-5 after copying deploy-record.json aside.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none (the one guard block, X1, was on my own compound command; the checks were redone as separate commands)
NEXT GATE: The human's deploy block, then read-only verification of the new cluster by deploy-engineer.

Deployment record: commit aedb1ea00cd2bd118118cb8211c524f8ba2e92fe, plan checksum sha256=ea41cfd1caae7f08d642bc03c03ad7c63f66b07f78aaf3fb7e5416e77fadee6c, account matches the bootstrap (number not recorded), Region us-east-1, environment course.
Revisions and digests: none yet. No images are pushed, and the package tag aedb1ea00cd2 is local only.
Health and smoke results: not applicable (no deploy, no ECS service).
Alarms: not checked in this preflight.
Rollback actions: none

---
Orchestrator notes (not part of the agent's report):
- The work order's "will be created should be 2" was my wording error. The plan has one create (the cluster) and one
  replace (the scaling policy: one add and one destroy), which matches 2 / 0 / 1. The agent's reading is correct.
- RISKS line "K12 and K14 are untested live" is outdated: run 2 confirmed K14 live (j01 RUNNING 0.3 s after
  submission). What is untested live is K17 (this fix), the ER copy-back and the Spark step.
