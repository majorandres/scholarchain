STATUS: BLOCKED-ON
OWNER: deploy-engineer
WORK ORDER: Phase 14 preflight 16, plan p14-toggles-off-17 (read-only checks)
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: git rev-parse HEAD and origin/master; aws ecs list-tasks and describe-services; aws neptune describe-db-clusters and describe-db-instances; aws emr list-clusters --active; aws ec2 describe-nat-gateways (twice). All ran with AWS_PROFILE=scholarchain-ro and --query projections. I also ran grep on scripts/deploy.sh.
TEST RESULTS: not applicable
VALIDATION RESULTS:
1. PASS. HEAD and origin/master are both 066ef7474d2f864748af9a68a6969b7a22508f30.
2. PASS for standalone tasks: 0 RUNNING tasks in scholarchain-course-cluster. DISCREPANCY: api is desired 0, running 0, and worker-service is desired 0, running 0. Your step 9 check an hour ago showed api 1/1. Either the human or an earlier step scaled it down, or the runtime was already torn down. Both services are at 0, so nothing blocks the cluster delete.
3. PASS. Neptune cluster Status is available, DeletionProtection is False, and there is 1 cluster member. The instance count is 1.
4. EMR active clusters: 0 (PASS). NAT gateways in state available: 0, which is NOT the expected 1. A second query without the state filter returned exactly one NAT gateway, in state "deleting". So the NAT gateway is already being deleted. This is a plan-versus-reality drift: the plan's "network 3" destroys include the NAT gateway, and the EIP and route may be affected too. The deploy.sh run could fail or refresh differently on that resource.
5. PASS. scripts/deploy.sh accepts --no-push (line 99). It refuses --no-push only for a runtime-on plan (line 200). The smoke result is set to NOT-APPLICABLE at line 340.
ASSUMPTIONS: The default Region of the ro profile is the target Region. I did not verify this against the approval.
RISKS: The NAT gateway is already deleting, so the saved plan no longer matches live state. The apply of the saved plan may error on that resource, or it may succeed as a no-op if the deletion has finished. The human also needs to know why the services are at 0, since someone or something has changed the state since step 9.
MANUAL ACTION REQUIRED: The human should decide whether to proceed. The NAT gateway is deleting and api is 0/0, so confirm that this was intended (for example, an earlier partial run or manual action) before running deploy.sh. If a manual change was made, disclose it. A fresh plan may be needed if the saved plan fails on the NAT gateway.
BLOCKED-ON OWNER: human
BLOCKED-ON EVIDENCE: aws ec2 describe-nat-gateways returned state "deleting" (0 available). aws ecs describe-services returned api 0/0 and worker-service 0/0.
NEXT GATE: The human confirms the drift is expected and decides to proceed or re-plan. If proceeding, the human runs the approved deploy.sh command. I then verify the result read-only.

---
Orchestrator notes (not part of the agent's report):
- Not drift. The human had already started the approved toggles-off deploy when this preflight ran. Local evidence,
  read by the orchestrator at 17:07 local (23:07Z): the backups deploy-record-p14-k33-runtime-on-16.json and
  smoke-record-p14-k33-runtime-on-16.json were written at 17:05:52 local, and
  deploy-stdout-p14-toggles-off-17.log (17:06:34 local) shows the apply destroying the NAT gateway, the api and
  worker-service ECS services and the Neptune writer. The agent's observations (NAT "deleting", services 0/0) are
  that apply in progress.
- So this preflight ran during the deploy, not before it. The orchestrator's own plan checks (approval 17) had
  passed before the deploy. The process deviation (deploy before the preflight result) is recorded for the gate.
- The apigw log group was destroyed by this apply about 23:06Z, which also explains why `scholarchain-ro` could not
  find /scholarchain-course/apigw at about 23:00Z if the apply's destroys had begun; the K34 403 access-log lines
  are therefore not preserved. K34's evidence is the human's account in decisions.md and the 6/6 smoke record after
  the fix.
- The deploy stdout log in /tmp holds ARNs with the account number; it must be masked if archive-evidence copies it.
