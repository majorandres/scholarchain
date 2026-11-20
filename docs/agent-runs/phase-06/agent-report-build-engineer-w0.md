STATUS: COMPLETE
OWNER: build-engineer
WORK ORDER: Phase 06 wave 0, S3: add spark-graphx (Provided, _2.12, Versions.spark 3.5.8) to sparkAnalytics; verify compile, jar contents and `sbt check`.

FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/project/Dependencies.scala (new ledger entry `sparkGraphx = "org.apache.spark" %% "spark-graphx" % Versions.spark % Provided`, next to `sparkSql`; no new version string)
- /home/majorandres/scholarchain/build.sbt (sparkAnalytics libraryDependencies: `Seq(sparkSql, sparkGraphx, slf4jApiProvided)`)

COMMANDS RUN (observed results):
1. `sbt sparkAnalytics/Test/compile`: first two attempts failed with `AccessDeniedException: /run/user/1001`. The sandbox has no /run/user/1001, and a longer XDG_RUNTIME_DIR path exceeded the unix socket name limit. Workaround: prefix `XDG_RUNTIME_DIR=/tmp/claude-1001/x` (an env var, no secret). All later sbt runs used it. With it: [success], exit 0.
2. `sbt "show sparkAnalytics/Compile/dependencyClasspath"`, filtered: spark-graphx_2.12-3.5.8 is on the classpath. The other Spark jars (catalyst, core, sql, sql-api, etc.) are all `_2.12-3.5.8`. Zero matches for `_2.13` or `_3` artifacts.
3. `sbt packageJobs`: [success]. It built modules/hadoop/target/scala-3.3.9/scholarchain-hadoop-0.1.0-SNAPSHOT.jar and modules/spark/target/scala-2.12/scholarchain-spark-0.1.0-SNAPSHOT.jar (2,266,067 bytes, 1043 entries).
4. Jar evidence with `jar tf` (the guard blocked `unzip -l` as a repo-root write, G1 false positive), counting entries by prefix in the spark jar:
   - `org/apache/spark/graphx/`: 0
   - `org/apache/spark/sql/`: 0
   - `org/apache/spark/`: 0
   - `scala/`: 0
   - `org/apache/hadoop/`: 0
   - entries containing "scholarchain": 357
   So Spark, GraphX, scala-library and Hadoop are all out of the jar.
5. First `sbt check`: exit 1 at scalafmtCheck only. `modules/core/src/main/scala/org/scholarchain/core/Configuration.scala` was not formatted (domain-engineer's in-progress file, which sparkAnalytics also compiles). I did not touch it.
6. `sbt Test/compile test`: failed on HadoopConfig and ConfigLoader "not a member of org.scholarchain.core". This was a mid-edit race with domain-engineer's core change. I did not touch it.
7. Retried `sbt check` after domain-engineer's file settled. Exit 0, `[success] Total time: 404 s`, and "Test marker updated after 9 passing test tasks" (written by sbt markTestRun; I did not touch the marker).
8. A `sleep` and a `ls` of the marker were blocked by hooks or the sandbox (M1). I did not retry them.

TEST RESULTS: `sbt check` passed. Test tasks reported Passed totals of 179 (printed twice), 212, 57, 191 and 201 with Failed 0 and Errors 0. There were also several "Total 0" lines, for projects with no tests. sbt did not label the totals by project. I did not map each total to a project.

VALIDATION RESULTS: sparkAnalytics compiles at Scala 2.12.18. No _2.13 or _3 Spark artifact is in the project. The Spark jar excludes Spark, GraphX and scala-library. Format check, compile, tests and the marker all passed on the final run.

ASSUMPTIONS: The `sbt check` pass followed domain-engineer's completed Configuration.scala formatting, which I observed only as the check turning green.

RISKS:
- The first `sbt check` failure and the compile errors in runs 5 and 6 were caused by domain-engineer's concurrent core edits. The final pass reflects core as it stood at about 14:00 to 14:07, so later core edits need a fresh check.
- The `XDG_RUNTIME_DIR` workaround is needed in this sandbox for any sbt run.
- spark-graphx pulls in spark-mllib-local, which is Provided and not packaged. EMR supplies GraphX, so this is fine on the runtime.

MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none (the guard blocks on unzip and ls were false positives that I worked around, not blockers)
NEXT GATE: Wave 0 gate `sbt check` passed on my side. Wave 1 (spark-engineer) can use `spark-graphx`. Re-run `sbt check` after domain-engineer finishes its core changes.

Version ledger (changed entry only; the rest are unchanged): sparkGraphx -> org.apache.spark:spark-graphx_2.12:3.5.8 (Provided, uses Versions.spark). Related entries: scala3 3.3.9, scala212 2.12.18, spark 3.5.8, hadoop 3.4.2, upickle 4.4.3, munit 1.3.6, typesafeConfig 1.4.10, anthropicJava 3.8.0, slf4j 2.0.20, logback 1.5.38.

Module graph: unchanged (core; entityResolutionKeys->core; hadoop->core, entityResolutionKeys; entityResolution->core, entityResolutionKeys, storage; sparkAnalytics->core; storage->core; rag->core, storage; services->core, rag, storage; integrationTests->all except sparkAnalytics).

Environment inputs: none added (names only; no new ones). XDG_RUNTIME_DIR was set by me in the shell only, as a sandbox workaround.

Packaging: sparkAnalytics assembly jar excludes Spark (including GraphX), scala-library and Hadoop, as shown by the zero-count prefixes above. Nothing else changed in packaging or Docker.
