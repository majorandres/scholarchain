STATUS: COMPLETE (item 6 not run: BLOCKED by the guard, see below; the load logs are unverified)
OWNER: deploy-engineer
WORK ORDER: Phase 14, runbook step 9. Read-only verification of the live runtime, then update reports/deployments/2026-11-23-course.md with a "Runtime window 2 (2026-11-25)" section.
FILES CREATED: none
FILES MODIFIED: /home/majorandres/scholarchain/reports/deployments/2026-11-23-course.md (full rewrite with Write. Existing sections are preserved. I added a status-update paragraph, plan rows 16 to 18, the new section "Runtime window 2 (2026-11-25)", and "Update (runtime window 2)" notes under Image digests, Service health, AP7 run, Smoke results, Alarms, Rollback actions and the cost table.)
COMMANDS RUN: `git status --porcelain` (empty), `git rev-parse HEAD` (066ef7474d2f864748af9a68a6969b7a22508f30). AWS reads, all with AWS_PROFILE=scholarchain-ro: `ecr describe-images`, `ecs list-clusters`, `ecs list-services`, `ecs describe-services`, `ecs describe-task-definition`, `ecs list-tasks`, `ecs describe-tasks`, `neptune describe-db-clusters`, `neptune describe-db-instances`, `cloudwatch describe-alarms`. Local reads: `ls -t` of the records directory, and `jq` field projections on smoke-record.json. One command (the loader log lookup) was blocked by the guard before it ran.
TEST RESULTS: I ran no smoke script and no `--self-test`. The human's smoke exit 0 and self-test exit 0 are reported only.
VALIDATION RESULTS (observed):
1. ECR: tag bc78a8f4c024 resolves to sha256:c12349c7fb6411ca7112d93ce447c9543bbcd9378800447993e06d47cb84b04f in scholarchain-course/api, /worker and /loader (one image, three tags). The api and worker-service task definitions, `scholarchain-course-api:4` and `scholarchain-course-worker-service:4`, both reference tag bc78a8f4c024.
2. ECS: the only cluster is scholarchain-course-cluster. `api` is desired 1, running 1, pending 0, rollout COMPLETED, 1 deployment. `worker-service` is desired 0, running 0, pending 0, COMPLETED. The cluster has 1 RUNNING task, in group service:api. Standalone `family:` tasks: 0.
3. Neptune: 1 cluster, available. 1 instance, db.r6g.large, available.
4. Alarms in ALARM: 3. They are `Billing_Alarm` (pre-existing, K5) and the two ECS target-tracking AlarmLow alarms for api and worker-service. These are scale-in alarms that sit in ALARM on idle services, which I take to be normal but did not confirm from their definitions. The four course alarms are not in ALARM. I did not read their history, so I don't know whether any fired during the load.
5. Smoke record: /tmp/claude-1001/phase-14-records/smoke-record.json was the newest. There is no /tmp/scholarchain-records smoke record. Details: createdUtc 2026-11-25T22:51:39Z, mode aws, healthOnly false, commit 066ef7474d2f (equals HEAD), overall PASS, 6 of 6. healthz 200, readyz 200, query 200 with answerStatus=VERIFIED, evidence 200, idempotency 200 with Idempotent-Replayed=true, invalid-json 400 INVALID_JSON.
6. Loader log check: NOT RUN. The guard blocked it (X1, command substitution `$(...)` in my command). I did not retry or work around it. The load attempt number, the LOADED/FAILED states and the verification counts are therefore not verified. The report says so. The only indirect evidence is `/readyz` 200 plus a VERIFIED query, which implies a loaded graph. That is an inference, not a load verification.
Marking in the report: each item is labeled OBSERVED (by me) or REPORTED (by the human or orchestrator). Plan names, counts, sha256 values, preflights 14 and 15 PASS, K33 and K34 causes and fixes, and the load and embedding runs are REPORTED. The deploy exit codes are "not reported" (the exit 5 is only the expected value). I did not re-read the decisions, approvals or preflight files, and I did not re-verify the sha256 values.
ASSUMPTIONS: Revision 3 of each task definition belongs to plan 15 (inference only). The AlarmLow alarms are normal idle-service scale-in alarms.
RISKS: The runtime is still ON. Neptune db.r6g.large (about $0.3287/h), NAT and EIP (about $0.05/h), 1 api task and API Gateway are billing until the toggles-off plan p14-toggles-off-17 is applied. The cost total is not computed in the report. Nothing here verifies the Neptune load counts or the K1 embedding result.
MANUAL ACTION REQUIRED: The human applies p14-toggles-off-17 (pending; not seen by me). Optionally the human, or a later run with literal values and no `$(...)`, gets the loader log lines. Before the toggles-off, the human may want the Neptune verification counts line while the logs and cluster still exist.
BLOCKED-ON OWNER: human (optional, item 6 only)
BLOCKED-ON EVIDENCE: guard-dangerous.sh class X1 blocked my loader log-group lookup, which used command substitution. Nothing else is blocked.
NEXT GATE: Human-approved toggles-off plan p14-toggles-off-17, then my preflight and post-deploy verification and a closing report update. Then the orchestrator and documentation-engineer take the release manifest.

Deployment record: HEAD 066ef7474d2f864748af9a68a6969b7a22508f30 (script-only K34). The deployed image tag is bc78a8f4c024 (commit bc78a8f). Plan p14-k31-runtime-on-15 is 31/0/0 with sha 9475b72c...2341. Plan p14-k33-runtime-on-16 is 4/2/4 with sha 9fe6b711...99d2. Both are REPORTED. Region us-east-1, environment course, account `<account-id>` (not printed).
Revisions and digests (observed): api:4 and worker-service:4, tag bc78a8f4c024, digest sha256:c12349c7fb6411ca7112d93ce447c9543bbcd9378800447993e06d47cb84b04f in all three repositories.
Health and smoke results: the full smoke PASS 6/6 (observed in the record). The service state is as in item 2.
Alarms: as in item 4.
Rollback actions: none. K33 and K34 were fixed forward.

---
Orchestrator notes (not part of the agent's report):
- Step 9 verification PASS for items 1 to 5. Item 6 was blocked by the guard (X1) and not retried by the agent.
- The orchestrator read the load and embedding lines itself, read-only with scholarchain-ro and literal commands
  (no substitution), with S3 bucket hosts and any 12-digit number masked by sed before printing
  (`aws logs tail /scholarchain-course/loader --since 8h` and `/scholarchain-course/worker`, grep for status lines):
  - 17:48:59Z `load#neptune#vertices: REFUSED` (attempt 4 under K32: GetLoaderJobStatus 400 "The load with id =
    8ce78e1c-... does not exist") — the K33 trigger.
  - 21:29:21Z manifest ok (run sc-run:v1:9177977c…6f92; 1043 files checked), after the K33 redeploy.
  - 22:27:22Z `load#neptune#vertices#attempt4: LOADED - load fac150e9-5003-47c8-8864-5d626f614a07
    totalRecords=8306611`; `load#neptune#edges: LOADED - load 5b6a4038-b4aa-40ef-a3d4-95544b8fcc46
    totalRecords=19796466`; `verification: counts 12/12 equal, edges sampled 200, checked 200, failures 0`;
    `load#neptune#verify: LOADED`. The load took about 58 min on db.r6g.large with no OUT_OF_MEMORY (K31 answered).
    The refused attempt 4 was not written as an attempt; the successful one is attempt4.
  - 22:34:25Z worker embed run (K1, collaboration-community.jsonl only): index collaboration-community-v1 units=500
    embedded=500 written=500 rejected=0 failedUnits=0 notReached=0 tokens=117882, elapsed 46 s, `result: OK (exit 0)`.
  - The verification line's seed value was masked by the 12-digit rule (a false positive, not an account number).
- These observations go into the deployment report at deploy-engineer's closing update after the toggles-off.
- The 2 AlarmLow alarms are ECS target-tracking scale-in alarms on idle services; they disappear with the runtime.
