PASS: all six preflight checks passed. Git, plan sha, record, package record and live state match what you described. The runtime-on plan is identical to window 1's apart from the EMR cluster id, the commit and image tag, and the destroyed cluster's step list.

WARNING (the human must see this verbatim):
- The saved plan has no create or change for the ECR repositories. The image tag 69d41a627267 is NOT yet in ECR. It is absent from scholarchain-course/api, /worker and /loader, which hold only the window-1 and earlier tags (fbe11ac9839e and four others).
- deploy.sh itself pushes it, so run it WITHOUT --no-push. --no-push is refused for a runtime-on plan.
- Docker was not checked. The local image scholarchain/services:69d41a627267 must have ID sha256:d6475ae0a0c929b0d92996dae02b90f1aa6e98622ca8b56995363c7fbaf6c40a, or deploy.sh refuses with exit 2.
- Pass `--package-record /tmp/claude-1001/phase-15-w2-records/package-record.json`, or set SCHOLARCHAIN_RECORDS_DIR to that directory. The default is `<out-dir>/package-record.json`, and the default out-dir is /tmp/scholarchain-records.
- The existing deploy-record.json in the records directory (from p15-w2-b4-on) will be overwritten.
- One live-state fact beyond what you described: the B-4core cluster has 5 running EC2 instances. Its idle timeout is 1800 s, so it may auto-terminate before you apply (see item 6).

1. Git: PASS
- HEAD = origin/master = 69d41a6272678060617ff7b56dc90823460e9497.
- `git status --short` is empty.

2. Record and plan: PASS
- The sha256sum of p15-w2-runtime-on.tfplan is 0b6f982bb203b8d179c91d6523a716e64a40568ff341ef4e13c87e628854579a. That equals both the record and your approved value.
- Record fields match your summary:
  - commit 69d41a6272678060617ff7b56dc90823460e9497
  - image_tag 69d41a627267
  - tree_infra_scripts and tree_all both clean
  - analytics_enabled=false, runtime_enabled=true
  - emr_primary_instance_type=m5.xlarge, neptune_instance_class=db.r6g.large
  - region us-east-1, account_matches_bootstrap=yes
  - "Plan: 28 to add, 0 to change, 2 to destroy."
  - created_utc 2026-11-27T17:18:39Z
- The 28 create addresses are:
  - Neptune, 9: aws_iam_role.bulk_load; aws_iam_role_policy.bulk_load; aws_iam_role_policy.loader["scholarchain-course-loader"]; aws_iam_role_policy.reader["scholarchain-course-api"]; aws_neptune_cluster.this; aws_neptune_cluster_instance.writer; aws_neptune_cluster_parameter_group.this; aws_neptune_parameter_group.this; aws_neptune_subnet_group.this.
  - runtime_compute[0], 19:
    - apigatewayv2: api, integration.ingress, route.default, stage.default, vpc_link
    - appautoscaling_policy.cpu["api"], appautoscaling_policy.queue["worker-service"]
    - appautoscaling_target.this["api"], appautoscaling_target.this["worker-service"]
    - cloudwatch_log_group.apigw
    - ecs_cluster.this
    - ecs_service.this["api"], ecs_service.this["worker-service"]
    - ecs_task_definition.this["api"], ["loader"], ["worker"], ["worker-service"]
    - service_discovery_private_dns_namespace.this
    - service_discovery_service.this["api"]
- The 2 destroys are module.emr[0].aws_emr_cluster.this and module.emr[0].aws_emr_security_configuration.this. There is no replace and no in-place update.
- Comparison with window 1 (p15-w1-runtime-on, sha d79d0a45…471b, still present):
  - The set of 28 create plus 2 destroy addresses is identical.
  - From the first create (`neptune[0].aws_iam_role.bulk_load`) to the end of the file, the plan text differs in only three places: the destroyed EMR cluster id in the outputs, and the two "Saved the plan to" and apply-hint path lines. The IAM role and role-policy creates (trust and policy documents) are therefore identical.
  - In the destroyed cluster, the cluster id, ARN, master DNS, commit and image-tag paths, run tag, input subset (tier-tiny in w1, tier-small in w2) and the step list differ. That difference is in state being destroyed, not in anything created.
  - The container_definitions of all four task definitions are "(known after apply)". The image tag cannot be read from the plan. It is bound through the record's image_tag, which deploy.sh checks equals HEAD[:12].
- No NAT, EIP, route, VPC, S3, DynamoDB, S3 Vectors, KMS or Secrets resource appears among the creates or destroys.

3. Package record: PASS
- commit = HEAD, tag 69d41a627267, tree "clean", createdUtc 2026-11-27T14:57:26Z.
- Image: repository scholarchain/services (local name), tag 69d41a627267, localImageId sha256:d6475ae0….6c40a.
- The record also lists the hadoop, entity-resolution and spark jars with sha256 values.
- deploy.sh pushes that local image to the ECR repositories `scholarchain-course/api`, `/worker` and `/loader`, which come from the Terraform output ecr_repository_urls. The local name scholarchain/services is not an ECR repository.

4. Live state, read-only with scholarchain-ro: PASS
- EMR: exactly one active cluster, j-002092136G6ORTC5SN8P (scholarchain-course-analytics), state WAITING.
  - Created 10:19:12-06:00, ready 10:23:32-06:00 (about 16:19Z and 16:23Z).
  - Idle timeout 1800 s, termination protection false.
  - 5 running EC2 instances in the account, which I take to be the 1 master and 4 core nodes.
- Neptune clusters: 0.
- ECS clusters: 0.
- NAT gateway: 1, state available.
- vCPU quota (L-1216C47A): 24. EMR will be destroyed and Fargate and Neptune do not use EC2 vCPU, so there is no quota risk.

5. deploy.sh: PASS
- Your planned flags are accepted. The only refusal tied to the flags is `--no-push` with a runtime-on plan. `--smoke-health-only` is a valid option and only adds `--health-only` to the smoke test.
- Preflight gates (all exit 2 on refusal):
  - tree clean
  - record commit equals HEAD
  - record image_tag equals HEAD[:12]
  - record trees both clean
  - approved sha equals the plan file's sha and the record's sha
  - plan file not newer than the record by more than 2 s
  - record age within 12 h (SCHOLARCHAIN_MAX_PLAN_AGE_HOURS default)
  - package record clean, with matching tag and commit
  - local image ID equals the package record's localImageId
  - caller's account matches the bootstrap state bucket
- Plan age: the record mtime is 17:18:39Z (11:18:39-06:00), so the deadline is 2026-11-28T05:18:39Z. Now is about 17:21Z.
- It refuses inside an agent session and with the read-only profile (sc_require_human_write). I did not run it.
- Order of writes:
  1. ECR login.
  2. Push scholarchain/services:69d41a627267 to each repository in ecr_repository_urls (api, worker, loader). A tag already present is not pushed again. None of the three has it, so it pushes three times.
  3. Re-hash the plan file.
  4. `terraform apply` of exactly that saved plan, with SC_TF_TIMEOUT.
  5. `aws ecs wait services-stable`, bounded by SCHOLARCHAIN_STABLE_TIMEOUT_SECONDS (default 900).
  6. Write deploy-record.json, then run `scripts/smoke-test.sh --aws <api_endpoint> --health-only` (checks 1, 2 and 6).
- Expected exit code with an empty Neptune: 5 (EXIT_SMOKE_FAILED), as in window 1. Check 2 (readyz) should fail with 503 GRAPH_UNAVAILABLE, and checks 1 and 6 should pass. The record would read result DEPLOYED-SMOKE-FAILED, and the services stay up.
- Exit 0 is possible only if readyz returns 200. That is not expected without a loaded graph, though I did not verify it.
- Exit 4 means a push, apply or ECS stability failure.
- This expected exit 5 is based on the script reading and the window-1 outcome you cited. Nothing was run.

6. EMR already auto-terminated before apply: this is provider behaviour, not verified here
- The saved plan carries the destroy action, and `terraform apply` of a saved plan does not refresh first. The state still holds the cluster, so the destroy is attempted.
- My understanding of the AWS provider's aws_emr_cluster delete is that it calls TerminateJobFlows and then waits for state TERMINATED. Termination of an already-terminated cluster should return success or a no-op and the wait should pass immediately. I expect the destroy to succeed and the security configuration destroy to follow.
- I have not tested this, and nothing in this repository confirms it. If the apply errors on that destroy, evidence collection and recovery would come back through the orchestrator. Do not edit state.
- Using this plan is still the right course. Re-planning would change the sha, so a new approval would be needed.

Notes:
- One Bash command was blocked by the guard (class K1, a `.*` regex segment in a grep). I did not work around it. I reran the check with simpler patterns.
- `aws ecr describe-repositories` printed the account id in its error message. I have masked it as <account-id> and it is not repeated here.
- The Grep tool was unavailable, so I used shell grep and diff on the plan text. No files were written.

STATUS: COMPLETE
OWNER: deploy-engineer
WORK ORDER: Phase 15 window 2 preflight, plan p15-w2-runtime-on (read-only; no files, no AWS writes, no commits)
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
- git rev-parse HEAD
- git rev-parse origin/master
- git status --short
- sha256sum of the w1 and w2 plan files
- ls of the plans and records directories
- grep, diff, sort, uniq, sed and tail on plan .txt files (read-only, pipes only)
- aws (profile scholarchain-ro): emr list-clusters --active, emr describe-cluster, emr get-auto-termination-policy, neptune describe-db-clusters, ecs list-clusters, ec2 describe-nat-gateways, ec2 describe-instances, ecr describe-images, ecr describe-repositories, service-quotas get-service-quota
- Read of the records, deploy.sh and parts of smoke-test.sh
- One guard-blocked command, not retried in that form
TEST RESULTS: none run (smoke-test.sh not run; this is preflight)
VALIDATION RESULTS: checks 1 to 6 as above, all PASS. Item 6 is provider behaviour, not verified. Local docker image ID not checked (docker is outside my tool allowance).
ASSUMPTIONS:
- The 5 running EC2 instances are the B-4core cluster.
- The destroy of a terminated EMR cluster is a provider no-op.
- Expected exit 5 follows the window-1 outcome and the script logic.
RISKS:
- The image tag is not in ECR until deploy.sh pushes it. A push failure aborts before the apply.
- The cluster destroy may behave differently if the cluster is already terminated (item 6).
- Neptune and the writer db.r6g.large start incurring cost on apply.
- The existing deploy-record.json in the records directory is overwritten.
- The plan expires at 2026-11-28T05:18:39Z.
MANUAL ACTION REQUIRED: the human runs scripts/deploy.sh in a plain shell with the admin profile, with the plan record, the approved sha256 and --smoke-health-only, and without --no-push. Pass the package record or set SCHOLARCHAIN_RECORDS_DIR to /tmp/claude-1001/phase-15-w2-records.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: the human runs the deploy. The orchestrator then reruns deploy-engineer for read-only verification (image digests, task revisions, service health, alarms, smoke record) and the deployment report.

Deployment record (preflight)
- Commit SHA: 69d41a6272678060617ff7b56dc90823460e9497.
- Plan checksum: 0b6f982bb203b8d179c91d6523a716e64a40568ff341ef4e13c87e628854579a.
- Account: <account-id>, which the record says matches the bootstrap account.
- Region: us-east-1.
- Environment: course, runtime on, analytics off.

Revisions and digests: not applicable yet (nothing deployed; tag 69d41a627267 is not in ECR).
Health and smoke results: not run.
Alarms: not checked in this preflight.
Rollback actions: none.
