STATUS: COMPLETE
Overall: PASS (read-only post-deploy check, p15-w2-toggles-off, commit 60cd923). Items 1 to 5 all PASS. There are two non-failing notes: the apply wording in item 1 and the KMS result in item 3.

OWNER: deploy-engineer
WORK ORDER: Phase 15 window 2, read-only post-deploy check after the toggles-off deploy. No report file was written (the orchestrator archives this message).
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
- Read of deploy-record.json and deploy-record-p15-w2-runtime-on.json.
- ls and grep on the records folder logs.
- Read-only AWS CLI calls with `--profile scholarchain-ro --region us-east-1`: neptune, ecs, apigatewayv2, servicediscovery, ec2 (nat, addresses, route tables, vpc endpoints, instances, vpcs), logs, s3api, dynamodb, sqs, ecr, s3vectors, kms, secretsmanager, cloudwatch, emr, elbv2/elb, rds, stepfunctions, and opensearch/es list-domain-names.
- One combined command was blocked by the guard (class W4, `$P` as a shell-write target). The block was triggered by a stray `>/dev/null` I had put on a throwaway line. I dropped that line and re-ran the same read-only calls without it. I did not work around the guard.
TEST RESULTS: not run. smoke-test.sh was not applicable, because no API or ECS service exists.
VALIDATION RESULTS: see the items below.
ASSUMPTIONS:
- The "Destroy complete" count comes from the apply log. The line is the Terraform 1.x "Apply complete! Resources: 0 added, 0 changed, 31 destroyed." There is no literal "Destroy complete" string.
- The kept-resources check treats the "scholarchain" name prefix as the stack.
RISKS:
- No KMS customer-managed keys or aliases exist. The only KMS keys are 4 AWS-managed defaults (Lambda, RDS, S3, Secrets Manager), all enabled. If the stack was expected to own a customer-managed key, none is visible. This predates the toggles-off and is not drift from it.
- The Step Functions state machine scholarchain-course-pipeline remains. It is a free resource, and it was not in the destroy list.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: The orchestrator archives this report. The human decides on the next window-2 step.

Deployment record
- Commit: 60cd923344d34b43970a589ba991d8bcc4400810, image tag 60cd923344d3.
- Plan: p15-w2-toggles-off, approved sha256 d887224b0709b8ce5e1079da4308f41143be9b623e58e9174195ea83eb79b412.
- Account: <account-id>. Region: us-east-1. Environment: scholarchain-course.
- Run window: 2026-11-28T04:34:44Z to 04:45:04Z.

Revisions and digests (observed)
- The new deploy-record.json shows result PASS, lastStep done, images [], cluster "", services.after [], apiUrl "" and smoke NOT-APPLICABLE.
- Its services.before lists scholarchain-course-api:6 (desired 1, running 1) and scholarchain-course-worker-service:6 (desired 0, running 0).
- No new image was pushed or deployed.

Health and smoke results
1. PASS - Deploy log and record.
   - The stdout log's last line is "RESULT: PASS deployed 60cd923344d3 with the approved plan p15-w2-toggles-off".
   - Step 8 printed "no ECS service in the state" and "no API endpoint in the state (runtime is off): smoke test not applicable".
   - The apply log (apply-p15-w2-toggles-off.log) ends "Apply complete! Resources: 0 added, 0 changed, 31 destroyed." This matches the plan's 31 (neptune 9, network 3, runtime_compute 19).
   - Terraform outputs show toggles analytics_enabled=false, nat_enabled=false and runtime_enabled=false.
   - A grep of the stdout log for error, warn and destroy-complete lines found no error or warning lines.
   - The backup record deploy-record-p15-w2-runtime-on.json exists. Its mtime of 22:34 local is before the new deploy's start (04:34Z, which is 22:34 local, the same minute), so it was written before the new record. It shows commit 69d41a6272678060617ff7b56dc90823460e9497, plan p15-w2-runtime-on, api:6 and worker-service:6, smoke FAIL, result DEPLOYED-SMOKE-FAILED, and an API URL. It is the runtime-on record and looks unchanged.
2. PASS - Gone.
   - Neptune: describe-db-clusters and describe-db-instances return nothing (cluster scholarchain-course-graph and its instance are gone).
   - ECS: scholarchain-course-cluster is INACTIVE, and list-clusters is empty. The services api and worker-service are therefore gone.
   - API Gateway: the HTTP API 5nqkbs8lfk is not listed. Only two other-project APIs remain (WikiLensApi, WikiVerifyApi), which are not ScholarChain. There are no VPC links.
   - Cloud Map: no namespaces.
   - NAT gateway nat-087eb93868509eb1f: state deleted.
   - EIP eipalloc-07bca645960c61202: InvalidAllocationID.NotFound. No addresses exist in the region.
   - App egress route: no route table references the NAT gateway. The scholarchain-course-app route table has only the local route and 2 gateway-endpoint routes, with no 0.0.0.0/0.
   - Log group /scholarchain-course/apigw: absent.
3. PASS - Kept (existence and status only).
   - S3: 8 scholarchain-prefix buckets, with names masked. They are artifacts, curated, graph, logs, rag, raw and reports under scholarchain-course-<id>-, plus the tfstate bucket.
   - DynamoDB: ArtifactRegistry, EntityLinkCache, EvidenceBundle, QuerySession and RunLedger, all ACTIVE.
   - SQS, ApproximateNumberOfMessages and NotVisible, all 0 and 0:
     - embedding-work
     - embedding-work-dlq
     - graph-load
     - graph-load-dlq
   - ECR: 3 repositories (api, worker, loader).
   - S3 Vectors: 1 vector bucket with 5 indexes.
   - KMS: see the risk above. There are no customer-managed keys or aliases.
   - Secrets Manager: scholarchain/anthropic-api-key and scholarchain/voyage-api-key, with no DeletedDate. No values were read.
   - Log groups present: /scholarchain-course/api, /worker, /loader and /sfn/pipeline.
   - CloudWatch dashboard: scholarchain-course-overview is present.

Alarms
Not in this work order's checklist and not queried.

4. PASS - Hourly billing check. None found.
   - NAT gateways: none in pending, available or deleting state.
   - Elastic IPs: none.
   - EC2 instances: none.
   - ECS: no clusters and no tasks.
   - EMR: no active clusters.
   - Neptune, RDS and other DB instances or clusters: none.
   - VPC endpoints: only 2 Gateway-type endpoints (dynamodb and s3, both available). These are free. No Interface-type endpoints.
   - Load balancers (v2 and classic): none.
   - API Gateway (ScholarChain): none.
   - OpenSearch domains: none.
   - The VPC and its subnets, route tables and security groups remain. They are free and expected.
5. PASS - Drift. Every one of the 31 destroyed resources I checked is gone. These are the Neptune cluster and its instance, the ECS cluster and services, the API and VPC link, the Cloud Map namespace, the NAT gateway, the EIP, the egress route and the apigw log group. Every kept resource listed in item 3 still exists, except KMS, which has no customer-managed key. No leftover or orphaned resource was seen. I did not check task definitions or IAM roles in detail. The apply log shows task definitions being destroyed (checked only in that log).

Rollback actions
none

---
Orchestrator notes (not part of the agent's report):
- Archived verbatim; only the harness's two-space indent was removed.
- Item 1, wording: the preflight said the task definitions have skip_destroy = true, so the destroy leaves the
  registered revisions in place. The agent says the apply log shows them "being destroyed"; both fit, since
  Terraform reports a skip_destroy resource as destroyed in its own state. Not checked further.
- KMS: a grep of infra/terraform/modules for "kms" finds no match, so the stack uses AWS-managed default keys (S3,
  Neptune storage, Secrets Manager) by design. Carried to the gate as a read-only question for infra-engineer and
  documentation-engineer: does any document claim a customer-managed key? Not a window-2 problem.
- Record gap: the runtime-on backup record shows result DEPLOYED-SMOKE-FAILED with smoke FAIL. human-approvals.md W2-P3
  records the deploy as done and a health-only smoke PASS after the load, but not the deploy's own smoke result.
  Probable reading, not checked: deploy.sh ran its full smoke before the graph was loaded, so check 3 could not be
  VERIFIED. The human confirms.
- Also seen: two API Gateway APIs of another project in the account; the agent named them. Not ScholarChain, not
  touched.
- Window 2's billable runtime ended at 04:45:04Z (apply end). From now on, only storage, the S3 Vectors indexes and
  DynamoDB on-demand bill.
