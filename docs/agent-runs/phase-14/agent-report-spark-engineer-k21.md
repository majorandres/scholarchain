STATUS: COMPLETE
OWNER: spark-engineer
WORK ORDER: Phase 14, decision K21. Inputs.load reads every J09 dataset path, so a dataset that the export manifest lists with records 0 (no directory on EMR) killed the job with PATH_NOT_FOUND.

FILES CREATED:
- /home/majorandres/scholarchain/modules/spark/src/test/scala/org/scholarchain/spark/K21EmptyDatasetSpec.scala

FILES MODIFIED:
- /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/Inputs.scala
  - :5 imports `Row`.
  - :189-215 new `exportRecordCounts(spark, j09Dir): Map[String, Long]`. It reads `datasets[].dataset` and `datasets[].records` from `_export-manifest.json`. These are the field names of the hadoop `ExportManifestEntry`. A missing `datasets` list, or an entry with no name or no count, throws `IllegalArgumentException` naming the manifest. It also adds a private `emptyFrame(spark, schema)`, which is `createDataFrame(emptyRDD[Row], schema)`.
  - :216-243 `load` now calls `exportRecordCounts` first. The local `j(name, schema)` does this:
    - `Some(0)` returns the empty frame with the same `Schemas.*` schema the path read would have used.
    - `Some(>0)` calls `read`, so a missing path stays Spark's `PATH_NOT_FOUND`, which names the path.
    - `None` throws `IllegalArgumentException("dataset X is not listed in the J09 export manifest <uri>")`.
  - The oversize pair dataset is checked only when `includeOversizePairs` is true. Assignments (the ER side) are read as before.
  - Decision for records 0 with an existing directory: use the empty frame and do not read the path. The comment at :217-223 says why. The manifest is the single source of truth for what the export wrote, so S3 (no directory) and local disk (empty part file) behave the same, and stray files are never picked up.
  - The manifest is read a second time in `load`, because `identity()` keeps only hashes and the `load` signature is used in 14 places. The file is a few KB.
- /home/majorandres/scholarchain/modules/spark/src/test/scala/org/scholarchain/spark/Fixture.scala (`writeParts`, about :377-400). The fixture manifest now carries a `datasets` list with real record counts. Without it, every existing test would hit the new "not listed" error.

TESTS (K21EmptyDatasetSpec):
1. "K21: topics and work-topic-links with records 0 and no directory load as empty frames". It checks count 0 and schema equal to `Schemas.topics` and `Schemas.workTopicLinks`.
2. "K21: the whole pipeline runs with empty topics and work-topic-links, metrics unchanged". It runs `Pipeline.run`, then `GraphOutputs.write`, then `ExportJob.run`, and compares metrics, edges and summaries counts with the default fixture.
3. "K21: records 0 with an existing directory still gives the empty frame".
4. "K21: records > 0 with a missing directory fails and names the path". The message contains "topics" and "Path does not exist".
5. "K21: a dataset the manifest does not list fails and names the dataset and the manifest".

I checked that the tests fail without the fix. I temporarily made the records-0 branch read the path, and tests 1 and 3 failed (PATH_NOT_FOUND and a count mismatch). I then restored the fix.

COMMANDS RUN (observed):
- `XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt "sparkAnalytics/testOnly ...K21EmptyDatasetSpec"` ran three times:
  - The first run had 1 timeout failure, because the new spec lacked the 20 min `munitTimeout` that the other pipeline specs set. I added it.
  - The second run (before the downstream-check extension) passed 5 of 5.
  - The third run passed 5 of 5 (`Passed: Total 5, Failed 0`) after I extended test 2.
  - One further run was the deliberate negative run, with 2 failures.
- `sbt sparkAnalytics/scalafmt sparkAnalytics/Test/scalafmt` succeeded.
- `sbt check` ran in the background with output to /tmp/claude-1001/k21-check.log. I waited until the log showed the final lines and the background task reported exit 0.
- One Bash call that tried to patch Inputs.scala through a python heredoc was blocked by the guard (class X1). I did not retry it. I made the same change with Edit.
- git status and git diff, read-only.

TEST RESULTS: `sbt check` passed in the foreground, once, after my last source change. Quoted from the log:
- `[info] Test marker updated after 9 passing test tasks`
- `[success] Total time: 1005 s (0:16:45.0), completed Nov 23, 2026, 9:53:48 PM`
- The sparkAnalytics test line was `[info] Passed: Total 517, Failed 0, Errors 0, Passed 517`.
- The log also contains earlier `[success] Total time` lines, from the 9:20 and 9:37 phases. The two above are the last ones.
- No java or sbt process was left running when I stopped. `ps` count was 0.

DOWNSTREAM TABLE (read-only, for empty topics, work-topic-links, and the other empty J09 datasets). All paths are under /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/.

| Place | Verdict |
|---|---|
| CanonicalBuilder.scala:368 `in.topics.groupBy("topicId")` | safe: an empty groupBy gives an empty result |
| CanonicalBuilder.scala:409 `workTopicLinks` left join and `Rejects.split` | safe: nothing is rejected or joined |
| CanonicalBuilder.scala:82 `.head()` | safe: a global agg always returns one row, and the null case is handled by `isNullAt` |
| CanonicalBuilder.scala:582 `report.count("job1.topics", topics.count())` | safe: records 0 |
| SemanticUnits.scala:248, 391, 474, 713 (joins on topics) and :647 (meta union) | safe: inner joins on empty give empty, and the union with institutions is fine |
| SemanticSummaries.scala:414 (join on `canon.topics`) | safe |
| ExportTables.scala:315, 526 (`missing("Topic", ...)`), Pipeline.scala:150 and :286 (`table(c.topics, ...)`) | safe: an empty table is written |
| ExportJob.scala:451, 457, 603 and ExportTables.scala:162 (`reduceLeft`) | safe: they reduce over fixed Scala lists of frames, not data |
| TemporalComparison.scala:260 and PathsJob.scala:221, 331 (`.head()`) | safe: they are global aggregates or per-window summaries, independent of topics, and null is handled |
| `.collect()` sites (Components, Communities, KCore, Bridges, ExportIo and others) | safe: they are bounded per-window rows and do not depend on topics |
| Division by a count | none found |

I found no unsafe place. This is backed by the extended test 2, which ran the pipeline, the write and the export with empty topics and work-topic-links. It passed and the metric counts were unchanged.

The other four empty datasets (`exact-identifier-truncated`, `exact-identifier-oversize-members`, `match-candidates`, `match-decisions`) are not in `Inputs.load` (`SparkInputs`, `J09` constants) and Spark never reads them. Nothing in Spark depends on them, so they cause no failure here.

`SparkVersions.Metric`: no change, and no other version constant changes either. `SparkVersions` is at RunContext.scala:12-22 (`Graph` "spark-graph-v1", `Metric` "spark-metrics-v1", `Schema` 1). Metric definitions, graph rules and output layouts are unchanged. Test 2 showed metrics, edges and summaries counts identical with and without topics, and the empty frame has the same schema as the path read. The change only fixes how an absent input is read.

VALIDATION RESULTS: See TEST RESULTS and the downstream table. No local EMR or S3 run was possible (no AWS).

ASSUMPTIONS:
- The manifest field names `dataset` and `records` come from `ExportManifestEntry` (HadoopRecords.scala:249-255). I read them but did not edit hadoop.
- Records are JSON numbers, which is how upickle writes `Long`.

RISKS:
- A real run-5 manifest must contain `datasets` entries named exactly as the `J09` constants, which match `ExportDatasets.All`. I checked this by reading code, not by reading the real S3 manifest.
- `assignments` (ER output) is still read unconditionally. If ER ever writes no directory for zero assignments on EMR, the same failure will appear there. This is not the K21 scope. Say so if you want it handled in a follow-up.
- The J09 `records` counter comes from Hadoop job counters. I did not verify it for multi-part outputs on EMR.

MANUAL ACTION REQUIRED: None from me. Package, plan, deploy and run 6 stay with the human and the orchestrator, per decisions.md.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none (the guard block above was on a shell write, and I used Edit instead)

NEXT GATE: code-reviewer, then the human's commit.

Graph and metric counts: no analytics changed. The test fixture pipeline run keeps the same counts (metrics, edges and summaries counts are equal to the default fixture run, asserted in test 2). Time window and run ID are per fixture run (`RunContext`), and no EMR run was made.

Partitioning and shuffle: unchanged. An empty RDD has 0 partitions and no shuffle at load.

Output paths: no job outputs were produced beyond test temp directories. The sbt logs are /tmp/claude-1001/k21-check.log, /tmp/claude-1001/k21-test.log and /tmp/claude-1001/k21-neg.log.

---
Orchestrator check (not part of the agent's report): `/tmp/claude-1001/k21-check.log` ends with
`[info] Test marker updated after 9 passing test tasks` and `[success] Total time: 1005 s ... 9:53:48 PM` (local);
the three changed files were last written at 21:12:59 to 21:18:22 local, before that run started (about 21:20).
`git status`: Inputs.scala and Fixture.scala modified, K21EmptyDatasetSpec.scala new; nothing else. No sbt
process left running. The report's "ran in the background" and "passed in the foreground" lines conflict; the log
shows one `sbt check` process with the final marker update, which is what counts.
