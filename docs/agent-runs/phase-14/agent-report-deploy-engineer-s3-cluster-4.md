STATUS: COMPLETE
OWNER: deploy-engineer
WORK ORDER: Phase 14 AP7, read-only verification of the fourth EMR apply (p14-ap7-analytics-on-4) and report update
FILES CREATED: none
FILES MODIFIED:
- reports/deployments/2026-11-23-course.md (rewritten with Write: K9 to K16 one line each, run 1 FAILED, attempt 4 verification, cost table)
COMMANDS RUN (read-only, scholarchain-ro, under timeout, literal arguments): cat of deploy-record.json and the records dir; reads of human-approvals.md and decisions.md; aws emr list-clusters, describe-cluster, list-instances, get-auto-termination-policy, get-managed-scaling-policy; aws ec2 describe-security-groups and describe-security-group-rules; terraform output -json toggles; aws ecs list-clusters; aws neptune describe-db-clusters; aws cloudwatch describe-alarms; git rev-parse HEAD, git status --porcelain (0 lines after my write).
TEST RESULTS: not applicable
VALIDATION RESULTS:
1. deploy-record.json: PASS, lastStep done, planName p14-ap7-analytics-on-4, commit eb0d885dd941999e7633cedb0c586a835b4d380d (equals HEAD), approved sha256 11f066e4...9c1f, 21:47:41Z to 21:52:48Z. deploy-record-p14-ap7-analytics-on-3.json is present.
2. New cluster j-0040799MIPST95NE4F5: RUNNING, emr-7.14.0, created 21:47:51Z, ready 21:52:38Z, MASTER 1 x m5.xlarge and CORE 2 x m5.xlarge all RUNNING, K11 tag true. Auto-termination IdleTimeout 1800 s (30 min). Managed scaling: Instances, min 2, max 4, max on-demand 4, max core 2. All as expected.
3. Egress rules live: emr-master to emr-service TCP 9443 ("Primary node to the service-access group") and emr-core to emr-service TCP 9443 ("Core and task nodes to the service-access group").
4. Toggles: analytics true, nat true, runtime false. No ECS cluster, no Neptune. Only one active EMR cluster. The four course alarms are OK; Billing_Alarm is in ALARM (pre-existing, K5).
5. Cost log: old cluster j-075061527YC3SAC0YT6J ready 20:57:41Z, ended 2026-11-23T21:28:57Z (TERMINATED, USER_REQUEST), about 31 minutes, about $0.37. New cluster ready (EMR billing start) 21:52:38Z at about $0.72 per hour (about $0.83 with NAT and EBS). NAT and EIP since 20:32:09Z, about $0.05 per hour.
ASSUMPTIONS: rows 3 to 5 of the approvals were preflighted by the orchestrator (disclosed in the report); the package record is for tag eb0d885dd941 per the orchestrator, which I did not re-read.
RISKS:
- Cost clock: the EMR cluster bills until the pipeline ends and the 30-minute idle timeout fires, or the analytics-off plan. The NAT keeps billing until a plan removes it. Rough phase cost so far: about $0.45 (NAT about $0.07 plus the first cluster about $0.37) plus the second cluster at about $0.72 per hour.
- The 2 h pipeline bound would put this window near $1.9 plus earlier costs, within the $3 bound; a further failed run would need a cost check.
MANUAL ACTION REQUIRED: none from me.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: run ap7-tier-small-2 result (experiment-engineer). Then the analytics-off / runtime-on plan (new signed plan at HEAD), deploy.sh with push and --smoke-health-only; copy deploy-record.json aside first (to deploy-record-p14-ap7-analytics-on-4.json). I will preflight it.

Deployment record
- Commit SHA: eb0d885dd941999e7633cedb0c586a835b4d380d
- Plan checksum: 11f066e4077295b3a6aabb34984229b82a7a8c6eb86b950974703a077b179c1f (p14-ap7-analytics-on-4, 4/0/1, applied PASS)
- Account: matches bootstrap (yes), `<account-id>`; Region us-east-1; environment course

Revisions and digests: none (--no-push).
Health and smoke results: not applicable yet (runtime off).
Alarms: course alarms OK; Billing_Alarm in ALARM, pre-existing and non-course (K5).
Rollback actions: none
