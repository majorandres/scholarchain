STATUS: BLOCKED-ON (the report is updated, but it holds one wrong figure that I cannot fix with my tools)
OWNER: deploy-engineer
WORK ORDER: Phase 14, bring reports/deployments/2026-11-23-course.md up to date for runtime window 1 (2026-11-25). Local files only, no AWS calls, no deploy, no smoke.

FILES CREATED: none
FILES MODIFIED: /home/majorandres/scholarchain/reports/deployments/2026-11-23-course.md (full rewrite with Write, since I have no Edit). All earlier sections were copied verbatim. Additions are marked "Update (runtime window 1)" or sit in new sections.

COMMANDS RUN: grep, wc and ls (no AWS) on the decision, approval and records files; one grep and wc on the report. Read tool on the report, decisions.md (lines 618 to 787), cost-log.md (lines 48 to 96), human-approvals.md (rows 12 to 14), the five records in /tmp/claude-1001/phase-14-records, and the heads of preflight-12, preflight-13, storage-k29-loader-rerun, review-k29 and review-k30. A first Grep call failed because the tool is unavailable in this session; I used Bash grep.
NOT READ in full, or not at all: preflight-11 (only through decisions.md), agent-report-infra-engineer-k29/k30/k31, agent-report-storage-engineer-k31, and the plan-12 record. The K29, K30 and K31 content comes from decisions.md, human-approvals.md and the two review reports.

TEST RESULTS: not run (not applicable)

VALIDATION RESULTS: Written from the records and logs above. I observed nothing in AWS. The report says so, and it marks what is unverified. That includes the Neptune destroy, nothing left running, ECR images remaining, and plan 13 api rollout (IN_PROGRESS at record time).

KNOWN DEFECT (my error; needs a one-line fix by someone with Edit):
- Line 489 (the NAT gateway and Elastic IP row in the time and cost table) says "about 54 h in all ... roughly $2.7". That is wrong. NAT ran from 2026-11-23T20:32:09Z to about 2026-11-25T02:42Z, which is about 30.2 h, roughly $1.5 at $0.05 per hour.
- The last paragraph (line 495) ends with "The NAT row above shows about 54 h ...". Change it to 30.2 h, or delete that sentence.
- The cost log's running total is unaffected, and it is the figure to use: about $6.9 to $7.0 of the $9 bound.
Both lines are in the file now.

ASSUMPTIONS:
- I numbered the runtime-window plans in the Plans table as rows 12 to 15 (plan 10, plan 12 [rejected], plan 13, plan 14). The human's plan names differ from the row numbers, and the report says so.
- The plan 12 record name and full sha256 are not in the sources I read (only "fb752217..."). Commit cd85ede is given as the 7-character short SHA from the git log.
- Preflight 11 is summarised from decisions.md, not from its own report.
- Loader attempt times of day are not in the sources, so none are given.

RISKS:
- The NAT figure above.
- The "nothing left running" statement is from the cost log and the toggles-off deploy record, not observed by me.
- At the start of this task, git status showed modified Terraform, storage and plan.sh files plus a new storage test (K31 and K32 work in progress). I did not inspect them. The report notes the tree must be clean for the next preflight.
- The report restates the account-number exposure in preflight 11 as a disclosure, without the number.

MANUAL ACTION REQUIRED: Someone with Edit (orchestrator) fixes the two NAT lines above. No other manual action.

BLOCKED-ON OWNER: orchestrator (or any agent with Edit on reports/deployments/**). deploy-engineer has only Write, and a full rewrite for two lines was not worth the risk of drift.
BLOCKED-ON EVIDENCE: /home/majorandres/scholarchain/reports/deployments/2026-11-23-course.md lines 489 and 495.

NEXT GATE: after the fix, the K31 and K32 work, code review, the human's commit, a db.r6g.large runtime-on plan, my read-only preflight, and the human's deploy.

SECTIONS ADDED OR CHANGED in 2026-11-23-course.md:
- Status line (top): rewritten to cover runtime window 1, with the earlier text kept.
- Deployment record table: four new rows (plan 10 at 89712b4e3e39; plan 12 at cd85ede, NOT approved and never applied; plan 13 at 11ecc73fab98; toggles-off plan 14), each with result, times, digests, revisions and smoke. The Working tree row was extended.
- Plans table: rows 12 to 15 added, plus a numbering note, and the "Later plans" paragraph updated.
- New section "Decisions K26 to K32 (runtime window 1...)". "Decisions K9 to K25" is unchanged.
- Secrets and Package: appended runtime-window notes.
- Image digests and task-definition revisions: update paragraph appended.
- New section "Runtime window 1 (2026-11-25)", with these parts:
  - the 13-step sequence;
  - steps not reached;
  - end state;
  - cost, with the Neptune price table;
  - next steps.
- Service health, AP7 run, Smoke results: "Update (runtime window 1)" paragraphs appended.
- Alarms: appended "not checked during the window".
- Rollback actions: appended "none" with the reasoning.
- Time and estimated cost table: two rows added (runtime window 1, NAT). Cost paragraph appended with the running total of about $6.9 to $7.0 and tomorrow's estimate of about $1.4, ending at about $8.3 to $8.5.

Guard: no block occurred. I did not touch the test marker or any other file, and I wrote nothing through the shell.

---
Follow-up report (the NAT correction), verbatim:

STATUS: COMPLETE
OWNER: deploy-engineer
WORK ORDER: Correct the NAT figure in /home/majorandres/scholarchain/reports/deployments/2026-11-23-course.md (line 489, and the last sentence of line 495), changing nothing else.

FILES CREATED: none
FILES MODIFIED: /home/majorandres/scholarchain/reports/deployments/2026-11-23-course.md (full Write; two edits)
1. Line 489, the NAT gateway and Elastic IP row: "about 54 h ... roughly $2.7" is now "about 30.2 h in all (2026-11-23T20:32:09Z to about 2026-11-25T02:42Z) at about $0.05 per hour, roughly $1.5 (my arithmetic from the stated rate; an estimate)".
2. Line 495: I deleted the sentence "The NAT row above shows about 54 h to the toggles-off; the cost log's running total is the figure to use, and the NAT arithmetic here is a cross-check I did not reconcile with it." I replaced it with "The cost log's running total is the figure to use." The line count did not change.

COMMANDS RUN:
- Bash `wc -l` and `grep -n '54 h'` before the write. These showed 495 lines and hits on lines 489 and 495.
- Write of the full file.
- Bash `wc -l`, `grep -n '54 h'` and `grep -c '30.2 h'` after the write.
No AWS calls.

TEST RESULTS: not applicable.

VALIDATION RESULTS:
- `wc -l` before: 495. After: 495. The count is unchanged.
- `grep -n '54 h'` after: no output, exit 1.
- `grep -c '30.2 h'` after: 1.
- I could not run a byte-level diff. I re-emitted the file from the content I had written earlier, and I read it back only through those three checks. Everything else should be identical. The unchanged line count is the only structural check.

ASSUMPTIONS: The cost log's running total ($6.9 to $7.0 of the $9 bound) was never affected by the NAT mistake. The mistake was only in my cross-check row.

RISKS: The cross-check NAT arithmetic is an estimate (30.2 h × $0.05). The earlier "Open items" and caveats in the report are unchanged.

MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: unchanged. K31 and K32 work, code review, the human's commit, a db.r6g.large runtime-on plan, my read-only preflight, then the human's deploy.

SECTIONS CHANGED in this correction: only "Time and estimated cost per resource turned on" (the NAT row of the table, and the final cost paragraph). No other section changed. The earlier summary of added or changed sections still applies.

---
Orchestrator notes (not part of the agent's report):
- The report file is outside the orchestrator's write fence (deploy-engineer owns reports/deployments/**), so the
  NAT fix went back to the agent. The agent re-emitted the whole file, because it has no Edit tool. The checks are a
  line count and a grep. There is no byte diff against the intermediate version, so the human should read the
  file's git diff once before committing.
- NAT hours: about 30.2 h (20:32Z on 11-23 to 02:42Z on 11-25), about $1.5 estimated. That is already inside the cost
  log's running total.
