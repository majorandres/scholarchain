STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 02 re-review after repair-01 (docs/agent-runs/phase-02/repair-01-prompt.md, follow-up section). Review the Phase 2 diff after repair-01 against review-report.md findings 1 to 14 and decisions.md P2-1 to P2-8. Give CLOSED or OPEN per finding, look for new defects, then give a verdict.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: Reported, not observed. build-engineer reports that these all succeeded: `sbt clean Test/compile`, `sbt test`, `sbt check`, `sbt packageJobs`, the `show` inspections and `show X/projectDependencies` for all nine projects. It reports that `sbt dockerLocal` failed because the Docker daemon is unreachable. Every test count is 0, so every pass is vacuous (P2-2 accepts this until Phase 3). I could not run any command.
VALIDATION RESULTS: I read all seven Phase 2 files in full from disk, not the report's condensed diff: build.sbt, project/Dependencies.scala, project/plugins.sbt, project/build.properties, project/docker/Dockerfile, .scalafmt.conf and .gitignore. I also read sbt's own stream files that the runs left under target/. Of findings 1 to 14: 13 CLOSED, 1 accepted by decision (5), none OPEN. There are four new MINOR findings (N1 to N4) and no CRITICAL or MAJOR finding.
ASSUMPTIONS: My statements about sbt, scalafmt and gitignore behaviour come from their documented semantics, applied to the files. I did not observe them. Each finding says which.
RISKS: See "Residual risks" below.
MANUAL ACTION REQUIRED: The human makes Docker reachable from WSL, then has build-engineer rerun `sbt dockerLocal` and show the image ID and `Config.User` (P2-5). This review does not cover the image.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: The human gate for Phase 2. P2-5 Docker evidence is still required there. N1 to N4 are should-fix items that can be routed to build-engineer now or in Phase 3.

VERDICT: APPROVE

This approves the build definition. It does not cover the unbuilt service image (P2-5), which stays BLOCKED-ON human for the human gate.

## What I verified myself and what I took from the report

Verified from file contents:
- **Module graph** (build.sbt:42-166):
  - core has no edges.
  - entityResolutionKeys depends on core.
  - hadoop depends on core and entityResolutionKeys.
  - storage depends on core.
  - entityResolution depends on core, entityResolutionKeys and storage.
  - sparkAnalytics has no `dependsOn`. It includes core's sources instead.
  - rag depends on core and storage.
  - services depends on core, rag and storage.
  - integrationTests depends on everything except sparkAnalytics, and nothing depends on it.
  - The graph is acyclic and matches the CLAUDE.md table, with the sparkAnalytics edge realised as P2-1 decides.
- **core** is Scala 3 only (`scala3Only`). `crossVersion := CrossVersion.disabled` is gone.
- **sparkAnalytics** sets `scalaVersion := 2.12.18` and adds core's `src/main/scala`, `src/main/resources`, `src/test/scala` and `src/test/resources`. It declares `coreDependencies` (upickle, `%%`).
- The compile guard is gone. No alias contains `+` or `++` (build.sbt:263-271).
- `markTestRun` depends on `scalafmtCheckAll` for all nine projects, on `root/Compile/scalafmtSbtCheck`, and on `Test/test` for all nine projects (build.sbt:249-257).
- `sparkSql` uses `%%` (Dependencies.scala:51).
- The Dockerfile hard-codes the digest in `FROM`, with no `ARG` (Dockerfile:6).
- `withIncludeScala(false)` is set for sparkAnalytics (build.sbt:103).
- `-release 17` is set for 2.12 (build.sbt:19).
- `.scalafmt.conf` has a `glob:**/*.sbt` override (.scalafmt.conf:13-15).
- integrationTests adds Test resource directories (build.sbt:159-165).
- The build.sbt header documents the inherited environment variables (build.sbt:4-7).
- No version value changed. The ledger values match the report.
- **Ownership:** all five modified files are in build-engineer's paths. The Dependencies.scala change is structural (`%` with a hard-coded `_2.12` became `%%`). It is not a version-only change, which R2 permits for build-engineer.
- **No application logic:** a Glob for `*.scala`, `*.java`, `*.conf` and `.gitkeep` under modules/** and tests/** finds nothing. Only sbt `target/` output exists there.

Corroborated from sbt's own stream files, which are evidence the runs wrote, not runs I observed:
- **Spark test classpath** (`modules/spark/target/streams/test/dependencyClasspath/_global/streams/export`): every Scala artifact is `_2.12`. It includes `scala-library-2.12.18`, `scala-reflect-2.12.18`, `upickle_2.12-4.4.3`, `munit_2.12-1.3.6` and `spark-sql_2.12-3.5.8`. There is no `_3` artifact, no `scala3-library` and no `_2.13` artifact.
- **Hadoop runtime classpath and assembly log:** they contain `scala3-library_3-3.3.9.jar` and `scala-library-2.13.18.jar`, which confirms the report's disclosed hadoop-jar risk.
- **`target/streams/_global/markTestRun/.../out`:** "Test marker updated after 9 passing test tasks".
- **`target/streams/_global/dockerBuildLocal/.../out`:** "docker build failed with exit code 1. Is Docker running?" (build.sbt:231).

Taken from the report only:
- Every command outcome listed under TEST RESULTS.
- The spark jar listing: 497 entries, none under `scala/`, `org/apache/spark` or `org/apache/hadoop`.
- The `show ... unmanagedSourceDirectories` output.
- The `docker version` and `docker context ls` output.
- That scalac 2.12.18 accepts `-release 17`. Nobody has verified this: with no sources, scalac never ran, and the spark scalacOptions stream file is empty.

## Status of earlier findings

| # | Status | Basis |
|---|---|---|
| 1 | CLOSED | No guard is left and no alias uses `+`. `markTestRun` runs in the same single session as the rest of `check`, where sparkAnalytics compiles core's sources at 2.12 with no binary mismatch to trip (build.sbt:87-120, 268). This is verified by construction from the files. The pass with Spark sources present is not exercised yet. |
| 2 | CLOSED | (a) sparkAnalytics no longer sees core's Scala 3 classes, because it has no `dependsOn`. (b) Every Scala 3 project has `crossScalaVersions := Seq(3.3.9)`, so a non-forced `++2.12.18` switches only sparkAnalytics. A forced `++2.12.18!` is an explicit override and out of scope. (c) The spark classpath export shows only `_2.12` artifacts. |
| 3 | CLOSED | Plain `Test/compile` and `test` contain nothing that fails by design. The IDE-import part is unverified; see the residual risks. |
| 4 | CLOSED (per P2-2) | The format checks are now dependencies of markTestRun (build.sbt:250-251). `set Test/test := {}` and vacuous zero-suite runs are still possible. P2-2 accepts this until Phase 3. |
| 5 | ACCEPTED (P2-3) | No change was required. The four exceptions are listed in the Dependencies.scala header and the report. |
| 6 | CLOSED | All four failing inputs are fixed. `tests/**/*.parquet`, `datasets/samples/*.gz` and `docs/agent-runs/**/*.log` are no longer ignored, and `.env*` covers `.envrc`. The new `logs/` pattern partly undoes the evidence-log goal; see N2. |
| 7 | CLOSED | `FROM` uses the literal digest and no `ARG` is left (Dockerfile:6). Whether the digest is an index or a platform manifest is still unverified, because the image has never been built. |
| 8 | CLOSED | `%%` (Dependencies.scala:51). A Scala 3 project would try to resolve `spark-sql_3` and fail. |
| 9 | CLOSED | core now publishes only `_3`, and spark publishes `scholarchain-spark_2.12`, so the coordinates cannot collide. |
| 10 | CLOSED | Documented at build.sbt:4-7. The list is not exhaustive; see N3. |
| 11 | CLOSED in the file, unverified at runtime | P2-6 asked for `-release 17` "if 2.12.18 accepts it, otherwise record why not". It is set, and the risk is recorded. The first core or spark source will show whether scalac accepts it. |
| 12 | CLOSED (scope per P2-6) | P2-6 asked only for the spark exclusion, and it is done. The hadoop jar bundling scala3-library and scala-library 2.13.18 is confirmed from the assembly stream. It is a disclosed Phase 4 risk, not a finding here. |
| 13 | CLOSED | `glob:**/*.sbt` covers build.sbt and project/plugins.sbt. A related gap for `project/*.scala` remains; see N1. |
| 14 | CLOSED | `tests/{contracts,integration,end-to-end,adversarial}/resources` are on the Test resource path (build.sbt:159-165). Fixtures elsewhere under those directories, such as `tests/contracts/fixtures/`, are not on the classpath. Tests can still read them by file path, so this is a note only. |
| 15 | Recorded (P2-7) | Repair-01 used sbt, git and docker. Two uses are near the edge of "docker for local image builds only" and "sbt ... inspection tasks": `sbt eval { ZipFile ... }` runs arbitrary JVM code through sbt, and `docker version` and `docker context ls` are diagnostics. Both were read-only and disclosed. This is for the orchestrator to note, not a defect in the diff. |

## Correction to my earlier review

review-report.md, "What checks out" (Formatting), said that `project/**/*.scala` is covered by a scala212 override. That is wrong for `project/Dependencies.scala`; see N1.

FINDINGS (ranked, most severe first)

| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| N1 | MINOR | .scalafmt.conf:11, 22-24 | Formatting `project/Dependencies.scala`, which sits directly under `project/` | scalafmt fileOverride keys are Java PathMatcher globs. `**/project/**/*.scala` needs at least one directory between `project/` and the file: the regex is `.*/project/.*/[^/]*\.scala`. So `project/Dependencies.scala` falls back to `runner.dialect = scala3`, although the sbt 1.x meta-build compiles it with Scala 2.12. The comment at line 11 claims it is covered. The risk is low only because the Scala 3 rewrites are off (lines 6-7). The fix is to add `glob:**/project/*.scala`. | build-engineer | Glob semantics checked against the literal pattern and path. I did not observe which dialect sbt-scalafmt actually used. |
| N2 | MINOR | .gitignore:11-13 | Example 1: an evidence file at `docs/agent-runs/phase-03/logs/sbt-check.log`. Example 2: a fixture directory `tests/integration/resources/logs/` (for example, Hadoop job-log fixtures). | `logs/` has no interior slash, so it matches a directory named `logs` at any depth. Those files are then silently left out of a clean clone, which contradicts the comment at lines 11-12 that "evidence logs under docs/agent-runs stay tracked". This partly reintroduces the finding 6 failure mode. The fix is to anchor it (`/logs/`) or scope it. | build-engineer | gitignore pattern semantics applied to the paths above. |
| N3 | MINOR | build.sbt:4-7 | `COURSIER_REPOSITORIES=https://mirror.example sbt check`; `JAVA_TOOL_OPTIONS=-javaagent:... sbt check`; `DOCKER_TLS_VERIFY` or `DOCKER_CERT_PATH` with `DOCKER_HOST` set | The documented list says "these are the documented inputs", but it leaves out variables that change build behaviour. These are coursier's `COURSIER_*` variables (repositories and cache, which redirect dependency resolution: a supply-chain input), the JVM's `JAVA_TOOL_OPTIONS`, and the docker CLI's TLS and BuildKit variables. The forked spark test JVM (build.sbt:104) also inherits the environment. The fix is to list them or say the list is not exhaustive. | build-engineer | Comment text compared with standard tool behaviour. I did not observe it in this repository. |
| N4 | MINOR (note) | build.sbt:94-101 | domain-engineer adds `modules/core/src/main/java/X.java`, or `modules/core/src/main/scala-2/...` | sparkAnalytics includes only core's `src/main/scala` and `src/test/scala`. Java sources and version-specific directories in core are compiled by core but not by sparkAnalytics, which then fails to compile against them. That failure is loud, not silent, so this is a note. It is worth a comment so domain-engineer knows the constraint. | build-engineer | The settings list exactly four directories. sbt's default core directories also include `java`. |

## Residual risks (not findings; unverified, no failing input I could confirm)

- **IDE and BSP imports with a source root shared by two projects.** P2-1 requires IDE imports to work. I cannot verify how IntelliJ or Metals handle `modules/core/src/main/scala` belonging to both core and sparkAnalytics.
- **Concurrent `sbt fmt`.** `scalafmtAll` in core and in sparkAnalytics both cover the same `modules/core` files and may run in parallel. When a file needs reformatting, both may write it. I cannot verify whether sbt-scalafmt serialises these writes.
- **Resource collisions.** A file with the same relative path in `modules/core/src/main/resources` and `modules/spark/src/main/resources` collides in sparkAnalytics' resource copy and assembly. I expect a loud failure, but that is not observed.
- **`-release 17` under scalac 2.12.18** (finding 11) is still unverified.
- **The hadoop jar** bundles scala3-library 3.3.9 and scala-library 2.13.18. EMR's MapReduce classpath ordering is unverified (Phase 4).
- **Docker image** (P2-5): never built. The digest type, `USER 10001:10001` and the entry point are unexercised.
- **CLAUDE.md wording.** "Version compatibility" still says "`core` is cross-built for Scala 3 and 2.12". P2-1 realises that rule through source inclusion and rules that this is not constitutional. factory-engineer may align the wording in the next constitutional batch. This is not a defect in the diff.
- **No tests have run.** No marker-gating path has been exercised on the real tree with real tests (P2-7 defers this to Phase 3).

FINDINGS BY OWNER
build-engineer: N1, N2, N3, N4
factory-engineer: none (the CLAUDE.md wording alignment is optional, next constitutional batch)
human: P2-5 Docker evidence for the human gate
orchestrator: finding 15 process note (repair-01 use of `sbt eval` and docker diagnostics)

Verdict reasons: the one MAJOR finding from the first review (finding 1) is closed by the P2-1 restructure. Findings 2 to 4 and 6 to 14 are closed as decisions.md directs, and finding 5 is accepted under P2-3. The restructure introduced no CRITICAL or MAJOR defect. N1 to N4 are MINOR. The P2-5 Docker evidence is still owed to the human gate and is outside this verdict.
