STATUS: COMPLETE
OWNER: documentation-engineer
WORK ORDER: Phase 15 close, narrow edit of docs/demo-script.md item 21 and its "Order of recording" row.
FILES CREATED: none
FILES MODIFIED: /home/majorandres/scholarchain/docs/demo-script.md (item 21 and the block E table row only, both with Edit)
COMMANDS RUN: read-only greps; a loop of `test -e` over the 5 linked files (all present); one grep -c replay of the local command now quoted in item 21 (matched 4 lines). No sbt, no AWS, no commit.
TEST RESULTS: none run (docs-only).
VALIDATION RESULTS: link targets exist: exp-f-api-task-stop.json, exp-f-failure-recovery.json, the collection report, decisions.md, runbook-window2.md. No account ID printed. Every figure comes from the collection report and decisions W2-F and W2-X.
ASSUMPTIONS:
- "Local commands over the records" is one grep over the archived collection report. I did not name any other file.
- The "Not run" line in runbook-window2.md is cited as the work order says. I did not read the file in full.
- I did not read the manifest exp-f-api-task-stop.json.
- The destroy date 2026-11-28 is copied from the work order, although today's date is 2026-11-27.
RISKS: The incident-record link is pending, and no file name is given. docs/incidents/ does not exist yet. The Phase 17 links must be added later. The "Gaps and risks" section still lists item 21 among items that need the Phase 14 deployment. I left it alone because you limited me to item 21 and its row. Please route that line if you want it changed.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: orchestrator review of the item 21 text. The incident-responder record follows, then Phase 17 linking.
Stop hook: it did not refuse, and I ran no sbt.

Replayed commands:
- `test -e` on the 5 linked files: all ok.
- grep -c of the item 21 local command pattern against the collection report: 4.

Not replayed: none documented as working beyond the above. `scripts/rollback.sh --list` is kept in item 21 only as a human-run alternative that needs the live stack, which is destroyed. Evidence: runbook.md section 7.

Link check: manual existence check of the 5 new link targets, all present. The existing runbook.md link is unchanged. No link checker was run.

BEFORE (item 21):
### 21. One failure and recovery example
- **Show (LIVE and the run record):** experiment F
  ([exp-f-failure-recovery.json](../experiments/manifests/exp-f-failure-recovery.json)): stop one embedding task
  part-way with `ecs stop-task`, rerun the same job, and read from the recorded counts that units already
  written are skipped and nothing is duplicated. The manifest states that a poison message or dead-letter
  demonstration is not possible, because nothing consumes the queue.
- **Or** a rollback: `scripts/rollback.sh --list` and the rollback record ([runbook.md](runbook.md), section 7),
  run by the human.
- **Live AWS stack:** yes.

BEFORE (table row): `| E. Elasticity | 19, 20, 21 | LIVE (and the experiment records) | while the stack is up |`

AFTER (table row): `| E. Elasticity | 19, 20, 21 | 19, 20: LIVE (and the experiment records); 21: no live stack needed (ARCHIVED F-api records) | 19, 20 while the stack is up; 21 any time |`

AFTER (item 21): see diff-demo-script-item21.patch in this folder (69 lines; the agent's full AFTER text matches it).

---
Orchestrator notes (not part of the agent's report):
- Archived verbatim, except that the agent's long AFTER text of item 21 is referenced to the saved diff
  (diff-demo-script-item21.patch, `git diff docs/demo-script.md` taken right after the edit) instead of retyped.
- Orchestrator check: `git status --short` shows only docs/demo-script.md modified. The diff has 2 regions: the block E
  table row (line 47) and item 21 (from line 246). The item-21 grep matches 4 lines in the collection report.
- The dates are consistent: 2026-11-28 is UTC (the destroy ended 04:45:04Z); the agent's "2026-11-27" is the local
  (CST) date.
- Link caveat: the new links point into docs/agent-runs/phase-15/, which .git/info/exclude currently excludes. They
  resolve in the repository only after the human commits the phase-15 records at the close.
- The "Gaps and risks" line that still lists item 21 as needing a live deployment goes to documentation-engineer's
  Phase 17 refresh. It is not changed now.
