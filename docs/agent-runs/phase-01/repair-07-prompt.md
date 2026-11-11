# Phase 01 — repair-07: closure findings A and B, and repair-06 open question 1 (final Phase 1 repair)

Use the factory-engineer agent. Read these files first:
- docs/agent-runs/phase-01/review-report-closure.md (findings A and B)
- docs/agent-runs/phase-01/agent-report-repair-06.md (open question 1)
- docs/agent-runs/phase-01/repair-05-decisions.md, in particular X-06-1 to X-06-5, X-cl-A and X-cl-B. Those decisions take precedence over this text.

All the ground rules from repair-05-prompt.md apply: reproduce before fixing, pipe hook-input JSON only, never execute a bypass input, and no new bypass variants. Escalations do not open new parts (X-c6).

## Required changes

### 1. Finding A: code rule plus wording (X-cl-A)
- In guard-dangerous.sh, block for every actor:
  - a shell interpreter command word (sh, bash, dash, zsh or ksh, including an absolute path to one) followed by a `-c` option, in any option cluster such as `-lc` or `-ec`;
  - `eval` as a command word.
  Use the existing command-word extraction, after wrappers. One guard class with a clear message: "run the command directly".
- Reproduce with the reviewer's four inputs, then fix them:
  - `bash -c 'echo x > CLAUDE.md'` as the main thread;
  - `sh -c 'echo >& .claude/hooks/guard-dangerous.sh'`;
  - `bash -c 'declare -p GITHUB_PERSONAL_ACCESS_TOKEN'`;
  - `bash -c 'eval x'`.
- Add allowed cases showing that normal work still passes: `bash .claude/hooks/validate-agent-files.sh`, `bash -n .claude/hooks/guard-dangerous.sh`, `sbt check`, and `echo 'eval is a word'`.
- Rewrite the overclaiming text the reviewer lists (guard-dangerous.sh:42, :44-49 and :1141; docs/agents.md:332-339, :350-362, :453-454, :466-468, and the :495-496 nit) so that it describes the rule exactly. Keep shells launched by another program (find -exec, xargs) and interpreters such as python -c as named known limits.

### 2. Finding B: wording (X-cl-B)
Extend known limit 6 in docs/agents.md, and the matching verify-tests-ran.sh comments, to cover deleting or renaming a whole top-level checked directory. No code change.

### 3. Open question 1 (X-06-2)
- CLAUDE.md module table: the `integrationTests` row may depend on every module except `sparkAnalytics`, and on nothing else.
- Replace the "Open conflict" paragraph with the decided rule: tests/** checks Spark outputs only through versioned output files and local fixtures.
- Update docs/agents.md wherever it describes integrationTests' edges.

### 4. Record the confirmed EMR versions (X-06-1)
In CLAUDE.md "Version compatibility", replace "The human confirms these against the EMR Release Guide before Phase 2" with the confirmation date (2026-11-11) and the Release Guide page name. Corretto 17 is EMR's default Java.

### 5. Known limits (X-06-5)
Add the Python `set(` false block to the known-limits list.

## Validation
- bash -n and shellcheck on every changed hook. Parse every JSON file.
- validate-agent-files.sh reports 18 agents.
- The full hook suite has 0 FAIL and 0 OPEN, with counts per class.
- List every case that was allowed before this repair and is blocked now (new false positives).

## Report
Use the standard report contract and include the full diff and a regression table (finding, input, before, after). Save the report as docs/agent-runs/phase-01/agent-report-repair-07.md. Stop for human ratification.

---

## Follow-up in the same session, after the report is saved: re-check by code-reviewer

Use the code-reviewer agent, read-only. Re-check only closure findings A and B in docs/agent-runs/phase-01/review-report-closure.md against the current working tree:
- re-trace the reviewer's original inputs;
- confirm that the rewritten text matches the code.
Give CLOSED or OPEN for each, then APPROVE or REQUEST_CHANGES. Do not look for new bypass variants. The orchestrator saves the verdict verbatim as docs/agent-runs/phase-01/review-report-closure-2.md.
