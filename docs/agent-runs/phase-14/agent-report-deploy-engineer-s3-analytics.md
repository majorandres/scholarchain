STATUS: BLOCKED-ON
OWNER: deploy-engineer
WORK ORDER: Phase 14 AP7 step 2 (analytics on, runtime off): preflight of plan p14-ap7-analytics-on, secrets check, and the exact `deploy.sh --no-push` command
FILES CREATED: none
FILES MODIFIED:
- reports/deployments/2026-11-23-course.md (rewritten with Write: plan row 2, preflight, secrets, package record, step 1b closed, cost row)
COMMANDS RUN:
- git status --porcelain, git rev-parse HEAD
- sha256sum /tmp/claude-1001/phase-14-plans/p14-ap7-analytics-on.tfplan
- ls -l --time-style=full-iso on the .record and .tfplan, date -u, cat of the .record, ls of the records dir
- aws secretsmanager describe-secret (stages only) for the 2 secrets, scholarchain-ro, under timeout
- Read of /tmp/claude-1001/phase-14-records/package-record.json
- git status --porcelain after the writes: 0 lines
TEST RESULTS: not applicable (no smoke test at this step)
VALIDATION RESULTS (preflight, all PASS):
- The tree is clean; HEAD equals the approved SHA 459e82147ada440eedcc0e6b9c242bd5399a0296.
- The recomputed .tfplan sha256 is 8dee78e3cfc0a8e0fa056f233fcdbfb2bc052c6d704c40d6911767dfdc5c0b08. It equals the approval and `plan_sha256` in the record.
- The record's commit equals HEAD; `image_tag` is 459e82147ada. `tree_infra_scripts` and `tree_all` are clean.
- Toggles: analytics_enabled=true, runtime_enabled=false. `emr_primary_instance_type` is m5.xlarge; region us-east-1; `account_matches_bootstrap` is yes. The plan is 6 to add, 0 to change, 0 to destroy.
- `created_utc` is 20:27:14Z, about 2 minutes old at 20:29Z (limit 12 h). The plan file mtime (14:27:12 local) is not newer than the record (14:27:14).
- Secrets: both scholarchain/anthropic-api-key and scholarchain/voyage-api-key hold one version with stage AWSCURRENT. No value was read.
- package-record.json matches your summary: commit 459e8214..., tag 459e82147ada, tree clean, 3 jars, local image scholarchain/services:459e82147ada.
ASSUMPTIONS:
- `SCHOLARCHAIN_STATE_BUCKET` is exported in the human's shell, as for the base apply.
- `--no-push` is accepted because the plan has runtime_enabled=false.
- The records directory currently holds apply-p14-base.log, deploy-record.json (the p14-base one), package-record.json and storageAwsIt.log.
RISKS:
- deploy.sh overwrites deploy-record.json, so the p14-base record must be copied first (step in the command below).
- Cost: about $0.59 per hour while this plan is applied (EMR, NAT, EIP). Turn it off through the next plan when the pipeline ends. EMR auto-terminates after 30 idle minutes, but the NAT keeps running until the next plan.
- The NAT gateway and EIP are created by this plan, so `nat_enabled` becomes true.
- ECR repository naming: the package record's image repository is `scholarchain/services`, while ECR holds `scholarchain-course/{api,worker,loader}`. This matters at the push step (the runtime plan), not now.
MANUAL ACTION REQUIRED (human, plain terminal, repository root):
```text
export SCHOLARCHAIN_STATE_BUCKET=<state bucket name>
export SCHOLARCHAIN_RECORDS_DIR=/tmp/claude-1001/phase-14-records
cp -n /tmp/claude-1001/phase-14-records/deploy-record.json /tmp/claude-1001/phase-14-records/deploy-record-p14-base.json
AWS_PROFILE=scholarchain bash scripts/deploy.sh \
  --plan-record /tmp/claude-1001/phase-14-plans/p14-ap7-analytics-on.record \
  --approved-sha256 8dee78e3cfc0a8e0fa056f233fcdbfb2bc052c6d704c40d6911767dfdc5c0b08 \
  --no-push \
  --out-dir /tmp/claude-1001/phase-14-records
echo "exit=$?"
```
Paste back: the RESULT line, the DEPLOY-RECORD line, any "no ECS service" or "smoke not applicable" lines, and the exit code (0 is PASS). Do not paste the apply log. Note the apply end time (I read it from deploy-record.json) for the cost log.

Verification I will run after the apply (scholarchain-ro, read-only, under timeout):
1. Read deploy-record.json (result PASS, planName p14-ap7-analytics-on, start and end times, no images or services), and confirm deploy-record-p14-base.json still holds the base record.
2. `terraform output toggles`: analytics_enabled true, runtime_enabled false, nat_enabled true.
3. EMR: `aws emr list-clusters --active`, then `describe-cluster` and `list-instance-groups`: cluster state (WAITING or RUNNING, STARTING allowed briefly), the primary instance type m5.xlarge, the core group with 2 m5.large, the auto-termination idle timeout (expect 30 minutes), the managed scaling policy. Cluster ID only, no account number in the report.
4. No ECS cluster or service, no Neptune cluster.
5. No course alarm in ALARM (Billing_Alarm excluded per K5).
6. NAT gateway and EIP exist (describe-nat-gateways, state available).
7. The time the cluster came up (the cluster creation or ready timestamp), for the cost log. Then I update the report.

BLOCKED-ON OWNER: human
BLOCKED-ON EVIDENCE: the AWS write `terraform apply` of p14-ap7-analytics-on, via `scripts/deploy.sh --no-push` with the admin profile (decision F, AP1). The exact command is above.
NEXT GATE: the human runs the command and pastes RESULT, DEPLOY-RECORD and the exit code. Then continue me for the read-only verification. After that: AP7 steps 3 to 5 (slice upload, `--upload-only`, pipeline run by the human or experiment-engineer).

Deployment record
- Commit SHA: 459e82147ada440eedcc0e6b9c242bd5399a0296 (tag 459e82147ada)
- Plan checksum: 8dee78e3cfc0a8e0fa056f233fcdbfb2bc052c6d704c40d6911767dfdc5c0b08 (p14-ap7-analytics-on, 6/0/0)
- Account: matches bootstrap (yes), `<account-id>`; Region us-east-1; environment course

Revisions and digests: none (--no-push).
Health and smoke results: not applicable (runtime off).
Alarms: not re-checked at this step; Billing_Alarm remains the pre-existing non-course alarm (K5).
Rollback actions: none
