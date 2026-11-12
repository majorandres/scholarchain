STATUS: BLOCKED-ON
OWNER: build-engineer
WORK ORDER: Phase 02, build and repository skeleton (/home/majorandres/scholarchain/docs/agent-runs/phase-02/prompt.md, decisions A to P)

Summary: the sbt build is complete and `sbt Test/compile` and `sbt check` pass. Two items are blocked and are not build defects.
- `dockerLocal` could not run because Docker is unreachable. A human must start Docker Desktop.
- The skeleton directories and `.gitkeep` files owned by other agents were refused by the guard hook.

FILES CREATED (all under /home/majorandres/scholarchain/):
- build.sbt
- .scalafmt.conf
- .gitignore
- project/build.properties
- project/plugins.sbt
- project/Dependencies.scala
- project/docker/Dockerfile (the local services image definition, in build-engineer's `project/**` fence)

`sbt fmt` reformatted build.sbt and project/Dependencies.scala (scalafmt only). No compose file was created (decision L).

FILES MODIFIED: none.

COMMANDS RUN (observed):
- `java -version`, `sbt --version`, `docker --version`.
- Scratch sbt probes in /tmp/claude-1001/.../scratchpad/probe. These were used for version resolution and a registry digest lookup.
- A scratch failing-test build in /tmp/claude-1001/.../scratchpad/failing.
- `sbt Test/compile` -> `[success]` (first run downloaded dependencies).
- `sbt fmt` -> `scalafmt: Reformatted 1 Scala sources` twice, then `[success]`.
- `sbt check` three times; the last run was after the final change -> `[success]`.
- `sbt packageJobs` -> `[success]`.
- `sbt dockerLocal` -> failed (Docker unreachable).
- `sbt show X/projectDependencies` for all nine projects.

TEST RESULTS:
- `sbt Test/compile`: success.
- `sbt check` ended with these lines:
  - `scalafmt: Checking 1 Scala sources` / `Checking 2 Scala sources`
  - `Setting Scala version to 2.12.18 on 2 projects` (core, sparkAnalytics)
  - `Setting Scala version to 3.3.9 on 8 projects`
  - `Passed: Total 0, Failed 0 ... No tests to run for <project> / Test / testOnly` for all nine
  - `Test marker updated after 9 passing test tasks` / `[success]`
- No test sources exist yet, so every suite count is 0. This is a vacuous pass. The mechanics are exercised, but no real test has run.
- Decision I, failing run leaves the marker unchanged. This was done in a scratch build, because writing a test under modules/** or tests/** is outside my fence.
  - The scratch build holds a copy of the `markTestRun` task, identical except for the marker path, a `FailSuite`, and a pre-existing scratch marker.
  - `sbt show markTestRun` printed `MARKER exists mtime=1794379233330 content=PRE-EXISTING SCRATCH MARKER`.
  - The suite failed: `==> X FailSuite.fails on purpose`, `Failed: Total 1, Failed 1`, `(t / Test / test) sbt.TestsFailedException`.
  - A second `sbt show` printed the identical mtime and content, so the marker was unchanged.
  - Limit: this proves the copied logic, not a failing test in the real tree. The real marker was written only by `sbt check`.

VALIDATION RESULTS:
- Module graph proven by `show X/projectDependencies`. The edges match the CLAUDE.md table exactly.
- Acyclic. sbt loaded without a cycle error. Topological order: core; then entityResolutionKeys, storage, sparkAnalytics; then hadoop, entityResolution, rag; then services; then integrationTests.
- Jar contents:
  - `hadoop/assembly/fullClasspath` listed only project classes, scala3-library, scala-library 2.13.18, and uPickle and its dependencies. No Hadoop jars appear.
  - The sparkAnalytics jar was built with the same assembly settings. I did not list its classpath separately.
- Contract tests: `contractTests` ran (`+testOnly *ContractSuite -- --exclude-tags=Aws`). No suites exist yet.
- The Dockerfile was not built, so it is unverified.

ASSUMPTIONS:
- Aliases are used for the user-facing commands. Tasks behind them are `dockerBuildLocal` and `markTestRun`. The alias `dockerLocal` maps to `dockerBuildLocal`.
- Contract suites must be named `*ContractSuite`. AWS-needing tests must carry `munit.Tag("Aws")`. The `Test` configuration excludes that tag by default.
- slf4j-api (compile scope) is added to storage, entityResolution, rag and services. It is Provided for hadoop and sparkAnalytics. core and entityResolutionKeys get no logging. Logback is Runtime scope in services and integrationTests only. Later modules route needs to build-engineer.
- Hadoop and Spark logging implementations are left to the EMR runtime.

RISKS (Scala 3 / 2.12 / Hadoop / Spark compatibility):
1. **core cross-build and sparkAnalytics (the largest risk).**
   - sbt project dependencies use the dependency's own `scalaVersion`.
   - By default sbt rewrote the `sparkAnalytics -> core` edge into a nonexistent external module, `scholarchain-core_2.12`.
   - I set `crossVersion := CrossVersion.disabled` on core so the edge resolves to the project. Nothing is published, so there is no artifact-name collision.
   - Consequence: under the default Scala 3 session, `sparkAnalytics` (2.12) would compile against core's Scala 3 classes. A guard in `sparkAnalytics / Compile / compile` fails loudly when sparkAnalytics has sources and core is on another binary version.
   - Once spark sources exist, plain `sbt Test/compile` and plain `sbt test` will fail with that message. Spark work must run under `++2.12.18` or `+`. `check` and `packageJobs` already do this.
   - A tenth helper project or sbt-projectmatrix would fix this properly, but that is a constitutional change (nine projects). This needs a decision from factory-engineer and the human. Do not rely on the default session for Spark.
2. Hadoop and Spark artifacts are the Apache 3.4.2 and 3.5.8 releases. The EMR `-amzn` builds are not on Maven Central, so version drift is possible.
3. Spark tests on Java 17 need `--add-opens` flags. I set a forked test JVM for sparkAnalytics with a standard list. This is unverified until tests exist.
4. `integrationTests` gets Hadoop jars in `Test` scope (the `hadoop` module's are Provided and not transitive). It does not depend on sparkAnalytics.
5. Hadoop shaded client artifacts: `hadoop-client-api` and `hadoop-client-runtime` are used. A job needing `hadoop-common` classes outside those may need an added entry.
6. The core code subset restriction (no enums, givens, and so on) is not enforced by the build. The `scala212` scalafmt dialect for core, spark and project/*.scala only catches parse errors at format time. core is compiled by 2.12 in `+Test/compile`, which is the real guard.
7. `-target:jvm-1.8` is set for 2.12 code (class version 52). It runs on Java 17.
8. Plugin versions (scalafmt, assembly) cannot sit in the ledger. dependency-updater's fence is only `project/Dependencies.scala`, so plugin bumps need another route.
9. `.gitignore` ignores `*.jar`, `*.gz`, `*.parquet` and `*.zst` repo-wide. A legitimate checked-in file of those types would need an exception.
10. The Dockerfile base is pinned by digest from the Docker Hub registry API (sbt scratch code, 2026-11-11). It was never pulled or checked with Docker. The tag shown (`17-alpine`) is informational and the exact Java patch version is not recorded.
11. `services` has no main class yet, so the image would not start until service-engineer adds one.

MANUAL ACTION REQUIRED:
- Start Docker Desktop, then run `sbt dockerLocal` and verify the image builds and runs as user 10001.
- The human confirms the Docker base digest.

BLOCKED-ON OWNER:
- human: Docker daemon unreachable. `docker build` failed with `failed to connect to the docker API at unix:///var/run/docker.sock` and a buildx `input/output error`. Start Docker Desktop (decision P).
- Guard-blocked skeleton paths (per decision L). Only the first write was attempted: `modules/core/src/main/scala/.gitkeep` got `W1 path-fence (build-engineer)`, "Return BLOCKED-ON domain-engineer". The remaining rows are the same fence class and are listed, not attempted, so the exact guard message for them is unobserved:
  - domain-engineer: modules/core/src/main/scala, modules/core/src/test/scala
  - hadoop-engineer: modules/hadoop/src/{main,test}/scala
  - entity-resolution-engineer: modules/entity-resolution/src/{main,test}/scala and modules/entity-resolution/keys/src/{main,test}/scala
  - spark-engineer: modules/spark/src/{main,test}/scala
  - storage-engineer: modules/storage/src/{main,test}/scala
  - rag-engineer: modules/rag/src/{main,test}/scala and prompts/
  - service-engineer: modules/services/src/{main,test}/scala
  - test-engineer: tests/contracts, tests/integration, tests/end-to-end, tests/adversarial (the integrationTests project already adds these four as Test source dirs)
  - dataset-engineer: datasets/
  - infra-engineer: infra/terraform/, scripts/
  - experiment-engineer: experiments/, load-tests/
  - documentation-engineer: reports/
  - docs/ already exists.
  The build works without these directories.

BLOCKED-ON EVIDENCE: the Docker error text above, and the guard message for `modules/core/src/main/scala/.gitkeep` (Write refused, class W1).

NEXT GATE: the human starts Docker and runs `sbt dockerLocal`. The orchestrator routes the skeleton directories to their owners. The human runs `sbt clean check` from a clean clone. code-reviewer must return APPROVE (including a ruling on risk 1 and the CrossVersion.disabled workaround). Then human ratification.

## Version ledger (project/Dependencies.scala, all exact pins)
All resolved from Maven Central or the sbt plugin repository and confirmed by sbt resolution.
- scala3 = 3.3.9 (latest 3.3.x LTS resolved)
- scala212 = 2.12.18
- upickle = 4.4.3 (published for `_3` and `_2.12`, both confirmed)
- munit = 1.3.6 (published for `_3` and `_2.12`, both confirmed)
- hadoop = 3.4.2 (hadoop-client-api, hadoop-client-runtime; Apache release, not EMR `-amzn-2`)
- spark = 3.5.8 (spark-sql_2.12; Apache release, not `-amzn-0`)
- slf4j = 2.0.20
- logback = 1.5.38

Exceptions to the single-ledger rule (all recorded in the Dependencies.scala header):
1. `sbt.version=1.13.1` in project/build.properties.
2. Plugin versions in project/plugins.sbt: sbt-scalafmt 2.6.2 and sbt-assembly 2.5.0. The meta-build cannot see Dependencies.scala.
3. The scalafmt version `3.11.5` in .scalafmt.conf, which scalafmt reads from that file. Resolved as `scalafmt-core_2.13:3.11.5`.
4. The container base-image digest `sha256:c92e905c7d997a28279c24a2eb347836db0e3ca36a61d5fbd2c9c360b2674a05` in project/docker/Dockerfile.
5. Not dependency versions: the project `version := "0.1.0-SNAPSHOT"` in build.sbt, and the `_2.12` artifact suffix in `spark-sql_2.12`, which is tied to scala212.

sbt version choice (decision O): I pinned the latest stable 1.x, which is 1.13.1.
- Evidence: a scratch resolution of `org.scala-sbt:sbt:1.+` resolved 1.13.1. `latest.release` picked 2.1.0-RC3, a release candidate.
- Both plugins publish for sbt 1 (`sbt-scalafmt_2.12_1.0:2.6.2`, `sbt-assembly_2.12_1.0:2.5.0`).
- I did not verify sbt 2 plugin availability, because sbt 2 is only at RC (not stable).
- sbt 1.13.1 loaded and ran the whole build.

## Module graph
This matches the CLAUDE.md table exactly, as shown by `show X/projectDependencies`. Scala version in parentheses.
- core (3.3.9 and 2.12.18): no dependencies
- entityResolutionKeys (3): core
- hadoop (3): core, entityResolutionKeys
- storage (3): core
- entityResolution (3): core, entityResolutionKeys, storage. "Ports only" is not enforceable in the build; code-reviewer checks it.
- sparkAnalytics (2.12.18): core
- rag (3): core, storage
- services (3): core, rag, storage
- integrationTests (3): core, hadoop, entityResolutionKeys, entityResolution, storage, rag, services. It does not depend on sparkAnalytics, and nothing depends on it.
- root `scholarchain` aggregates all nine and has `crossScalaVersions := Nil`.

Directories: modules/core, modules/hadoop, modules/entity-resolution/keys, modules/entity-resolution, modules/spark, modules/storage, modules/rag, modules/services, tests.

## Environment inputs (names only)
None. The build reads no environment variables. It uses the `docker` binary from PATH and the standard JVM and sbt launcher environment, which are not build inputs.

## Packaging
- **packageJobs** = `hadoop/assembly; ++2.12.18 sparkAnalytics/assembly`. The 2.12.18 value is taken from the ledger.
  - It uses sbt-assembly 2.5.0 and excludes Provided dependencies (Hadoop, Spark).
  - Merge strategy: `META-INF/services` concat, signature files discarded, `META-INF/versions` first, `module-info.class` discarded.
  - Output (built):
    - modules/hadoop/target/scala-3.3.9/scholarchain-hadoop-0.1.0-SNAPSHOT.jar
    - modules/spark/target/scala-2.12/scholarchain-spark-0.1.0-SNAPSHOT.jar
- **dockerLocal**
  - It assembles the services jar and copies it with project/docker/Dockerfile into target/docker/services.
  - It then runs the local `docker build`, tagged `scholarchain/services:local`. There is no registry push.
  - Base image: `amazoncorretto:17-alpine@sha256:c92e...a05` (Java 17, pinned by digest).
  - User `10001:10001` (non-root numeric).
  - Entrypoint flags: `-XX:MaxRAMPercentage=75.0 -XX:InitialRAMPercentage=25.0 -XX:+ExitOnOutOfMemoryError`.
  - The build failed at the Docker step (see BLOCKED-ON).
- **Aliases**
  - `fmt` = `scalafmtAll; scalafmtSbt`
  - `check` = `scalafmtCheckAll; scalafmtSbtCheck; +Test/compile; +test; contractTests; markTestRun`
  - `contractTests` = `+testOnly *ContractSuite -- --exclude-tags=Aws`
  - `packageJobs` and `dockerLocal` as above
- **markTestRun**
  - It depends on `Test/test` for all nine projects, then writes the marker.
  - It runs the tests a second time, for the default Scala version.
  - It is the only writer of `.claude/.last-test-run`. I never wrote or read it directly; the guard even refused a shell `ls` that named it.
- **Formatting**
  - Scala 3 dialect by default. The 2.12 dialect applies to modules/core, modules/spark and project/**/*.scala. Scala 3 rewrites are off.
  - Formatted by sbt-scalafmt.
  - The format-scala hook does not apply (no CLI installed).
- **.gitignore** covers sbt, IDE, bloop and metals output, `.bsp`, `target/`, `.claude/settings.local.json`, `.claude/.last-test-run`, Terraform state and `.terraform/`, `.env*`, datasets/raw and other downloaded data, and large experiment outputs.
