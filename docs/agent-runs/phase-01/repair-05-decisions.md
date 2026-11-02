# Phase 01 — repair-05 human decisions

Reviewer: Andres Popoca. These decisions refine the work order in repair-05-prompt.md. Where they conflict, they take precedence.

## Escalations from attempt 1 (agent-report-repair-05-attempt-1.md)

- **E1 — read roots (fix 1a): accepted, narrowed.** Add /tmp/claude-1001/ as a fourth read root. Everything else under /tmp stays blocked.
- **E2 — the *credential* pattern (fix 1b): accepted.** The pattern applies only to dot-prefixed names and to paths outside the repository. The exact secret-name list applies everywhere.
- **E3 — $ in git, terraform and aws commands (fix 4): accepted.** Block $ and backticks only in command-word positions:
  - git's subcommand;
  - terraform's subcommand;
  - aws's service and operation.

  Also block them in the value of --profile, AWS_PROFILE and AWS_DEFAULT_PROFILE. Confirm that git commit and git push stay blocked for agents in every form.
- **E4 — git status in fix 6: accepted.** git status means changes the timestamp check cannot see: deletions, renames, and copies that keep an old timestamp. It does not mean "uncommitted". Keep the current checked set: modules/**, tests/**, prompts/**, build.sbt, project/** and .scalafmt.conf.
- **E5 — process: accepted.** Repair-05 is split into parts a–f:
  - Each part runs as its own factory-engineer invocation in a fresh context.
  - Each part saves its report as agent-report-repair-05<letter>.md.
  - The human ratifies and restarts the session before the next part.
  - Test inputs come from review-report.md and the work order. Do not invent new bypass variants.

## Escalations from part (a) (agent-report-repair-05a.md)

- **X2 — who the stop check applies to (fix 6, part e).** The stop check is scoped:
  - **Read-only subagents always may stop.** A subagent is read-only if its tools include none of Write, Edit, NotebookEdit or Bash.
  - **Other subagents** are refused a stop only if a checked file, or a directory under the checked paths, has an mtime later than both the test marker and that subagent's start time. This applies whatever tool made the change. Directory mtimes catch deletions and renames. Take the start time from the earliest timestamp in the subagent's transcript. If the start time cannot be determined, fall back to the repository-wide check.
  - **The main-thread Stop** keeps the repository-wide check.
- **X3 — forms with no test cases yet: accepted.** Each later part adds the cases it fixes.
- **X4 — the test harness in docs/agents.md: accepted** for part (f).
- **X5 — false blocks:** recorded as data. Revisit after part (d).
