# Phase 02 — repair-01 work order (code-review findings)

Use the build-engineer agent. Read these files first:
- docs/agent-runs/phase-02/review-report.md (findings 1 to 14)
- docs/agent-runs/phase-02/decisions.md (P2-1 to P2-7). The decisions take precedence over the findings' suggested fixes.
- docs/agent-runs/phase-02/agent-report.md

Stay inside your role's shell allowance: sbt, git and docker for local image builds only. No scratch builds outside the repository, and no other shell commands.

## Required changes
1. **P2-1:** restructure core and sparkAnalytics as decided.
   - Remove `crossVersion := CrossVersion.disabled`, core's cross-build, the sparkAnalytics compile guard, and every `+` or `++` in the aliases.
   - sparkAnalytics compiles core's main and test sources and resources at 2.12.18, and declares core's dependencies with `%%`.
2. **P2-2:** markTestRun also depends on scalafmtCheckAll and scalafmtSbtCheck.
3. **P2-6:** fix findings 6, 7, 8, 10, 11, 12, 13 and 14 as listed in decisions.md.
4. **P2-5:** Docker Desktop is now running. Run `sbt dockerLocal`, then use `docker` to show the image ID and its configured user.

## Validation (show the output of each, observed after the last change)
- `sbt clean Test/compile` and `sbt test`, both in a plain session with no `+` or `++`.
- To prove that core's sources are compiled under 2.12: `sbt "show sparkAnalytics/Compile/unmanagedSourceDirectories"` and `sbt "show sparkAnalytics/Compile/dependencyClasspath"`. The latter must contain no `_3` artifacts and no scala3-library.
- `sbt check`, then `sbt packageJobs`. List the jar contents to show that the spark jar has no scala-library and no Spark or Hadoop classes.
- `sbt dockerLocal`.
- `show X/projectDependencies` for all nine projects. The edges must match the CLAUDE.md table, with sparkAnalytics now realising its core edge through source inclusion.

## Report
Use the standard report contract and the full diff. Include a table with the columns: finding, fix, evidence. Save the report as docs/agent-runs/phase-02/agent-report-repair-01.md. Stop for re-review.

---

## Follow-up in the same session, after the report is saved: re-review by code-reviewer
Use the code-reviewer agent, read-only. Re-review the Phase 2 diff after repair-01 against review-report.md findings 1 to 14 and decisions.md. Give CLOSED or OPEN per finding, look for any new defect the restructure introduced, then give APPROVE or REQUEST_CHANGES. The orchestrator saves the verdict verbatim as docs/agent-runs/phase-02/review-report-2.md.
