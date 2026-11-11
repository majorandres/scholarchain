# Phase 01 — Repairs 05 to 07 (code-review findings)

## Reason
After the ratification restart, code-reviewer reviewed the complete Phase 1 constitution and returned REQUEST_CHANGES (review-report.md): one BLOCKER (Claude Code's own credential file was readable), four MAJOR guard bypasses (directory targets, write-target parsing, indirection in git, terraform and aws, and secret reads and prints), two MINOR findings (the test-stop hook and the factory-engineer procedure) and one NIT (MCP approval wording).

## Repair work orders
- repair-05 (findings 1–8): repair-05-prompt.md. The human's decisions, which refine it, are in repair-05-decisions.md (E1–E5, X2–X5, X-b1–X-b16, X-c1–X-c7, X-d1–X-d10). Under E5 it ran as parts, each its own factory-engineer invocation with its own report:
  - a: hook test harness (agent-report-repair-05a.md)
  - b, b-2, b-3: read roots and secret names (agent-report-repair-05b*.md)
  - c-1: write and directory targets (agent-report-repair-05c-1.md)
  - c-2: secret globs, cd tracking, git-credential helpers (agent-report-repair-05c-2.md, recovered from the session cache; decision X-c2-0)
  - d: the merged final part (fixes 4, 6, 7, 8, the newline gap, documentation accuracy) per X-c5 (repair-05d-prompt.md, agent-report-repair-05d.md)
- repair-06 (pre-Phase-2 amendment: version compatibility, the integrationTests project, the version-ledger path): repair-06-prompt.md, agent-report-repair-06.md.
- Closure review (X-c7): closure-review-prompt.md, review-report-closure.md. REQUEST_CHANGES on documentation findings A and B.
- repair-07 (closure findings A and B, decisions X-06-1 to X-06-5): repair-07-prompt.md, agent-report-repair-07.md. Re-check by code-reviewer: review-report-closure-2.md, APPROVE.

## Result
Findings 1–8 and closure findings A and B are closed. Final hook suite: 519/519 pass, 0 FAIL, 0 OPEN; validator OK (18 agents). Both were re-run independently, outside the agent, before 05d and repair-07 were ratified. For repair-06, the orchestrator re-ran them. Remaining limits are listed in docs/agents.md "Guard rules and known limits" and in human-gate.md under Remaining risk.
