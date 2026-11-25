STATUS: COMPLETE
OWNER: deploy-engineer
WORK ORDER: Phase 14 AP7, read-only verification of the third EMR apply (p14-ap7-analytics-on-3) and report update. The cluster is up. Two items could not be verified because scholarchain-ro lacks the permissions.
FILES CREATED: none
FILES MODIFIED:
- reports/deployments/2026-11-23-course.md (rewritten with Write: plan rows 2 to 4, K9 to K11, attempts 2 and 3, cluster verification, cost table)
COMMANDS RUN (read-only, scholarchain-ro, under timeout, literal arguments):
- Read/cat of deploy-record.json and deploy-record-p14-ap7-analytics-on-2-failed.json, ls of the records dir, Read of human-approvals.md, git status --porcelain, git rev-parse HEAD
- aws emr list-clusters (active, and created after 19:00Z), describe-cluster, list-instances (by group type, and for the failed cluster), list-steps (count and names), get-managed-scaling-policy, get-auto-termination-policy
- terraform output -json toggles; aws ecs list-clusters; aws neptune describe-db-clusters; aws cloudwatch describe-alarms
- One call (`aws emr list-instance-groups`) failed with "invalid choice" in this CLI version; I used list-instances with --instance-group-types instead.
- git status --porcelain after my write: 0 lines.
TEST RESULTS: not applicable (no smoke test at this step; the human runs it)
VALIDATION RESULTS:
1. deploy-record.json: result PASS, lastStep done, planName p14-ap7-analytics-on-3, commit 5bce77e7b5b5e0b8f5c6f0d9a7e7a321c7215095 (HEAD), approved sha256 2ebf02ed...d6d8, started 20:52:43Z, ended 20:57:53Z, images empty, smoke NOT-APPLICABLE. The -2 failure record: result FAIL, lastStep apply, commit 1e3952088fba, 20:43:58Z to 20:44:58Z. The first-failure record and the base record also exist.
2. Cluster j-075061527YC3SAC0YT6J (scholarchain-course-analytics, emr-7.14.0): state WAITING; created 2026-11-23T20:52:55Z, ready 2026-11-23T20:57:41Z; MASTER 1 x m5.xlarge RUNNING, CORE 2 x m5.xlarge RUNNING; tags include for-use-with-amazon-emr-managed-policies=true. It has one step (j01-dblp-extract) PENDING at the time of my read, so the pipeline had barely started (the human started it at 20:59:57Z). I did not monitor it.
3. Failed cluster of attempt 2, j-0715227LKAHBNSXYMF: TERMINATED_WITH_ERRORS, reason VALIDATION_ERROR ("Service role scholarchain-course-emr-service has insufficient EC2 permissions"), created 20:44:07Z, ended 20:44:54Z, 0 instances.
4. Toggles output: analytics true, nat true, runtime false. No ECS cluster, no Neptune cluster. Only one active EMR cluster.
5. Alarms: the four course alarms are OK. Billing_Alarm remains in ALARM (pre-existing, non-course, K5).
NOT VERIFIED (permissions):
- Auto-termination idle timeout: `GetAutoTerminationPolicy` is AccessDenied for scholarchain-ro. The expected 30-minute timeout is unconfirmed.
- Managed scaling limits: `GetManagedScalingPolicy` is AccessDenied for scholarchain-ro. Unconfirmed.
- Both read the same way: a read-only IAM gap, not a deployment error. The human can read them with the admin profile (`aws emr get-auto-termination-policy --cluster-id j-075061527YC3SAC0YT6J` and `get-managed-scaling-policy`), or the orchestrator can accept the Terraform plan as evidence. Because auto-termination is the cost backstop (the NAT keeps billing either way), I recommend the human confirm the idle timeout.
- Redaction: two AccessDenied error messages printed the account number in my tool output. It is not in the report or this message.
ASSUMPTIONS:
- The cluster WAITING with one PENDING step is normal at the start: the Step Functions pipeline adds steps one at a time.
- The cost times use the EMR timeline fields, converted to UTC (14:57:41 -06:00 = 20:57:41Z).
RISKS:
- Cost clock: EMR billing started at 20:57:41Z, about $0.72 per hour for 3 x m5.xlarge, about $0.83 per hour with NAT and EBS. NAT and EIP bill since 20:32:09Z. Against the $3 bound, the pipeline's 2 h wait bound would reach about $1.7 for this window. If the idle auto-termination is missing, a finished or stuck pipeline keeps billing until the analytics-off plan.
- The unconfirmed idle timeout (above) is the main open risk.
- The tag K11 fix worked (cluster created). The two earlier attempts cost nothing for EMR instances; NAT and EIP were billed from 20:32:09Z.
MANUAL ACTION REQUIRED: optional for the human, the two admin-profile reads above. Otherwise none.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: the pipeline result (experiment-engineer: run ID, counts, rejects, duration). Then the analytics-off / runtime-on plan (a new signed plan at the current HEAD, deploy.sh with push and --smoke-health-only), and I will preflight it. Copy deploy-record.json aside first (to deploy-record-p14-ap7-analytics-on-3.json), because deploy.sh overwrites it.

Deployment record
- Commit SHA: 5bce77e7b5b5e0b8f5c6f0d9a7e7a321c7215095 (tag 5bce77e7b5b5)
- Plan checksum: 2ebf02ed6c7cf7badca2039a871104216c062af655a6baa5e4c743306bb2d6d8 (p14-ap7-analytics-on-3, 2/0/0, applied PASS). Earlier: 675f7bb5...4207 (base, PASS), 8dee78e3...0b08 (attempt 1, FAIL), 9c87df1d...db6d (attempt 2, FAIL).
- Account: matches bootstrap (yes), `<account-id>`; Region us-east-1; environment course

Revisions and digests: none (--no-push; ECR empty; no service).
Health and smoke results: not applicable yet (runtime off).
Alarms: four course alarms OK; Billing_Alarm in ALARM, pre-existing and non-course (K5).
Rollback actions: none
