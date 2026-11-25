STATUS: COMPLETE
OWNER: deploy-engineer
WORK ORDER: Phase 14, AP7 run 7. Read-only preflight of plan `p14-ap7-analytics-on-9` at commit 2f899a8e90c2. Run-6 cluster cost-log read. Report update. Prepare the human's command block.
FILES CREATED: none
FILES MODIFIED: /home/majorandres/scholarchain/reports/deployments/2026-11-23-course.md (rewritten with Write, since I have no Edit tool)
COMMANDS RUN (all read-only, scholarchain-ro):
- git status --porcelain, git rev-parse HEAD, git rev-parse origin/master.
- sha256sum was not needed for the .tfplan hash (a compound command was blocked once by the guard, class X1, and I reran it without the variable).
- stat and date. grep -c and grep -o on the plan .txt (counts and resource addresses only).
- aws sts get-caller-identity, emr list-clusters --active, emr describe-cluster, emr list-instances, stepfunctions list-state-machines and list-executions, s3api list-buckets (count only).
- Reads of the .record, package-record.json, pipeline-record.json and the script headers. ls of the records dir.
- Not run: any AWS write, and anything with another profile.
TEST RESULTS: none run (not applicable).
VALIDATION RESULTS: preflight PASS on all checks.
1. Tree and commit. `git status --porcelain` was empty (0 lines). HEAD is 2f899a8e90c2e858aff7773d2dd66efd523b5fc1, the approved commit, and equals origin/master (local ref).
2. Plan and record.
   - The .tfplan sha256 is 57e580f4a45f2492032d00d024d399992f73c7b4ac3dabfdd6f3881b0eb430c7, equal to the approved value and to the record's plan_sha256.
   - Record fields: commit equals HEAD, image_tag 2f899a8e90c2, both trees clean, analytics true, runtime false, m5.xlarge, us-east-1, account_matches_bootstrap=yes, line "Plan: 2 to add, 1 to change, 1 to destroy."
   - Age: created_utc 2026-11-24T16:12:15Z, about 2 minutes old at 16:14:22Z, well under 12 h.
   - mtime: record epoch 1795536735, plan epoch 1795536733. The plan is 2 s older than the record, so the deploy.sh rule holds with margin.
3. Plan text counts. "will be created" 1, "must be replaced" 1, "will be updated in-place" 1, "will be destroyed" 0, the plan line 1, m5.xlarge 2.
   - Created: module.emr[0].aws_emr_cluster.this.
   - Replaced: module.emr[0].aws_emr_managed_scaling_policy.this (the scaling policy).
   - Updated in-place: module.workflow.aws_sfn_state_machine.pipeline (the Step Functions state machine).
   - 0 action-header addresses for IAM, KMS, security group, S3, DynamoDB, Neptune or S3 Vectors.
   - I did not read the in-place diff, so TimeoutSeconds 3600 to 9000 is the human's summary, not observed by me.
4. Live state.
   - The caller account is a well-formed 12-digit number (`<account-id>`). I could not independently compare it to the bootstrap account. Match rests on the record's `account_matches_bootstrap=yes`.
   - No active EMR cluster. The state machine scholarchain-course-pipeline has 0 RUNNING executions.
5. Run-6 cluster j-07482151A3V1VIUL16XD.
   - State: TERMINATED, reason USER_REQUEST ("Terminated by user request").
   - Timeline in UTC (AWS printed -06:00): created 05:21:27.7Z, ready 05:26:15.5Z, ended 07:02:13.1Z. That is 1.679 h from creation and 1.599 h from ready.
   - Groups: MASTER requested 1, CORE requested 2, TASK requested 0 (managed scaling), all m5.xlarge, all running 0 at the end.
   - list-instances shows four m5.xlarge ON_DEMAND instances:

| Group | Created | Ready | Ended | Hours from created | Hours from ready |
|---|---|---|---|---|---|
| MASTER | 05:21:35.9Z | 05:25:28.5Z | 07:01:09.8Z | 1.659 | 1.595 |
| CORE (2) | 05:21:35.9Z | 05:26:02.3Z | 07:01:09.8Z | 1.659 each | 1.585 each |
| TASK (1) | 05:42:52.3Z | 05:44:59.7Z | 06:47:36.0Z | 1.079 | 1.044 |

   - Instance-hours: 6.06 from created, 5.81 from ready.
   - Cost is an estimate at $0.24 per instance-hour (the $0.72 per 3 instances rate in the report, not re-derived): about $1.45 from created, about $1.39 from ready. The TASK node alone is about $0.26.
   - NAT is about $0.05 per hour since 2026-11-23T20:32:09Z, roughly $1 to 16:14Z (estimate). Running EMR total is about $3.2 plus NAT, against the $9 bound (K25).
   - Run 6 pipeline record: ap7-tier-small-6, 05:28:23Z to 06:45:33Z, finalState FAILED, PipelineStageFailed. I did not assess the cause.
6. Package record. Tag 2f899a8e90c2 equals the short commit SHA, commit equals HEAD, tree clean, createdUtc 2026-11-24T16:11:49Z. It names three jars by repository-relative path (hadoop, entity-resolution, spark), with no bucket names.
7. Set-aside check (ls).
   - Sources exist: deploy-record.json (plan 8, PASS), pipeline-record.json (run ap7-tier-small-6, FAILED), upload-record.json (tag 3c833877596c).
   - Targets deploy-record-p14-ap7-analytics-on-8.json, pipeline-record-ap7-tier-small-6.json and upload-record-3c833877596c.json do not exist yet.
8. Script options. Every option in the block exists in the script headers and parsers.
   - scripts/deploy.sh: --plan-record, --approved-sha256, --no-push, --out-dir.
   - scripts/run-bounded-pipeline.sh: --upload-only, --package-record, --out-dir, --profile NAME, --slice, --run-label, --timeout-seconds, --poll-seconds, --stop-on-timeout.
   - The orchestrator fills in the stage-args profile option (`--profile`) and the admin profile. I did not use them.

Garbled sentence fixed. It was in the attempt-8 cluster section, item 2.
- Before: "It adds about $0.18 per hour at the m5.xlarge rate implied by $0.72 for 4... see the cost note below."
- After: "The extra TASK instance is probably managed scaling. It adds about $0.24 per hour if priced at the $0.72 per 3 instances rate used in this report, which I did not re-derive."
- The old $0.18 figure was wrong. I split the original wording into separate sentences.

Other report edits:
- Header status updated with the run-6 FAILED/TERMINATED facts and the run-7 preflight line.
- Plan row 10 added, plus the commit row for attempt 9 and the cost bound $9 (K25).
- K22, K24 and K25 added, and the package paragraph updated.
- New sections "Run-6 cluster final state" and "Attempt 9 preflight".
- Run-6 cost table row updated, and the AP7 run paragraph updated.
- The note "AP7 does not exercise ER fuzzy matching (dblp-only, no enrichment sources)." added.
- `git status --porcelain` is still 0 lines after my write. The reports directory is excluded.
ASSUMPTIONS:
- The $0.24 per m5.xlarge instance-hour rate is carried from the report's $0.72 per 3 instances figure. It is an estimate.
- K22, K24 and K25 content is as given in the work order. I did not read the decision records.
RISKS:
- The account match is not independently verified (see check 4).
- Cost: the report's running figures are estimates and do not include NAT or EBS per cluster.
- Run 6's failure cause was not assessed by me. Run 7 could fail the same way, though K22 and K24 are the fixes.
- Run 7 starts a new cluster, which will bill from creation, and managed scaling may add a TASK node.
MANUAL ACTION REQUIRED: The human runs the block below in a plain shell. Fill in `<admin profile>` and `<profile option>` (which is `--profile`, as the script parser uses).

```
set -o pipefail
R=/tmp/claude-1001/phase-14-records
cp -n $R/deploy-record.json   $R/deploy-record-p14-ap7-analytics-on-8.json
cp -n $R/pipeline-record.json $R/pipeline-record-ap7-tier-small-6.json
cp -n $R/upload-record.json   $R/upload-record-3c833877596c.json
AWS_PROFILE=<admin profile> bash scripts/deploy.sh --plan-record /tmp/claude-1001/phase-14-plans/p14-ap7-analytics-on-9.record --approved-sha256 57e580f4a45f2492032d00d024d399992f73c7b4ac3dabfdd6f3881b0eb430c7 --no-push --out-dir $R 2>&1 | tee $R/apply-p14-ap7-analytics-on-9.log; echo "deploy exit=$?"
AWS_PROFILE=<admin profile> bash scripts/run-bounded-pipeline.sh --upload-only --package-record $R/package-record.json --out-dir $R; echo "upload exit=$?"
AWS_PROFILE=<admin profile> bash scripts/run-bounded-pipeline.sh <profile option> dblp-only --slice tier-small --run-label ap7-tier-small-7 --package-record $R/package-record.json --timeout-seconds 10800 --poll-seconds 60 --stop-on-timeout --out-dir $R; echo "pipeline exit=$?"
```

The block has no terminate commands. Run it from the repository root, since the script paths are relative. Note on the first `echo`: with `set -o pipefail`, `$?` after `| tee` is the pipeline's status, so it reflects a deploy.sh failure.
BLOCKED-ON OWNER: human (the AWS writes: apply, upload, pipeline run)
BLOCKED-ON EVIDENCE: the command block above, with preflight PASS on plan p14-ap7-analytics-on-9 (sha256 57e580f4...30c7, commit 2f899a8e90c2)
NEXT GATE: The human runs the block and reports the exit codes. Then I verify read-only: deploy-record.json, upload-record.json, the new cluster's shape, and the pipeline-record.json result. I will then update the report.

Deployment record: commit 2f899a8e90c2e858aff7773d2dd66efd523b5fc1; plan sha256 57e580f4a45f2492032d00d024d399992f73c7b4ac3dabfdd6f3881b0eb430c7; account `<account-id>`; Region us-east-1; environment course.
Revisions and digests: none (all applies are --no-push; no image pushed).
Health and smoke results: not applicable (no service; runtime off).
Alarms: not re-checked this pass. Billing_Alarm is pre-existing (K5).
Rollback actions: none.

---
Orchestrator notes (not part of the agent's report):
- My own check at 16:12-16:14Z matches checks 1 to 3. The deployment report was rewritten whole with Write;
  its 25 section headings from attempts 1 to 8 are still present (209 lines).
- The agent's "about $3.2 EMR" is low: runs 1 to 5 about $2.01 plus run 6 about $1.45 is about $3.46. With
  NAT about $0.99, the phase total is about $4.45 of $9 (cost-log.md, running total before run 7).
- $0.24 per instance-hour matches m5.xlarge on-demand plus the EMR fee in us-east-1, from memory, not
  re-checked against the pricing page.
- Disclosure: one guard X1 block on a compound command; the agent reran it in a plain form, not a workaround
  of the rule (a variable as the command word).
- The orchestrator fills `<admin profile>` and `<profile option>` in the block sent to the human.
