# Phase 02 — Human gate

- Phase: 02 — project skeleton, build, and quality gates
- Reviewer: Andres Popoca
- Date: 2026-11-10 to 2026-11-11
- Claude Code: 2.1.316 (native Linux install in WSL2 Ubuntu 22.04; auto-update disabled)
- Agents: build-engineer (pinned to Sonnet 5.5), code-reviewer (pinned to Opus 5.5), orchestrator on Opus 5.5
- Work order: prompt.md (spec Phase 2 text verbatim, plus ScholarChain decisions A–P), then decisions.md (P2-1 to P2-16)

## What was reviewed
- agent-report.md (first run), agent-report-repair-01.md and agent-report-repair-02.md, each with its full diff.
- review-report.md (REQUEST_CHANGES, findings 1–15), review-report-2.md (APPROVE; new minors N1–N4) and review-report-3.md (APPROVE; N1–N4 and P2-11 CLOSED; minors M1–M4).
- The final files: build.sbt, project/Dependencies.scala, project/plugins.sbt, project/build.properties, project/docker/Dockerfile, .scalafmt.conf and .gitignore.
- No constitutional file changed in this phase. `git diff HEAD -- .claude CLAUDE.md docs/agents.md` is empty.

## Spec gate
| Gate item | Result | Evidence |
|---|---|---|
| No application logic is present | PASS | Only build files and docs/agent-runs/phase-02 are new. No source under modules/** |
| `sbt Test/compile` succeeds | PASS | Part of `sbt check`; the human ran it on a clean copy (P2-12, P2-15) |
| `sbt check` has a stable definition | PASS | One alias: format checks, Test/compile, test, contract tests, then markTestRun, which depends on the format checks (P2-2). No `+` or `++` (P2-1). A failing test leaves the marker unchanged (P2-12, P2-15) |
| The module graph has no cycles | PASS | `show X/projectDependencies` for all nine projects matches CLAUDE.md (agent-report-repair-01.md); sparkAnalytics realises its core edge by source inclusion (P2-1) |
| Dependency versions appear in one ledger | PASS, with exceptions | project/Dependencies.scala. Four values that must live elsewhere are accepted exceptions (P2-3) |
| Code review returns APPROVE | PASS | review-report-3.md |

## Repair rounds
- repair-01: P2-1 restructure (core is Scala 3 only; sparkAnalytics compiles core's sources and tests at 2.12.18 with `%%` dependencies), P2-2, and findings 6–14. Re-review: APPROVE (review-report-2.md), with new minors N1–N4.
- repair-02: N1–N4 fixed, com.typesafe:config 1.4.10 added for Phase 3 (P2-11), and the Docker evidence (P2-5). Re-review: APPROVE (review-report-3.md), with minors M1–M4, accepted in P2-13.

## Independent verification by the human
- P2-12 (after repair-01): clean-copy `sbt clean check`. With throwaway sample sources, core's test ran under Scala 3 and under 2.12, a local Spark test passed on Java 17, Spark's classpath had no `_3` jars, and a failing test left the marker unchanged.
- P2-14 and P2-15 (after repair-02): Typesafe Config 1.4.10 is the latest release on Maven Central. `git check-ignore` confirms N2. Clean-copy `sbt clean check` passed. The N4 guard fires on a core Java file, and the marker stayed unchanged. The image user is 10001:10001.

## Decision
ACCEPTED after repair-02

Ratification statement: I ratify the Phase 2 build as committed with this record. The spec gate passes. The deviations below and the remaining risks are accepted.

## Deviations from the spec text
- No empty module source roots (P2-4). Each owning agent creates its own roots in its first phase.
- Versions outside the ledger (P2-3): sbt.version, the plugin versions, the scalafmt version and the base-image digest. build-engineer maintains them, only with human approval, until the deferred R2 amendment.
- Core is not sbt-cross-built. sparkAnalytics compiles core's sources at 2.12 instead (P2-1). CLAUDE.md's "cross-built" wording is deferred to the next constitutional batch (P2-10).

## Process notes
- The first run was unattended overnight (2026-11-10 to 11), in acceptEdits mode, with Bash allow rules in .claude/settings.local.json (P2-8). The guard and the deny rules stayed in force. The PC restarted after the run; nothing was lost.
- Subagents cannot write under docs/agent-runs/**. The orchestrator saved each agent's returned report verbatim.
- build-engineer cannot create files under modules/core, so the N4 failure path was exercised by the human on a throwaway copy (P2-15).
- The diffs in the agent reports were reconstructed from Edit calls, because the files were untracked. The committed diff is the authoritative one.
- MCP: the github server's token was not set in the launching shell, and aws-api is deprecated upstream (P2-16). Agents use no MCP server.
- Work orders, decisions and this record were drafted with the separate planning session described in the Phase 1 gate. In this phase, at the human's direction, that session wrote decisions.md, repair-01-prompt.md, repair-02-prompt.md and this file, and ran the independent checks in P2-12 and P2-15 on throwaway copies outside the repository. It wrote no build file, no agent-owned path and no constitutional file.

## Manual changes
- docs/agent-runs/phase-02/** is human-owned. The agent and review reports were saved verbatim by the orchestrator.
- .claude/settings.local.json (human-local, not committed): Bash allow rules for the unattended run (P2-8).
- Docker Desktop's WSL integration was enabled for Ubuntu by the human, which is needed for `sbt dockerLocal`.

## Remaining risk
- `sbt check` still passes vacuously, because no tests exist yet (accepted under P2-2 until Phase 3).
- Deferred to build-engineer's next work order: M2 (.gitignore comment), M3 (env-var wording) and M4 (build.sbt comment). M1 is handled by a naming rule.
- The services image has no runnable main class until Phase 10 (P2-5).
- The docker image ID is Docker Desktop's containerd index digest, so it is not comparable with a classic image ID.
- Deferred constitutional batch: the R2 route for P2-3, the P2-10 wording, and the Phase 12 decision F amendment.

## Accepted commit
See commit.txt.

**Accepted commit (as recorded in commit.txt):** 06dbb2c87eee785704a0cd683deb251a5e80c355
