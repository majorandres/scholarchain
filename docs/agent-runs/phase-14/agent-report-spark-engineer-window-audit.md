STATUS: COMPLETE
OWNER: spark-engineer
WORK ORDER: Phase 14 gate / Phase 15 planning. Read-only audit of global-window (orderBy without partitionBy) patterns in the exports path and the graph Main path.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: one grep over modules/spark/src/main for Window/zipWithIndex/orderBy/limit/collect patterns. Four sed/grep reads of SemanticUnits.scala, SemanticSummaries.scala, ComponentsJob.scala, ExportJob.scala, Pipeline.scala, Fixture.scala and the core config. No sbt, no AWS.
TEST RESULTS: not run (read-only)
VALIDATION RESULTS: static reading only. The 38-warning explanation (item 2) is an inference. I had no run 8 logs or Spark plans.
ASSUMPTIONS: The research cap (limit values) comes from `summarySplit` in modules/core/src/main/resources/scholarchain-defaults.conf:204: researcher 4000, community 500, path 500, work 4000, topicInstitution 1000. I did not check whether the run's config overrides these (scholarchain.conf:163 reads env overrides).

RISKS: see classification below.

## 1. Window specs with orderBy and no partitionBy

All 9 are the same shape: `X.orderBy(keys).limit(N).withColumn(rank, row_number().over(Window.orderBy(keys)))`. The rank is a 1..N selection rank, assigned after a top-N cut.

Exports path, modules/spark/src/main/scala/org/scholarchain/spark/SemanticUnits.scala. ExportJob.scala:555-569 calls `SemanticUnits.build`.
- :211 `selectResearchers`. Rank by weightedDegree desc, nodeId. Cut at researcherLimit (4000). It also yields the author set that the paper units select works from.
- :361 communities. Rank by the `order` keys, cut at communityLimit (500).
- :457 works. Cut at workLimit (4000).
- :534 collaboration paths. Cut at pathLimit (500).
- :643 topic and institution. Per-kind ranks come first at :635, which is partitioned by `kind` and is fine. Then `orderBy(rank, kind desc, entityId).limit(1000)`, and a global `selectionRank` window over those 1000 rows.

Graph Main path, SemanticSummaries.scala. Pipeline.scala:108 runs it as job10. It has the same pattern, with caps from `ctx.params.summaryListSize` and `split`:
- :153 researchers, cap 4000.
- :259 communities, cap 500.
- :310 paths, cap 500.
- :396 works, cap 4000.

Not warning sources:
- ComponentsJob.scala:46-49 does `orderBy("nodeId").rdd.zipWithIndex`. This is a global sort and index, not a Window. A global orderBy uses range partitioning and `zipWithIndex` runs a small job over the partition sizes. It is distributed, with no single-partition step. It sees every node of every window and scope.
- PathsJob.scala:236-246 and :289 use orderBy plus limit, which is TakeOrderedAndProject (a bounded top-N, no window).
- ExportIo.scala:161-194 uses driver-side sortBy over file listings, which is small.
- No `monotonically_increasing_id` or `repartition(1)` appears anywhere in modules/spark/src/main.
- The partitioned windows at SemanticUnits.scala:155-156, SemanticSummaries.scala:69-70 and SemanticUnits.scala:635 are fine.

## 2. Why 38 warnings (inferred)
Spark logs the WindowExec warning each time it plans a window with no partition spec, not once per window. The exports path has 5 global windows in SemanticUnits and 4 more in SemanticSummaries if they are re-evaluated. Each result is `keep()`-persisted (SemanticUnits.scala:141), but a persist plans and materializes once, and every distinct query that embeds an uncached ancestor plan re-plans it. The ExportJob driver runs many separate actions over the unit sets: the per-unit-type counts and uniqueness and reference checks at ExportJob.scala:600-633, the CSV writes, and the row counts at :435 and :413. Several of these sub-plans embed the selection (the researcher selection feeds the works and paths selection, the `selMem` join, and the topic and institution joins). 38 is therefore roughly 5 windows times 6 to 8 plannings. That is inferred from code shape, not measured. A way to confirm it is to count warnings per `selectionRank` plan in the driver log.

## 3. Does each matter at 50k scale?
- Rows through the single task are capped at N (4000, 500, 500, 4000, 1000), not at graph size. Each row is a narrow selection row, with `maxCoauthorWorkIds` the widest column in :211. Even at 50k scale that is well under about 1 MB per window, so there is no OOM risk. The expensive step is the preceding `orderBy.limit`, which is TakeOrderedAndProject and uses a per-partition top-N plus a merge. The full source table is scanned but not shuffled to one task.
- The cost per planning is a small single-partition shuffle (the exchange to one partition), about 1 extra stage and a few tens of milliseconds. The 38 count is log noise, not a scaling problem. Those row counts do not grow with the number of mentions (250,678 at tier-small).
- ComponentsJob zipWithIndex scales with nodes, not rows per task. It is a distributed sort. It sees N nodes per window and scope, with a few nodes per task, and it is fine at 50k.

Smallest fix, if wanted:
- Replace the pattern with `orderBy(...).limit(N)` followed by `.rdd.zipWithIndex` and `toDF`, which is deterministic (the sort is total on nodeId and the other keys) and byte-identical to `row_number` (1-based, so `+1`). That avoids the warning but moves to RDD and needs the schema re-attached.
- Or use `.limit(N).coalesce(1).withColumn(row_number...)`: this does not remove the warning.
- Simplest: leave the windows and filter the log line.

Tests pinning the current output: `selectionRank` is tested through the ExportJob and SemanticUnits golden outputs in modules/spark/src/test. I did not open them (the only hit for Window/zipWithIndex in test is Fixture.scala, which is unrelated Scala `zipWithIndex`). A byte-identical rewrite must keep ranks 1..N with the same tie-breaks (already total: last key is nodeId, workNodeId, entityId or nodeB), so no test should change.

## 4. Classification
- 9 windows in SemanticUnits and SemanticSummaries: LEAVE. Rows are bounded by configured caps (at most 4000), so there is no memory or bottleneck risk at 50k. The warning is noise. The only argument for changing them is log hygiene. If the human wants it, the fix-if-cheap size is about 9 call sites, one small helper `rankTopN(df, order, N)` using `zipWithIndex`, and about 40 lines in total (30 to 60 minutes plus `sbt check`). I do not recommend it before the 50k run. A cheaper alternative is to raise the log level for `org.apache.spark.sql.execution.window.WindowExec` in the job's log4j configuration, which is outside my paths.
- ComponentsJob zipWithIndex: LEAVE (distributed, not a window).
- No must-fix item found. One caveat: if Phase 15 raises `summarySplit` caps greatly (for example above about 1M rows per list), the windows would start to matter. At the defaults they cannot.

MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Orchestrator decides whether to leave the 9 windows (recommended) or route a log-hygiene change. To confirm the 38 count, check the run 8 driver log for per-plan repetition.

Graph and metric counts: none computed (read-only audit). Time window and run ID: run 8, pipeline-89712b4e3e39-20261124T233146Z, as given in the work order. No new metrics.
Partitioning and shuffle: the global windows run in one partition (a single-partition exchange) over at most the cap rows. The upstream top-N is a TakeOrderedAndProject.
Output paths: none written.

---
Orchestrator notes (not part of the agent's report):
- Conclusion for Phase 15: the 38 "No Partition Defined for Window" warnings come from 9 global `row_number` windows
  applied after a top-N cut. They see at most the configured caps (4000, 500, 500, 4000 and 1000 rows), not
  graph-sized data, so they are not a scale risk at 10k or 50k. Recommendation: leave them. They are recorded as
  known log noise in the Phase 15 plan. They are revisited only if Phase 15 raises the `summarySplit` caps by orders
  of magnitude.
- The agent's claim that the caps bound the window input was checked against its file:line citations, not by
  running anything. The run-8 export counts (researcher-profile 4000, paper-abstract 4000, collaboration-community 500,
  topic-institution 1000) are consistent with the caps. collaboration-path had 50 lines, under its cap of 500.
