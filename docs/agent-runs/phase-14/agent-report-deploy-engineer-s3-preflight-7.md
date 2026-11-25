STATUS: COMPLETE
OWNER: deploy-engineer
WORK ORDER: Phase 14 AP7 attempt 7, read-only preflight of signed plan p14-ap7-analytics-on-7. No deploy, no AWS write.
FILES CREATED: none
FILES MODIFIED: /home/majorandres/scholarchain/reports/deployments/2026-11-23-course.md
- I added the "Attempt 7 preflight" section with the K20 note.
- I added plan row 8 and K20 to the decisions list.
- I added the attempt-6 cluster end time and cost to the cost table.
- I updated the status line, the run 4 line and the rollback line.
- The file is git-excluded (K4). `git status --porcelain` shows 0 lines after the write.
COMMANDS RUN:
- git rev-parse HEAD
- git status --porcelain (0 lines, before and after the write)
- sha256sum on the .tfplan
- ls of the plans dir and the records dir
- cat of the .record
- date -u
- grep -c on the .txt for "will be created", "must be replaced", "will be destroyed" and "m5.xlarge"
- grep for the Plan line and the action address lines
- grep -ciE for the IAM/KMS/SG/S3/DynamoDB/Neptune/S3 Vectors address pattern
- grep for the K11 tag
- grep of package-record, deploy-record, pipeline-record and upload-record, filtered to drop bucket and ARN lines
- timeout 60 aws emr list-clusters --active (length query)
- timeout 60 aws emr describe-cluster for j-07263152U8FLAT14MBPH
- timeout 60 aws ecs list-clusters (length query)
- timeout 60 aws neptune describe-db-clusters (length query)
- All AWS calls used the default scholarchain-ro profile. No guard blocks occurred.
TEST RESULTS: not applicable (no deploy, smoke-test.sh not run)
VALIDATION RESULTS: all 7 checks PASS.
1. Plan sha256 PASS. It is bf2e69fd5e9c9d3e747b4de91efafc7010fa9b48fcdab5e3c24fbf2cc7fad278, equal to the approved value.
2. .record PASS.
   - Name is p14-ap7-analytics-on-7.
   - Commit is a57926ac21278f58f36499c9116f3ae4b413753a, equal to HEAD. image_tag is a57926ac2127.
   - analytics is true, runtime is false, the instance type is m5.xlarge, and the Region is us-east-1.
   - Both trees are clean, and the account matches the bootstrap.
   - Counts are 2/0/1.
   - created_utc is 02:39:39Z, about 1 minute before my check at 02:40:35Z, so it is inside 12 h.
3. .txt PASS.
   - "will be created" is 1: module.emr[0].aws_emr_cluster.this.
   - "must be replaced" is 1: module.emr[0].aws_emr_managed_scaling_policy.this.
   - "will be destroyed" is 0, so there are no other destroys.
   - m5.xlarge appears 2 times and the K11 tag 3 times.
   - IAM, KMS, security group, S3, DynamoDB, Neptune and S3 Vectors addresses among the changes: 0.
   - The Plan line reads "Plan: 2 to add, 0 to change, 1 to destroy."
4. package-record.json PASS. Tag is a57926ac2127, commit equals HEAD, tree is clean, createdUtc is 02:14:40Z (unchanged).
5. git status --porcelain PASS, 0 lines.
6. Records dir PASS.
   - deploy-record.json is attempt 6's PASS (planName p14-ap7-analytics-on-6, lastStep done).
   - pipeline-record.json is run 4's. runLabel is ap7-tier-small-4, finalState is FAILED, error is PipelineStageFailed.
   - upload-record.json has tag a57926ac2127, commit equal to HEAD, created 02:26:16Z. The run-5 block reuses it.
7. Live state PASS.
   - 0 active EMR clusters, 0 ECS clusters, 0 Neptune clusters.
   - Cluster j-07263152U8FLAT14MBPH is TERMINATED, reason USER_REQUEST ("Terminated by user request").
   - It was ready at 2026-11-24T02:24:20.1Z.
   - EndDateTime is 2026-11-24T02:36:23.2Z (AWS printed 2026-11-23T20:36:23.231-06:00).
   - That is about 12 minutes (0.201 h), about $0.14 at $0.72 per hour, or about $0.17 with NAT and EBS.
   - Cost log: EMR spend for attempts 3 to 6 is about $1.48, plus NAT. The phase bound is $5 (K19).
ASSUMPTIONS:
- The K20 account (manual terminate, not a code failure) comes from the human's statement. The USER_REQUEST end state I observed is consistent with it.
- The pipeline record's FAILED state is run 4's abort. I did not assess the run's own cause.
RISKS:
- deploy.sh will overwrite deploy-record.json, and the later steps will overwrite pipeline-record.json and upload-record.json. The human's block should copy all three aside first. Suggested names are deploy-record-p14-ap7-analytics-on-6.json, pipeline-record-ap7-tier-small-4.json and upload-record-a57926ac2127.json.
- The package record is unchanged, so the jar and image tag are the same as attempt 6. K18 and the Spark step are still untested live.
- The new cluster costs about $0.72 to $0.83 per hour from ready, and the NAT adds about $0.05 per hour. The NAT has run since 2026-11-23T20:32:09Z.
- Alarms and the 9443 egress rules were not re-checked in this preflight.
MANUAL ACTION REQUIRED: The human copies the three records aside. Then the human runs the approved deploy of p14-ap7-analytics-on-7 with the admin profile in a plain shell.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: The human's deploy block, then read-only verification of the new cluster by deploy-engineer.

Deployment record: commit a57926ac21278f58f36499c9116f3ae4b413753a, plan checksum sha256=bf2e69fd5e9c9d3e747b4de91efafc7010fa9b48fcdab5e3c24fbf2cc7fad278, account matches the bootstrap (number not recorded), Region us-east-1, environment course.
Revisions and digests: none. No images are pushed, and the package tag a57926ac2127 is local only.
Health and smoke results: not applicable (no deploy, no ECS service).
Alarms: not checked in this preflight.
Rollback actions: none

---
Orchestrator note (not part of the agent's report): the run-5 block skips `--upload-only` (K20), and the full
pipeline run writes only `pipeline-record.json`, not `upload-record.json`, so the upload record is not overwritten;
the block copies aside the deploy and pipeline records only.
