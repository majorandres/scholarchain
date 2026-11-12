STATUS: COMPLETE
OWNER: build-engineer
WORK ORDER: Phase 4 H9 build change. Run the `hadoop` and `integrationTests` Test tasks in a forked JVM with an explicit heap. The fork's working directory is the repository root.
FILES CREATED: none
FILES MODIFIED: /home/majorandres/scholarchain/build.sbt
COMMANDS RUN: `( time sbt check )`, output saved to the session scratchpad. `git diff -- build.sbt`. No shell writes.
TEST RESULTS: `sbt check` exited 0 and printed "Test marker updated after 9 passing test tasks". Wall-clock time was 8m26s (real). That includes sbt startup and the format, compile, test, contractTests and markTestRun steps, with the `test` step itself taking 247 s. Per-project counts are unchanged from before the change:
- core: 142 on Scala 3 and 142 on Scala 2.12 (the second 142 comes from sparkAnalytics running core's tests)
- entityResolutionKeys: 54
- hadoop: 82
- integrationTests: 121
- the other projects have 0 tests
- 0 failures and 0 errors in every project, in both the `test` step and the `markTestRun` step
The log shows munit results still reported, for example "Test run org.scholarchain.tests.MalformedXmlSpec finished: 0 failed, 0 ignored, 30 total".
VALIDATION RESULTS:
- Working directory: I did not set `Test / baseDirectory`. Integration's test source directories derive from `baseDirectory.value` in Test scope, so overriding it would have moved them. I set `Test / forkOptions` with `withWorkingDirectory` to the repository root instead. Verification is indirect. The hadoop and integration tests read `datasets/samples/**` and `modules/hadoop/src/main/resources/**` by relative path, and all 82 and 121 pass. I did not print the forked JVM's `user.dir`.
- `--add-opens`: I added none, and the run passed without them on Java 17. That matches hadoop-engineer's earlier finding.
- Marker: the existing `markTestRun` is unchanged. It depends on `Test / test` for every project, so the marker is still written only after all tests pass.
- Dependencies and versions: none added or changed. No other project changed.
- `.jvmopts`: not created.
ASSUMPTIONS:
- 2 GiB is the heap, as suggested. It is double the old default and fits the 15 GiB machine.
- Forked tests are not run in parallel within a project. This is sbt's default, and I left `testForkedParallel` off.
RISKS:
- Each forked project now starts its own JVM and a separate Hadoop classpath, so run time rises slightly.
- The two forked JVMs can both run at up to 2 GiB when sbt runs the two projects' test tasks concurrently. That is 4 GiB at most against 15 GiB, so it is fine here.
- The check ran only once, so I have not shown it passes repeatedly. The earlier heap failures were intermittent, but they came from the 1 GiB unforked JVM.
- I did not stress-test the new J05, J06 and J09 job tests, which do not exist yet. If they need more than 2 GiB, raise the single `-Xmx2g` value in `forkedHadoopTestSettings`.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer review of the `build.sbt` diff. Then hadoop-engineer can add J05, J06 and J09.

Full `git diff -- build.sbt`:
```
diff --git a/build.sbt b/build.sbt
index 637f15b..49626fe 100644
--- a/build.sbt
+++ b/build.sbt
@@ -32,6 +32,18 @@ lazy val commonSettings = Seq(
   Test / testOptions += Tests.Argument(new TestFramework("munit.Framework"), "--exclude-tags=Aws")
 )
 
+// Decision H9: tests that run real MapReduce jobs on the LocalJobRunner run in a forked JVM with an
+// explicit heap, instead of the sbt JVM's default 1 GiB. The fork's working directory is the
+// repository root, because the tests read datasets/ and modules/ files by relative path.
+// Test / baseDirectory is left alone, because integrationTests derives its test source directories
+// from it.
+lazy val forkedHadoopTestSettings = Seq(
+  Test / fork := true,
+  Test / javaOptions += "-Xmx2g",
+  Test / forkOptions := (Test / forkOptions).value
+    .withWorkingDirectory((ThisBuild / baseDirectory).value)
+)
+
 // Project to be compiled for exactly one Scala version.
 lazy val scala3Only = Seq(crossScalaVersions := Seq(Versions.scala3))
 
@@ -74,7 +86,7 @@ lazy val entityResolutionKeys = (project in file("modules/entity-resolution/keys
 
 lazy val hadoop = (project in file("modules/hadoop"))
   .dependsOn(core, entityResolutionKeys)
-  .settings(commonSettings, scala3Only, assemblySettings)
+  .settings(commonSettings, scala3Only, assemblySettings, forkedHadoopTestSettings)
   .settings(
     name := "scholarchain-hadoop",
     libraryDependencies ++= Seq(hadoopClientApi, hadoopClientRuntime, slf4jApiProvided)
@@ -168,7 +180,7 @@ lazy val services = (project in file("modules/services"))
 // Nothing depends on it. Hadoop is Provided in hadoop, so its jars are added in Test scope here.
 lazy val integrationTests = (project in file("tests"))
   .dependsOn(core, hadoop, entityResolutionKeys, entityResolution, storage, rag, services)
-  .settings(commonSettings, scala3Only)
+  .settings(commonSettings, scala3Only, forkedHadoopTestSettings)
   .settings(
     name := "scholarchain-integration-tests",
     publish / skip := true,
```

Version ledger: unchanged. Module graph: unchanged. Environment inputs: unchanged. Packaging: unchanged.
