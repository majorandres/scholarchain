STATUS: COMPLETE
OWNER: build-engineer
WORK ORDER: phase-02 repair-02 (re-review findings N1 to N4, P2-5 Docker evidence, P2-11 Typesafe Config)
FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/build.sbt
- /home/majorandres/scholarchain/.scalafmt.conf
- /home/majorandres/scholarchain/.gitignore
- /home/majorandres/scholarchain/project/Dependencies.scala

COMMANDS RUN (all observed):
- `sbt 'set core / libraryDependencies += "com.typesafe" % "config" % "latest.release"' 'core/dependencyTree'`. This was a temporary in-session setting, not persisted. It resolved to com.typesafe:config:1.4.10.
- `sbt clean check`
- `sbt packageJobs 'show sparkAnalytics/Compile/dependencyClasspath'`
- `sbt dockerLocal`
- `docker image inspect scholarchain/services:local --format 'ID={{.Id}} User={{.Config.User}}'`

TEST RESULTS: `sbt clean check` succeeded after my last source change. Scalafmt checks passed. All 9 projects reported "Passed: Total 0" (no tests exist yet). Last lines: "Test marker updated after 9 passing test tasks" and [success].

VALIDATION RESULTS:
- `sbt clean check`: success, as above.
- `sbt packageJobs`: success.
  - Built /home/majorandres/scholarchain/modules/hadoop/target/scala-3.3.9/scholarchain-hadoop-0.1.0-SNAPSHOT.jar
  - Built /home/majorandres/scholarchain/modules/spark/target/scala-2.12/scholarchain-spark-0.1.0-SNAPSHOT.jar
- sparkAnalytics compile classpath (the first 25 entries of the `show` output, which I did not read in full) includes `com/typesafe/config/1.4.10/config-1.4.10.jar` and `upickle_2.12`, `spark-sql_2.12` and so on. None of those entries is `_3`, `_2.13` or scala3.
- `sbt dockerLocal`: [success], 26 s. The image was tagged docker.io/scholarchain/services:local.
- `docker image inspect` output: `ID=sha256:9244ca4573da9e29f322957f288f890a49c97190c359e0ebe9dc42badf46ead7 User=10001:10001`. That is the manifest-list digest, because Docker Desktop's containerd store reports it as the ID. `.Config.User` is 10001:10001, as required.
- N4 guard not exercised: I cannot add a .java file under modules/core (not my path). So I did not test that the build fails when core has Java sources. The normal case, with no Java files, compiles and passes.

ASSUMPTIONS:
- com.typesafe:config version: I pinned 1.4.10. I did not browse Maven Central. I asked Coursier through sbt to resolve `latest.release`, and sbt's default resolver is Maven Central. The cache paths in the classpath output show the jar came from repo1.maven.org. This is how I chose the version, and it is the observed "latest release" as Coursier saw it. It is a stable 1.4.x release, which is the latest line I know of, but I have not checked it against the Maven Central web listing.
- config is a plain Java artifact (single `%`, no Scala suffix), so the same jar serves Scala 3 and 2.12.
- N4 choice: I chose "fail clearly", not "include Java dirs". The reason is that sbt's Java compile for sparkAnalytics would need extra setup and core is meant to be Scala-only (the cross-compile subset). A Java file under modules/core/src/{main,test}/java now raises a build error that names the files.
- N1: I added a `glob:**/project/*.scala` override (scala212) before the existing `**/project/**/*.scala` one. The old glob may not have matched project/Dependencies.scala, because `**/` needs a directory segment. I did not prove the old behavior, and the new rule matches that file either way. Check passed, including the format check on Dependencies.scala.
- N2: `logs/` became `/logs/`, so only the root logs directory is ignored. `**/target/**/*.log` and `target/` stay, and nothing under docs/agent-runs/** is ignored. I did not run `git check-ignore` to confirm this.
- Adding the config entry (a new ledger entry plus its initial version) is build structure per P2-11, not version-only maintenance.

RISKS:
- The N4 guard is untested on a failing input (see above).
- The dependency-updater now has a new ledger entry `Versions.typesafeConfig`.
- The image ID shown is the containerd manifest-list digest, not a classic config digest. This is a Docker Desktop property.

MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: re-review of repair-02 (code-reviewer), then the human phase gate. The orchestrator saves this report as docs/agent-runs/phase-02/agent-report-repair-02.md.

Diff method: the files are untracked, so `git diff` is empty. The hunks below are the edits I made, taken from the Edit calls (before to after).

```diff
--- project/Dependencies.scala
@@ object Versions
   val munit = "1.3.6"
+
+  // Typesafe Config (HOCON), a pure Java library that both Scala versions use (decision P2-11).
+  val typesafeConfig = "1.4.10"
@@ object Dependencies
   val munit = "org.scalameta" %% "munit" % Versions.munit % Test
+  val typesafeConfig = "com.typesafe" % "config" % Versions.typesafeConfig

--- build.sbt  (header, N3)
-// variables. Tools it starts inherit the caller's environment, and these are the documented
-// inputs: JAVA_HOME, JAVA_OPTS and SBT_OPTS (read by sbt and the JVM), and DOCKER_HOST,
-// DOCKER_CONTEXT and DOCKER_CONFIG (read by the docker CLI that dockerLocal starts).
+// variables. Tools it starts inherit the caller's environment, and these are the documented
+// inputs:
+//   - JAVA_HOME, JAVA_OPTS, JAVA_TOOL_OPTIONS and SBT_OPTS (read by sbt and the JVM);
+//   - COURSIER_CACHE, COURSIER_REPOSITORIES, COURSIER_MODE, COURSIER_CREDENTIALS and the other
+//     COURSIER_* variables (read by Coursier, which sbt uses to resolve dependencies);
+//   - DOCKER_HOST, DOCKER_CONTEXT, DOCKER_CONFIG, DOCKER_TLS_VERIFY and DOCKER_CERT_PATH (read
+//     by the docker CLI that dockerLocal starts).
+// Only names are listed here. Values are never written to the build.

--- build.sbt  (N4 helper, after scala3Only)
 lazy val scala3Only = Seq(crossScalaVersions := Seq(Versions.scala3))
+
+// sparkAnalytics includes core's Scala sources only (decision P2-1). Core Java sources would be
+// left out of the Scala 2.12 build, so their presence is a build error (finding N4).
+def failIfCoreHasJava(root: File): Unit = {
+  val javaFiles = Seq("main", "test")
+    .map(s => root / "modules" / "core" / "src" / s / "java")
+    .flatMap(d => if (d.isDirectory) (d ** "*.java").get else Nil)
+  if (javaFiles.nonEmpty)
+    sys.error(
+      "modules/core has Java sources, which sparkAnalytics does not compile (decision P2-1, N4): " +
+        javaFiles.map(_.getPath).mkString(", ")
+    )
+}

--- build.sbt  (P2-11)
-lazy val coreDependencies = Seq(upickle)
+lazy val coreDependencies = Seq(upickle, typesafeConfig)
(core and sparkAnalytics both use coreDependencies, so both get config)

--- build.sbt  (sparkAnalytics, N4)
 // resolve to _2.12 artifacts. It reads modules/core and never writes it.
+// Java sources (N4): core's Java source directory is not included. Instead the build fails
+// clearly if modules/core/src/{main,test}/java holds any .java file (see the check in the
+// sparkAnalytics settings), because core's Java would not be compiled for Scala 2.12 here.
...
+    // N4: fail clearly if core gains Java sources, which sparkAnalytics would silently omit.
+    Compile / unmanagedSources := {
+      failIfCoreHasJava((ThisBuild / baseDirectory).value)
+      (Compile / unmanagedSources).value
+    },
     // EMR supplies scala-library 2.12.18, so the jar leaves it out.

--- .scalafmt.conf  (N1)
+  "glob:**/project/*.scala" {
+    runner.dialect = scala212
+  }
   "glob:**/project/**/*.scala" {

--- .gitignore  (N2)
-# Logs are ignored only inside build output and runtime log directories, so evidence logs under
-# docs/agent-runs stay tracked.
-logs/
+# Logs are ignored only in the root runtime log directory and inside build output (target/ above),
+# so evidence logs under docs/agent-runs stay tracked.
+/logs/
```

Version ledger (project/Dependencies.scala):
- scala3 3.3.9
- scala212 2.12.18
- upickle 4.4.3
- munit 1.3.6
- typesafeConfig 1.4.10 (new)
- hadoop 3.4.2
- spark 3.5.8
- slf4j 2.0.20
- logback 1.5.38
- Outside the ledger, unchanged and not re-read this run (P2-3): sbt.version, the plugin versions, the scalafmt version, and the Dockerfile base-image digest.

Module graph: unchanged from CLAUDE.md. No module and no edge were added. sparkAnalytics still includes core by source inclusion (P2-1).

Environment inputs (names only):
- JAVA_HOME, JAVA_OPTS, JAVA_TOOL_OPTIONS, SBT_OPTS
- COURSIER_CACHE, COURSIER_REPOSITORIES, COURSIER_MODE, COURSIER_CREDENTIALS, and other COURSIER_*
- DOCKER_HOST, DOCKER_CONTEXT, DOCKER_CONFIG, DOCKER_TLS_VERIFY, DOCKER_CERT_PATH

Packaging:
- `packageJobs` builds the hadoop and spark assembly jars. Both are observed above. Spark leaves scala-library out.
- `dockerLocal` builds scholarchain/services:local from project/docker/Dockerfile, using the services assembly. The user is 10001:10001. The image is never pushed.
