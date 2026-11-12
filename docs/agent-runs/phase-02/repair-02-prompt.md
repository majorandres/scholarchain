# Phase 02 — repair-02 work order (re-review findings N1 to N4, Docker evidence, config dependency)

Use the build-engineer agent. Read these files first:
- docs/agent-runs/phase-02/review-report-2.md (findings N1 to N4)
- docs/agent-runs/phase-02/decisions.md (P2-5, P2-9 to P2-11)

Stay inside your role's shell allowance: sbt, git, and docker for local image builds only. To list jar contents, use sbt; no other shell commands.

## Required changes
1. **N1:** the scala212 scalafmt dialect override must also match project/Dependencies.scala, or any `project/*.scala` file.
2. **N2:** anchor the `logs/` ignore rule to the directories that produce logs, such as `/logs/` and `target/`, so that nothing under docs/agent-runs/** is ignored.
3. **N3:** complete the environment-variable list in the build.sbt header. Include the COURSIER_* variables, JAVA_TOOL_OPTIONS and the Docker TLS variables (DOCKER_TLS_VERIFY, DOCKER_CERT_PATH), next to the ones already listed.
4. **N4:** sparkAnalytics also includes core's Java source directories, or the build fails clearly if core has Java sources. Choose one and say which.
5. **P2-11:** add `com.typesafe:config` at the latest stable version on Maven Central, pinned in project/Dependencies.scala. Add it to core, and to sparkAnalytics' copy of core's dependencies.
6. **P2-5:** Docker is now reachable from WSL (the human enabled Docker Desktop's WSL integration). Run `sbt dockerLocal`. Then run `docker image inspect` on the result and show the image ID and `.Config.User`, which must be 10001:10001.

## Validation (show the output of each, observed after the last change)
- `sbt clean check`.
- `sbt packageJobs`.
- `sbt dockerLocal`, then `docker image inspect` as above.

## Report
Use the standard report contract and the full diff. Save the report as docs/agent-runs/phase-02/agent-report-repair-02.md. Stop for re-review.

---

## Follow-up in the same session: re-review by code-reviewer
Use the code-reviewer agent, read-only. Check only N1 to N4 and the P2-11 dependency against review-report-2.md and decisions.md. Give CLOSED or OPEN for each, then APPROVE or REQUEST_CHANGES. The orchestrator saves the verdict verbatim as docs/agent-runs/phase-02/review-report-3.md.
