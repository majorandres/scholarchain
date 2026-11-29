STATUS: COMPLETE
OWNER: documentation-engineer
WORK ORDER: phase-16 gate erratum (re-review finding N-1). Correct the F-api bullet in the 1.5 negative-results list of docs/evaluation.md.
FILES CREATED: none (scratch copy only: /tmp/claude-1001/p16-erratum/before.md)
FILES MODIFIED: docs/evaluation.md (the bullet at lines 84-85, now lines 84-86)
COMMANDS RUN: read of incident record lines 70 and 118; `cp` of the file to scratch before the edit; one Edit; `git diff --no-index --unified=0`; link check; `sha256sum -c --quiet SHA256SUMS`.
TEST RESULTS:
- Link check: 197 links, 172 file links ok (6 images), 25 anchors ok, 0 broken.
- `sha256sum -c --quiet SHA256SUMS` in experiments/results/phase-16: rc=0.
VALIDATION RESULTS:
- Source read before editing. Incident record line 118: "Replays: 51 SUCCEEDED (200), 1 FAILED (202, 75e8b9da), 8 new QUEUED jobs (202) that later SUCCEEDED." Line 70 says the 8 new jobs all SUCCEEDED.
- Old bullet (verbatim):
  "- F-api attempt 2: 8 of the 60 load requests got HTTP 500 during the outage, and of the 60 replays 1 ended
    "202 FAILED" and 8 stayed "202 QUEUED" ([6.2](#62-measured))."
- New bullet (verbatim):
  "- F-api attempt 2: 8 of the 60 load requests got HTTP 500 during the outage, and of the 60 replays 1 ended
    "202 FAILED". The other 8 returned "202 QUEUED" as new jobs, which later SUCCEEDED
    ([incident record](incidents/2026-11-28-f-api-task-stop.md), timeline; [6.2](#62-measured))."
- The 8 HTTP 500s and the 1 "202 FAILED" stay in the negative results. The 8 replays are no longer a negative claim.
- Diff output (git diff --no-index --unified=0 against the pre-edit copy):
  ```
  @@ -85 +85,2 @@ frozen (decision H-18, no `-v2` folder), so the defects the review found in them
  -  "202 FAILED" and 8 stayed "202 QUEUED" ([6.2](#62-measured)).
  +  "202 FAILED". The other 8 returned "202 QUEUED" as new jobs, which later SUCCEEDED
  +  ([incident record](incidents/2026-11-28-f-api-task-stop.md), timeline; [6.2](#62-measured)).
  ```
  Only that one line changed (it grew from two to three lines). No other line was touched.
ASSUMPTIONS: none
RISKS: Section 6.2 and the F-api interpretation still describe the 8 replays as "202 QUEUED (same-job comparison not applicable)". I did not touch them, as ordered. It is not wrong, but it does not say they later SUCCEEDED. This is carried with the other N-2 to N-9 nits.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: the human's gate decision.

---
Orchestrator check (2026-11-29): `git diff --no-index --unified=0 /tmp/claude-1001/p16-erratum/before.md
docs/evaluation.md` shows the single hunk above and nothing else. `docs/evaluation.md` is now 1,267 lines. The human
authorized this one-line correction outside the repair-round count (H-21).
