STATUS: COMPLETE
OWNER: deploy-engineer
WORK ORDER: Phase 14 preflight 13, AWS-state check for plan p14-toggles-off-14 (31 destroys). Read-only. Plan record, sha256, age, clean tree and plan action lines were not rechecked, as instructed.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN (all with scholarchain-ro, count/state projections only):
- ecs list-clusters (length)
- ecs list-tasks (RUNNING length)
- ecs describe-clusters (counts)
- ecs list-tasks (all) followed by describe-tasks (length of tasks whose group starts with `family:`)
- ecs describe-services (desired/running/pending)
- neptune describe-db-clusters (length, Status, DeletionProtection)
- emr list-clusters --active (length)
- ec2 describe-nat-gateways, state=available (length)
- grep on scripts/deploy.sh
TEST RESULTS: not run (none requested)
VALIDATION RESULTS:
1. ECS
- Clusters: 1.
- RUNNING tasks: 1. PENDING tasks: 0.
- Standalone tasks (group starts with `family:`): 0. This was counted over all tasks in the cluster.
- Services: 2 active. One has desired 1, running 1, pending 0. The other has desired 0, running 0, pending 0.
- describe-services returned the two services in an unlabelled order, so I did not map them by name. The 1/1/0 service is presumably api, and the 0/0/0 one is presumably worker. This is unverified.
- No loader or other standalone task is running, so ClusterContainsTasksException is not expected from standalone tasks.
- The one running task is service-owned (api). Cluster deletion also needs the service to be gone first. That is in the plan, which I did not recheck.
2. Neptune
- DB clusters: 1.
- Status: available.
- DeletionProtection: False. This is as expected.
3. Active EMR clusters: 0, as expected.
4. NAT gateways in state available: 1, as expected.
5. scripts/deploy.sh (read via grep, not the full file)
- The flags `--plan-record`, `--approved-sha256`, `--out-dir` and `--no-push` all exist. The usage lines are 6 to 8, and the parsing is at lines 79 to 99.
- `--no-push` is allowed for a runtime-off plan. Line 199 refuses it only when runtime_enabled is true: "--no-push is only for a runtime-off plan".
- Under `--no-push`, the image steps are skipped (lines 213 and 290).
- Smoke step with runtime off (lines 309 to 341):
  - With no API endpoint in the state, smoke_result is set to NOT-APPLICABLE and the script prints "no API endpoint in the state (runtime is off): smoke test not applicable".
  - Smoke runs only when an API URL exists. In that case it runs scripts/smoke-test.sh --aws.
  - A smoke FAIL exits with code 5.
  - A runtime-off deploy therefore does not fail on smoke.
  - Not read: whether the script's later steps also apply when the state still holds an API endpoint. The plan destroys runtime_compute, and the order of state reads versus apply was not checked.
ASSUMPTIONS: The single ECS cluster and single Neptune cluster are the project's. I did not print names to confirm.
RISKS:
- Destroying the Neptune cluster is irreversible. DeletionProtection is off, so nothing blocks it. Whether a final snapshot is taken depends on the plan, which I did not check.
- The api task is running and will be stopped by the destroy. That is expected.
MANUAL ACTION REQUIRED: The human runs deploy.sh with the admin profile in a separate terminal, if they approve.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none. The guard did not block any command.
NEXT GATE: Human approval, then the human runs `scripts/deploy.sh --plan-record <NAME>.record --approved-sha256 <HEX64> --no-push [--out-dir DIR]`. I can then verify read-only that the Neptune cluster, the NAT gateway and the ECS services are gone.

---
Orchestrator notes (not part of the agent's report):
- PREFLIGHT PASS.
  - ECS: 1 running task, owned by the api service; 0 standalone tasks, so no loader task is left to block the
    cluster delete.
  - Neptune: available, DeletionProtection false.
  - EMR: 0 active. NAT: 1 available.
  - `--no-push` is valid for a runtime-off plan, and the smoke step becomes NOT-APPLICABLE.
- The agent did not check for a final snapshot. infra-engineer's K31 report gives `skip_final_snapshot = true`
  (modules/neptune/variables.tf:106-110, not overridden), and the plan creates no snapshot resource (0 creates).
- The account-number rule held: counts and states only.
