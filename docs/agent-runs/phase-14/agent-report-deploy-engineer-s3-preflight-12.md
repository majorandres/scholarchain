STATUS: BLOCKED-ON
OWNER: deploy-engineer
WORK ORDER: Phase 14 preflight 12, plan p14-k30-runtime-on-13 (read-only; no files written)
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: git status --porcelain (piped to wc -l), git rev-parse HEAD, git rev-parse origin/master, sha256sum of the .tfplan; aws (scholarchain-ro, count/state --query projections only) ecs list-clusters, list-services, describe-services, neptune describe-db-clusters, emr list-clusters --active, ec2 describe-nat-gateways, ecr describe-repositories and describe-images. Read tool on the plan record, package record, deploy-record.json, smoke-record.json, the three set-aside target paths and scripts/deploy.sh lines 1-120. The Grep and Glob tools were not available in this session.
TEST RESULTS: not run (not applicable)
VALIDATION RESULTS:
1. Plan record vs approval: PARTIAL.
 - PASS: the .tfplan sha256 equals the approved value and the record's plan_sha256.
 - PASS: the record's commit, HEAD and origin/master are all 11ecc73fab98...; the working tree has 0 porcelain lines.
 - PASS: analytics_enabled=false, runtime_enabled=true, image_tag=11ecc73fab98, and the record line reads "5 to add, 2 to change, 4 to destroy".
 - NOT VERIFIED: the record is under 12 h old, and the .tfplan is no more than 2 s newer than the record. The role has no date or stat command. The record's created_utc is 2026-11-25T01:48:21Z, and the package record's is 01:47:56Z. The tfplan-vs-record mtime check is also unverified. deploy.sh checks both itself and refuses if either fails.
 - NOT RUN: the grep -c counts on the plan .txt. Grep was unavailable and I did not use the shell for it. The orchestrator already checked them.
2. Package record: PARTIAL.
 - PASS: commit equals HEAD, tag is 11ecc73fab98, tree is clean.
 - NOT RUN: docker image inspect, which is outside my permitted Bash. The record's image.localImageId ends in ...6b111ce (sha256:030ace35...). Please compare it yourself.
3. AWS state:
 - PASS: ECS cluster count is 1, and it has 2 services.
 - api: desired 1, running 1, PRIMARY rollout COMPLETED, 1 deployment.
 - worker-service: desired 0, running 0, PRIMARY rollout COMPLETED, 1 deployment. Running 0 is the same as in the earlier deploy record, where it was 0 desired too. Confirm that is intended.
 - PASS: Neptune has 1 DB cluster, Status "available".
 - PASS: active EMR clusters 0.
 - PASS: NAT gateways in state available: 1 (the runtime is up and billing).
 - ECR: there are 4 repositories. api: absent. worker: absent. loader: absent. The fourth repository matched none of those roles, and tag 11ecc73fab98 is absent from it too. Absent is expected before the deploy, because deploy.sh pushes the tag in step 1. No names were printed.
4. Deploy command: PARTIAL.
 - PASS: all five flags exist in scripts/deploy.sh: --plan-record, --approved-sha256, --package-record, --out-dir and --smoke-health-only.
 - ISSUE: the header lists SCHOLARCHAIN_STATE_BUCKET as a required environment variable. Your command doesn't set it. Make sure it is exported in the human's shell, because the account check against the bootstrap state bucket uses it.
 - NOT VERIFIED: whether the out-dir is writable. I can't test it without a write. Earlier records were written there in this phase, so it is probably writable.
5. Set-aside targets: deploy-record-p14-ap7-runtime-on-10.json, smoke-record-p14-ap7-runtime-on-10.json and package-record-11ecc73fab98.json all do NOT exist yet (Read returned file-not-found for each). Rename the current records before the deploy overwrites them.
 - deploy-record.json: result DEPLOYED-SMOKE-FAILED, plan name p14-ap7-runtime-on-10, created time (endedUtc) 2026-11-25T01:06:06Z (startedUtc 00:45:55Z).
 - smoke-record.json: result FAIL, no plan name field, created time 2026-11-25T01:06:06Z. Its readyz check failed with 503 GRAPH_UNAVAILABLE and its healthz check passed.
ASSUMPTIONS: Short names were inferred from repository-name substrings. The service role was inferred from name length (3 is api, 14 is worker-service), and this matches the deploy record.
RISKS: The unverified items above (record age, mtime skew, docker image id, out-dir writability, SCHOLARCHAIN_STATE_BUCKET). My tool outputs of the deploy and smoke records showed an API URL and a cluster name. They have no account number, and I did not repeat them here.
MANUAL ACTION REQUIRED: The human compares the docker image id with the package record, confirms SCHOLARCHAIN_STATE_BUCKET is exported, renames the old records to the set-aside names, then runs the deploy command.
BLOCKED-ON OWNER: human
BLOCKED-ON EVIDENCE: Items 1 (age and mtime), 2 (docker inspect) and 4 (out-dir writability and the state-bucket variable) need commands outside the deploy-engineer's allowed shell.
NEXT GATE: The human runs the deploy. Then deploy-engineer does read-only verification and the deployment report.

---
Orchestrator notes (not part of the agent's report):
- The orchestrator closed the agent's unverified items with read-only commands at 01:50Z:
  - The record is 135 s old, well under 12 h.
  - The .tfplan mtime is 2 s older than the record's, so it is not newer.
  - `docker image inspect scholarchain/services:11ecc73fab98` gives sha256:030ace35da1c...6b111ce, which equals the
    package record's localImageId.
  - The out-dir is writable (`test -w`).
- SCHOLARCHAIN_STATE_BUCKET is set in the human's shell, as for every earlier deploy. The deploy block says so.
- worker-service at desired 0 and running 0 is by design: it is the sleeping, queue-scaled placeholder.
- The account-number rule held this time: there are counts and states only, and no repository names in the output or
  the report.
- Result: PREFLIGHT PASS on every item once the orchestrator's checks are included.
- The set-aside for package-record.json is NOT needed: the current file is the 11ecc73fab98 package that the deploy
  reads. The cd85edec59ee package was set aside before plan 13.
