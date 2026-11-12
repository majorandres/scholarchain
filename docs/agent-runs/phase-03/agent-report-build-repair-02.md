STATUS: COMPLETE
OWNER: build-engineer
WORK ORDER: Phase 3 repair-02, build-engineer part. Implement decision P3-5, which closes Phase 2 P2-13 (notes M2, M3, M4). The change is comments and two ignore patterns only.
FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/.gitignore
- /home/majorandres/scholarchain/build.sbt
COMMANDS RUN:
- `sbt -batch check`
- `git check-ignore -v datasets/scripts/__pycache__/x.pyc datasets/scripts/x.pyc docs/agent-runs/phase-03/logs/sbt-check.log`
- `git diff -- .gitignore build.sbt`
TEST RESULTS: `sbt -batch check` passed on the first attempt. There was no sbt server or lock conflict, and no mid-edit failure under modules/core/**.
- The final Scala 3 run reported "Passed: Total 88, Failed 0, Errors 0, Passed 88".
- The suites were StableIdSpec (21), ValidationSpec (25), WireContractSpec (26) and ConfigSpec (16). The same 88 tests then ran again, also with 0 failures. I did not check which run belongs to which Scala version.
- The other projects reported "No tests to run" (entityResolution, rag, hadoop, services, integrationTests). I saw only the tail of the output, so I did not see the spark/storage/entityResolutionKeys lines.
- scalafmt checks ran and reported no errors.
- The last lines were "Test marker updated after 9 passing test tasks" and "[success] Total time: 2 s, completed Nov 11, 2026, 7:42:35 PM".
VALIDATION RESULTS: `git check-ignore -v` printed these lines:
```
.gitignore:20:__pycache__/	datasets/scripts/__pycache__/x.pyc
.gitignore:21:*.pyc	datasets/scripts/x.pyc
```
- The first two paths are ignored, as required.
- `docs/agent-runs/phase-03/logs/sbt-check.log` printed nothing, so it is not ignored, as required.
- The command exited 0 because at least one path matched.

Full diff (`git diff -- .gitignore build.sbt`, every hunk):
```
diff --git a/.gitignore b/.gitignore
index caaa22c..500cb57 100644
--- a/.gitignore
+++ b/.gitignore
@@ -8,11 +8,18 @@ project/.bloop/
 .scala-build/
 metals.sbt
 *.class
-# Logs are ignored only in the root runtime log directory and inside build output (target/ above),
-# so evidence logs under docs/agent-runs stay tracked.
+# Logs are ignored in the root runtime log directory and inside build output (target/ above).
+# Other .log files, such as evidence logs under docs/agent-runs, are not ignored by these two
+# patterns. Secret-bearing patterns (.env*, *.tfplan, crash.log below, and target/ above) are
+# ignored everywhere on purpose, including under docs/agent-runs, because plans and crash logs
+# can hold sensitive values. Evidence quotes or summarizes them and does not commit them raw.
 /logs/
 **/target/**/*.log
 
+# Python bytecode (dataset scripts)
+__pycache__/
+*.pyc
+
 # IDEs
 .idea/
 .vscode/
diff --git a/build.sbt b/build.sbt
index fac603c..637f15b 100644
--- a/build.sbt
+++ b/build.sbt
@@ -2,8 +2,9 @@ import Dependencies._
 
 // ScholarChain build. The module graph below is exactly the table in CLAUDE.md.
 // Versions come from project/Dependencies.scala. The build code itself reads no environment
-// variables. Tools it starts inherit the caller's environment, and these are the documented
-// inputs:
+// variables. Tools it starts inherit the caller's environment, and these are the main documented
+// inputs. The list is not exhaustive: for example it omits JDK_JAVA_OPTIONS, _JAVA_OPTIONS and
+// DOCKER_BUILDKIT, which the JVM and the docker CLI also read:
 //   - JAVA_HOME, JAVA_OPTS, JAVA_TOOL_OPTIONS and SBT_OPTS (read by sbt and the JVM);
 //   - COURSIER_CACHE, COURSIER_REPOSITORIES, COURSIER_MODE, COURSIER_CREDENTIALS and the other
 //     COURSIER_* variables (read by Coursier, which sbt uses to resolve dependencies);
@@ -53,8 +54,10 @@ def failIfCoreHasJava(root: File): Unit = {
 
 // core is a Scala 3 project. Its source uses only the subset that both compilers accept
 // (CLAUDE.md "Version compatibility"), because sparkAnalytics compiles the same sources with
-// Scala 2.12.18 (decision P2-1). Core's library dependencies are in coreDependencies, which
-// sparkAnalytics reuses.
+// Scala 2.12.18 (decision P2-1). Core has no version-specific source directories (no scala-2/ or
+// scala-3/) and no Java sources: all core code compiles under both Scala 3 and 2.12, and
+// sparkAnalytics compiles only core's src/{main,test}/scala. Core's library dependencies are in
+// coreDependencies, which sparkAnalytics reuses.
 lazy val coreDependencies = Seq(upickle, typesafeConfig)
```

What changed:
- M2: the `.gitignore` log comment no longer says nothing under docs/agent-runs is ignored. It now says that `.env*`, `*.tfplan`, `crash.log` and `target/` are ignored everywhere on purpose, including under docs/agent-runs. It gives the reason (plans and crash logs can hold sensitive values) and says evidence quotes or summarizes them and does not commit them raw.
- P3-5: I added `__pycache__/` and `*.pyc` to `.gitignore`.
- M3: the `build.sbt` header says the environment-variable list is not exhaustive and names JDK_JAVA_OPTIONS, _JAVA_OPTIONS and DOCKER_BUILDKIT as omitted.
- M4: the comment above `coreDependencies` and `core` now says core has no scala-2/ or scala-3/ directories and no Java sources. It also says all core code compiles under both Scala 3 and 2.12, and that sparkAnalytics compiles only core's `src/{main,test}/scala`.
- No setting, dependency or version changed.

ASSUMPTIONS:
- I edited with Edit only, as my role rules require.
- I read the work order from the task message. I did not read docs/agent-runs/phase-03/repair-02-prompt.md or the decisions files, because Grep was unavailable and the message already specified the change.
- The M4 sentence about sparkAnalytics matches the existing settings. I only read lines 1 to 120 of build.sbt, which include the `Compile` and `Test` `unmanagedSourceDirectories` entries for core's `src/{main,test}/scala` and the Java-source check.
RISKS:
- The combined tree was being edited concurrently. This `sbt check` result covers the tree as it was at 19:42 only, and the orchestrator's combined run is authoritative.
- Running `sbt check` rewrote the `.claude/.last-test-run` marker. This is the expected `markTestRun` behavior and I did not touch the marker directly.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: The orchestrator's combined `sbt check` after domain-engineer and dataset-engineer finish, then code-reviewer review (primary gate: `sbt check` and code review).

Version ledger: unchanged. I did not touch `project/Dependencies.scala`.

Module graph: unchanged and still matches CLAUDE.md.

Environment inputs (names only, unchanged; the header now notes the list is not exhaustive):
- JAVA_HOME, JAVA_OPTS, JAVA_TOOL_OPTIONS, SBT_OPTS
- COURSIER_CACHE, COURSIER_REPOSITORIES, COURSIER_MODE, COURSIER_CREDENTIALS (and other COURSIER_*)
- DOCKER_HOST, DOCKER_CONTEXT, DOCKER_CONFIG, DOCKER_TLS_VERIFY, DOCKER_CERT_PATH
- Newly named as omitted: JDK_JAVA_OPTIONS, _JAVA_OPTIONS, DOCKER_BUILDKIT

Packaging: unchanged.
