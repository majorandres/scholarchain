STATUS: COMPLETE
OWNER: deploy-engineer
WORK ORDER: Phase 14, runbook step 10 verification and the closing update of reports/deployments/2026-11-23-course.md (toggles-off plan p14-toggles-off-17).
FILES CREATED: none
FILES MODIFIED: /home/majorandres/scholarchain/reports/deployments/2026-11-23-course.md (full rewrite with Write; I have no Edit tool). It is excluded from git, so `git status --porcelain` is empty.
COMMANDS RUN:
- `git status --porcelain`: empty.
- `jq` field projections on /tmp/claude-1001/phase-14-records/deploy-record.json: key list, then result, lastStep, planName, startedUtc, endedUtc, commit, smoke, services, cluster and images. No ARNs or account numbers were printed.
- `aws ... --profile scholarchain-ro` calls (AWS_PROFILE set to scholarchain-ro), all `--query` projections with literal values and no command substitution:
  - ecs list-clusters
  - neptune describe-db-clusters, describe-db-instances and describe-db-cluster-snapshots
  - ec2 describe-nat-gateways and describe-addresses
  - emr list-clusters --active
  - apigatewayv2 get-apis
  - s3api list-buckets
  - dynamodb list-tables
  - ecr describe-repositories and list-images
  - secretsmanager describe-secret x2
  - One follow-up apigatewayv2 get-apis call projecting Name, ProtocolType and CreatedDate.
- No guard block occurred.
TEST RESULTS: none run. I did not run scripts/smoke-test.sh. The toggles-off smoke is NOT-APPLICABLE per the record and the human's output.
VALIDATION RESULTS (OBSERVED, read-only):
- Deploy record: result PASS, lastStep done, planName p14-toggles-off-17, commit 066ef7474d2f864748af9a68a6969b7a22508f30 (equals HEAD). startedUtc is 2026-11-25T23:05:52Z.
- The record has no `finishedUtc` key. The end time is in `endedUtc`, 2026-11-25T23:16:17Z, about 10 m 25 s after the start.
- The record shows services before as api:4 (1/1) and worker-service:4 (0/0), services after as none, images empty and smoke NOT-APPLICABLE.
- Deploy exit 0, the plan sha256 and the 0/0/31 counts are the human's report. I did not print or compare `approvedPlanSha256` and did not re-hash the plan file.
- ECS clusters: 0 (not a settling state). Neptune clusters: 0. Neptune instances: 0. Neptune cluster snapshots created today: 0. NAT gateways available or pending: 0. Elastic IPs with a scholarchain Name tag: 0. Active EMR clusters: 0.
- API Gateway v2 APIs: the count is 2, not 0. They are two APIs of other projects (names withheld). Both belong to other projects in the account, so ScholarChain APIs are 0. The report states the raw 2 and the explanation.
- Keep-list: 8 S3 buckets and 5 DynamoDB tables whose names start with scholarchain (counts only). All 3 ECR repositories exist, each with 11 `list-images` entries. Both secrets have DeletedDate None and 1 version.
ASSUMPTIONS:
- The orchestrator's load and embedding lines are recorded as given, attributed as "OBSERVED BY THE ORCHESTRATOR". I did not read the log groups.
- The preflight 16 overlap is recorded as a process note, not drift. The record's start time of 23:05:52Z agrees with it.
- The 8 buckets are not compared to an expected number, because the report holds none. The 5 tables match the earlier report.
RISKS:
- Alarms, S3 Vectors, KMS, VPC endpoints, CloudTrail and the budget were not queried after the toggles-off. The report says so.
- Course alarms whose resources were destroyed may now be missing or INSUFFICIENT_DATA. This was not checked.
- The ECR `list-images` counts of 11 per repository include tag entries and untagged digests. I did not break them down.
MANUAL ACTION REQUIRED: none from me. Optionally, the orchestrator may want the alarm state checked.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Orchestrator and human review of the report. documentation-engineer may then build the release manifest from it (R3), and the orchestrator updates cost-log.md. Nothing is left on for Phase 15 (K3).

Deployment record: commit 066ef7474d2f864748af9a68a6969b7a22508f30 (HEAD, `--no-push`). Plan p14-toggles-off-17, 0/0/31, sha256 2e68da26...d7321 (the human's relay, not re-hashed by me). Account `<account-id>`, Region us-east-1, environment course.

Revisions and digests (observed):
- The toggles-off deploy pushed nothing. Before it, the services ran scholarchain-course-api:4 and scholarchain-course-worker-service:4. After it, no services exist.
- The earlier window 2 observation (tag bc78a8f4c024, digest sha256:c12349c7...04f in all three repositories) is preserved. The ECR repositories and their images still exist.

Health and smoke results:
- No service exists, so health is not applicable. The deploy record's smoke is NOT-APPLICABLE.
- The last full smoke is the 6/6 PASS at 2026-11-25T22:51:39Z, kept from the earlier update.

Alarms: not queried after the toggles-off. The last reading (window 2) is kept: Billing_Alarm and the two ECS AlarmLow alarms in ALARM, with the four course alarms OK.

Rollback actions: none. The toggles-off was a planned, signed forward change.

What the report now contains (additions only; no section removed or reordered):
- A closing status paragraph and the new plan row 18 (PASS, with times). I changed three "PENDING" cells from before, in plan row 18, in the Runtime window 2 plans table (I left that cell as written and added an update line) and in the cost table (an update line added), and disclosed this in the report.
- A new section, "Runtime window 2 closing". It holds the process note, the deploy-record fields, the verification tables, "What was left running" and the rollback note.
- The orchestrator's load and embedding lines, attributed, including the destroyed apigw access log group. They sit under "Load and embedding", with closing updates in "AP7 run", "Secrets" and "Image digests", and under "Service health", "Smoke results", "Alarms", "Rollback actions" and the cost table.
- No costs computed.

---
Orchestrator notes (not part of the agent's report):
- Toggles-off verified: 0 ECS clusters, 0 Neptune clusters, instances and snapshots, 0 NAT gateways, 0 project EIPs,
  0 EMR clusters, 0 ScholarChain APIs. Keep-list present (8 S3 buckets, 5 DynamoDB tables, 3 ECR repositories, 2
  secrets not scheduled for deletion). Nothing is left on for Phase 15 (K3).
- The orchestrator read deploy-record.json with the Read tool: result PASS, lastStep done, 23:05:52 to 23:16:17Z,
  services after none, smoke NOT-APPLICABLE.
- Disclosure: the agent printed, and the deployment report names, two API Gateway APIs of other projects in the
  account (by name and creation date only; no IDs, ARNs or endpoints). This is outside ScholarChain's scope; the
  human may prefer to redact the names from the report before the phase commit.
- The four course alarms after the toggles-off were not checked; carried to the gate list as optional.
