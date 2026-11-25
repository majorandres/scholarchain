STATUS: BLOCKED-ON
OWNER: deploy-engineer
WORK ORDER: docs/agent-runs/phase-14/prompt.md, AP5 step 1: base plan p14-base (both toggles off), two-step deploy step one (`deploy.sh --no-push`)
FILES CREATED:
- reports/deployments/2026-11-23-course.md
FILES MODIFIED: none
COMMANDS RUN:
- git status --porcelain (empty)
- git rev-parse HEAD (b29c6efdc8662aa519fd832f6f750460d28b25c7)
- sha256sum /tmp/claude-1001/phase-14-plans/p14-base.tfplan
- ls -l --time-style=full-iso on p14-base.record and p14-base.tfplan; date -u
- Read of p14-base.record, the deploy.sh header, infra/terraform/README.md "Phase 14 AP7 command sequence", and the phase-14 notes, decisions, approvals and cost log
- ls of /tmp/claude-1001/phase-14-records (exists, empty) and of reports/deployments (did not exist before my Write)
- No AWS call, no terraform call and no script was run. I did not read the .txt plan text or the .tfplan contents.
TEST RESULTS: not applicable (no smoke test yet; the stack does not exist)
VALIDATION RESULTS (preflight, all PASS):
- The tree is clean (porcelain empty).
- HEAD equals the approved SHA b29c6efdc8662aa519fd832f6f750460d28b25c7.
- The recomputed .tfplan sha256 is 675f7bb5281f5d512e9f53b746c3ffa2be9ccfad265bb6aa8e9149955f3b4207. It equals the approval and `plan_sha256` in the record.
- The record's commit equals HEAD. `image_tag` is b29c6efdc866. `tree_infra_scripts` and `tree_all` are clean.
- Both toggles are false. The record has `emr_primary_instance_type` m5.large, which is unused with analytics off.
- `region` is us-east-1 and `account_matches_bootstrap` is yes. The plan is 160 to add, 0 to change, 0 to destroy.
- `created_utc` is 2026-11-23T19:55:07Z. The clock read 19:56:25Z, so the record is about 1 minute old, within the 12 h limit.
- The plan file mtime (13:55:03 local) is not newer than the record (13:55:07).
ASSUMPTIONS:
- `deploy.sh --no-push` is accepted here because `runtime_enabled=false` in the plan (the script refuses `--no-push` for a runtime-on plan).
- The human has `SCHOLARCHAIN_STATE_BUCKET` exported. A shell that has not exported `SCHOLARCHAIN_RECORDS_DIR` gets the same result from `--out-dir`.
- The approved sha256 and plan record in the command below are taken from the human's Gate 0 approval, not invented.
RISKS:
- The account-wide $25 monthly budget is already exceeded by the $32.07 baseline (orchestrator observation). Budget alert emails will fire after the apply and are expected.
- The apply is 160 resources, all stateful or IAM shells, with no destroy. If it fails partway, the state is partial. In that case, collect the apply log and `deploy-record.json` and stop. Do not re-apply outside a saved approved plan.
- The apply log is raw terraform output (0600) and may hold the account ID. Do not paste it back.
MANUAL ACTION REQUIRED (human, in a plain terminal, from the repository root):
```text
export SCHOLARCHAIN_STATE_BUCKET=<state bucket name>   # already exported in your shell if you ran plan.sh
export SCHOLARCHAIN_RECORDS_DIR=/tmp/claude-1001/phase-14-records
AWS_PROFILE=scholarchain bash scripts/deploy.sh \
  --plan-record /tmp/claude-1001/phase-14-plans/p14-base.record \
  --approved-sha256 675f7bb5281f5d512e9f53b746c3ffa2be9ccfad265bb6aa8e9149955f3b4207 \
  --no-push \
  --out-dir /tmp/claude-1001/phase-14-records
echo "exit=$?"
```
Paste back:
- The `RESULT` line(s).
- The `DEPLOY-RECORD` line(s).
- The exit code. 0 is PASS, and any other code is a failure. In that case also paste the `STEP` lines and say which one failed.
- Do not paste the apply log. The terminal copy masks the account ID as <account-id>, but check before you paste.

Verification I will run read-only afterwards (AWS_PROFILE=scholarchain-ro, no writes):
1. Read `/tmp/claude-1001/phase-14-records/deploy-record.json`. Check that the commit is HEAD, the plan sha256 matches, and the step results are as expected. With `--no-push` there are no image digests and no service revisions yet.
2. `AWS_PROFILE=scholarchain-ro terraform -chdir=infra/terraform/envs/course output` (and `-json` for the bucket and repository names). Check that the `toggles` output has analytics and runtime both false. Redact the account ID in the report.
3. `aws secretsmanager describe-secret --secret-id scholarchain/anthropic-api-key` and the same for `scholarchain/voyage-api-key`, with `--profile scholarchain-ro`. They must exist with no `AWSCURRENT` version (empty containers). I read names and version-stage metadata only, never a value.
4. `aws ecr describe-repositories` to confirm the ECR repositories exist and are empty (`list-images`).
5. `aws cloudwatch describe-alarms --state-value ALARM` must return none. I will also list the alarms that exist.
6. Optionally `describe` and `list` calls to cross-check the 160 resources against the plan (buckets, tables, S3 Vectors, queues), and to confirm that no ECS service, Neptune cluster or EMR cluster exists.
Then I will fill the report sections for the outputs, alarms and base-stack cost. The image digests, revisions, service health, AP7 and smoke sections stay pending until the later steps.

BLOCKED-ON OWNER: human
BLOCKED-ON EVIDENCE: the AWS write `terraform apply` of p14-base, run through `scripts/deploy.sh --no-push` with the admin profile. The exact command is above under MANUAL ACTION REQUIRED. It is blocked by decision F (AP1).
NEXT GATE: the human runs the command and pastes the RESULT and DEPLOY-RECORD lines and the exit code. Then continue me with SendMessage to run the read-only verification and fill the report. After that comes AP5 step 1b (`storageAwsIt`), then step 2 (secret values, AP4).

Deployment record
- Commit SHA: b29c6efdc8662aa519fd832f6f750460d28b25c7
- Plan checksum: 675f7bb5281f5d512e9f53b746c3ffa2be9ccfad265bb6aa8e9149955f3b4207 (p14-base, 160/0/0)
- Account: matches the bootstrap state bucket, yes (`<account-id>`)
- Region: us-east-1
- Environment: course

Revisions and digests: none yet (no image push and no service in this step).
Health and smoke results: not run (the stack does not exist yet).
Alarms: not checked yet (read-only check follows the apply).
Rollback actions: none
