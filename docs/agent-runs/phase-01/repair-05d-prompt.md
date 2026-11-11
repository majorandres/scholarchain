# Phase 01 — repair-05 part (d), final: fixes 4, 6, 7 and 8, the newline gap, and documentation accuracy

Use the factory-engineer agent. This is the last repair-05 part (decision X-c5). It merges what were planned as parts d, e and f.

Read these files first, in full:
- docs/agent-runs/phase-01/review-report.md (findings 4, 6, 7 and 8)
- docs/agent-runs/phase-01/repair-05-prompt.md (fixes 4, 6, 7, 8 and "Documentation accuracy")
- docs/agent-runs/phase-01/repair-05-decisions.md. Its decisions take precedence over the work order, in particular E3 (fix 4), E4 and X2 (fix 6), X4 (harness docs), X-c1 (known limits), and E-c2-1 to E-c2-9 and X-c5 to X-c7.
- docs/agent-runs/phase-01/agent-report-repair-05c-2.md (the current guard state and its ESCALATIONS)

## Ground rules
- Every ground rule in repair-05-prompt.md still applies: reproduce before fixing, pipe hook-input JSON only, never execute a bypass command, and prefer structural fail-closed rules.
- Do not invent new bypass variants (E5). Test inputs come only from review-report.md and the work order.
- Escalations do not open new parts (X-c6). Fix an item inside this run only if it is a small fail-closed rule within this work order's scope. Otherwise, list it under ESCALATIONS as a proposed known limit.

## Required changes

### A. Fix 4 (MAJOR): indirection in git, terraform and aws
Apply fix 4 exactly as narrowed by E3. Close the open cases F4-01 to F4-06. Confirm that git commit and git push stay blocked for agents in every form.

### B. Fix 6 (MINOR): verify-tests-ran.sh
Apply fix 6 as defined by E4 and X2: read-only subagents may always stop; other subagents are scoped by start time; the main-thread Stop keeps the repository-wide check. Close F6-01 and F6-02. Keep the stop_hook_active guard and the allowance for when no source exists yet.

### C. E-c2-4: newline gap
Split the Bash command on newlines into segments before collecting command-word write targets. Add one case per bullet: a write target on the second line is collected, and a normal multi-line command that writes inside the actor's fence is still allowed.

### D. Fix 7 (MINOR): factory-engineer.md
Add an ordered Procedure section. This is a self-amendment: label it and show its diff separately.

### E. Fix 8 (NIT): MCP approval wording
In docs/agents.md, state that MCP server approval is stored in .claude/settings.local.json and persists across sessions.

### F. Documentation accuracy
Make the guard-dangerous.sh header, docs/agents.md and CLAUDE.md describe what the guard actually does and its limits. Fix the overclaims the work order lists, and cover:
- the hook test harness and how to run it (X4);
- the fix 2 directory rule, the fix 3 forms and the W4 glob, `$` and backtick block (E-c1-7);
- the fix 5 steps, the non-dot rule, the `-p` and `${!` K2 rules, X-b15 cd tracking with its fail-closed cases, and X-b16 (E-c2-9);
- fix 4, fix 6 and the newline rule from this part;
- one "Known limits" list that combines: accepted limit (b), interpreters, the X-c1 known limits, the E-c2-1 and E-c2-6 items, the X5 false blocks with their workarounds, and anything this run escalates.

Keep CLAUDE.md within about 150 lines if that is practical. If it is not, say why.

## Validation
- bash -n and shellcheck on every hook.
- Parse every JSON file.
- Run validate-agent-files.sh and confirm 18 agents.
- Run the full hook suite, with counts per class. Expected result: 0 FAIL and 0 OPEN.
- List every case that was allowed before this part and is blocked now (new false positives).

## Report
- Use the standard report contract.
- Include the full diff, with the self-amendment diff shown separately.
- Include a regression table with the columns: finding, input, before, after.
- Include a closure table for findings 1 to 8: finding, fixed in part, closing case IDs, status.
- Save the report as docs/agent-runs/phase-01/agent-report-repair-05d.md.
- Stop for human ratification.
