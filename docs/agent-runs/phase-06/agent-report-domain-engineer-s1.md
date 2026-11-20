STATUS: COMPLETE
OWNER: domain-engineer
WORK ORDER: Phase 06, repair-02, wave S1 (N3 checkpointInterval doc; legacy algorithm keys marked not read by Spark). Documentation only.
FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/modules/core/src/main/scala/org/scholarchain/core/Configuration.scala
- /home/majorandres/scholarchain/modules/core/src/main/resources/scholarchain-defaults.conf
(scalafmt also reformatted Configuration.scala. Before my edits the tree already held uncommitted changes to this file, such as a new ConfigUtil import. I left those as they were.)

COMMANDS RUN:
- Read-only greps of core and modules/spark.
- `XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt -batch check`. The first run failed scalafmtCheck on Configuration.scala, because my scaladoc edits needed reformatting. The sparkAnalytics check also reported "1 files must be formatted", which I did not touch.
- `sbt -batch core/scalafmt`. It reformatted 1 file.
- `sbt -batch check` again. It passed.

TEST RESULTS: The final `sbt check` passed. The output I captured shows three "Passed: Total" lines, one of which is core's (the filter dropped the project labels):
- Passed: Total 279, Failed 0, Errors 0
- Passed: Total 191, Failed 0, Errors 0
- Passed: Total 201, Failed 0, Errors 0
- "Test marker updated after 9 passing test tasks"
- "[success] Total time: 633 s"
I did not capture which total belongs to core alone, and I did not run `core/test` separately.

VALIDATION RESULTS: This is a documentation-only change, so no red test is required and none was added. No key was removed or renamed, and the parse, validation and env overrides are untouched. The sparkAnalytics scalafmtCheck complaint did not recur in the passing run, even though I never formatted modules/spark.

Exact before and after text:

1. SparkConfig scaladoc (Configuration.scala, around line 208)
Before:
`*   - checkpointInterval: iterations between checkpoints of iterative algorithms.`
After:
```
*   - checkpointInterval: GraphX Pregel's checkpoint interval
*     (`spark.graphx.pregel.checkpointInterval`). Only job 4 (connected components, GraphX) uses
*     it. Jobs 5, 6 and 8 (BFS paths, label propagation, k-core) checkpoint every step regardless
*     of this value.
```

2. scholarchain-defaults.conf (around line 118)
Before: `# Iterations between checkpoints of iterative algorithms.`
After:
```
# GraphX Pregel's checkpoint interval (spark.graphx.pregel.checkpointInterval). Only job 4
# (connected components, GraphX) uses it. Jobs 5, 6 and 8 (BFS paths, label propagation,
# k-core) checkpoint every step regardless of this value.
```

3. checkpointDir doc: left unchanged. Iterative.scala sets `ctx.checkpointDir` for jobs 5, 6 and 8 and the pipeline. ComponentsJob.scala line 79 calls `setCheckpointDir(ctx.checkpointDir)` for job 4. RunContext.scala line 107 describes it as "Directory for iterative-algorithm checkpoints of this run". The existing doc is therefore true.

4. scholarchain-defaults.conf `algorithms` block
Before: `# PROVISIONAL bridge and community algorithm parameters.`
After: that line stays (PROVISIONAL is still accurate for the other bridge and community keys), followed by:
```
# NOT READ by Phase 6 Spark: algorithms.community.maxIterations (Spark reads
# spark.labelPropagation.maxSteps for communities) and algorithms.bridge.maxPathLength (Spark
# reads spark.paths.maxHops for path length). Both legacy keys are kept, parsed and validated.
```

5. Configuration.scala, which had no docs on these two records before. Added:
- `/** `maxPathLength` is not read by Phase 6 Spark; Spark reads `spark.paths.maxHops`. */` above `BridgeConfig`
- `/** `maxIterations` is not read by Phase 6 Spark; Spark reads `spark.labelPropagation.maxSteps`. */` above `CommunityConfig`

Other PROVISIONAL markers (windows, ER band, Hadoop caps) are untouched.

ASSUMPTIONS: The "PROVISIONAL" marker stays on the shared algorithms comment because the other keys in those blocks are still provisional.

RISKS: The check run took 633 s. During the first wait I started a helper background loop (task bd2ly6u9u). It was only waiting on the sbt output file and has completed. The sbt check task bqsluho90 also completed. No background task is still running.

MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: none. One of my Bash calls, an `ls` of `.claude/.last-test-run`, was blocked by guard rule M1. I did not retry it, and the marker was updated by sbt's own `markTestRun`.
BLOCKED-ON EVIDENCE: none.
NEXT GATE: The spark-engineer wave S1 follows. Code-reviewer review of N3 after that.

Contract changes: none (no record, schema version or wire format changed).
Stable ID formulas: unchanged.
Configuration keys: documentation changed only for spark.checkpointInterval, algorithms.community.maxIterations and algorithms.bridge.maxPathLength. No key was added, removed or renamed.
