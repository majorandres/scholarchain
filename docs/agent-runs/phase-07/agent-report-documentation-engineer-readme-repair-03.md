STATUS: COMPLETE
OWNER: documentation-engineer
WORK ORDER: Phase 07 side wave E, follow-up 02, Part 2 (README repair 03). Edited README.md only.
FILES CREATED: none
FILES MODIFIED: /home/majorandres/scholarchain/README.md (3 lines: 121, 154, 330)
COMMANDS RUN: grep and sed reads of README.md, docs/agent-runs/phase-07/*, modules/storage/**; an edit-free read of the README checker script; `python3 -I -B <scratchpad>/readme_check.py`; greps shown below; `git diff --stat README.md` and `git diff -U0 README.md`. No sbt. No hook tests or validate-agent-files.sh run, because factory-engineer is editing the hooks in parallel and a mid-edit result would not be reliable evidence.
TEST RESULTS: No sbt run (forbidden by the work order). The README checks below were run and observed.
VALIDATION RESULTS: all README checks pass (details below).

README lines changed
- Line 121, before: `...but is not a "Use the <agent> agent" sentence, and each says so. Where there is no archived `Use the <agent> agent` sentence, the instruction is either quoted...`
  After: `...but is not a `Use the <agent> agent` sentence, and each says so. For the other agents with no archived `Use the <agent> agent` sentence, the instruction is either quoted...`
  Closes review findings 1 (phrase put in a code span, so `<agent>` is not read as an HTML tag) and 2 (the rule no longer contradicts the test-engineer and documentation-engineer rows).
- Line 154, before: `Section 1 lists the accepted commit of each accepted phase.`
  After: `Section 1 lists the accepted commit of each phase accepted before Phase 07.`
  Closes finding 3 (true before and after the Phase 07 gate, DR3).
- Line 330 (github MCP row, env var column), before: `GITHUB_PERSONAL_ACCESS_TOKEN` (secret, from your shell, never written to a file)
  After: `GITHUB_MCP_AUTHORIZATION` (secret: the whole `Authorization` header value, the word `Bearer`, a space, then the token. Export it in your shell before starting `claude`; it is never written to a file)
  Variable named only, no value or placeholder. Source: .mcp.json and the github row in docs/agents.md (as given in the work order).

Task 3 (loader manifest): the README has no passage that describes the loader's S3 outputs. Grepping "loader", "run-manifest" and "S3 output" matches only the module table (line 30), the flow sentence (line 37) and the storage-engineer catalog row (line 135). None names a loader manifest, so no line was changed and nothing was invented. Verified for the record: ObjectStore.scala defines `LoaderFileName = "loader-run-manifest.json"` (separate from Spark's `run-manifest.json`), modules/storage/README.md:57 names it, and docs/agent-runs/phase-07/repair-01-prompt.md and human-gate.md:22 cite it.

Task 4 (hook-case count): README line 186 already used `hook test cases N` and `TOTAL N  PASS N  FAIL 0  OPEN 0  STALE 0`, with no concrete count. Left as is. The `TOTAL … FAIL 0` format is kept. The example output at line 201 is the G-015 block message, which has no count.

Scripts and output (scratchpad script: /tmp/claude-1001/-home-majorandres-scholarchain/25aea9ec-89a7-4d4f-944e-72c79f034016/scratchpad/readme_check.py, the checker the earlier repair rounds used; it was not edited)
It does four things: (1) catalog and table render check, counting unescaped `|` per row against each table's header row; (2) a pipe-inside-code-span check on table rows; (3) a repo-path-exists check on backticked paths; (4) a catalog-vs-`.claude/agents/` set comparison. Output:
```text
table at line 23: header pipes 5, rows 11
table at line 43: header pipes 5, rows 10
table at line 68: header pipes 4, rows 9
table at line 101: header pipes 3, rows 7
table at line 125: header pipes 9, rows 20   <- the catalog
table at line 232: header pipes 3, rows 4
table at line 295: header pipes 5, rows 20
table at line 328: header pipes 6, rows 6
table at line 339: header pipes 4, rows 3
table at line 347: header pipes 4, rows 6
table at line 358: header pipes 4, rows 13
tables: 11 mismatches: 0
paths checked: 115 missing: ['docs/agent-runs/phase-NN/', '.../phase-NN/human-gate.md', '.../phase-NN/prompt.md', '.../phase-NN/review-report.md', 'scripts/archive-evidence.sh', 'scripts/check.sh', 'scripts/deploy.sh', 'scripts/rollback.sh', 'scripts/run-bounded-pipeline.sh', 'scripts/run-experiment.sh', 'scripts/smoke-test.sh']
catalog rows: 18 agent files: 18 match: True
exit 0
```
The "missing" paths are the `phase-NN` placeholders and the Phase 12 and 13 scripts that do not exist yet. The README already labels these as not present or as placeholders (not changed this round). Every catalog row has the same 9 pipes as its header.

Greps (exit status shown; 1 means no match):
- wording grep `grep -nE '\b(10|20|100) ?/ ?(10|20|100)\b|full (marks|credit|points)' README.md`: no output, exit 1.
- `grep -n '^## Reproducing the agentic workflow$' README.md`: `150:## Reproducing the agentic workflow` (one line).
- `grep -nE '[0-9]{12}' README.md`: no output, exit 1.
- `grep -nE 'agent-runs/phase-(08|09)' README.md`: no output, exit 1.
- `grep -n 'GITHUB_PERSONAL_ACCESS_TOKEN' README.md`: no output, exit 1.
- `grep -nE '\b(519|633)\b|hook test cases [0-9]|TOTAL [0-9]+' README.md`: no output, exit 1 (no hook-case count).
- `grep -n 'TOTAL' README.md`: only line 186, form `TOTAL N  PASS N  FAIL 0  OPEN 0  STALE 0`.
- `<agent>` on line 121: both occurrences now inside backticks.
- `git diff --stat README.md`: 1 file, 3 insertions, 3 deletions.

ASSUMPTIONS: That the README should not gain a new loader-output description just to hold the manifest name (nothing existing to correct). That the reviewer-inferred render effect in finding 1 is fixed by the code span; no page was rendered.
RISKS: Not replayed this round: `.claude/hooks/tests/run-hook-tests.py` and `.claude/hooks/validate-agent-files.sh` (parallel hook edits in progress). The README only states their output forms, with no count, so it stays true whatever the count. Line 186's earlier "replayed in this checkout" note refers to the earlier round.
MANUAL ACTION REQUIRED: Orchestrator archives this report as docs/agent-runs/phase-07/agent-report-documentation-engineer-readme-repair-03.md. Optional: the human may want to confirm the exact GITHUB_MCP_AUTHORIZATION wording against the ratified .mcp.json after Part 1 lands.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none (the stop hook was not tested as I did not hit it before handing back)
NEXT GATE: code-reviewer read-only review of both parts (review-report-housekeeping-02.md), then the human gate.

Replayed commands
- `python3 -I -B .../readme_check.py`: output above, exit 0.
- The grep commands above: results as listed.
- `git diff --stat README.md` / `git diff -U0 README.md`: 3 lines changed, as listed.

Not replayed
- `.claude/hooks/tests/run-hook-tests.py`, `.claude/hooks/validate-agent-files.sh`: skipped (parallel factory-engineer edits); earlier results are in docs/agent-runs/phase-07/logs/readme-r2-validation.log (not re-observed).
- Any sbt command: forbidden.
- `claude mcp list` and the MCP authentication step: not replayed (the README already says so).

Link check: no new links added. The path-exists script above is the check; the only missing paths are the placeholders and unwritten scripts listed.
