STATUS: BLOCKED-ON
OWNER: build-engineer
WORK ORDER: Phase 02 repair-01 (docs/agent-runs/phase-02/repair-01-prompt.md): P2-1, P2-2, P2-5, P2-6 against review findings 1 to 14. Everything is done except `sbt dockerLocal`, which could not run because the Docker daemon is unreachable (see BLOCKED-ON).
FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/build.sbt
- /home/majorandres/scholarchain/project/Dependencies.scala (structure only: `sparkSql` now uses `%%`; no version value changed)
- /home/majorandres/scholarchain/project/docker/Dockerfile
- /home/majorandres/scholarchain/.gitignore
- /home/majorandres/scholarchain/.scalafmt.conf
COMMANDS RUN (all observed, in /home/majorandres/scholarchain):
- `sbt clean Test/compile`: failed at first load. `scalafmtSbtCheck` is not defined per project, so I changed it to `(root / Compile / scalafmtSbtCheck)`. Re-run: success.
- `sbt test`: success.
- `sbt "show sparkAnalytics/Compile/unmanagedSourceDirectories"` and `... Test/unmanagedSourceDirectories`: success.
- `sbt "show sparkAnalytics/Compile/dependencyClasspath"`: success.
- `sbt check`: success.
- `sbt packageJobs`: success.
- `sbt eval { ... ZipFile listing of the spark jar ... }`: success. This is sbt's own `eval` command, used instead of a shell `jar` or `unzip`.
- `sbt dockerLocal`: FAILED, Docker API unreachable.
- `docker context ls` and `docker version`: client only, no server section.
- `show X/projectDependencies` for all nine projects (one sbt invocation): success.
- `git status`, `git diff --no-index /dev/null build.sbt`: used to print the file.
I made no further source edits after `sbt check`, so the last `sbt check` pass is current for all source changes. The Dockerfile change is not exercised by any passing command (see RISKS).

TEST RESULTS: Every test count is 0 (no module sources exist yet), so all passes are vacuous. This was accepted in P2-2 until Phase 3.
- `sbt test`: `[success] Total time: 2 s`.
- `sbt check` output, abridged:
```
scalafmt: Checking 1 Scala sources / Checking 2 Scala sources   (scalafmtCheckAll, scalafmtSbtCheck)
[success] (Test/compile)
Passed: Total 0, Failed 0, Errors 0, Passed 0   (test, one line per project)
No tests to run for ... Test / testOnly   (contractTests, all 9 projects, including sparkAnalytics)
scalafmt: Checking 1 Scala sources / Checking 2 Scala sources   (markTestRun's own format dependencies)
Test marker updated after 9 passing test tasks
[success] Total time: 1 s, completed Nov 11, 2026, 9:29:29 AM
```
VALIDATION RESULTS:
1. `sbt clean Test/compile`, with no `+` or `++`: `[success] Total time: 6 s`.
2. `show sparkAnalytics/Compile/unmanagedSourceDirectories`:
```
modules/spark/src/main/scala, scala-2.12, scala-2, java
modules/core/src/main/scala
```
   Test side:
```
modules/spark/src/test/{scala,scala-2.12,scala-2,java}
modules/core/src/test/scala
```
3. `show sparkAnalytics/Compile/dependencyClasspath`: 153 entries. I filtered the jar names for `_3`, `scala3`, `scala-library`, `upickle`, `spark-sql`. The result was `scala-library-2.12.18.jar`, `upickle_2.12-4.4.3.jar`, `upickle-implicits_2.12-4.4.3.jar`, `upickle-core_2.12-4.4.3.jar`, `ujson_2.12-4.4.3.jar`, `geny_2.12-1.1.1.jar`, `spark-sql_2.12-3.5.8.jar` and `spark-sql-api_2.12-3.5.8.jar`. No `_3` artifacts and no scala3-library appear. The `scala-library-2.12.18.jar` on the compile classpath is expected. The assembly excludes it (see item 5).
4. `sbt check`: passed, output above.
5. `sbt packageJobs`:
```
Built: modules/hadoop/target/scala-3.3.9/scholarchain-hadoop-0.1.0-SNAPSHOT.jar
Built: modules/spark/target/scala-2.12/scholarchain-spark-0.1.0-SNAPSHOT.jar
```
   Spark jar listing (via sbt `eval`): 497 entries. `scala/` entries: 0. `org/apache/spark` or `org/apache/hadoop` entries: 0. `upickle/` entries: 320. The other entries are META-INF/MANIFEST.MF, `geny/`, `ujson/` and similar.
6. `sbt dockerLocal`: the services assembly built, then:
```
docker build --tag scholarchain/services:local /home/majorandres/scholarchain/target/docker/services
ERROR: failed to connect to the docker API at unix:///var/run/docker.sock; check if the path is correct and if the daemon is running: dial unix /var/run/docker.sock: connect: no such file or directory
[error] (dockerBuildLocal) docker build failed with exit code 1. Is Docker running?
```
   `docker version` shows client 29.9.2 only. No image ID or user could be shown. I did not work around this.
7. `show X/projectDependencies`, all nine (after the changes):

| Project | Edges observed | CLAUDE.md table |
|---|---|---|
| core | none | match |
| entityResolutionKeys | core | match |
| hadoop | core, entityResolutionKeys | match |
| entityResolution | core, entityResolutionKeys, storage | match |
| sparkAnalytics | none (core edge realised by source inclusion) | match, per P2-1 |
| storage | core | match |
| rag | core, storage | match |
| services | core, rag, storage | match |
| integrationTests | core, hadoop, entityResolutionKeys, entityResolution, storage, rag, services | match (no sparkAnalytics) |

ASSUMPTIONS:
- Scala 2.12.18 accepts `-release 17`. I could not verify this, because no Scala source exists and scalac is never invoked. It is unverified (see RISKS).
- The resource directories under `tests/<dir>/resources` are the convention for fixtures beside the tests. They are added to the Test classpath. `tests/src/test/resources` still works.
- `.gitignore`: the `*.log`, `*.parquet`, `*.gz`, `*.zst` and `*.jar` patterns repo-wide were replaced by directory-scoped ones (finding 6).

RISKS:
- `-release 17` for 2.12.18 is unverified. If scalac rejects it in Phase 6, revert to `-target:jvm-1.8`, or use `-target:17` (valid from 2.12.15 on). The first Scala source in core or spark will show it.
- The Dockerfile now has the digest hard-coded in `FROM`. It is unexercised, because no image has been built. It is unverified whether the digest is an index or a platform manifest.
- The spark assembly excludes scala-library (`withIncludeScala(false)`). Upickle and geny are bundled, which is intended.
- The hadoop jar still bundles scala3-library and scala-library 2.13 (finding 12, hadoop part). The work order asked only for the spark exclusion, so I did not change it. EMR classpath ordering for MapReduce is unverified. Revisit in Phase 4.
- core's sources are now formatted and checked in both core and sparkAnalytics. If core uses a syntax that 2.12 rejects, `Test/compile` fails in sparkAnalytics, not in core. That is the intended guard for the 2.12 subset.
- A project with a cross-version `core` classes mix can no longer occur, because there is no `dependsOn(core)` in sparkAnalytics.
- All tests are 0, so no marker-gating path has been exercised on the real tree (P2-7 defers this to Phase 3).
MANUAL ACTION REQUIRED: The human must make the Docker daemon reachable from this WSL session (enable Docker Desktop WSL integration for this distro, or start the daemon). Then rerun `sbt dockerLocal` and `docker images scholarchain/services:local --format '{{.ID}}'`, plus `docker image inspect scholarchain/services:local --format '{{.Config.User}}'`. The expected user is 10001:10001. I did not run these.
BLOCKED-ON OWNER: human
BLOCKED-ON EVIDENCE: `sbt dockerLocal` fails with `failed to connect to the docker API at unix:///var/run/docker.sock ... no such file or directory`. `docker context ls` shows only `default` with endpoint `unix:///var/run/docker.sock`. `docker version` shows no Server section.
NEXT GATE: Re-review (code-reviewer). The P2-5 image ID and user evidence needs the human to restore Docker first.

## Finding / fix / evidence table

| Finding | Fix | Evidence |
|---|---|---|
| 1 (check fails once Spark main sources exist), 2 (wrong-binary compile, guard gaps), 3 (plain Test/compile and test break), 9 (core publishes both binaries) | P2-1. `core` is Scala 3 only (`scala3Only`, no `crossScalaVersions`, no `crossVersion := CrossVersion.disabled`). `sparkAnalytics` has no `dependsOn(core)`. It adds `modules/core/src/{main,test}/{scala,resources}` as extra source and resource directories, and declares `coreDependencies` (upickle, `%%`) itself. The compile guard and every `+` and `++` in the aliases are removed. | Plain `sbt clean Test/compile`, `sbt test`, `sbt check` and `sbt packageJobs` pass. Source directories include `modules/core/src/main/scala` and `modules/core/src/test/scala`. The dependency classpath has only `_2.12` artifacts and no scala3-library. `show sparkAnalytics/projectDependencies` is empty. |
| 4 (markTestRun on its own skips format and other checks) | P2-2. `markTestRun` also runs `scalafmtCheckAll` for all nine projects and `(root / Compile / scalafmtSbtCheck)`, then `Test / test` for all nine projects in one session. | The `check` output shows the scalafmt "Checking ..." lines a second time just before "Test marker updated after 9 passing test tasks". |
| 5 | P2-3. Accepted by the human. No change. | decisions.md |
| 6 (.gitignore drops fixtures and evidence, and `.env*`) | Removed the repo-wide `*.log`, `*.parquet`, `*.gz`, `*.zst`, `*.jar`. Added `logs/` and `**/target/**/*.log`, and scoped gz and zst patterns under `datasets/raw/` and `datasets/downloads/`. `.env` and `.env.*` replaced with `.env*`. | Diff below. Pattern text only. No `git check-ignore` run (not in my allowance for this check). |
| 7 (build-arg overrides the digest pin) | `ARG BASE_IMAGE` removed. The digest is hard-coded in `FROM`. | Diff below. Image build not exercised (Docker unreachable). |
| 8 (`sparkSql` with a hard-coded `_2.12` suffix) | `sparkSql` now uses `%%`. It resolves to `spark-sql_2.12` in sparkAnalytics, and would fail in a Scala 3 project. | The dependency classpath shows `spark-sql_2.12-3.5.8.jar`. |
| 10 (undocumented inherited environment variables) | The header comment of `build.sbt` documents JAVA_HOME, JAVA_OPTS, SBT_OPTS, DOCKER_HOST, DOCKER_CONTEXT and DOCKER_CONFIG. | Diff below. |
| 11 (`-target:jvm-1.8` for 2.12) | `scala212Options` now uses `-release 17`. | Unverified: no Scala source exists, so scalac never ran. See RISKS. |
| 12 (spark assembly bundles scala-library) | `assembly / assemblyOption` has `withIncludeScala(false)` for sparkAnalytics. | Spark jar: 497 entries, 0 under `scala/`, 0 under `org/apache/spark` or `org/apache/hadoop`. The hadoop part is not addressed (see RISKS). |
| 13 (*.sbt formatted with scala3 dialect) | `.scalafmt.conf` has a `glob:**/*.sbt` override to `scala212`. | `scalafmtSbtCheck` passes in `sbt check`. |
| 14 (no Test resource directories for tests/**) | `integrationTests` adds `tests/{contracts,integration,end-to-end,adversarial}/resources` to `Test / unmanagedResourceDirectories`. | `sbt Test/compile` and `check` pass. No fixtures exist yet. |
| 15 (process note) | P2-7. In this repair I used only `sbt`, `git` and `docker`. The jar listing used sbt's `eval` command, not a shell tool. | The commands list above. |
| P2-5 (Docker) | Retried `sbt dockerLocal`. | Failed: daemon unreachable. BLOCKED-ON human. |

## Version ledger
No version value changed. Entries pinned in `project/Dependencies.scala`: scala3 3.3.9, scala212 2.12.18, upickle 4.4.3, munit 1.3.6, hadoop 3.4.2, spark 3.5.8, slf4j 2.0.20, logback 1.5.38. The ledger exceptions are unchanged: sbt.version (`project/build.properties`), sbt-scalafmt 2.6.2 and sbt-assembly 2.5.0 (`project/plugins.sbt`), scalafmt 3.11.5 (`.scalafmt.conf`), and the Corretto 17 alpine digest `sha256:c92e905c...2674a05` (`project/docker/Dockerfile`). Accepted under P2-3.

## Module graph
Matches the CLAUDE.md table (see item 7 above). sparkAnalytics realises its "may depend on core" edge through source inclusion, not `dependsOn`. The graph is acyclic.

## Environment inputs (names only)
JAVA_HOME, JAVA_OPTS, SBT_OPTS (sbt and the JVM); DOCKER_HOST, DOCKER_CONTEXT, DOCKER_CONFIG (the docker CLI started by `dockerLocal`). The build code itself reads none.

## Packaging
- `hadoop/assembly` and `sparkAnalytics/assembly` (alias `packageJobs`). Provided dependencies (Hadoop, Spark) are left out. The spark jar also excludes scala-library.
- `dockerLocal` builds `scholarchain/services:local` from `project/docker/Dockerfile`: Corretto 17 by digest, `USER 10001:10001`, `-XX:MaxRAMPercentage=75.0`. Never pushed. Not built in this run.

## Full diff of the changes made in this repair
All five files are untracked in git, so this is shown as hunks against the previous versions I read.

```diff
--- build.sbt
@@ header
-// Versions come from project/Dependencies.scala. The build reads no environment variables.
+// Versions come from project/Dependencies.scala. The build code itself reads no environment
+// variables. Tools it starts inherit the caller's environment, and these are the documented
+// inputs: JAVA_HOME, JAVA_OPTS and SBT_OPTS (read by sbt and the JVM), and DOCKER_HOST,
+// DOCKER_CONTEXT and DOCKER_CONFIG (read by the docker CLI that dockerLocal starts).
@@ options
-lazy val scala212Options = Seq("-deprecation", "-feature", "-unchecked", "-target:jvm-1.8")
+lazy val scala212Options = Seq("-deprecation", "-feature", "-unchecked", "-release", "17")
@@ core
-// core is cross-built for Scala 3 and 2.12 because sparkAnalytics depends on it. ...
-lazy val core = (project in file("modules/core"))
-  .settings(commonSettings)
-  .settings(
-    name := "scholarchain-core",
-    crossScalaVersions := Seq(Versions.scala3, Versions.scala212),
-    // sbt otherwise rewrites ... (comment)
-    crossVersion := CrossVersion.disabled,
-    libraryDependencies += upickle
-  )
+// core is a Scala 3 project. Its source uses only the subset that both compilers accept
+// (CLAUDE.md "Version compatibility"), because sparkAnalytics compiles the same sources with
+// Scala 2.12.18 (decision P2-1). Core's library dependencies are in coreDependencies, which
+// sparkAnalytics reuses.
+lazy val coreDependencies = Seq(upickle)
+
+lazy val core = (project in file("modules/core"))
+  .settings(commonSettings, scala3Only)
+  .settings(
+    name := "scholarchain-core",
+    libraryDependencies ++= coreDependencies
+  )
@@ sparkAnalytics
+// The "may depend on core" edge is realised through source inclusion (decision P2-1): ...
 lazy val sparkAnalytics = (project in file("modules/spark"))
-  .dependsOn(core)
   .settings(commonSettings, assemblySettings)
@@
-    libraryDependencies ++= Seq(sparkSql, slf4jApiProvided),
+    libraryDependencies ++= coreDependencies ++ Seq(sparkSql, slf4jApiProvided),
+    Compile / unmanagedSourceDirectories +=
+      (ThisBuild / baseDirectory).value / "modules" / "core" / "src" / "main" / "scala",
+    Compile / unmanagedResourceDirectories +=
+      (ThisBuild / baseDirectory).value / "modules" / "core" / "src" / "main" / "resources",
+    Test / unmanagedSourceDirectories +=
+      (ThisBuild / baseDirectory).value / "modules" / "core" / "src" / "test" / "scala",
+    Test / unmanagedResourceDirectories +=
+      (ThisBuild / baseDirectory).value / "modules" / "core" / "src" / "test" / "resources",
+    // EMR supplies scala-library 2.12.18, so the jar leaves it out.
+    assembly / assemblyOption := (assembly / assemblyOption).value.withIncludeScala(false),
@@ end of sparkAnalytics settings
-    ),
-    // Fails loudly when sparkAnalytics (2.12) is compiled against a core built for another Scala
-    ... (entire Compile / compile guard, 10 lines)
-    }
-  )
+    )
+  )
@@ integrationTests
       .map(d => baseDirectory.value / d)
-  )
+      .map(d => baseDirectory.value / d),
+    // Fixtures live beside the tests, in the same four directories (and in src/test/resources).
+    Test / unmanagedResourceDirectories ++= Seq(
+      "contracts", "integration", "end-to-end", "adversarial"
+    ).map(d => baseDirectory.value / d / "resources")
+  )
@@ markTestRun
-// The marker is written by this task and nothing else. The task depends on the tests of every
-// project, so a failing test fails the task before the write.
+// The marker is written by this task and nothing else. The task depends on the format checks and
+// on the tests of every project (core's sources are tested under both compilers, because
+// sparkAnalytics runs them at 2.12.18), so a failure fails the task before the write.
 markTestRun := {
+  val formatMain = scalafmtCheckAll.all(ScopeFilter(inProjects(allProjects: _*))).value
+  val formatSbt = (root / Compile / scalafmtSbtCheck).value
   val results = (Test / test).all(allTestsFilter).value
@@ aliases
-addCommandAlias("contractTests", "+testOnly *ContractSuite -- --exclude-tags=Aws")
-  "scalafmtCheckAll; scalafmtSbtCheck; +Test/compile; +test; contractTests; markTestRun"
-addCommandAlias("packageJobs", s"hadoop/assembly; ++${Versions.scala212} sparkAnalytics/assembly")
+addCommandAlias("contractTests", "testOnly *ContractSuite -- --exclude-tags=Aws")
+  "scalafmtCheckAll; scalafmtSbtCheck; Test/compile; test; contractTests; markTestRun"
+addCommandAlias("packageJobs", "hadoop/assembly; sparkAnalytics/assembly")

--- project/Dependencies.scala
-  // Spark DataFrame API, Scala 2.12 binary. Provided by the EMR runtime.
-  val sparkSql = "org.apache.spark" % "spark-sql_2.12" % Versions.spark % Provided
+  // Spark DataFrame API. %% resolves to the _2.12 artifact in sparkAnalytics (Scala 2.12.18) and
+  // fails to resolve in a Scala 3 project, which is intended. Provided by the EMR runtime.
+  val sparkSql = "org.apache.spark" %% "spark-sql" % Versions.spark % Provided

--- project/docker/Dockerfile
-ARG BASE_IMAGE=amazoncorretto:17-alpine@sha256:c92e905c7d997a28279c24a2eb347836db0e3ca36a61d5fbd2c9c360b2674a05
-FROM ${BASE_IMAGE}
+FROM amazoncorretto:17-alpine@sha256:c92e905c7d997a28279c24a2eb347836db0e3ca36a61d5fbd2c9c360b2674a05

--- .scalafmt.conf
-# core is cross-built for Scala 3 and 2.12, and sparkAnalytics is Scala 2.12. Their code must
-# parse with the Scala 2.12 compiler, so they use the 2.12 dialect.
+# core's sources are also compiled by sparkAnalytics with Scala 2.12, and sparkAnalytics is Scala
+# 2.12. Their code must parse with the Scala 2.12 compiler, so they use the 2.12 dialect.
+# Build files (*.sbt and project/**/*.scala) are compiled by sbt's own Scala 2.12.
 fileOverride {
+  "glob:**/*.sbt" {
+    runner.dialect = scala212
+  }

--- .gitignore
 *.class
-*.log
+# Logs are ignored only inside build output and runtime log directories, so evidence logs under
+# docs/agent-runs stay tracked.
+logs/
+**/target/**/*.log
@@
-.env
-.env.*
+.env*
@@
-# Downloaded data and large experiment outputs
+# Downloaded data and large experiment outputs. Patterns are scoped to these directories, so test
+# fixtures (tests/**), dataset samples and evidence files stay tracked.
 ...
-*.parquet
-*.gz
-*.zst
-*.jar
+datasets/raw/**/*.gz
+datasets/downloads/**/*.gz
+datasets/downloads/**/*.zst
+
+# Built jars live under target/ (already ignored). Jars elsewhere are not ignored.
```

The `Test / unmanagedResourceDirectories` hunk in the diff above condenses the `Seq(...)` onto fewer lines. In the file it is formatted over multiple lines and passes `scalafmtCheckAll`.
