STATUS: COMPLETE
OWNER: deploy-engineer
WORK ORDER: Phase 14 AP7 attempt 6, read-only preflight of signed plan p14-ap7-analytics-on-6. No deploy, no AWS write.
FILES CREATED: none
FILES MODIFIED: /home/majorandres/scholarchain/reports/deployments/2026-11-23-course.md
- I added the "Attempt 6 preflight" section and a plan row 7.
- I added the attempt-4 and attempt-5 cluster end times to the cost table.
- I added the K19 note ($5 phase bound).
- I updated a few stale lines (the Package tag, and the run 3 result).
- The file is git-excluded, and the tree is still clean (0 lines after the write).
COMMANDS RUN:
- sha256sum on the .tfplan
- git rev-parse HEAD
- git status --porcelain (twice, 0 lines both times)
- date -u
- Read of the .record
- grep -c on the .txt for "will be created", "must be replaced", "will be destroyed", "m5.xlarge", the K11 tag, and the IAM/KMS/SG/S3/DynamoDB/Neptune/s3vectors address pattern
- grep for the Plan line, and for the action address lines (addresses only)
- grep of the four records (package, deploy, pipeline, upload), filtered to drop bucket and ARN lines
- ls of the records dir
- timeout 60 aws emr list-clusters --active (length query)
- timeout 60 aws emr describe-cluster for j-029330611UKGM3EJPCIQ
- timeout 60 aws ecs list-clusters (length query)
- timeout 60 aws neptune describe-db-clusters (length query)
- All AWS calls used the default scholarchain-ro profile.
- The guard blocked my first address grep (K1: a `.*` in the pattern could match the .aws directory). I did not work around it. I re-ran it as `grep -E "will be created|must be replaced|..."` with no `.*`.
TEST RESULTS: not applicable (smoke-test.sh not run; no deploy yet)
VALIDATION RESULTS: all 7 checks PASS.
1. Plan sha256 PASS. It is df005915afdf5a3cf000b4af6b72db97d3a6588e7881437600d81e4734c8ba37, equal to the approved value.
2. .record PASS.
   - Name is p14-ap7-analytics-on-6.
   - Commit is a57926ac21278f58f36499c9116f3ae4b413753a, equal to HEAD. image_tag is a57926ac2127.
   - analytics is true, runtime is false, the instance type is m5.xlarge, and the Region is us-east-1.
   - Both trees are clean, and the account matches the bootstrap.
   - Counts are 2/0/1.
   - created_utc is 02:15:11Z, about 1 minute before my check at 02:16:15Z, so it is inside 12 h.
3. .txt PASS.
   - "will be created" is 1: module.emr[0].aws_emr_cluster.this.
   - "must be replaced" is 1: module.emr[0].aws_emr_managed_scaling_policy.this. This accounts for the second add and the one destroy.
   - "will be destroyed" is 0, so there are no other destroys.
   - m5.xlarge appears 2 times and the K11 tag 3 times.
   - IAM, KMS, security group, S3, DynamoDB, Neptune and S3 Vectors addresses among the changes: 0.
   - The Plan line reads "Plan: 2 to add, 0 to change, 1 to destroy."
4. package-record.json PASS.
   - Tag is a57926ac2127, commit equals HEAD, tree is clean, and createdUtc is 02:14:40Z.
   - Package exit 0 rests on the human's report, which I did not observe.
   - Its spark jar sha256 is e98f1383...22f5. That differs from run 3's upload (2f16da01...ed2d), as expected after K18. The upload record will change.
5. git status --porcelain PASS, 0 lines.
6. Records dir PASS.
   - deploy-record.json is attempt 5's PASS (planName p14-ap7-analytics-on-5, lastStep done).
   - pipeline-record.json is run 3's. runLabel is ap7-tier-small-3, finalState is FAILED (error PipelineStageFailed, 01:09:14Z to 01:27:54Z), and the wrapperErResolve sha256 is e9f6807978f5b6d754f14281642f91247e91ae39d9addfd5c9c98a6c21248aca.
   - upload-record.json is run 3's upload (tag aedb1ea00cd2, commit aedb1ea0..., created 01:08:50Z).
   - The earlier set-aside copies are present in the dir: deploy-record-p14-ap7-analytics-on-4.json, pipeline-record-ap7-tier-small-2.json and upload-record-eb0d885dd941.json.
   - The human's block must copy these three aside before the deploy.
7. Live state PASS.
   - 0 active EMR clusters, 0 ECS clusters, 0 Neptune clusters.
   - Cluster j-029330611UKGM3EJPCIQ is TERMINATED, reason USER_REQUEST ("Terminated by user request").
   - It was ready at 2026-11-24T01:07:02Z (AWS printed 2026-11-23T19:07:02.08-06:00).
   - EndDateTime is 2026-11-24T01:32:11.7Z (AWS printed 2026-11-23T19:32:11.726-06:00).
   - That is about 25.2 minutes (0.419 h), about $0.30 at $0.72 per hour, or about $0.35 with NAT and EBS.
   - Cost log note: the attempt-4 cluster ended by idle auto-termination at 2026-11-23T22:43:44.5Z, 0.931 h, about $0.67 (source: experiment-engineer's run 2 record, not observed by me). The phase bound is now $5 (K19).
ASSUMPTIONS:
- Run 3's cause of failure and its counts belong to experiment-engineer's record. I only read the FAILED finalState from pipeline-record.json.
- The NAT toggle was not re-observed this run. It should still be on from earlier attempts.
RISKS:
- deploy.sh will overwrite deploy-record.json, and the later steps will overwrite pipeline-record.json and upload-record.json. Copy all three aside first.
- The new cluster costs about $0.72 to $0.83 per hour from ready, and the NAT adds about $0.05 per hour.
- K17 and K18 and the ER copy-back and Spark steps are not yet confirmed live.
- The $5 phase bound (K19) is the only bound that matters now. Baseline spend is in the report.
MANUAL ACTION REQUIRED: The human copies deploy-record.json, pipeline-record.json and upload-record.json aside. Then the human runs the approved deploy of p14-ap7-analytics-on-6 with the admin profile in a plain shell.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none (the one guard block, K1 on the `.*` in my own grep pattern, was handled by re-running the grep without it)
NEXT GATE: The human's deploy block, then read-only verification of the new cluster by deploy-engineer.

Deployment record: commit a57926ac21278f58f36499c9116f3ae4b413753a, plan checksum sha256=df005915afdf5a3cf000b4af6b72db97d3a6588e7881437600d81e4734c8ba37, account matches the bootstrap (number not recorded), Region us-east-1, environment course.
Revisions and digests: none. No images are pushed, and the package tag a57926ac2127 is local only.
Health and smoke results: not applicable (no deploy, no ECS service).
Alarms: not checked in this preflight.
Rollback actions: none

---
Orchestrator note (not part of the agent's report): RISKS says K17 and the ER copy-back are not confirmed live. That is
outdated: run 3 confirmed K17 (`java /usr/lib/jvm/jre-17/bin/java (major 17)`) and the ER copy-back (9 objects,
RESULT: PASS). Only K18 and the Spark step remain untested live.
