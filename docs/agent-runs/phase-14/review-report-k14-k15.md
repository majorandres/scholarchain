# code-reviewer — K14 and K15 security review (verbatim)

Orchestrator notes, added when archiving:
- The reviewed change is the uncommitted diff against `5bce77e`: `infra/terraform/modules/network/main.tf`
  (+21), `infra/terraform/README.md` (+2), `scripts/run-bounded-pipeline.sh` and
  `scripts/archive-evidence.sh` (2 lines each). The orchestrator read `git diff` at archive time; the exact
  diff is the human's K14/K15 commit (`git show`), and the script hunks and both new rules are quoted
  verbatim in `agent-report-infra-engineer-k14-k15.md`. sha256 of `git diff` over the network file and the
  two scripts at review time: `709e398919b54189223daceaa74cf453470ce9a2b115979da4bd4a0c45645121`.
- The reviewer's note that K14 does not appear under `docs/agent-runs/`: K9 to K15 are in
  `docs/agent-runs/phase-14/decisions.md`. That folder is listed in `.git/info/exclude` (J11), and the
  reviewer's search tool skips git-excluded paths, which is the likely reason it did not find them.
- Finding 1 (README wording) was routed to infra-engineer before the commit.

---

STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 14 security review (escalation policy: security-group change) of the uncommitted change against HEAD 5bce77e7b5b5e0b8f5c6f0d9a7e7a321c7215095. Files: infra/terraform/modules/network/main.tf (two new EMR egress rules), infra/terraform/README.md (network sentence), scripts/run-bounded-pipeline.sh lines 487-500 and scripts/archive-evidence.sh lines 290-300 (jq writers).
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: none supplied in the work order. No terraform fmt, validate or plan result, and no script run, was reported. Nothing observed.
VALIDATION RESULTS: I read the current contents of the four files: the whole EMR security-group section of network/main.tf (lines 342-512), the EMR module (/home/majorandres/scholarchain/infra/terraform/modules/emr/main.tf, variables.tf), the root module call (/home/majorandres/scholarchain/infra/terraform/envs/course/main.tf:183-197), README lines 160-194, run-bounded-pipeline.sh lines 440-529, and archive-evidence.sh lines 250-318. I checked every documented EMR 7.x private-subnet row from the work order against the code. I grepped all *.sh files for jq keywords used as `--arg` names or `$` variables and found none.
ASSUMPTIONS:
- I was not given the diff text, and I cannot run `git diff`. I reviewed the changed regions named in the work order, using the files as they are now. Git status at session start lists exactly these four files as modified. I cannot confirm that each file has no other hunk beyond the named regions. The orchestrator should attach `git diff 5bce77e` to the archived review report, so that this claim rests on evidence.
- The infra-engineer wrote the change. All four paths belong to infra-engineer (infra/terraform/**, scripts/**), so I found no ownership violation.
- The AWS documentation excerpts are as quoted in the work order. I did not fetch them myself.
RISKS:
- The root cause is not confirmed. The module call does not set `bootstrap_actions` (it defaults to [] at modules/emr/variables.tf:106, and envs/course/main.tf:183-197 does not pass it). So "bootstrap action 1 failed" does not come from a user-supplied bootstrap script. The core nodes, whose egress had the same shape (self, the other group, 443 CIDR) and also had no 9443 rule, started successfully. That fits the primary-only 9443 rule (the instance controller reaching the service-access group) as the cause, but only a new cluster launch can confirm it. If the next launch fails the same way, check the primary's bootstrap and provisioning logs under the EMR log prefix before widening any rule.
- EMR adds missing inbound rules to custom managed groups by itself. For example, it might add inbound 9443 from emr-core on emr-service if it needs one; the documented service-access inbound table lists only 9443 from the primary. Such a rule is outside Terraform. It causes no plan drift and no apply conflict here, for three reasons. Every rule is a standalone `aws_vpc_security_group_*_rule` resource. The `aws_security_group` resources declare no inline `ingress` or `egress` blocks, so the provider does not reconcile the group's rule set. And the new resources are egress only, while EMR adds only inbound rules, so no duplicate-permission collision can come from this diff. `revoke_rules_on_delete = true` (lines 349, 359, 369) still lets the cross-referencing groups be destroyed if EMR has added rules. Anyone inspecting the live groups should expect EMR-added inbound rules that are not in code.
- S3 access: the documented core minimum is "All TCP to the S3 managed prefix list". The code has TCP 443 to 0.0.0.0/0 (lines 477-484), which covers S3 over HTTPS through the gateway endpoint, because the prefix-list CIDRs are inside 0.0.0.0/0. It does not cover plain HTTP (TCP 80) to S3. EMR 7.x and EMRFS use HTTPS, so I expect no effect, but that part is narrower than the documented row. The same holds for the primary's documented "TCP 443 to the service-access group" row: the 443 CIDR rule (lines 468-475) covers it on egress.
- Cost and cleanup: if the failed cluster from this phase is still in a non-terminated state, it bills until the 1800 s auto-termination (modules/emr/variables.tf:96). This review did not check that.
- Decision K14, cited in the code comments and the README, does not appear anywhere under docs/agent-runs/ yet. K9 to K13 do not either, so this may be the phase's normal practice of recording decisions at the gate.
MANUAL ACTION REQUIRED: The human records decision K14 in the phase-14 decision record. The orchestrator attaches the actual `git diff` to the archived review. After applying the signed plan, the human confirms read-only that emr-master's egress now has TCP 9443 to emr-service, and checks the primary node's provisioning logs on the next launch.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: infra-engineer runs terraform fmt, validate and a non-destructive plan (scripts/plan.sh). The human reviews the plan, which should show only 2 to add and no change or destroy from this diff, apart from any recreation of the terminated EMR cluster, which this diff does not cause. Then the human signs and applies.

VERDICT: APPROVE

FINDINGS (ranked, most severe first)
| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MINOR | /home/majorandres/scholarchain/infra/terraform/README.md:180-181 | A reader compares "The EMR rules follow the documented private-subnet tables" with the code. The documented primary and core default egress "All traffic 0.0.0.0/0" is replaced by TCP 443 to 0.0.0.0/0 (network/main.tf:468-484). The documented core minimum "All TCP to the S3 managed prefix list" is likewise narrowed to TCP 443, with no prefix-list rule. | A documentation claim the implementation does not fully support. A future reviewer or incident responder may assume the documented minimum is in place, for example S3 over port 80, and miss a deliberate deviation while diagnosing. The code itself is acceptable, because it is narrower in ports. Suggested wording: "follow the documented private-subnet tables, except that the default all-traffic egress and the S3 prefix-list row are replaced by TCP 443 egress". | infra-engineer | I re-read README lines 177-181 and network/main.tf lines 468-512. No `prefix_list_id` rule and no all-traffic CIDR rule exists on emr_master or emr_core. |

Points checked that found nothing (for the record):
- The new rule `aws_vpc_security_group_egress_rule.emr_master_to_service` (network/main.tf:448-455) is TCP 9443 from emr_master to emr_service by `referenced_security_group_id`, with no CIDR. It exactly matches the documented primary row "TCP 9443 to the service access group" and is no wider.
- The new rule `aws_vpc_security_group_egress_rule.emr_core_to_service` (lines 459-466) is TCP 9443 from emr_core to emr_service by group reference, with no CIDR. It exactly matches the documented core "Editing outbound rules" minimum for 7.x and is no wider.
- No ingress rule was added. The existing rules match every other documented row: primary inbound all from primary and from core (lines 374-386) and 8443 from service (402-409); core inbound all from core and from primary (388-400) and 8443 from service (411-418); service inbound 9443 from primary (420-427); service outbound 8443 to primary and to core (429-445); core outbound all to core and to primary (493-498, 507-512); primary outbound all to core and to self (486-491, 500-505). No documented rule is missing for EMR 7.x private subnets, other than the deliberate narrowing in finding 1.
- No stateful resource is replaced. The diff adds two standalone rule resources and changes no argument of `aws_security_group.emr_*`, `aws_vpc`, the subnets, the endpoints or `aws_emr_cluster`. The README and script edits have no Terraform effect. No tool fence or floor invariant is touched. The comments at lines 224-225 and README line 179 ("the only CIDR rules are HTTPS (443) egress") remain true.
- jq, run-bounded-pipeline.sh:487-506: `--arg run_label "${run_label}"` is used as `runLabel: $run_label`. The JSON key is still `runLabel`, and the bash variable is defined at lines 92, 122 and 176. No other variable in that writer (commit, tag, name, started, ended, final, err, cause, stopped, msha, dl, tm, ch, out, runs, gp, ah, region, slice, profile, runhex, bootsha, stages, jh, je, js, wh, we) is a jq keyword (def, if, then, elif, else, end, as, reduce, foreach, try, catch, label, import, include, and, or, __loc__).
- jq, archive-evidence.sh:293-297: `--arg run_label "${label}"` is used as `label: $run_label`. The JSON key is still `label`. The bash variable `label` is still used unchanged at line 306. The other names (commit, phase, ts, copied, skipped, cw, ddb, s3) are not keywords.
- A grep of every *.sh file in the repository found no other `--arg` or `--argjson` that binds a jq keyword, and no `$<keyword>` use.

FINDINGS BY OWNER
infra-engineer: 1
