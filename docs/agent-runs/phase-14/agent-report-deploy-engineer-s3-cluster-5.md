STATUS: COMPLETE
OWNER: deploy-engineer
WORK ORDER: Phase 14 AP7 attempt 5, read-only verification of the deploy of p14-ap7-analytics-on-5, and a report update
FILES CREATED: none
FILES MODIFIED: /home/majorandres/scholarchain/reports/deployments/2026-11-23-course.md
  - Rewritten with Write because I have no Edit. It has a new "Attempt 5 deploy" section, plan row 6, K17, and an attempt-5 cluster row in the cost table.
  - Attempt-4 details are condensed.
COMMANDS RUN: all read-only, with literal arguments, under timeout, on the default scholarchain-ro profile, with no --profile flag.
  - git rev-parse HEAD and git status --porcelain
  - ls of the records dir, sha256sum of two set-aside records, and a grep -c on a third
  - Read of deploy-record.json, upload-record.json, and the attempt-4 report
  - aws emr list-clusters, describe-cluster, list-instances (all, and MASTER only), get-managed-scaling-policy, get-auto-termination-policy, and list-steps
  - aws ec2 describe-security-groups, aws ecs list-clusters, aws neptune describe-db-clusters, and aws cloudwatch describe-alarms
  - terraform output -json toggles, in envs/course
  - Four commands failed on my own mistakes and were rerun correctly: list-instance-groups, two describe-security-group-rules filters, and terraform output from the wrong directory. The guard blocked nothing.
TEST RESULTS: not applicable
VALIDATION RESULTS:
1. deploy-record.json: result PASS, lastStep done, planName p14-ap7-analytics-on-5, commit aedb1ea00cd2bd118118cb8211c524f8ba2e92fe (equals HEAD), imageTag aedb1ea00cd2, approved sha256 ea41cfd1caae7f08d642bc03c03ad7c63f66b07f78aaf3fb7e5416e77fadee6c, 2026-11-24T01:02:04Z to 01:07:16Z, images empty, smoke NOT-APPLICABLE. The three set-aside records exist: deploy-record-p14-ap7-analytics-on-4.json, pipeline-record-ap7-tier-small-2.json, and upload-record-eb0d885dd941.json.
2. upload-record.json: tag aedb1ea00cd2, commit equals HEAD, created 01:08:50Z.
   - er-resolve.sh sha256 is e9f6807978f5b6d754f14281642f91247e91ae39d9addfd5c9c98a6c21248aca, a match.
   - hadoop-job.sh sha256 is 8d822e4a9e5cc5d137c2458cb6b5c403e4d7e5e125e4f32e73a79bbecaec02d7.
   - Jar sha256 values: hadoop dc5a22c4...19df, entityResolution 60ef7cf9...c746, spark 2f16da01...ed2d.
3. New cluster j-029330611UKGM3EJPCIQ (scholarchain-course-analytics):
   - State is WAITING at observation, release emr-7.14.0, created 01:02:14Z, ready 01:07:02Z (AWS printed -06:00 local times).
   - 1 MASTER and 2 CORE, 3 instances in total, all m5.xlarge and RUNNING.
   - The K11 tag is true.
   - IdleTimeout is 1800 (read with get-auto-termination-policy; describe-cluster showed null for that field).
   - Managed scaling is Instances, min 2, max 4, max on-demand 4, max core 2.
   - Exactly one active cluster.
   - Steps seen: j01-dblp-extract COMPLETED, j02-source-normalize COMPLETED, j03-exact-identifier-index RUNNING. I did not monitor them.
4. Security groups: both TCP 9443 egress rules are live. emr-master has "Primary node to the service-access group" and emr-core has "Core and task nodes to the service-access group".
5. Toggles are analytics true, NAT true, runtime false. There are 0 ECS clusters and 0 Neptune clusters. The four course alarms are OK. Billing_Alarm is in ALARM, pre-existing (K5).
6. Cost log: the cluster's ready time (EMR billing start) is 2026-11-24T01:07:02Z, at about $0.72 per hour (about $0.83 with NAT and EBS). NAT and EIP have run since 2026-11-23T20:32:09Z, at about $0.05 per hour.
   - The attempt-4 cluster is no longer active. I did not read its end time, so its billed duration is unverified. The report says so.
Git tree: git status --porcelain shows 0 lines after my write.
ASSUMPTIONS: The human's report of the pipeline start (pipeline-aedb1ea00cd2-20261124T010914Z at 01:09:14Z) is unobserved by me. The package-step PASS is also the human's report.
RISKS:
- The cluster bills at about $0.72 per hour until the 30-minute idle timeout fires after the pipeline ends, or until the analytics-off plan runs.
- NAT keeps billing until a plan removes it.
- Phase total against the $3 bound: only the attempt-3 cluster (about $0.37) and NAT are costed in the report. The attempt-4 duration and the attempt-5 accrual are not, so a cost check is needed if run 3 fails or runs long.
MANUAL ACTION REQUIRED: none from me.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: the result of run ap7-tier-small-3 (experiment-engineer), then the analytics-off / runtime-on plan. Before that deploy, copy deploy-record.json aside to deploy-record-p14-ap7-analytics-on-5.json. I will preflight it.

Deployment record
- Commit SHA: aedb1ea00cd2bd118118cb8211c524f8ba2e92fe (image tag aedb1ea00cd2)
- Plan checksum: ea41cfd1caae7f08d642bc03c03ad7c63f66b07f78aaf3fb7e5416e77fadee6c (p14-ap7-analytics-on-5, 2 add / 0 change / 1 destroy, applied PASS)
- Account: matches bootstrap (yes), <account-id>; Region us-east-1; environment course

Revisions and digests: none (--no-push). No ECR image or task revision exists.
Health and smoke results: not applicable yet (runtime off).
Alarms: course alarms OK; Billing_Alarm in ALARM, pre-existing and non-course (K5).
Rollback actions: none

---
Orchestrator note (not part of the agent's report): the attempt-4 cluster's end time is known from
experiment-engineer's run 2 record (`agent-report-experiment-engineer-ap7-run2-record.md`): idle auto-termination at
2026-11-23T22:43:44.5Z, 0.931 h, about $0.67. It goes into the deployment report at the next deploy-engineer task.
