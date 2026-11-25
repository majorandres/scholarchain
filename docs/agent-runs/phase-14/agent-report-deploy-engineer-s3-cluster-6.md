STATUS: COMPLETE
OWNER: deploy-engineer
WORK ORDER: Phase 14 AP7 attempt 6, read-only verification of the deploy of p14-ap7-analytics-on-6, and a report update
FILES CREATED: none
FILES MODIFIED: /home/majorandres/scholarchain/reports/deployments/2026-11-23-course.md
  - Rewritten with Write, because I have no Edit. It has a new "Attempt 6 deploy" section, plan row 7 set to PASS, K18, and an attempt-6 cluster row in the cost table.
  - The attempt-5 detail is condensed into a summary. The attempt-4 end time and cost from the orchestrator note are included.
COMMANDS RUN: all read-only, under timeout, on the default scholarchain-ro profile, with no --profile flag.
  - git rev-parse HEAD and git status --porcelain.
  - ls of the records dir.
  - Read of the deploy record, the upload record, and the attempt-5 report.
  - aws emr list-clusters --active, describe-cluster, list-instances (all, then MASTER and CORE counts), get-managed-scaling-policy, and get-auto-termination-policy.
  - aws ec2 describe-security-groups, aws ecs list-clusters, aws neptune describe-db-clusters, and aws cloudwatch describe-alarms.
  - terraform output -json toggles, in envs/course.
  - One command failed on my own mistake: emr list-instance-groups is not a valid subcommand. I replaced it with list-instances by group type. The guard blocked nothing.
TEST RESULTS: not applicable
VALIDATION RESULTS:
1. deploy-record.json: PASS.
   - lastStep done, planName p14-ap7-analytics-on-6, commit a57926ac21278f58f36499c9116f3ae4b413753a (equals HEAD), imageTag a57926ac2127.
   - Approved sha256 df005915afdf5a3cf000b4af6b72db97d3a6588e7881437600d81e4734c8ba37, matching the approved df005915…ba37.
   - 2026-11-24T02:19:20Z to 02:24:35Z. Images empty, smoke NOT-APPLICABLE.
   - The three set-aside records exist: deploy-record-p14-ap7-analytics-on-5.json, pipeline-record-ap7-tier-small-3.json, and upload-record-aedb1ea00cd2.json.
2. upload-record.json: PASS.
   - Tag a57926ac2127, commit equals HEAD, created 02:26:16Z.
   - Spark jar sha256 e98f1383ff8a16501325f0c1a468661206ab0e89683778fea359917b4bd322f5, as expected.
   - er-resolve.sh e9f6807978f5b6d754f14281642f91247e91ae39d9addfd5c9c98a6c21248aca, as expected and unchanged.
   - hadoop-job.sh 8d822e4a9e5cc5d137c2458cb6b5c403e4d7e5e125e4f32e73a79bbecaec02d7, unchanged.
   - Other jars: hadoop dc5a22c4...19df and entityResolution 60ef7cf9...c746, both unchanged.
3. New cluster: PASS.
   - j-07263152U8FLAT14MBPH, scholarchain-course-analytics, state RUNNING at observation (the pipeline is running), release emr-7.14.0.
   - Created 2026-11-24T02:19:31.5Z, ready 02:24:20.1Z.
   - MASTER 1 and CORE 2, all m5.xlarge and RUNNING.
   - K11 tag is true.
   - IdleTimeout is 1800.
   - Managed scaling is Instances, min 2, max 4, max core 2, max on-demand 4.
   - Exactly one active cluster.
4. 9443 egress: PASS. emr-master and emr-core each have one egress rule, TCP 9443 to 9443. The rule description was not returned by this query. It was seen in attempt 5.
5. Toggles and other services: PASS.
   - Toggles are analytics true, NAT true, runtime false.
   - 0 ECS clusters and 0 Neptune clusters.
   - The four course alarms are OK. Billing_Alarm is in ALARM, pre-existing (K5).
6. Cost log: the cluster's ready time (EMR billing start) is 2026-11-24T02:24:20Z, at about $0.72 per hour (about $0.83 with NAT and EBS). It is recorded in the report.
Git tree: git status --porcelain shows 0 lines after my write. The report is git-excluded (K4).
ASSUMPTIONS: The pipeline execution pipeline-a57926ac2127-20261124T022643Z starting about 02:26:43Z is the human's report. I did not observe it, and I did not read the EMR steps this time.
RISKS:
- The cluster bills at about $0.72 per hour until it idles out (30 minutes after the pipeline ends) or the analytics-off plan runs.
- NAT bills at about $0.05 per hour until a plan removes it.
- EMR costed so far for attempts 3 to 5 is about $1.34, plus NAT. Against the $5 bound (K19), run 4's cost is open.
MANUAL ACTION REQUIRED: none from me.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: run ap7-tier-small-4's result (experiment-engineer), then the analytics-off / runtime-on plan. Before that deploy, copy deploy-record.json aside to deploy-record-p14-ap7-analytics-on-6.json. I will preflight it.

Deployment record
- Commit SHA: a57926ac21278f58f36499c9116f3ae4b413753a (image tag a57926ac2127)
- Plan checksum: df005915afdf5a3cf000b4af6b72db97d3a6588e7881437600d81e4734c8ba37 (p14-ap7-analytics-on-6, 2 add / 0 change / 1 destroy, applied PASS)
- Account: matches bootstrap (yes), <account-id>; Region us-east-1; environment course

Revisions and digests: none (--no-push). No ECR image or task revision exists.
Health and smoke results: not applicable yet (runtime off).
Alarms: course alarms OK. Billing_Alarm is in ALARM, pre-existing and non-course (K5).
Rollback actions: none
