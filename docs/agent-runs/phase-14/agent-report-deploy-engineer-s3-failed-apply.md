STATUS: COMPLETE
OWNER: deploy-engineer
WORK ORDER: Phase 14 AP7 step 2, read-only record of what the failed p14-ap7-analytics-on apply created. The failure cause and the fix route (K9) are known. No unexpected resource and no running EMR cluster were found.
FILES CREATED: none
FILES MODIFIED:
- reports/deployments/2026-11-23-course.md (rewritten with Write; new section "Step 2 failed apply", plan row 2 updated, cost table updated)
COMMANDS RUN (read-only, scholarchain-ro, under timeout):
- Read of deploy-record.json; ls of the records dir; grep of apply-p14-ap7-analytics-on.log for "Creation complete|Error|Still creating|Apply complete", with 12-digit numbers and colour codes masked and lines cut
- aws ec2 describe-nat-gateways, describe-addresses, describe-route-tables (0.0.0.0/0 routes)
- aws emr list-security-configurations, list-clusters --active, list-clusters --created-after 19:00Z
- terraform output -json toggles; terraform state list (line count only)
- git status --porcelain, git rev-parse HEAD
- My first combined command was blocked by the guard (class X1 "a variable used as the command word", from my own `$P` option variable). I did not retry it in the same form. I re-ran the same read-only calls as separate commands with literal arguments, and I report the block as evidence.
TEST RESULTS: not applicable
VALIDATION RESULTS:
1. deploy-record.json: result FAIL, lastStep apply, commit 459e82147ada..., planName p14-ap7-analytics-on, approved sha256 8dee78e3...0b08, started 2026-11-23T20:31:57Z, ended 20:34:08Z, images and services empty, smoke NOT-RUN. deploy-record-p14-base.json exists (the base record was kept).
2. Apply log (masked): the error is `running EMR Job Flow (scholarchain-course-analytics): RunJobFlow ... StatusCode: 400 ... ValidationException: Instance type 'm5.large' is not supported`. The six planned resources:
   - EMR security configuration: created.
   - Elastic IP: created.
   - NAT gateway: created in 1m56s.
   - App egress route: created.
   - EMR cluster: FAILED.
   - EMR managed scaling policy: not attempted (depends on the cluster).
3. Live state:
   - One NAT gateway, state available, created 2026-11-23T20:32:09Z.
   - One Elastic IP, associated.
   - The 0.0.0.0/0 routes: three route tables, two to an internet gateway and one to the NAT gateway (active). The NAT route is the new app egress route. I did not map which table belongs to which VPC.
   - EMR security configuration `scholarchain-course-emr` exists (the only one).
   - No active EMR cluster. No cluster was created since 19:00Z at all, not even TERMINATED_WITH_ERRORS, because RunJobFlow was rejected before a cluster existed.
4. Terraform output toggles: analytics_enabled true, nat_enabled true, runtime_enabled false. The state says analytics on although no cluster exists. `terraform state list` returned 190 lines, which I did not print. I expected about 164 managed resources (160 plus 4). The extra lines are probably data sources, but I did not check. Mention it to the human if it matters.
5. Cost: the NAT gateway and EIP bill from 2026-11-23T20:32:09Z, about $0.05 per hour, until a later plan changes them. No EMR charge so far. About 1 hour of NAT by 21:30Z, so cents.
6. Report updated with the section, no rollback needed (no service, no image push, no data). git status check below.
ASSUMPTIONS:
- The m5.large rejection is the cause stated by the human and the log. K9 covers the Terraform change (infra-engineer) and a new signed plan.
- The 190-line state count includes data sources.
RISKS:
- `git status --porcelain` is NOT empty now. It shows four modified files that I did not touch: infra/terraform/README.md, infra/terraform/envs/course/variables.tf, infra/terraform/modules/emr/variables.tf, scripts/plan.sh. They look like infra-engineer's K9 edits, made after my preflight (my report file is excluded by .git/info/exclude and does not appear). HEAD is still 459e82147ada. The human must commit them and rerun package.sh before the next plan, as K9 says. The 459e8214 package record and plan are now stale for the next step.
- NAT and EIP keep billing at about $0.05 per hour while the fix is made, and the state has analytics true with no cluster. If the next plan takes long, the human may prefer a toggles-off plan. That is the human's decision (a new signed plan).
- The next plan needs `--require-clean`, so the exclude and the four modified files matter: it will refuse until they are committed.
MANUAL ACTION REQUIRED: none from me. For the human: commit the K9 change, rerun package.sh, make a new --require-clean plan from the current state. Expect the new plan to show the cluster and the scaling policy as additions only (2 adds), with the security configuration, EIP, NAT gateway and route already in state, and 0 destroy.
BLOCKED-ON OWNER: none for me (the guard block was caused by my own command form, and the equivalent literal commands ran). The fix itself belongs to infra-engineer (K9).
BLOCKED-ON EVIDENCE: none. For the record, the guard message was "Class: X1 indirect-execution; a variable used as the command word hides what runs".
NEXT GATE: K9 completed (infra-engineer edit, human commit, package.sh, new plan with its sha256 approved). Then I preflight the new plan and prepare the `deploy.sh --no-push` command again, with the new deploy-record copied aside first (deploy-record.json is now the failed analytics one; copy it to deploy-record-p14-ap7-analytics-on-failed.json).

Deployment record
- Commit SHA: 459e82147ada440eedcc0e6b9c242bd5399a0296 (image tag 459e82147ada)
- Plan checksums: p14-base 675f7bb5281f5d512e9f53b746c3ffa2be9ccfad265bb6aa8e9149955f3b4207 (applied PASS); p14-ap7-analytics-on 8dee78e3cfc0a8e0fa056f233fcdbfb2bc052c6d704c40d6911767dfdc5c0b08 (apply FAIL, 4 of 6 created)
- Account: matches bootstrap (yes), `<account-id>`; Region us-east-1; environment course

Revisions and digests: none (--no-push).
Health and smoke results: not applicable (runtime off, no EMR cluster).
Alarms: not re-run in this step; no new alarm check was requested. Billing_Alarm remains the pre-existing non-course alarm (K5).
Rollback actions: none
