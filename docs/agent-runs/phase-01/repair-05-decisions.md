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

## Escalations from part (b) (agent-report-repair-05b.md)

These are applied by one factory-engineer amendment to part (b), reported as agent-report-repair-05b-2.md.

- **E6 / X-b1 — read root for Claude Code tool output: accepted, narrowed.** Add exactly one read root, for all agents and the main thread: /home/majorandres/.claude/projects/-home-majorandres-scholarchain/*/tool-results/. Session transcripts (.jsonl), subagents/ and everything else under ~/.claude stay blocked. Cases:
  - a tool-results read is allowed;
  - ~/.claude/.credentials.json, a session .jsonl and ~/.claude/settings.json are blocked.
- **X-b2 — case of `credentials.*`: decided.** Inside the repository, `credentials.*` is case-sensitive: credentials.json and credentials.csv are blocked, Credentials.scala is allowed. Outside the repository it stays case-insensitive.
- **X-b3 — E2 and the reference read roots: decided.** The E2 in-repository exemption also applies to the two reference read roots (/mnt/c/Users/junio/Desktop/cs441_project/ScholarChain and /mnt/c/Users/junio/Desktop/cs441_project/AgenticScalaAppTutorial). The exact secret-name list still applies everywhere.
- **X-b4 — `"Read"` allowed in settings.json: accepted as is.** "Read" stays allowed; the guard enforces the roots.
- **X-b5 — ad hoc Glob and Read checks: accepted.** Add AH-1 to AH-9 to cases.jsonl.
- **X-b6 — Bash secret coverage: decided.**
  - Block `git credential` (all subcommands).
  - Block `gh auth token`.
  - Block `gh auth status` with `--show-token` or `-t`.
  - The K1 pre-filter also checks bare tokens that exactly match a secret name (for example `cat credentials`).
  - Add one case each.
- **X-b7 — hook scripts are live before ratification: accepted.** Recorded as a process note in human-gate.md; no process change.

## Escalations from part (b-2) (agent-report-repair-05b-2.md)

X-b8, X-b10 and X-b13 are applied by one factory-engineer amendment, b-3, reported as agent-report-repair-05b-3.md.

- **X-b8 — `credentials.*` in the reference read roots: decided.** `credentials.*` is case-sensitive in the two reference read roots too, the same as inside the repository.
- **X-b9 — plain `gh auth status`: decided.** It stays blocked (P3 unchanged).
- **X-b10 — git credential helpers: decided.** Block every git `credential-*` helper command: credential-store, credential-cache, credential-manager, and any other `credential-*`.
- **X-b11 — settings.json deny rules for the X-b6 forms: decided.** None are added; the guard is sufficient.
- **X-b12 — owner of finding 5: decided.** Finding 5 (F5-01 to F5-05) is assigned to part (c), alongside write targets, since both deal with shell expansion. Part (c) may be split into c-1 and c-2 if it gets large.
- **X-b13 — the AD-9 false positive: decided.** A bare token that exactly matches a secret name is blocked only when a file with that name exists relative to the command's working directory. Cases:
  - `grep -rn credentials modules` is allowed;
  - `cat credentials` with a fixture credentials file present is blocked.

Main-thread note (until the false-positive pass after part (d)): the orchestrator does not use heredoc scripts containing `>` or `<`. If one is needed, the orchestrator gives the command to the human to run.

## Escalations from part (b-3) (agent-report-repair-05b-3.md)

- X-b14: fail-closed accepted — missing or non-absolute cwd, or a permission error while checking, counts as "present".
- X-b15: a literal `cd DIR` earlier in the same command is tracked when resolving file-exists checks and write targets (part c-2). A cd whose argument has any expansion fails closed.
- X-b16: command words matching git-credential-* are blocked as K1 (part c-2).
- Part (c) is split: c-1 = fixes 2 and 3 (directory targets, write-target parsing); c-2 = fix 5 (finding 5), X-b15, X-b16.

## Escalations from part (c-1) (agent-report-repair-05c-1.md)

- X-c1: c-1 escalations. Into c-2: the <> redirect; brace expansion in write targets (treated like glob metacharacters); curl/wget extra output flags (--output-dir, -D/--dump-header, --trace/--trace-ascii, wget -o/-a/-P); the 2>/dev/null "2" false positive. Accepted as known limits (document in part f): single-operand ln -s, install -d, ~ after a HOME= assignment.
- X-c2: mkdir and rmdir are exempt from the fix-2 below-target check. Confirmed.
- X-c3: the rsync/scp -t, curl -O/-J and "-" stdout parser corrections are confirmed.
- X-c4: the newly blocked normal-work forms from c-1 go on the X5 false-block list for review after part (d). Expected outcome: keep them blocked; agents use literal relative paths.

## Escalations from part (c-2) (agent-report-repair-05c-2.md)

- X-c2-0 — report recovery: the c-2 run finished with STATUS: COMPLETE, but the orchestrator session ended before it saved the report. The human recovered the report verbatim from the session's tool-results cache (only the harness preface line was removed) and saved it as agent-report-repair-05c-2.md. The working-tree hashes match the report: guard c405e7b1…, cases a046b3e2….
- E-c2-1 — the `.*` path-segment false positive (AC-06): accepted as a known false positive and documented in the final part. Agents use the Grep tool or anchored regexes (`^.*$`). No code change.
- E-c2-2 — A1 (non-dot secret names hit only through step 3, when a matching file exists): confirmed.
- E-c2-3 — A5 (`declare -x NAME` and `declare -x NAME=v` allowed; bare `declare -x` and every `-p` form blocked): confirmed.
- E-c2-4 — newline gap in the write-target lexer: fixed in the final part as a fail-closed rule. Split the command on newlines into segments before collecting command-word write targets, the same way the other checks already do. No full shell parsing.
- E-c2-5 — A7 (the X-b15 cd-tracking choices): confirmed as listed.
- E-c2-6 — A8 and A9 extras: confirmed. The remaining E-c1-1 curl and wget items (cookie jar, --stderr, --libcurl, --etag-save, --hsts, --alt-svc, -K, wget's URL-basename default) and curl long-option abbreviations are accepted as known limits and documented in the final part.
- E-c2-7 — the glob cap (10000 results, fail-closed) and slow wide patterns: accepted.
- E-c2-8 — process note: recorded. No process change.
- E-c2-9 — documentation items: assigned to the final part.
- X5 false-block list — decided now, with no separate pass: every newly blocked normal-work form from c-1 and c-2 stays blocked (the expected outcome in X-c4). The final part lists them under known limits with their workarounds.

## Process decision for the remaining parts (schedule)

- X-c5 — the project is due 2026-11-25. Parts d, e and f are merged into one final factory-engineer invocation, repair-05d, in a fresh context. This replaces the per-part split in E5 for those three parts only. E5's other rules still apply: test inputs come only from review-report.md and the work order, and no new bypass variants are added.
- X-c6 — repair-05d's escalations do not open new parts. Each one is either fixed inside the run (only when it is a small, fail-closed rule within the work order's scope) or recorded as a known limit in human-gate.md under Remaining risk.
- X-c7 — after repair-05d is ratified, code-reviewer runs a closure review limited to findings 1–8, read-only. A finding it reports as still open goes to factory-engineer once. Anything left after that is recorded as a known limit.

## Escalations from part (d) (agent-report-repair-05d.md)

Independent check by the human before ratification (2026-11-10), run outside Claude Code in a plain WSL shell:
- `.claude/hooks/tests/run-hook-tests.py`: TOTAL 498, PASS 498, FAIL 0, OPEN 0, STALE 0, exit 0.
- `.claude/hooks/validate-agent-files.sh`: OK (18 agents, 5 commands, 18 matrix rows, 498 hook test cases).

- X-d1 — git configuration injected through `GIT_CONFIG_*` or `GIT_PAGER`: accepted as a known limit. The default-mode permission prompts and the read-only IAM backstop remain.
- X-d2 — git subcommand allowlist (`GIT_ALLOWED`): accepted as is. Agents and the orchestrator never stage, commit or fetch. The human does all Git writes in a separate terminal. `branch`, `remote` and `config` stay on the list. Their write forms (deleting a branch, adding a remote, non-alias config writes) are accepted as a known limit, because the permission prompts still cover them.
- X-d3 — floor invariant 2 held under X2: confirmed.
- X-d4 — CLAUDE.md is 191 lines: accepted. Moving ratified sections costs more than it saves. The ~150-line figure was an internal target, not a spec requirement.
- X-d5 — `$` or backtick after git, terraform or aws anywhere in a command: accepted as a known false block. Agents put literal values in those commands, or use the approved scripts.
- X-d6 — the subagent start time is taken from the transcript `timestamp` field: verified. A subagent transcript from 2026-11-11 carries ISO-8601 `timestamp` fields from its first line.
- X-d7 — the fix 8 wording: verified. `.claude/settings.local.json` contains the `enabledMcpjsonServers` key.
- X-d8 — an existing symlink with a harmless name is not resolved: accepted as a known limit.
- X-d9 — process note (the hooks blocked five of the agent's own commands during the run): recorded. No change.
- X-d10 — the newline split respects quotes: confirmed as the intended reading of E-c2-4.

Repair-05 is complete: findings 1 to 8 are closed in parts a to d. The closure review (X-c7) runs after repair-06.

## Decisions on repair-06 (agent-report-repair-06.md) and the closure review (review-report-closure.md)

- X-06-1 — EMR versions: confirmed by the human against the Amazon EMR Release Guide, "Amazon EMR release 7.14.0" page, on 2026-11-11. The values are Spark 3.5.8-amzn-0, Scala 2.12.18, Hadoop 3.4.2-amzn-2, and Amazon Corretto 17 as the default Java for Spark and Hadoop.
- X-06-2 — open question 1 (integrationTests and the Scala 2.12 sparkAnalytics): option (a). integrationTests depends on every module except sparkAnalytics. tests/** checks Spark outputs only through versioned output files and local fixtures, which matches the CLAUDE.md rule that batch stages pass data through files. Spark's own logic stays covered by spark-engineer's module tests. repair-07 rewrites the table row and removes the "Open conflict" note.
- X-06-3 — the dependency-updater Edit-only rule for project/Dependencies.scala: accepted.
- X-06-4 — G-115 now expects allowed: confirmed. The work order required it.
- X-06-5 — the guard reads Python's `set(` as the shell `set` builtin: accepted as a known false block. It goes on the known-limits list in repair-07.
- X-cl-A — closure finding A (`sh -c` and `bash -c` text is not analysed): fixed with a code rule plus wording in repair-07 (X-c6 small fail-closed rule). For every actor, a shell interpreter (sh, bash, dash, zsh, ksh) used as a command word with `-c`, and `eval` used as a command word, are blocked. The five overclaiming passages and the `eval` nit are rewritten to match. Shells launched by another program (find -exec, xargs) and interpreters stay documented known limits.
- X-cl-B — closure finding B (deleting a whole top-level checked directory): wording only. Known limit 6 is extended in docs/agents.md and in the verify-tests-ran.sh comments.
- X-c7 follow-through: after repair-07, code-reviewer re-checks only A and B. Anything still open is recorded in human-gate.md as a known limit. Phase 1 opens no new repair rounds.
