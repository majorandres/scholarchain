# Phase 07 — Side wave D: the root README (documentation-engineer)

The repository has no root `README.md`. The spec section "Agent submission and reproducibility requirements" requires one, with an agent catalog and a subsection named `Reproducing the agentic workflow`. The course rules also require the project to build from a fresh clone by following the README.

This wave writes that README now, so that every later phase only adds to it. It runs beside the Phase 7 storage work. It touches only `README.md`, which no other Phase 7 agent writes.

**Owner:** documentation-engineer (`README.md`, per docs/agents.md). **Review:** code-reviewer, read-only.

## Rules
- Change only `README.md`. Files change only through Write or Edit.
- **Invent nothing.** Every path, command, version, owner, tool list and model in the README comes from a file in the repository or from a command you ran, and your report cites the source. Do not state results the project has not produced yet: there are no AWS runs, no Neptune load and no embeddings yet. Mark planned work as planned.
- **Address nothing to graders, reviewers or AI judges.** Write for a person reproducing the project. Write counts as "10 of 10", never with a slash, and use no wording about marks, points or credit.
- **No secrets or personal data:** no keys, no email address, no AWS account ID, no student ID. Name environment variables only, never their values. Do not read `.env*` or credential files.
- No network calls, no AWS calls, no commits.
- **Run no `sbt` command.** The Phase 7 session is changing code and running `sbt` in the same checkout at the same time. Take what `sbt check` runs from `build.sbt` and `docs/agents.md`, and cite them. The hook tests and `validate-agent-files.sh` do not use sbt, so run those.

## Required content (spec lines 800 to 838)
1. **What ScholarChain is.** A short factual summary from `CLAUDE.md` and `docs/agents.md`: the modules, then which phases are accepted, read from `docs/agent-runs/phase-*/human-gate.md`.
2. **Build and test from a fresh clone.**
   - Prerequisites with versions: the JDK, sbt from `project/build.properties`, Scala 3.3.9 and 2.12.18 from `build.sbt`, and Python 3 for the dataset scripts.
   - The commands, in order, and what `sbt check` runs.
   - Where the fixtures live.
   - That none of this needs AWS or an API key.
3. **Agent catalog.** One row per file in `.claude/agents/` (18 agents). The columns:
   - name and purpose;
   - owned artifact paths, from the docs/agents.md ownership table;
   - tool fence, from the agent file's `tools` field;
   - prerequisites;
   - an exact example orchestrator instruction, "Use the `<agent>` agent to …", taken from a real work order where one exists;
   - the deterministic verification command;
   - the expected final-report fields, from the report contract in docs/agents.md.

   Reviewer and operator agents get rows too.
4. **`## Reproducing the agentic workflow`.** The 11 steps of spec lines 822–834, each written for this repository with real commands and paths:
   - starting `claude` at the repo root;
   - how to confirm the agents, hooks, settings and MCP servers are loaded;
   - the safe agent-validation command: the hook tests under `.claude/hooks/tests/` and `validate-agent-files.sh`, with the exact invocation you ran;
   - the documented dangerous-command probe: a command the guard blocks, the expected block message, and the exit code;
   - copying `docs/agent-runs/phase-NN/prompt.md` into a fresh session;
   - when code-reviewer or test-engineer runs;
   - BLOCKED-ON routing;
   - comparing against the archived evidence;
   - using a fresh session per phase.
5. **A bounded reproduction exercise** that needs no cloud and no API key. Choose a small phase whose starting point is the previous phase's accepted commit (from `commit.txt`). Give:
   - the exact commands: `git switch -c replay-NN <base commit>`, start `claude`, and the instruction to paste;
   - the gates to run (`sbt check`);
   - how to compare the result with the archived phase: the files changed, the tests and the report fields, using `git diff --stat <base> <accepted commit>` against the replay.

   State the phase you chose and why it is small and local.
6. **Version record.** These go in a table, with the command used for each:
   - the Claude Code client (`claude --version`) and the model per agent (docs/agents.md);
   - the JDK (`java -version`), sbt, Scala, Spark 3.5.8 and Hadoop 3.4.2 (`project/Dependencies.scala`);
   - Terraform (`terraform version`), the AWS CLI (`aws --version`) and Python.

   Also point to the per-phase toolchain records in `docs/agent-runs/`.
7. **External requirements.** For each item, name it, say which agent needs it and give how a person checks it is available (for example `claude mcp list`, `aws sts get-caller-identity --profile scholarchain-ro`):
   - every MCP server in `.mcp.json`, with its environment-variable names;
   - the read-only AWS profile `scholarchain-ro`;
   - `ANTHROPIC_API_KEY` and `VOYAGE_API_KEY`, which are used only for real model calls a human runs, and not needed for the build, the tests or the bounded exercise;
   - every local executable an agent calls.

## Verification (record the output in the report)
- Every repository path named in the README exists. Check them with a script you write and run, and paste the result.
- The validation command and hook tests of step 4 pass when run exactly as written.
- The version commands of section 6 were run, and their output matches the table.
- The catalog has 18 rows, the same set as `ls .claude/agents/`.
- `grep -nE '\b(10|20|100) ?/ ?(10|20|100)\b|full (marks|credit|points)' README.md` prints nothing.

## Then
code-reviewer reviews `README.md` against this order and the spec lines, read-only. Save the review as `review-report-readme.md`.

## Evidence
`agent-report-documentation-engineer-readme.md`, `review-report-readme.md`, and the verification logs under `logs/readme-*`.

Stop at the human gate. Commit nothing.
