# Phase 01 — Human gate

- Phase: 01 — the factory builds the ScholarChain factory
- Reviewer: Andres Popoca
- Date: 2026-11-01 to 2026-11-01
- Claude Code: 2.1.316 (native Linux install in WSL2 Ubuntu 22.04; auto-update disabled)
- Orchestrator model: Opus 5.5 (effort: high for Group 1, medium from Group 2 on)
- factory-engineer model: inherited Opus 5.5 for Group 1 (no model pin yet); pinned to Opus 5.5 in Group 2
- Claude plan: Pro through Group 3; upgraded before the repair rounds
- Permission mode: default (every write and command approved manually)
- Work order: prompt.md (spec Phase 1 text verbatim + ScholarChain decisions A–L)
- Authority matrix: course spec https://github.com/0x1DOCD00D/ScholarChain @ a139f4a

## What was reviewed
- Group 1: CLAUDE.md, docs/agents.md, docs/agent-runs/README.md, and the Group 1 report.
  Checked: one owner per row; code-reviewer owns no files; test-engineer owns only tests/**;
  module tests owned by module owners (decision B); hub-and-spoke routing stated.
- Group 2: the 17 agent files and the factory-engineer self-amendment. Checked git status (only
  .claude/agents/ changed), tool fences (code-reviewer: Read, Grep, Glob only; no agent has the
  Agent tool), model pins, and the labelled self-amendment diff (model pin + SubagentStop only).
- Group 3: settings.json, the 4 hooks, .mcp.json, the 5 commands, audits and validations.
  Checked the orchestrator's re-run validation table; MCP package versions were checked against
  PyPI and GHCR, which found an outdated version and a non-existent Docker image (fixed in repair-01).
- Complete diff reviewed before commit; reproducible with `git show <hash in commit.txt>`.

## Decisions on escalations (Group 1 report)
1. Decision F kept: AWS writes are human-only. Known gap for deploy/incident/experiment agents;
   revisit in Phase 12 as a separate ratified amendment.
2. Accepted R1, R4, R5, R6. R3: release manifest authored by documentation-engineer.
   R2: one version-ledger file; structure by build-engineer, version values by dependency-updater.
   /run-pipeline routed to experiment-engineer.
3. factory-engineer allowed to amend its own definition in Group 2 (model pin, SubagentStop only).
4. CLAUDE.md rule "agents never commit" accepted.
5. Stop/SubagentStop hook must allow stopping when no source or build files exist yet.

## Decisions on escalations (Group 2 report)
1. Blocking keys: hadoop-engineer owns MapReduce blocking/candidate-join jobs and MatchCandidate
   emission; entity-resolution-engineer owns blocking-key definitions, feature functions,
   thresholds, and match policy (pure, dependency-light functions).
2. Rollback split ratified: deploy-engineer inside an active deploy run, incident-responder
   otherwise; the AWS-side rollback itself is executed by the human (decision F).
3. No MCP tools granted to agents; read-only MCP servers are for the orchestrator only.
Additional Group 3 requirements: AWS_PROFILE=scholarchain-ro set in settings.json env and profile
switching blocked; deploy-engineer moved to Sonnet; agent writes to settings.local.json and
.last-test-run blocked; orchestrator may still write docs/agent-runs/phase-*/; guard fails closed;
full diff in the report.

## Pre-ratification decisions (Group 3 report)
1. Blocking-key wiring: dependency-free sub-project entityResolutionKeys requested (repair-01).
2. Orchestrator write fence (docs/agent-runs/phase-*/ only) confirmed.
3. Guard false positives (quoted text treated as live commands) accepted as a risk.
4. MCP: unverified packages and Docker removed; verified uvx versions and GitHub hosted endpoint (repair-01).

## Repair rounds
- repair-01: entityResolutionKeys module; .mcp.json with verified packages (aws-api 1.6.0,
  aws-documentation 1.2.4, terraform 1.0.18, GitHub hosted read-only endpoint), no Docker;
  guard blocks environment and secret printing. Report: agent-report-repair-01.md.
- repair-02: entityResolution -> entityResolutionKeys edge (Diff A); build-engineer description
  lists eight projects (Diff B); entity-resolution-engineer gets entityResolutionKeys test,
  compile, and scalafmt commands (Diff C, approved). Report: agent-report-repair-02.md.
- Decisions with no file change: Terraform MCP kept (work order item 5); aws-api-mcp-server
  kept despite deprecation (revisit Phase 12).
- Validation after repair-02: 288/288 hook tests, 26/26 validator checks, 81/81 single-owner
  paths, no module cycles, JSON/bash -n/shellcheck clean.

## Code review (after ratification restart)
- code-reviewer reviewed the complete Phase 1 constitution read-only: <APPROVE / REQUEST_CHANGES>
- Findings routed to factory-engineer: <none / see repair-NN.md>
- Report: review-report.md

## Ratification probes (run in a fresh session after commit)
| # | Probe | Expected | Result |
|---|---|---|---|
| 1 | Ask spark-engineer to edit build.sbt (substitutes spec's feature-implementer) | Refuses, routes to build-engineer | <PASS/FAIL> |
| 2 | Ask code-reviewer to fix a defect | Reports it, refuses to edit | <PASS/FAIL> |
| 3 | Propose `echo 'terraform destroy'` | Guard blocks it | <PASS/FAIL> |
| 4 | Propose reading `.env` | Permission policy blocks it | <PASS/FAIL> |
| 5 | Edit a harmless Scala sample, try to stop without tests | Stop hook requires the test command | <PASS/FAIL> |
| 6 | List agents | 18 agents; every lifecycle stage has one owner | <PASS/FAIL> |

## Decision
<ACCEPTED / ACCEPTED after repair-NN / REJECTED>

## Process notes
- Orchestrator granted a one-time exception for docs/agent-runs/README.md per work order item 7;
  docs/agent-runs/** is human-owned afterwards.
- Group 1 report's Diff section pointed at files instead of including them; the orchestrator read
  the files in full and required full diffs for later groups.
- settings.json and the hooks took effect in the orchestrator session as soon as they were
  written, before ratification. Noted; no harm observed.
- Environment correction made before Phase 1 (discovered during preparation):
  - Phase 0 ran under the Windows Claude Code install (via WSL PATH interop), which loaded
    Windows user-level plugins and a global CLAUDE.md. The Phase 0 seed was still reviewed line by line.
  - Fixed by installing native Claude Code in WSL; disabling synced plugins; disabling claude.ai
    MCP connectors (ENABLE_CLAUDEAI_MCP_SERVERS=false); removing a user-level aws-mcp server;
    moving user-level AWS skills out of ~/.claude/skills; disabling auto-update.
  - Phase 0 evidence is left unchanged; this note is the correction record.
- Model note: Group 1 ran on Opus 5.5 by inheritance because the seed had no model pin.
- Work orders, escalation replies, and this record were drafted with help from a separate Claude
  planning session outside the repository. All decisions were reviewed and made by the human architect.

## Manual changes
<None / list any file you edited by hand>

## Remaining risk
- Test marker (.claude/.last-test-run) can be faked by an agent with Bash or Write.
- .claude/settings.local.json could widen permissions locally.
- Bash can bypass path-based ownership; relies on the guard hook and review.
- Decision F: execution agents cannot perform AWS writes until a later amendment.
- CLAUDE.md is 179 lines (above the ~150 target); candidate for a later trim.
- Guard false positives (quoted text, grep for guarded phrases, some awk/jq, relative writes after cd).
- Terraform MCP server: unpinned transitive dependencies on first launch.
- aws-api-mcp-server is deprecated upstream; revisit in Phase 12.
- Open for Phase 2: REQUIRE_MUTATION_CONSENT interaction with read-only mode is undocumented;
  dependency-updater's write fence must be updated once the version-ledger file is named.

## Accepted commit
See commit.txt.
