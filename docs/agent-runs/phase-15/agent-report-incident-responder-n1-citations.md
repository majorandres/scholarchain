STATUS: BLOCKED-ON
OWNER: incident-responder
WORK ORDER: Phase 15 close. Correct three README citations in docs/incidents/2026-11-28-f-api-task-stop.md (code-reviewer finding N1).
FILES CREATED: none
FILES MODIFIED: none. The record is unchanged.
COMMANDS RUN: Read of modules/services/README.md lines 93-99 and 249-251. Read of README.md lines 97-98, 249-250 and 458. One Bash grep, and one Bash sed -n, on the incident record. All read-only. The three Edit calls failed with "No such tool available".
TEST RESULTS: not run (not requested)
VALIDATION RESULTS:
Step 1 is done. The reviewer's reading is confirmed.
- modules/services/README.md:95-98 holds the JOB_ABANDONED staleness rule.
- modules/services/README.md:250 is "## Known limits".
- Root README.md:98 is the scripts/check.sh paragraph.
- Root README.md:250 is inside the Phase 02 replay steps. Line 249 is "At the base commit docs/agent-runs/phase-02/ does not exist yet...".
- Root README.md:458 is "## 9. Known limits".

Steps 2 and 3 are NOT applied. The Edit tool is not available in this session, and the work order allows only Edit. I did not use Write or the shell as a substitute. Rule 7 bars shell writes, and a full-file Write would exceed the instruction. Nothing was changed.

Intended changes, with before and after text:
- Line 139
  - Before: `   - No test or doc covers SIGTERM or hook behaviour, and README.md "Known limits" (`:250`) has no entry.`
  - After: `   - No test or doc covers SIGTERM or hook behaviour, and `modules/services/README.md` "Known limits" (`:250`) has no entry.`
- Line 141
  - Before: `4. The read-time staleness rule is designed and documented (`docs/api.md:141`, `README.md:98`,`
  - After: `4. The read-time staleness rule is designed and documented (`docs/api.md:141`, `modules/services/README.md:95-98`,`
- Lines 223-224. The text "adds it in Phase 17." sits on line 224 in the grep output, which counts the line after 223.
  - Before: `Other control: documentation. `README.md` "Known limits" (`:250`) has no entry for task stop. documentation-engineer` and `adds it in Phase 17.`
  - After: `Other control: documentation. `modules/services/README.md` "Known limits" (`:250`, owned by service-engineer) has no` / `entry for task stop. The project-level list is root `README.md` section 9 "Known limits" (`:458`, owned by` / `documentation-engineer). Which of the two lists receives the Phase 17 entry, and who adds it, is for the human to route.`

ASSUMPTIONS: The "Other control" statement is the only place that names who adds the Phase 17 entry.
RISKS: Line 213 says "as Phase 17 known limits, with file:line, for documentation-engineer to list." It also names a Phase 17 owner. The work order says to change nothing else, so I left it alone. The human should decide whether it needs the same "for the human to route" wording.
MANUAL ACTION REQUIRED: Re-run this work order in a session where the incident-responder has the Edit tool. Or the human or orchestrator may authorise Write for a full-file rewrite of the record.
BLOCKED-ON OWNER: human (orchestrator, to restore Edit or authorise Write for incident-responder). The constitutional tool fence is factory-engineer's to change.
BLOCKED-ON EVIDENCE: Edit returned "No such tool available" for docs/incidents/2026-11-28-f-api-task-stop.md.
NEXT GATE: Citation fix applied, then code-reviewer re-check of N1. No sbt check was run, and none is needed, because docs/incidents/** is outside the stop hook's checked paths.

Incident summary: ID 2026-11-28-f-api-task-stop. This was a citation-only correction. Impact, root cause and every other field of the record are untouched.
Timeline: not applicable to this correction.
Data-integrity assessment: no data touched, and no AWS calls made.
Actions taken and proposed: read-only verification done. Three edits proposed, not applied.
Follow-up owners: the human routes the Phase 17 known-limits entry. service-engineer owns modules/services/README.md. documentation-engineer owns root README.md.

---
Orchestrator notes (not part of the agent's report):
- Archived verbatim; only the harness's two-space indent was removed.
- The block is the orchestrator's error: incident-responder's tools are Read, Grep, Glob, Write and Bash, with no
  Edit (.claude/agents/incident-responder.md), and the work order said "with the Edit tool". The agent stopped
  correctly and did not substitute.
- Not re-routed overnight. A full-file Write of an untracked file cannot be checked by diff afterwards, and the
  finding is MINOR and citation-only. It goes to the human's gate with N1-N4. Options there: (a) the human applies
  the three before/after changes above by hand; (b) incident-responder rewrites the file with Write after the human
  saves a copy for comparison; (c) Phase 17. Line 213 (the Phase 17 owner wording) is part of the same question.
