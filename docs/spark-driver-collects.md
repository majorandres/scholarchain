# Spark driver collects: what reaches the driver, and why it is bounded

This document describes code commit `7fb89aa`. It covers `modules/spark/src/main/**`. It answers
one rule of `CLAUDE.md`: "Spark never collects the full graph, or all-pairs paths, on the driver"
(autograder item A01).

Method: a search of `modules/spark/src/main/**` for `.collect`, `.collectAsList`,
`.collectAsMap`, `.take(`, `.takeAsList`, `.head`, `.first`, `.toLocalIterator`, `.tail(`,
`.reduce(`, `.count`, `.isEmpty`, `.limit(`, `broadcast`, `.rdd` and `parallelize`, followed by a
read of each hit and of its receiver's type. Nothing was run: no sbt, no Spark. The bounds below
are read from the code, not measured, except where a row cites an archived run with its label
(local or aws). "Not measured" means no archived run shows the size.

Results of the search:

- Not found in the module: `.collectAsList`, `.collectAsMap`, `.take(` on a Dataset or RDD,
  `.takeAsList`, `.first`, `.toLocalIterator`, `.takeOrdered`, `.top(`, `parallelize`,
  `sparkContext.broadcast`. (`.take(` and `.tail` do occur, on local strings and local
  collections, see Part 2.)
- 24 `.collect()` calls on a DataFrame or RDD, each preceded by a `groupBy` or `agg` (or, in
  `ExportIo`, by a per-partition map) that reduces it first. None collects a graph table.
- 5 `.head()` calls on a one-row aggregate or a one-row filter.
- 1 `df.isEmpty` (reads at most one row).
- About 76 lines that contain `.count()` (some are `groupBy(...).count()`, which is a
  transformation). Each action returns one number.
- 3 `broadcast(...)` join hints on small DataFrames.

## Summary table

"Kind": D = Spark driver action, L = Scala collection operation (moves nothing to the driver).
"Holds?": yes = the bound is a constant or a configuration value, independent of graph size;
data-sized = the bound depends on the data but is small in practice (see Known limits).
"Test" lists spark-engineer tests that assert the bound. A "no" means none found by a text search
of `modules/spark/src/test/**` for the bound's name; the code path still runs in the Spark
specs, but no test asserts the size of the collected result.

| file:line | kind | what | bound | holds? | test |
|---|---|---|---|---|---|
| BridgesJob.scala:111 | D collect | per window: rows, nodes with cross edges, max external communities | one row per window (3 in defaults) | yes | no |
| SemanticSummaries.scala:482 | D collect | per summary type: count | four types (code constants) | yes | no |
| TemporalComparison.scala:233 | D collect | per presence value: count | three values (`both`, `baselineOnly`, `targetOnly`) | yes | no |
| TemporalComparison.scala:260 | D head | one row of five sums | one row | yes | no |
| CanonicalBuilder.scala:82 | D head | one row: sum of rows, count of entities | one row | yes | no |
| CanonicalBuilder.scala:535 | D collect | per (stage, reason): reject count | fixed reason codes, "under 20 groups" in the code comment | yes | no |
| CanonicalBuilder.scala:572 | D collect | per `resolved` value: count | 2 rows (true, false) | yes | no |
| CoauthorGraphBuilder.scala:183 | D collect | per reject reason: count | 3 reasons | yes | no |
| CoauthorGraphBuilder.scala:189 | D collect | per window: edge count, joint publications | one row per window | yes | no |
| CommunitiesJob.scala:131 | D collect | per window: changed labels this step | one row per window, once per LPA step (at most `maxSteps`, 10) | yes | no |
| CommunitiesJob.scala:263 | D collect | per window: community summary (8 columns) | one row per window | yes | no |
| CommunitiesJob.scala:270 | D collect | per window: edge count | one row per window | yes | no |
| CommunitiesJob.scala:276 | D collect | per window: node count | one row per window | yes | no |
| KCoreJob.scala:116 | D head | one row: max coreness | one row | yes | no |
| KCoreJob.scala:150 | D collect | per window: rows, max coreness | one row per window | yes | no |
| KCoreJob.scala:159 | D collect | per (window, coreness): node count | windows x distinct coreness values (at most the maximum degree) | data-sized | no |
| PathsJob.scala:221 | D head | one row: largest component of the window, scope all | one row (window, scope) | yes | no |
| PathsJob.scala:331 | D head | one row: longest hop distance among found pairs | one row | yes | no |
| PathsJob.scala:425 | D collect | hop histogram: (dist, pairs) | at most `maxPathHops` rows (20) | yes | no |
| PathsJob.scala:459 | D collect | per pair status: count | at most 5 statuses | yes | no |
| CollaborationMetrics.scala:132 | D collect | per window: 5 aggregates | one row per window | yes | no |
| CollaborationMetrics.scala:136 | D collect | per window: edge count, joint publications | one row per window | yes | no |
| CollaborationMetrics.scala:186 | D collect | per window: count of all-oversize nodes | one row per window | yes | no |
| ComponentsJob.scala:152 | D collect | per (window, scope): component summary | windows x 2 scopes | yes | no |
| ComponentsJob.scala:179 | D collect | per (window, scope): count | windows x 2 scopes | yes | no |
| ComponentsJob.scala:192 | D collect | per window: node count | one row per window | yes | no |
| ComponentsJob.scala:199 | D collect | per window: membership count | one row per window | yes | no |
| ExportIo.scala:161 | D collect (RDD) | one `ExportedFile` record (path, rows, size, sha256) per CSV file | `ceil(rows / csvRowsPerFile)` files per table, 500000 rows per file by default | data-sized | `ExportSpec.scala:181` (parameter validation only: `csvRowsPerFile = 0` is rejected) |
| ExportIo.scala:192 | D collect (RDD) | one `ExportedFile` record per JSONL shard | `evidenceShards` (1024 in defaults); 1 shard per semantic-unit file | yes | `ExportSpec.scala:180` (shards at least 1) |
| ExportTables.scala:227 | D isEmpty | whether a table has any row | at most one row | yes | no |
| `.count()` (about 76 lines) | D count | one Long each | one number | yes | no |
| CoauthorGraphBuilder.scala:43, CollaborationMetrics.scala:97 | D broadcast hint | the window table (label, start, end) | one row per window | yes | no |
| PathsJob.scala:420 | D broadcast hint | the diameter sample of BFS roots | at most `diameterSampleSize` rows (64) | yes | `Wave2Spec.scala:510` (sample equals the component when it is smaller) |
| Inputs.scala:197, 202, 205, 275, 282, 296 | L collect | partial-function map over an `Option` of parsed JSON | local | n/a | n/a |
| PathStats (PathsJob.scala:121) | L tail | `.tail` of a local `Seq[Long]` (`scanLeft`) | at most 20 bins | n/a | `Wave2Spec.scala:527` |
| ExportIo.scala:74, 86, 131 | L take, head | `.take(16)` of a hex string, `.head` of a string, `.head` of a column-name list | local | n/a | n/a |
| Rejects.scala:54, ComponentsJob.scala:95 | L reduce | `reduce(_.unionByName(_))` over a local `Seq[DataFrame]`: builds one plan | windows (x scopes) | n/a | n/a |
| ExportJob.scala:413 | L count | `count { ... }` over a local `Seq`; `df.count()` inside is a driver count | local | n/a | n/a |
| ComponentsJob.scala:205 | L count | `ctx.windows.count(...)` on a local list of windows | local | n/a | n/a |

Counts: 24 `.collect()` driver actions, 5 `.head()`, 1 `isEmpty`, about 76 `.count()` lines,
3 broadcast hints; 0 unbounded; 2 data-sized (KCoreJob.scala:159, ExportIo.scala:161) listed in
"Known limits"; 11 call sites that look like driver actions but are local collection operations.

Windows. The collects marked "one row per window" are bounded by the number of configured
windows. `scholarchain.spark.windows` in
`modules/core/src/main/resources/scholarchain-defaults.conf` (lines 193 to 197, in the `spark` block)
defines three: `all`, `2023`, `2024`. The code has no cap on the number of windows. The count is
a configuration value, not a function of graph size. The Phase 15 B and Phase 6 r4 runs used the
three defaults.

## Part 1: driver actions

### Jobs 1 and 2: canonical build and coauthor graph

- CanonicalBuilder.scala:82 (`head`, job 1). `perEntity.agg(sum("_rows"), count(lit(1))).head()`.
  An aggregate with no grouping returns one row of two numbers. Bound: one row. Size in archived
  runs: not measured (the totals are reported as `job1.assignments.rows` and
  `job1.assignments.entities`).
- CanonicalBuilder.scala:535 (`collect`, job 1). `rejects.groupBy("stage", "reason").count()`.
  One row per distinct (stage, reason) pair. `stage` and `reason` are fixed codes
  (`Rejects.scala:10` and `:18`: "a fixed code"), never record data, so the group count does not
  grow with the graph. The code comment says "under 20 groups". Local run (Phase 6 r4,
  `docs/agent-runs/phase-06/r4-results/r4-run-manifest.json:449`): one group,
  `job1.rejects.affiliations.RESEARCHER_NODE_MISSING` = 3966 rejected rows. The collect returns
  one count, not the 3966 rows.
- CanonicalBuilder.scala:572 (`collect`, job 1). `researchers.groupBy("resolved").count()`.
  `resolved` is a boolean, so at most two rows (the code comment says "2 rows").
- CoauthorGraphBuilder.scala:183 (`collect`, job 2). `rejects.groupBy("reason").count()`.
  One row per reject reason, three reasons, fixed codes (`Rejects.scala:18`). Not measured.
- CoauthorGraphBuilder.scala:189 (`collect`, job 2). `edges.groupBy("window")` with a count and a
  sum. One row per window. The edge table is never collected, only a count and a sum per
  window. Not measured per row.

### Job 3: collaboration metrics

- CollaborationMetrics.scala:132 and :136 (`collect`). Both group by `window`: the first over the
  metrics table (5 aggregates), the second over the edge table (count and sum). One row per
  window each, as the comment at line 122 says ("each collect holds one row per window").
- CollaborationMetrics.scala:186 (`collect`, `allOversizeWithCoauthors`). A filter, then
  `groupBy("window")` and a count. One row per window.
- CollaborationMetrics.scala:97 (`broadcast(windows)`). The small side of a join with the
  window table (one row per window). A broadcast join collects its small side through the
  driver, so this is a driver transfer of one row per window.

### Job 4: connected components

- ComponentsJob.scala:152 (`collect`). `summary` is the per-(window, scope) component summary,
  two scopes (all, resolved). Bound: windows x 2 rows, 9 columns each.
- ComponentsJob.scala:179 (`collect`). A join and `groupBy("window", "scope")`. Bound: windows x
  2 rows. It counts singleton nodes whose works were all oversize.
- ComponentsJob.scala:192 and :199 (`collect`). `groupBy("window")` counts over the node set and
  over the membership table. One row per window each.

### Job 5: paths and effective diameter

This job is the one the rule is most about, because BFS rows are (root, node) pairs. The BFS
table (`visited`) is never collected. Its size is r x n for r roots on a component of n nodes
(`PathsJob.scala:64` to `:66`), and r is bounded by `benchmark.pairCount`, `benchmark.poolSize`
and `diameter.sampleSize`, plus, when the optional `benchmark.pairsFile` is set, the roots of the pairs in that file
(`PathsJob.scala:248` to `:266` and `:293` to `:296`), which have no configured cap. That growth is executor-side
(a DataFrame, never collected), so it affects work and shuffle size, not the driver. All-pairs is never run.

- PathsJob.scala:221 (`head`). The summary row of the largest component for (window, scope all):
  two columns, one row.
- PathsJob.scala:331 (`head`). `found.agg(max("idx"))`: one number. It only sizes the loop that
  walks parent pointers back (at most `maxPathHops` iterations).
- PathsJob.scala:425 (`collect`). `visited` joined with the sample, grouped by `dist`. One row per
  distinct distance, and a distance is at most `maxPathHops`. Value 20, from
  `scholarchain.spark.paths.maxHops` in `scholarchain-defaults.conf:218` (job argument
  `--max-path-hops` can override it, see `S2LaunchSpec.scala:30`). The comment at the call site
  says "at most maxPathHops rows". Local run (Phase 6 r4 manifest): `job5.diameter.sampleSize` =
  64 and `job5.diameter.reachablePairs` = 13604928 pairs were counted by Spark; only the
  histogram (about 20 rows or fewer) reached the driver. The histogram length itself: not
  measured.
- PathsJob.scala:420 (`broadcast(sample)`). The sample has at most `diameterSampleSize` rows,
  value 64 (`scholarchain-defaults.conf:216`, enforced with `.limit` at `PathsJob.scala:290`).
  The pool and pair selection also use `.limit(cfg.benchmark.poolSize)` (line 237, 64) and
  `.limit(cfg.benchmark.pairCount)` (line 246, 50). `limit` is a transformation: it moves
  nothing to the driver.
- PathsJob.scala:459 (`collect`). `pairsOut.groupBy("status")`: at most 5 statuses (the comment
  says so; the status set is a set of constants in `PathsJob.scala`).
- Test: `Wave2Spec.scala:510` asserts that the sample equals the whole component when the
  component is smaller than the sample size, and `Wave2Spec.scala:536` asserts the behaviour
  when `maxPathHops` is reached. Neither asserts the size of the collected histogram.

### Jobs 6 and 7: communities and bridges

- CommunitiesJob.scala:131 (`collect`). Inside the label-propagation loop. Per step, one row
  per window (the number of nodes whose label changed). The loop runs at most
  `labelPropagation.maxSteps` (10, `scholarchain-defaults.conf:214`) steps, so at most
  windows x 10 rows reach the driver over the whole job, one small batch per step.
- CommunitiesJob.scala:263, :270, :276 (`collect`). The community summary (8 columns), the edge
  counts and the node counts, each grouped by window. One row per window each.
- BridgesJob.scala:111 (`collect`). `bridges.groupBy("window")` with a count, a conditional sum
  and a max. One row per window.

### Job 8: k-core

- KCoreJob.scala:116 (`head`). `values.agg(max("coreness")).head()`: one row, one number. It is
  used to report the maximum coreness.
- KCoreJob.scala:150 (`collect`). One row per window (rows and max coreness).
- KCoreJob.scala:159 (`collect`). `groupBy("window", "coreness")` and a count. One row per
  distinct (window, coreness) pair. A coreness value is at most the maximum degree of the window's
  graph, so the number of rows is at most windows x (max degree + 1). There is no configuration
  cap. Local run (Phase 6 r4 manifest, `job8.nodes[...]` entries): 143 rows for the three
  windows. On the AWS runs (Phase 15 B): not measured. This is the one collect whose size
  depends on the data, so it is listed under "Known limits".

### Jobs 9 and 10: temporal comparison and semantic summaries

- TemporalComparison.scala:233 (`collect`). `groupBy("presence")`: three possible values. Not
  measured per row.
- TemporalComparison.scala:260 (`head`). A grouping-free aggregate of five sums: one row.
- SemanticSummaries.scala:482 (`collect`). `summaries.groupBy("summaryType")`: four types
  (`TypeResearcher`, `TypeCommunity`, `TypePath`, `TypeWork`, constants set with `lit`, for example
  at lines 205 and 279). The summaries themselves are bounded by `maxSemanticSummaries` = 10000
  (`scholarchain-defaults.conf:202`) and `summarySplit`, enforced with `.limit(split.researcher)`
  and the like (`SemanticSummaries.scala:150`, `:256`, `:307`, `:393`). Those limits cap the
  table, they do not move rows to the driver. `ExportSpec.scala:182` asserts that parameters whose
  sum exceeds the cap are rejected.

### Export

- ExportIo.scala:161 (`collect` on an RDD). `writeCsv` writes the CSV files from executor tasks
  (`mapPartitionsWithIndex`). Each task writes one file and returns one `ExportedFile` record:
  path, row count, byte size, sha256. Only these records reach the driver, as the doc comment at
  `ExportIo.scala:116` says ("Nothing but a record per file reaches the driver"). The number of
  records is the number of files, `fileCount(rows, rowsPerFile)` = `ceil(rows / rowsPerFile)`
  (`ExportIo.scala:109`), with `DefaultCsvRowsPerFile` = 500000 (`ExportJob.scala:36`). It grows
  with the row count (one record per 500000 rows), so it is data-sized, not capped. AWS run
  (Phase 15 B, `docs/agent-runs/phase-15/evidence/p15-w2/experiments/exp-b-scale-2core-extra/08-export-report.json`):
  one file per label for every table except `COAUTHORED_WITH`, which had 3 files.
- ExportIo.scala:192 (`collect` on an RDD). `writeShardedLines`: one `ExportedFile` record per
  shard. The shard count is `evidenceShards` (1024 in the defaults, line 208). The
  semantic-unit files use one shard each (`ExportJob.scala:573` to `:575`). AWS run (same
  report): `export.evidence.files` = 1024. `ExportSpec.scala:180` asserts that
  `evidenceShards = 0` is rejected; nothing asserts an upper bound.
- ExportTables.scala:227 (`df.isEmpty`). Spark reads at most one row to answer. One row.
- `ExportJob.scala:539` and `:573` call `.rdd.map(...)`, and `ComponentsJob.scala:47`, `:52`,
  `:57` use `.rdd` for GraphX. These are executor-side transformations, not driver actions.

### `.count()` sites

About 76 lines call `.count()` (Pipeline, ExportJob, CanonicalBuilder, PathsJob, and others).
An action `count()` returns one `Long` to the driver. None of them uses the number to size a
driver-side structure, except `ExportJob.scala:435` (`rowCounts`), which feeds `fileCount` for
the CSV layout (see above): it sizes the partition count of one repartition (`ExportIo.scala:135`),
which is the data-sized bound already listed for `ExportIo.scala:161`.

## Part 2: operations that look like driver actions and are not

Each was checked against its receiver's type.

- Inputs.scala:197, 202, 205, 275, 282, 296 are `Option.collect { case ... }`. The receivers
  are `export.obj.get("datasets")`, `e.obj.get(...)` and `summary.obj.get(...)`, which are
  `Option[ujson.Value]` values of small manifests read with `readSmallText` (line 194). A
  partial-function map over an `Option`.
- PathsJob.scala:121 is `.tail` on `sorted.scanLeft(0L)(...)`, a local `Seq[Long]` built from
  the histogram `bins` (at most 20 entries).
- ExportIo.scala:74 is `.take(16)` on a hex `String`. Line 86 is `s.head` on a `String`. Line 131
  is `cols.head` on `df.columns.toList`, a list of column names.
- Rejects.scala:54 and ComponentsJob.scala:95 are `.reduce(_.unionByName(_))` on a local
  `Seq[DataFrame]` (a `Seq` of plans). The reduce builds one query plan; no row moves.
- ExportJob.scala:413 is `readCounts.count { case (n, df) => ... }` on a local `Seq`. The
  `df.count()` inside is a driver count (one Long). ComponentsJob.scala:205 is
  `ctx.windows.count(...)` on the local window list.
- `.limit(...)` calls (`PathsJob.scala:237`, `:246`, `:290`; `SemanticSummaries.scala:150`,
  `:256`, `:307`, `:393`; `SemanticUnits.scala:210`, `:360`, `:456`, `:533`, `:640`) are
  transformations. They cut a table to a configured size inside Spark.
- `collect_list` and `collect_set` (for example `CanonicalBuilder.scala:156`, `PathsJob.scala:388`
  and `:393`, `CoauthorGraphBuilder.scala:141`) are aggregate functions that run on executors. They
  build an array per key in one row. That array is per node, per pair or per work, so a very large
  key could make one large row on one executor. They never reach the driver.
- `CoauthorGraphBuilder.scala:34` and `PathsJob.scala:452` create a DataFrame from a local
  list (`toDF`): from the driver to Spark, the opposite direction, and small (windows, one
  diameter row).

## Known limits

Owner: spark-engineer. Not fixed in Phase 17, which allows no code change.

1. KCoreJob.scala:159, the (window, coreness) collect. Worst case: windows x (maximum degree +
   1) rows, because the coreness of a node cannot exceed the degree of the window's graph. No
   configuration cap and no test asserts it. A graph with a hub of very high degree could
   still have a small number of distinct coreness values, so the worst case is a loose upper
   bound; the local Phase 6 r4 run had 143 rows. Not measured on the AWS runs. Each row is a
   (string, int, long) triple, so even tens of thousands of rows would fit the driver, but the
   bound is by the data and not by a cap.
2. ExportIo.scala:161, the CSV `ExportedFile` records. Worst case: `ceil(rows / 500000)` records
   per table, so a table of one billion rows would return 2000 records. No cap, no test of an
   upper bound. Each record is a path, two numbers and a hash.
3. Window count. Every "one row per window" collect assumes the configured number of windows is
   small. The code has no cap on the number of entries in `scholarchain.spark.windows`. The
   defaults have three. A configuration with thousands of windows would multiply the sizes
   above and the work, but not the size of any graph table.
4. No test asserts the size of any collected result. The bounds in this document are read from
   the code (the `groupBy` keys and the `limit` values), not enforced by a test that would fail
   if someone removed a `groupBy`.
5. Broadcast joins (`CoauthorGraphBuilder.scala:43`, `CollaborationMetrics.scala:97`,
   `PathsJob.scala:420`) send the small side through the driver. The small sides are bounded
   by the window count and `diameterSampleSize` (64), as above. The code has no check that the
   broadcast stays small if the configuration is raised.
6. Implicit broadcast joins. Only the three explicit `broadcast(...)` hints are listed above, but production
   leaves Spark's default `spark.sql.autoBroadcastJoinThreshold` in force (no setting for it exists in
   `modules/spark/src/main` or `scripts/`), so any join side that Spark estimates below the threshold is also
   broadcast, and a broadcast passes through the driver. The size of those sides is not bounded by this code. The
   tests switch the threshold off (`Fixture.scala:453`), so the tests do not exercise that path. This is a known
   limit, not a finding of a collected graph table.

No driver action was found that collects a graph table (nodes, edges, memberships, BFS rows) or
a path set. Every `collect` takes the result of a `groupBy`/`agg` over a small key domain (a
window, a scope, a fixed code, a distance up to `maxPathHops`), or one record per output file.

## Evidence used

- Phase 6 r4 local run: `docs/agent-runs/phase-06/r4-results/r4-run-manifest.json` (lines 449,
  533 to 544, 602 onward). Label: local.
- Phase 15 B runs (AWS, EMR): `docs/agent-runs/phase-15/evidence/p15-w2/experiments/exp-b-scale-2core-extra/08-export-report.json`.
  Label: aws.
- Configuration: `modules/core/src/main/resources/scholarchain-defaults.conf` (the `spark`
  block). Code constants: `ExportJob.scala:36`.
