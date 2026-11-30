# Agent report: incident-responder, repair round 1, finding B-2 (Phase 17 Part B)

Saved verbatim by the orchestrator on 2026-11-29; only the harness's two-space indent was removed. Subagent tokens
90,838; 9 tool uses; 66 s.

```text
STATUS: COMPLETE
OWNER: incident-responder
WORK ORDER: Phase 17 Part B, repair round 1, finding B-2. Replace the four line-number citations in the F-api incident record with section citations.
FILES CREATED: none
FILES MODIFIED: docs/incidents/2026-11-28-f-api-task-stop.md
COMMANDS RUN: Read of the incident file, docs/api.md, docs/service-limits.md and docs/runbook.md (lines 300-369). Write of the incident file. `git diff --stat` and `git diff` on the incident file (read-only). The Grep tool was not available. I did not use Bash grep because my role restricts Bash. No shell writes, AWS calls or sbt.
TEST RESULTS: not run (documentation-only change)
VALIDATION RESULTS: Before writing, all four old citations were at the stated lines. Line 141 had `docs/api.md:141`. Line 142 had `docs/runbook.md:229` and `docs/service-limits.md:192`. Line 145 had `docs/api.md:135`. I wrote the whole file back. The git diff shows only the three B0 hunks and the one B-2 hunk. I did not re-read the file after writing. The Write succeeded and the diff is the check.
ASSUMPTIONS:
- For the "P5 staleness or job item" in service-limits.md, I cited the section "API Gateway 30-second integration timeout: verdict". It holds decision P5 ("the service never cancels a job", lines 195-196). It also holds the `jobs.staleAfterMs` validation rule (lines 221-222). I cited both because the meant item is ambiguous.
- The runbook text is in section "6. Common failures", in the row "A job reads FAILED with JOB_ABANDONED" (line 339). The orchestrator may check this against the reviewer's runbook.md:337.
- I did not change the other two lines that cite modules/services/README.md. Their B0 hunks were already in the diff.
RISKS: Line numbers in parentheses will drift again if those docs are edited. The section names and the quoted row text are the stable part. The rewritten item 4 has one long line (the service-limits citation), which I did not rewrap.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Reviewer re-check of finding B-2. The human commits the phase.

Incident summary: INC-2026-11-28-F-API, planned api task stop. This repair does not change the incident ID, impact or root cause.
Timeline: unchanged.
Data-integrity assessment: unchanged.
Actions taken and proposed: citation fix only. No AWS action.
Follow-up owners: unchanged (service-engineer, experiment-engineer, infra-engineer).

Diff, `git diff --stat`:
docs/incidents/2026-11-28-f-api-task-stop.md | 16 ++++++++++------ (10 insertions, 6 deletions)

Diff, `git diff` (the first and third hunks are the B0 changes, the second is B-2):
@@ -136,13 +136,16 @@ Proved (from logs, ECS data, DynamoDB rows and code):
    - `runJob` catches only `NonFatal` (`QueryService.scala:508-510`), and `NonFatal` excludes
      `InterruptedException`. ...
-   - No test or doc covers SIGTERM or hook behaviour, and README.md "Known limits" (`:250`) has no entry.
+   - No test or doc covers SIGTERM or hook behaviour, and `modules/services/README.md` "Known limits" (`:250`) has no entry.
      This is stated from grep, not from a full test-tree read.
-4. The read-time staleness rule is designed and documented (`docs/api.md:141`, `README.md:98`,
-   `docs/runbook.md:229`, `docs/service-limits.md:192`). A lost process cannot write, so a RUNNING row
+4. The read-time staleness rule is designed and documented (`docs/api.md` section "5. Jobs" (line 155),
+   `modules/services/README.md:95-98`, `docs/runbook.md` section "6. Common failures", row "A job reads
+   `FAILED` with `JOB_ABANDONED`" (line 339), `docs/service-limits.md` section "API Gateway 30-second
+   integration timeout: verdict", decision P5 and the `jobs.staleAfterMs` rule (lines 195-196 and 221-222)). A lost process cannot write, so a RUNNING row
    that reads as FAILED `JOB_ABANDONED` after 300000 ms is by design. The replay behaviour (the failed job
    keeps its key; the client needs a new `Idempotency-Key`) is the Phase 10 G3 known limit
-   (`docs/agent-runs/phase-10/decisions.md:17-20`, `docs/api.md:135`).
+   (`docs/agent-runs/phase-10/decisions.md:17-20`, `docs/api.md` section "4. POST /v1/query", paragraph
+   "Idempotency", last sentence (lines 148-149)).
@@ -220,8 +223,9 @@ (section 11 follow-up table, end)
-Other control: documentation. `README.md` "Known limits" (`:250`) has no entry for task stop. documentation-engineer
-adds it in Phase 17.
+Other control: documentation. `modules/services/README.md` "Known limits" (`:250`, owned by service-engineer) has no
+entry for task stop, and that file is not changed in Phase 17. documentation-engineer adds the entry to the
+project-level list, root `README.md` section 9 "Known limits", in Phase 17.
(The full diff has three hunks. The first, at old line 136, holds the B0 `modules/services/README.md` edit and the B-2 edit to item 4 together. The condensed excerpt above merges them. The `git diff` output I observed matches these changes exactly.)
```

---
Orchestrator check (2026-11-29): `git diff --stat` 10 insertions, 6 deletions, only this file's B0 and B-2 lines.
The cited sections exist: `docs/api.md` "## 4. POST /v1/query" (line 82) and "## 5. Jobs" (151), with the kept-key
sentence at 148-149; `docs/runbook.md` "## 6. Common failures" (313), the JOB_ABANDONED row at 339;
`docs/service-limits.md` "## API Gateway 30-second integration timeout: verdict" (157), P5 at 195-196 and the
`jobs.staleAfterMs` rule at 221-222.
