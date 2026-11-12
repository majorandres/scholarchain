# Phase 02 — build and repository skeleton

Work order: the course specification's Phase 2 text (upstream 0x1DOCD00D/ScholarChain at a139f4a, section "Phase 2: create the build and repository skeleton"), quoted verbatim below, followed by the ScholarChain decisions. Where the decisions refine the spec text, the decisions take precedence. CLAUDE.md "Version compatibility" (phase-01 repair-06) replaces the spec's "Scala 3 everywhere", as an instructor-approved deviation.

```text
Use the build-engineer agent to create the ScholarChain sbt multi-project build and repository skeleton from scratch.

Required projects:
- core
- hadoop
- entityResolution
- sparkAnalytics
- storage
- rag
- services

Required principles:
- Scala 3 everywhere.
- Use Hadoop and Spark Java or DataFrame APIs where that avoids unsupported Scala binary assumptions.
- Pin every dependency and plugin version in a single version ledger.
- No floating or latest versions.
- Select one JSON library for the entire Scala codebase. Prefer uPickle unless a documented compatibility problem requires another choice.
- Select ScalaTest or MUnit and use it consistently.
- Keep Hadoop and Spark dependencies Provided when the runtime supplies them.
- Keep test-only libraries in Test scope.
- Keep logging implementation in Runtime scope.
- Use scalafmt with the Scala 3 dialect.
- Create a markTestRun task that updates .claude/.last-test-run only after tests pass.
- Define aliases: fmt, check, packageJobs, and dockerLocal.
- check must run format checking, compilation, tests, contract tests that do not need AWS, and markTestRun.
- Container images must use a pinned Java runtime, a non-root user, and percentage-based memory limits.
- Build behavior may depend only on explicitly documented environment variables.
- No secrets, cloud endpoints, or deployment procedures in the build definition.

Create:
- build.sbt
- project/build.properties
- project/plugins.sbt
- .scalafmt.conf
- .gitignore
- local compose file for emulators or test dependencies only when justified
- empty module source roots
- empty required top-level directories from the approved ownership map

Verify on a clean repository state with sbt Test/compile and then sbt check once the marker test exists.
Report the complete version ledger, module dependency graph, environment input surface, packaging choices, and any compatibility risk involving Scala 3, Hadoop, or Spark.
```

## ScholarChain decisions

- **A. Projects.** Nine sbt projects, exactly as in the CLAUDE.md module table: core, hadoop, entityResolutionKeys, entityResolution, sparkAnalytics, storage, rag, services, integrationTests. This adds entityResolutionKeys and integrationTests to the spec's list (phase-01 decisions 1 and X-06-2). Encode every allowed edge and no others. integrationTests depends on every module except sparkAnalytics. Prove that the graph is acyclic and matches the table.
- **B. Versions.** Follow CLAUDE.md "Version compatibility": Scala 3 LTS everywhere except sparkAnalytics (Scala 2.12.18); core cross-built for 3 and 2.12; Spark 3.5.8 `_2.12` and Hadoop 3.4.2 artifacts `Provided`; Java 17. If an upstream artifact for an EMR `-amzn` version is not on Maven Central, use the matching Apache release and record it.
- **C. Version ledger.** Every dependency version and both Scala versions live in `project/Dependencies.scala`. Plugin versions also go there if sbt allows it. Plugins are resolved in the meta-build, so if plugins.sbt cannot read the ledger, keep the plugin versions in plugins.sbt and record why. The only other allowed version strings are `sbt.version` in project/build.properties (sbt requires it there) and the container base-image digest. List every exception in the report.
- **O. sbt version.** The WSL launcher is sbt 2.0.12, but the launcher does not decide the build's version. Pin `sbt.version` to the latest stable sbt 1.x release, unless you verify that every plugin you need (scalafmt, assembly, and the image plugin if one is used) publishes for sbt 2 and that cross-building to Scala 2.12 works. Report the choice and its evidence.
- **P. Toolchain observed in WSL (2026-11-11).** OpenJDK 17.0.20.1, the sbt launcher 2.0.12, and Docker through Docker Desktop interop. No standalone scalafmt CLI or coursier is installed, so the format-scala.sh hook skips formatting on write, and `sbt fmt` (the sbt-scalafmt plugin) is the formatter. If `dockerLocal` cannot reach Docker, report it as BLOCKED-ON human (start Docker Desktop) rather than failing the phase.
- **D. JSON.** uPickle, one version, published for both Scala 3 and 2.12. If no current uPickle release supports 2.12, stop and report it under ESCALATIONS instead of choosing another library.
- **E. Tests.** MUnit everywhere, published for both Scala 3 and 2.12. Test scope only.
- **F. Scopes.** Hadoop and Spark `Provided`. Test libraries in `Test`. Logging: slf4j API in compile scope and a Logback backend in `Runtime` scope only.
- **G. Formatting.** One .scalafmt.conf. Scala 3 dialect by default, with file overrides for modules/spark and modules/core so that formatting never produces syntax that Scala 2.12 cannot parse. Disable Scala 3 rewrite rules for those two.
- **H. Aliases.** `fmt`, `check`, `packageJobs` and `dockerLocal`. `check` runs format check, compile for every project and Scala version, tests, the AWS-free contract tests, then `markTestRun`.
- **I. markTestRun.** Updates `.claude/.last-test-run` only after the tests in the same `check` run passed. Show a failing-test run that leaves the marker unchanged.
- **J. Packaging.** `packageJobs` builds assembly jars for hadoop and sparkAnalytics that exclude `Provided` dependencies. `dockerLocal` builds service images on a base pinned by digest, with Java 17, a non-root user and `-XX:MaxRAMPercentage`. No registry push.
- **K. No LLM, AWS SDK or store client dependencies yet.** Later phases add the entries they need through build-engineer. The LLM provider switch (Bedrock, or the instructor-approved Anthropic API and Voyage AI fallback) is a configuration contract for Phase 3, not a build concern.
- **L. Skeleton.** Empty source roots for every project, plus the top-level directories from the ownership map that later phases need: datasets, prompts, infra/terraform, scripts, experiments, load-tests, reports, docs, tests (contracts, integration, end-to-end, adversarial). Use a `.gitkeep` only where Git needs it. No application logic. No compose file in this phase.
- **M. .gitignore.** It covers sbt and IDE output, `.bsp`, `target/`, metals and bloop, `.claude/settings.local.json`, `.claude/.last-test-run`, Terraform state and `.terraform/`, `.env*`, datasets/raw and other downloaded data, and large experiment outputs.
- **N. Environment surface.** List every environment variable the build reads. Expected: none, or only documented, non-secret ones.

## Validation and report
- Run `sbt Test/compile`, then `sbt check`, and show both outputs. Report only commands you observed.
- Report the complete version ledger, the module dependency graph, the environment input surface, the packaging choices and every Scala 3, Scala 2.12, Hadoop or Spark compatibility risk.
- Use the standard report contract. Save the report as docs/agent-runs/phase-02/agent-report.md. Stop for code review (code-reviewer must return APPROVE) and human ratification.

## Human gate checklist (for human-gate.md)
- No application logic present.
- `sbt Test/compile` succeeds.
- `sbt check` succeeds, observed by the human from a clean clone with `sbt clean check`.
- The module graph has no cycles and matches the CLAUDE.md table.
- All versions are in project/Dependencies.scala.
- code-reviewer: APPROVE.
