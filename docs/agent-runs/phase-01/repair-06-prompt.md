# Phase 01 — repair-06: pre-Phase-2 constitutional amendment (version compatibility, tests project, ledger path)

Use the factory-engineer agent. Run this after repair-05d is ratified and before the closure review, so the closure review covers it too. Keep it small. It changes the constitution only; build-engineer still writes build.sbt in Phase 2.

## Why
- The spec says "Scala 3 everywhere", but the target runtime is Amazon EMR 7.14.0, whose Spark 3.5.8 is built for Scala 2.12.18. Spark jobs must match the runtime's Scala binary version. The instructor approved Scala 3 for the project with the Spark jobs on Scala 2.12/2.13 and core cross-compiled, and asked that the version-compatibility rules be stated in the prompts. This is an instructor-approved deviation.
- CLAUDE.md lists eight sbt projects, and none of them compiles tests/**. test-engineer's cross-module tests need an sbt project.
- R2 leaves the version-ledger path to the Phase 2 report, which forces a second amendment after Phase 2 to set dependency-updater's fence. Fixing the path now avoids that.

## Changes

### 1. Version-compatibility rule (CLAUDE.md, plus every agent file that says "Scala 3 everywhere")
Add a "Version compatibility" section to CLAUDE.md:
- Target runtime: Amazon EMR 7.14.0, with Spark 3.5.8-amzn-0, Scala 2.12.18, Hadoop 3.4.2-amzn-2 and Java 17. The human confirms these against the EMR Release Guide before Phase 2. Changing the EMR release is a constitutional change.
- Scala 3 (one pinned LTS version) for every sbt project except sparkAnalytics.
- sparkAnalytics uses Scala 2.12.18, to match EMR's Spark binary. Spark artifacts are `_2.12` and `Provided`.
- core is cross-built for Scala 3 and 2.12, because sparkAnalytics depends on it. core source uses only the subset that both compilers accept: no enums, givens, `using` clauses, extension methods, top-level definitions, union or intersection types, opaque types, or braceless syntax. Use sealed traits, case classes and companion objects.
- hadoop uses Hadoop's Java MapReduce API from Scala 3. Hadoop artifacts match EMR's 3.4.2 and are `Provided`.
- Every library that core uses (JSON, tests) must publish artifacts for both Scala 3 and 2.12.
- Mixing Scala 2.13 and 2.12 artifacts in one project, or using `CrossVersion.for3Use2_13` for Spark, is forbidden.
- Record the instructor approval as an approved deviation. Source: the course Q&A thread "Scala Versions and Spark jobs" (2026-10-22). The instructor confirmed Scala 3 for the project, Spark jobs on 2.12, and core compiling for both versions, and added that "one of the rules should be the compatibility between versions in your prompts". The human keeps a screenshot of the thread with the phase-01 evidence.

In build-engineer.md, change "Scala 3 everywhere" to point at this rule. In spark-engineer.md and domain-engineer.md, add one line each pointing at it (Scala 2.12 for spark, the common subset for core).

### 2. Tests project
Add a ninth row to the CLAUDE.md module table: sbt project `integrationTests`, directory `tests`, owner test-engineer. It may depend on every module, and no module may depend on it. Update docs/agents.md where the project count or the tests/** row needs it. `sbt check` must compile and run it.

### 3. Version-ledger path (R2)
Fix the ledger path as `project/Dependencies.scala`. Add exactly that file to dependency-updater's fence in guard-dangerous.sh (version values only, per R2), and update the R2 text and the docs/agents.md note that says dependency-updater's fence is empty.

## Validation
- validate-agent-files.sh reports 18 agents.
- The full hook suite has 0 FAIL. Add one case that dependency-updater may edit project/Dependencies.scala, and one that it may not edit build.sbt.
- Parse every JSON file; run bash -n and shellcheck on every changed hook.

## Report
Standard report contract and the full diff. Save it as docs/agent-runs/phase-01/agent-report-repair-06.md. Stop for human ratification.
