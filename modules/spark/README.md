# modules/spark: graph construction and analytics (Phase 6)

Owner: spark-engineer. sparkAnalytics is Scala 2.12.18 and runs on EMR 7.14.0 (Spark 3.5.8). Spark and
GraphX are `Provided` `_2.12` dependencies. Core is included by source (decision P2-1). Package
`org.scholarchain.spark`.

This file documents what exists after repair-01 of Phase 6 (jobs 1 to 11, and the real-data run on the S1
inputs: see "Local run (wave 3)" below for the command that was run and what it showed). Repair-01 changed
the algorithm parameters (now read from the configuration), the oversize-work labelling, the community
scopes, the benchmark pool and the minor findings; each is marked "(repair-01)" where it appears.
Repair-02 (P6-13, P6-14) changed the oversize rule to per source work, added the invariant
`job3.allOversizeWorksWithCoauthors`, made the command line overrides pass core's bounds, and made the
session test use the session that `Main` builds; each is marked "(repair-02)".

## Inputs (S1) and run identity (S9)

| Input | Path | Used for |
|---|---|---|
| J09 export | `modules/hadoop/target/tier-main-chain/run-a3/j09-graph-candidate-export/snapshot=…/run=…/` | works, author-mentions, author-papers, coauthor-pair-candidates, researchers, venues, topics, institutions, work-topic-links, affiliation-links, `_export-manifest.json` |
| ER resolve output | `modules/entity-resolution/target/resolve-b3d/er-policy-v2/` | `assignments/` and `summary.json` (run ID, policy version, adjudication cache sha256: P5-24 N1) |

Spark never reparses raw data. Every input has an explicit schema in `Schemas` derived from the core
record of the same name, and `RunSpec` checks each schema against the JSON the core record writes. The
readers use `FAILFAST`, so a malformed line fails the job instead of vanishing. The J09
`_export-manifest.json` decides which datasets exist: a listed dataset with records 0 loads as an empty frame
with the dataset's schema, one with records > 0 and a missing path is an error naming the path, and a dataset
the manifest does not list is an error (K21).

The run ID is `sc-run:v1:<sha256>` of: the Spark graph and metric version labels, the J09 run ID and the
sha256 of its export manifest, the ER run ID and policy version, the adjudication cache sha256, and the
text of the `scholarchain.spark` configuration (windows, inclusion rule, comparison, summary split,
benchmark pair count, pool size and pairs file, label-propagation steps, diameter sample, seed) plus the job
parameters (`includeOversizePairs`, `effectiveDiameterPercentile`, `maxPathHops`, `summaryListSize`,
`checkpointInterval`, `maxTeamSize`). It uses no clock, no commit SHA and no output path, so equal inputs
give an equal run ID. The checkpoint directory is a location and is left out. `RunContext.create` is the one
place that builds it. Every job reads the run ID, the windows and the versions from that `RunContext`. The
dataset snapshot (the `snapshot` of the J09 export manifest) is not hashed a second time: the run ID already
hashes that manifest's text.

`run-manifest.json` is written under the run root. It records the inputs (including `datasetSnapshot`), the
ER run ID, the cache hash, the configuration, the graph methods with their parameters and limits
(`methods.<method>.limits`, and `methods.oversizeWorks` for the oversize rule), every output table with its
row count and format, every counter, every invariant with its violation count, and the timing of each job.
`load-manifest.json` is written next to it (see Job 11).

Algorithm parameters (repair-01, P6-05). No algorithm parameter has a Scala default. They come from the
versioned configuration (`scholarchain-defaults.conf`, with `SCHOLARCHAIN_SPARK_*` variables) through
`JobParams.fromConfig`:

| Parameter | Configuration key | Default | Command line override |
|---|---|---|---|
| effective diameter percentile | `spark.diameter.percentile` | 0.9 | `--effective-diameter-percentile` |
| maximum path hops | `spark.paths.maxHops` | 20 | `--max-path-hops` |
| summary list size | `spark.summaries.listSize` | 3 | `--summary-list-size` |
| Pregel checkpoint interval | `spark.checkpointInterval` | 5 | `--checkpoint-interval` |
| benchmark pool size | `spark.benchmark.poolSize` | 64 | none (configuration only) |
| oversize team cap | `hadoop.maxTeamSize` | 50 | none |

The checkpoint interval is a SparkConf setting that Spark reads when the session is created, so `Main` reads
it (from the configuration or the flag) before it builds the session. A flag that overrides a value is part
of the run ID, like the value it replaces. `--include-oversize-pairs` (default off) adds J09's
`coauthor-pair-candidates-oversize` pairs.

## Identity rules (S2)

- A mention maps to `EntityAssignment.canonicalId` only when its match path is on the allow-list of the
  four accepting paths (`exact_id`, `deterministic_bibliographic`, `probabilistic`, `llm_adjudicated`;
  `CanonicalBuilder.AcceptingPaths`). Any other value, including a path that no policy version defines yet,
  fails closed (repair-01, finding 5).
- A mention whose path is `singleton`, `oversize_block_not_compared` or `missing_blocking_key`, or any
  value outside the allow-list, keeps its own mention ID as its node and is marked `resolved=false`. It is
  never merged. A value that core does not define is also counted as an invariant violation,
  `job1.assignments.unknownMatchPath`, so a new path is noticed instead of silently treated as no link.
- A mention with no assignment at all, a work with no assignment, and a canonical work with no work
  record are integrity violations: written to `rejects/`, counted, never dropped silently. There is one
  reject row per author-paper row: a row whose mention and work both lack an assignment is one
  `MENTION_AND_WORK_NOT_IN_ER` row (repair-01, finding 6), so `rejects.total` does not count it twice.
- P5-18 check (`job1.p5_18.canonicalIdsHeldByMoreThanOneCluster`): a resolved canonical ID must have no
  more mention rows than its cluster size, and its members must state one cluster size.
- Self-pairs (both mentions map to one node) are dropped and counted
  (`job2.pairs.selfPairsDropped`). Pair order is canonical: `nodeA` < `nodeB` in byte order
  (Spark compares strings by UTF-8 bytes, the same order as core's `ByteOrder`).

## Windows (S6)

Windows come only from `cfg.spark.windows` (`all`, `2023`, `2024` by default). Inclusion rule
`publication-year`: a work counts in a window when the publication year of its canonical work lies in
the inclusive range. A canonical work takes the smallest year of its source works, and a conflict is
counted (`job1.works.yearConflict`). A work with no year is in no window, not even `all`, and is
counted (`job1.works.withoutYear`, `job2.pairs.withoutYearExcludedFromWindows`). Every edge, metric,
component, community, bridge, coreness and summary row carries its window label (the comparison table
carries both). A work is windowed by one broadcast join with the window table, so it appears once per
window that contains it.

The jobs that need one window (paths, diameter, summary selection) use the widest configured window, the
smallest label among equals (`Iterative.widest`): `all` by default. The manifest says which.

## Jobs

| Job | Class | Output |
|---|---|---|
| 1 canonical tables | `CanonicalBuilder` | researchers, works, authored, venues, topics, institutions, has-topic, affiliated-with, rejects |
| 2 coauthorship graph | `CoauthorGraphBuilder` | `edges` per window, `workPairs`, rejects |
| 3 collaboration metrics | `CollaborationMetrics` | one row per (node, window) |
| 4 connected components | `ComponentsJob` | membership, components, summary |
| 5 paths and diameter | `PathsJob`, `Bfs`, `PathStats` | pairs, steps (evidence), diameter |
| 6 communities | `CommunitiesJob` | membership, communities, cross-edges, summary |
| 7 bridges | `BridgesJob` | one row per (node, window) |
| 8 k-core | `KCoreJob` | coreness per (node, window) |
| 9 temporal comparison | `TemporalComparison` | one row per node of either window |
| 10 semantic summaries | `SemanticSummaries` | bounded summaries with content hash and source IDs |
| 11 exports | `GraphOutputs`, `NeptuneExport`, `LoadManifest` | Parquet layout, Neptune CSV, `load-manifest.json` |

`Pipeline.run` runs jobs 1 to 10 in the order 1, 2, 3, 4, 6, 7, 8, 5, 9, 10 (bridges need communities,
summaries need everything); `GraphOutputs.write` is job 11.

### Job 2 (edges)

`jointPublicationCount` is the number of distinct canonical works in the window that the pair shares.
`firstCollaborationYear` and `lastCollaborationYear` are the smallest and largest of their years in the
window. `supportingWorkIds` lists those works, sorted: it holds one entry per joint publication, so its
size is the pair's own weight, not the size of the graph. Duplicates collapse because the same (pair,
canonical work) can arrive from several source works or from two mentions of one researcher. The edge
ID is `StableIds.coauthorEdgeId(nodeA, nodeB, window, graphVersion)`. `bothResolved` marks edges with no
unresolved end.

### Job 3 (metrics)

Six separate columns, never one score: `publicationCount` (P_r), `distinctCoauthorCount` (C_r),
`totalCoauthorOccurrences` (T_r), `averageCoauthorsPerPaper` (A_r), `maxCoauthorsOnOnePaper` (M_r) with
`maxCoauthorWorkIds`, and `weightedDegree` (W_r), each with `window`, `metricVersion` and `runId`.
Team size is the number of distinct researcher nodes of the canonical work, so two mentions merged by
identity resolution count once. Coauthors on a paper = team size - 1. A_r is `T_r / P_r`, computed from
integers, so it is reproducible. A node with no work in a window has no row for it.

`oversizeWorkCount` (repair-01, P6-03; rule changed in repair-02, P6-13) is a seventh column that is not a
measure: the number of the node's works in the window that are oversize. The rule is per source work, because
Hadoop J07 and J08 apply the cap to each source work's team: a canonical work is oversize only when **every
source work it merges** has more than `maxTeamSize` (`hadoop.maxTeamSize`, 50) distinct author positions in
the J09 author-papers input. Hadoop makes no pair for such a work, so it is in no edge. A canonical work that
merges two source versions of 30 authors each is not oversize even if it has 55 distinct researcher nodes,
because Hadoop made pairs for both versions. The rule, stated in the manifest `methods.oversizeWorks`:
- C_r, W_r and every graph measure (components, communities, bridges, coreness, paths) leave it out;
- T_r, A_r and M_r count it, because they describe the researcher's own works, not the coauthor graph;
- a row with `oversizeWorkCount > 0` therefore has coauthor counts that do not include those works, and its
  summary says how many were left out and why;
- a node whose works in the window are all oversize is a singleton component. Job 4 counts these
  (`job4.singletonsWithOnlyOversizeWorks[window=…,scope=…]`), so a singleton count can be split into nodes
  with no coauthor and nodes whose coauthors were cut by the cap. Job 3 counts the rows with oversize works
  (`job3.metricRowsWithOversizeWorks[window=…]`).

New invariant (repair-02): `job3.allOversizeWorksWithCoauthors[window=…]`, one key per configured window, is
the number of researchers whose works in the window are all oversize while C_r > 0. It must be 0, and it
counts toward `allInvariantsHold`. Job 3 also writes the same number as a counter,
`job3.researchersAllOversizeWithCoauthors[window=…]`. With `--include-oversize-pairs` the oversize works do
make pairs, so the check does not apply and the invariant is recorded as 0.

T_r and M_r still use the team size of the canonical work, the number of distinct researcher nodes, so two
mentions merged by identity resolution count once. That number is not what the oversize label uses. The
label uses the source works' author positions. A source work with no author-papers row has team 0 and is
never over the cap.

Known limits of the oversize label (repair-02, P6-13):
- The cap is read from `hadoop.maxTeamSize`. The J09 `_export-manifest.json` does not record the cap that
  J08 used. Spark's `hadoop.maxTeamSize` must therefore equal it. If the two differ, the labels are wrong.
  The invariant above *can* reveal a mismatch, and it does not always: it shows one when Spark's cap is the
  smaller one (an oversize-labelled work that has pairs), and it cannot show one when Spark's cap is the
  larger one. A run with zero violations therefore does not prove that the two caps are equal (Phase 6
  gate, F3).
- A canonical work that merges a source version over the cap with one that is not is not labelled oversize.
  The version over the cap made no pair. A researcher whose mention in that work comes only from that
  version therefore has no coauthor from it, although the work is not labelled and is not in their
  `oversizeWorkCount`. The label under-reports in that case, and the invariant cannot see it. This follows
  from the P6-13 rule and is stated, not changed.

### Job 4 (components)

GraphX `connectedComponents`. The vertex set of a window is the set of nodes that have a work in it, so a
researcher with no coauthor is a singleton. Vertex IDs are the ranks of the node IDs in byte order
(distributed sort, then `zipWithIndex`), so equal inputs give equal graphs. GraphX labels a component
with its smallest vertex ID, so the component ID is the smallest member node ID. Scope `all` uses every
node (S2). Scope `resolved` uses the induced subgraph on resolved nodes and recomputes the components.
The summary has the node and edge counts, the number of components, the largest component size and its
fraction of the nodes, and the singleton count, for each window and scope. Ties for the largest
component report the smallest component ID. The Pregel loop checkpoints every `spark.checkpointInterval`
supersteps (5 by default; `spark.graphx.pregel.checkpointInterval`, set in `SparkSupport.session`), in
`cfg.spark.checkpointDir/run=<run>`.

Scopes (S2). Both scopes are computed by job 4 (components) and, since repair-01, by job 6 (communities):
each is run on every node and again on the resolved-only subgraph. The other jobs run on scope `all` only:
bridges, the participation coefficient, k-core, paths, the temporal comparison and the summaries (each says
so in its section). The wave-3 README presented the community scope as following S2. It did not: communities
had only scope `all` until repair-01 (P6-04). The wave-3 "fully resolved communities" figure was a post-hoc
query over the scope-`all` communities, not a measure of the resolved-only graph, and is not used.

### Job 5 (paths, evidence, effective diameter)

Graph: the coauthorship graph of the widest window over all nodes, unweighted (the distance is the number
of coauthorship edges).

Benchmark pairs (S5, no all-pairs). Candidates are the members of the largest component of that window.
The pool is the `M` nodes with the smallest sha256 of `benchmark-pool`, U+001F and the node ID, with
`M = cfg.spark.benchmark.poolSize` (default 64, the same count as the diameter sample; repair-01, P6-06).
The configuration checks `M * (M - 1) / 2 >= pairCount`. Of the pairs `(a, b)`, `a < b`, of the pool, the
`pairCount` (`cfg.spark.benchmark.pairCount`, default 50) with the smallest sha256 of `a`, U+001F, `b` are
the benchmark pairs. Only the bounded pool is crossed (at most 64 * 64 rows). The old formula
`ceil(2 * sqrt(pairCount)) + 2` made a pool of 17, so the real run's 50 pairs touched only 17 researchers
(13 distinct roots); the pairs now come from up to 64, and `job5.benchmark.distinctResearchers[window=…]`
records how many distinct researchers the benchmark pairs touch (`job5.benchmark.poolSize[window=…]` is
the pool actually used, smaller when the component has fewer nodes). Pairs from `cfg.spark.benchmark.pairsFile` (a CSV of
two node ID columns, no header) are added. A pair in both keeps the origin `benchmark`. A pair is
canonical (`nodeA < nodeB`).

Distance and evidence. One multi-source breadth-first search (`Bfs`) runs from the distinct `nodeA` of the
pairs and from the diameter sample. State is a table (root, node, distance, parent). One hop is a join
of the last hop's frontier with the directed adjacency, an aggregate that keeps the smallest parent ID,
an anti-join against what the root has already reached, and a checkpoint of the new rows. Of all shortest
paths the kept one is the one with the smallest IDs from the target back to the root at each step. The
path of a found pair is rebuilt by walking the parent pointers, one distributed join per hop of the
longest path. `path-evidence/type=step` has one row per edge of each found path, with the edge ID, the
joint publication count, `supportingWorkIds` and the first and last collaboration year. `type=pair` has
the status and the node list.

Status: `FOUND`; `NO_PATH` (the search ended with the root's component exhausted); `NOT_REACHED_WITHIN_MAX_HOPS`
(the search stopped at `maxPathHops`, so the pair may still be connected); `NODE_NOT_IN_WINDOW`;
`SELF_PAIR`.

Effective diameter and average path length (sampled). The sample is the `diameterSampleSize` nodes
(`cfg.spark.diameter.sampleSize`, default 64) of the largest component with the smallest sha256 of the
seed (`cfg.spark.diameter.seed`, default 441), U+001F and the node ID. BFS from every sampled node counts,
for each hop distance `d >= 1`, the ordered pairs (sample node, reached node). The average path length is
their mean distance. The effective diameter is the smallest `d` with at least
`effectiveDiameterPercentile` (default 0.9) of the pairs at distance `<= d`, with no interpolation. The
diameter row records the requested and the actual sample size, the seed, the percentile, the pairs
counted, the hop histogram, `exact` (the sample is the whole component) and `bfsExhausted`.

Limits:
- The estimate is of the largest component only. A fixed hash-ordered sample is deterministic but is not a
  random sample with a confidence interval; when the component is smaller than the sample the result is
  exact.
- Hop distance ignores edge weights and years, so a path can run through one-off coauthorships.
- If `maxPathHops` is reached before the search ends, longer distances are missing and the diameter is a
  lower bound (`bfsExhausted = false`). The number of hops run is `job5.bfs.hops`.
- One shortest path per pair is kept. Other paths of the same length are not listed.
- The BFS table has roots x reached nodes rows, so memory and shuffle grow with the number of roots.
  That is why roots are bounded by `pairCount`, the pairs file and `diameterSampleSize`. A very large
  pairs file is the caller's cost.
- A path of a pair in the pairs file is searched only from the smaller node ID (`nodeA`).

### Job 6 (communities)

Label propagation, written as DataFrame joins, on every window at once, run twice: scope `all` (every node)
and scope `resolved` (the resolved nodes and the edges whose two ends are both resolved), with the same
`maxSteps` and the same tie-break (repair-01, P6-04, S2). The second run starts again from each node's own ID
on the induced subgraph, so the resolved communities are not a filter of the `all` communities: dropping the
unresolved nodes can change the labels of the resolved ones. Every community table has a `scope` column, and
the counters are `job6.<name>[window=…,scope=…]` (`job6.lpa.stepsRun[scope=…]` per scope). Method (synchronous
and deterministic): every node starts with its own node ID as its label. In each step every node counts the
labels of its neighbours, adds one vote for its own current label, and takes the label with the most
votes. Ties go to the smallest label (UTF-8 byte order). All nodes update together from the previous
step, so partitioning and iteration order do not matter and two runs give equal output (tested).

GraphX's built-in `LabelPropagation` is not used. It does not count the node's own label, and it picks
among tied labels in a hash map's iteration order, which is not deterministic. The tie-break here is
the smallest label, implemented in `CommunitiesJob.propagate`. The node's own vote is the one departure
from the textbook method: without it the synchronous update swaps the labels of two adjacent nodes forever
(a triangle R01 R02 R03 swaps R01 and R02 every step), and with it a triangle settles in one step.

Parameters: `cfg.spark.labelPropagation.maxSteps` (default 10). Edges are unweighted. The community ID is
the smallest node ID among the members of the final label class, so it is always a member. Output:
`communities/type=membership` (node, scope, community, size), `type=community` (scope, size, resolved
members, internal edges, edges to other communities), `type=cross-edges` (one row per coauthorship edge
between two communities, with its scope) and `type=summary` (one row per window and scope). The key of a
community table includes the scope, because a community ID in scope `all` and the same ID in scope `resolved`
are different communities. The loop is checkpointed each step and reports, per window and scope, the number
of nodes that still changed in the last step, whether it converged and the first step with no change.

Limits:
- There is no convergence guarantee within `maxSteps` (P6-08). A window that did not converge is output as it
  stood after `maxSteps`, with `job6.lpa.converged[window=…,scope=…] = 0` and the number still changing in
  `job6.lpa.lastStepChanges[window=…,scope=…]`. On the real run (wave 3, scope `all`) no window converged in
  the 10 steps: 189, 159 and 512 nodes were still changing in windows 2023, 2024 and all, at most 512 of
  241,088 researchers (about 0.2%). Communities and everything built on them (bridges, the participation
  coefficient, the community summaries) are the state after step 10, not a fixed point. The resolved scope
  reports its own change counts.
- Synchronous label propagation can oscillate on bipartite or near-bipartite structures (two sides keep
  swapping labels). The self vote removes the two-node swap but not every cycle.
- The result is a local-optimum partition, not a modularity optimum. There is no resolution parameter.
  On a graph with no clear groups it can collapse to one label.
- Edges are unweighted: a pair with 20 joint papers counts like a pair with one.
- Communities are per window and their IDs are window-local: the same ID in two windows is not the same
  group.

### Job 7 (bridges)

Let `k_i` be the number of coauthors of node i in the window (its degree, equal to C_r), `k_ic` the number
of them in community c, and `own(i)` the community of i (job 6, same window, scope `all`: the bridges are
measured on the communities of every node, and the resolved-only communities are not used here).

| Column | Definition |
|---|---|
| `crossCommunityDegree` | the sum of `k_ic` over `c != own(i)`: the coauthors in other communities |
| `communitiesTouched` | the number of distinct communities among i's coauthors (own community counted when i has a coauthor in it) |
| `externalCommunitiesTouched` | the number of distinct communities other than `own(i)` among i's coauthors: "the number of distinct communities directly connected" |
| `participationCoefficient` | `1 - sum over c of (k_ic / k_i)^2` (Guimera and Amaral); null when `k_i = 0` |
| `degree` | `k_i` (checked against C_r of job 3) |

All four are exact and need one join and one aggregate. Betweenness centrality is NOT computed: exact
betweenness needs all-pairs shortest paths, which this project never computes, and an approximation would
need its own sampling parameters and validation. The manifest says `betweenness: not computed`.

Limits:
- All depend on job 6's partition and inherit its limits. If a window's label propagation did not
  converge, the values are for the partition after `maxSteps`.
- They count edges, not joint publications.
- The coefficient is biased for small `k_i`: a node with one coauthor has 0 whichever community it is
  in, and a node with two coauthors in different communities has 0.5.
- They describe how a node's direct neighbours are spread. They say nothing about whether removing the
  node would disconnect anything (betweenness or articulation analysis, not computed).
- Because communities differ per window, values of two windows are not directly comparable.

### Job 8 (k-core)

Coreness by the distributed h-index iteration (decision K22; it replaced level-by-level peeling: on EMR run 6
(dblp-only tier-small) peeling ran at about one round per minute and was cancelled by the stage timeout
after about 9 rounds; the phase-06 local tier-main runs needed 438 peeling rounds). Every node starts with its degree
(0 without a coauthor). Each round sets every node's value to the h-index of its neighbours' values (the
largest h such that h neighbours have a value of at least h) until a round changes nothing. Values never
increase and the fixed point is exactly the coreness, so the values equal the peeling values (the fixture
tests check them against the hand values, and a test compares both methods on a graph of disjoint cliques).
All windows run in the same loop. The value table is reliably checkpointed (`Dataset.checkpoint`) once per
round into `cfg.spark.checkpointDir/run=<run>`. `job8.rounds` is the degree pass plus every h-index sweep,
including the final sweep that changes nothing. The driver holds only one count per round. Worst case the
rounds grow with the longest chain of low-degree nodes (O(n), a path needs about n/2); the number of
rounds on real collaboration graphs is not yet measured. Each round logs one driver line (round number and
changed-row count). A node's neighbour values are collected into one array on one
executor, so a single node's degree must fit in executor memory. The previous peeling version is kept as
`PeelingOracle.corenessByPeeling` in the test tree, as a test oracle only.

Limits:
- Edges are unweighted.
- A paper with n authors gives every pair an edge, so one large team is an n-clique and gives its members
  coreness of at least n - 1. Coreness says "inside a dense subgraph", and that subgraph can be a single
  paper.
- Coreness is per window and not comparable across windows without the inclusion rule.
- The iteration is one set of Spark jobs per round. A long chain of low-degree nodes needs many
  rounds (worst case about n/2, for a path). This is the cost of the method.

### Job 9 (temporal comparison, S6)

`cfg.spark.comparison` (2023 against 2024). One row per node that has a work in either window. Columns:
`presence` (`both`, `baselineOnly`, `targetOnly`), `baselineWindow`, `targetWindow`, `inclusionRule`;
for each of P, C, T, A, M, W `…Baseline`, `…Target`, `…Delta`; `coauthorsRetained`, `coauthorsGained`,
`coauthorsLost`; component and community `…IdBaseline/Target`, `…SizeBaseline/Target` and
`…SharedMembers`; bridge columns and coreness with deltas. Deltas are target minus baseline and are null
unless the node is in both windows.

Inclusion rule and limits (also in the manifest, `configuration.comparison.inclusionRule`):
- A node is in a window when it has at least one work published in it. A node absent from a window is
  absent, not zero: its row says `baselineOnly` or `targetOnly`, and the other side is null.
- The two windows have disjoint paper sets, so a delta compares two sets of papers. A year only partly
  covered by the snapshot has lower counts for that reason alone.
- Component and community IDs are the smallest member of the window's own structure, so the same ID in
  two windows is not the same group. `…SharedMembers` is the number of nodes present in both windows that
  are in the node's baseline group and also in its target group (the node included); compare membership
  with it, not with the IDs.
- Communities come from label propagation per window (scope `all`) and are not guaranteed stable between
  windows even for unchanged edges. Bridge and coreness values inherit the limits of jobs 6 to 8.
- The deltas assume equal window lengths (single years by default). The job does not check it.

### Job 10 (semantic summaries, S7)

Four types, bounded by `cfg.spark.summarySplit` (Phase 7 default 4000, 500, 500, 4000 and a fifth field
`topicInstitution` = 1000; the r4 run used 4000, 500, 500, 5000; the sum must not exceed
`cfg.spark.maxSemanticSummaries`, 10000, because S3 Vectors holds at most 10k vectors). Job 10 reads
`researcher`, `community`, `path` and `work` only and ignores `topicInstitution`: the Phase 6 summary text
stays Phase 6 evidence and nothing loads it. The fifth field is part of the run ID (see "Job 12"):

| Type | Selection (deterministic) |
|---|---|
| `researcher` | widest window, weighted degree descending, ties by node ID |
| `community` | widest window, size descending, ties by community ID |
| `path` | found paths of job 5, hops descending, ties by node IDs |
| `work` | works in the widest window with the most selected researchers as authors, ties by work ID |

Community summaries, and the community size in a researcher summary, are of scope `all`. A researcher
summary with `oversizeWorkCount > 0` ends with a sentence that says how many works were left out of the
coauthor counts and why (a work with more than `maxTeamSize` authors in every source version makes no pair;
it still counts in publications, coauthor occurrences and the maximum). With `--include-oversize-pairs` the
sentence says the
pairs were included instead. A researcher with no oversize work has the same text as before.

The text is a fixed template filled from computed fields and source records only. No model is called. Lists
(top coauthors, community members, authors, topics, works per path step) are cut at `summaryListSize`
(default 3) with "(+N more)". A row has `summaryId`, `summaryType`, `subjectId`, the window, `selectionRank`,
`text`, `contentHash` (`sha256:` of the text, core's `Hashing.contentHash`), `sourceIds` (the node and work
IDs the text names, sorted), `graphVersion`, `metricVersion` and `runId`.

Limits: the selection is of the widest window only, so a researcher active in one year with a low overall
weighted degree is not selected. A summary states values and does not interpret them. Works of
unselected researchers have no summary when the researcher split is below the number of researchers.
Paths that job 5 did not find have none.

### Job 11 (exports, S8)

Parquet under `<out>/run=<runSegment>/`, partitioned as the table needs, written with mode `errorifexists`.

Exception (Phase 11, D6): a table with zero rows is written unpartitioned, with no `window=…`, `scope=…`
or `type=…` partition directories. A partitioned write of no row creates no file, so a reader could not
infer the schema; the unpartitioned write keeps a schema-only file. For such a table `load-manifest.json`
(and `run-manifest.json`) records `rows: 0` and an empty `partitionedBy`. A reader must not expect a
partition directory for a table whose manifest row count is 0. Tests: `P11EmptyInputSpec`, "m5 empty" and
"m5 isolated".

```text
nodes/type=researcher|work|venue|topic|institution
edges/type=authored | has-topic | affiliated-with | coauthored-with/window=…
metrics/type=collaboration|bridge|kcore/window=…
metrics/type=temporal-comparison                (rows carry baselineWindow and targetWindow)
components/type=membership|component/window=…/scope=…   components/type=summary
communities/type=membership|community|cross-edges/window=…/scope=…   communities/type=summary
path-evidence/type=pair | step | diameter
semantic-summaries/summaryType=…
rejects/stage=…
neptune/vertices/researcher  neptune/vertices/work  neptune/edges/authored-by  neptune/edges/coauthor   (CSV)
run-manifest.json  load-manifest.json
```

Neptune bulk-load CSV (Gremlin format): vertices have `~id`, `~label` and `name:Type` columns; edges
have `~id`, `~from`, `~to`, `~label` and `name:Type` columns. Labels are core's wire values: `RESEARCHER`,
`WORK`, `AUTHORED_BY` (from the work to the researcher) and `COAUTHOR` (from `nodeA` to `nodeB`, in the
canonical order; the relation is undirected, so queries must not use the direction). A `COAUTHOR` edge
exists per window and carries the window and its years. Every part file has a header row. Line breaks are
replaced by a space, quotes are doubled, `String[]` values are joined with `;` after a `;` inside a value
becomes `,`. Vertices must be loaded before edges. The invariants `job11.neptune.*` check that no edge
names a missing vertex and that IDs are unique per file (`job11.neptune.duplicateIds`) and across the two
vertex files (`job11.neptune.vertexIdsSharedAcrossFiles`: Neptune vertex IDs are global, so a researcher ID
equal to a work ID would be one vertex with two labels; repair-01, finding 12).

`load-manifest.json` lists, for `neptune`, `dynamodb`, `s3Vectors` and `s3`, each table with its path,
format, row count, schema version, partition columns (empty for a table with zero rows, see the
exception above), key columns and purpose. Plain S3 lists every
table. `missingTables` names any table that a store expects and that was not written. The loaders are
Phase 7; nothing is loaded by this run.

Legacy (Phase 7): the `neptune/` CSV above is the Phase 6 export, kept as written. Its coauthor edge has a
`supportingWorkIds:String[]` column, which Neptune cannot load as an edge property (P6-02, L6). It is
superseded by job 12, whose `load-manifest.json` (schema 2) does not list it. Job 11 still writes it; dropping
it from the pipeline is a separate decision (it is about 1 GB on r4).

### Job 12 (exports-only job, Phase 7 L6 and L9)

`org.scholarchain.spark.ExportsMain (--run <run root> | --out <graph prefix> --j09 <J09 dir> --er <ER output>)
[--rows-per-file N] [--master M] [--shuffle-partitions N] [--event-log-dir D]` reads an existing Phase 6 run's Parquet and writes, under
`<run root>/export/`, without recomputing a graph or a metric. The run ID is the Phase 6 run ID, read from
`run-manifest.json` and never recomputed, so the accepted run keeps its identity. The export parameters
change no metric, so `SparkVersions.Metric` stays `spark-metrics-v1` and they are not in the run ID
(F1: a change to a metric definition bumps the version, with a test that the run ID changes).

Run discovery (decision K27, `RunDiscovery`). An EMR stage-argument file is filled before the pipeline runs, so
it cannot know the graph run ID that Main derives. Without `--run`, give the same `--out`, `--j09` and `--er`
as the `spark` stage. The driver lists `<out>/run=*`, reads only each small `run-manifest.json` (never graph
data) and picks the one run whose `inputs.j09Dir` equals `--j09` and `inputs.erDir` equals `--er`. Main records
both verbatim, so both sides are compared after removing surrounding blanks and trailing `/`; nothing else is
rewritten. The driver prints one line, `exports: discovered run root <uri>`. `--er` keeps its meaning as the ER
override (`erOverride.getOrElse(info.erDir)`) only with `--run`. Under discovery `--er` selects the run and no
override is passed (`er = None`), so the export reads the matched manifest's `erDir`, exactly as Main recorded it,
even when `--er` matched only after normalisation.

- Zero matches: refused, naming `--out`, `--j09`, `--er` and how many run manifests were examined.
- Several matches (a re-run with other settings under the same inputs): refused, naming every matching run
  root; pass `--run` to choose one.
- A `run=*` directory with a missing, unreadable or non-manifest `run-manifest.json` is skipped, not fatal (a
  failed or half-written run must not block a good one), and is counted and named in every refusal message.
- Missing arguments: without `--run`, `--out`, `--j09` and `--er` are all required and the missing ones are named.
- `--run` is the explicit override: no discovery, behaviour as before. `--run` together with `--out` or `--j09`
  is refused as ambiguous (`--er` with `--run` is allowed, as before).

```text
export/neptune/vertices/<Label>-<nnnnn>.csv     Researcher Work Venue Institution Topic AuthorMention DatasetSnapshot
export/neptune/edges/<LABEL>-<nnnnn>.csv        AUTHORED COAUTHORED_WITH PUBLISHED_IN AFFILIATED_WITH HAS_TOPIC
                                                RESOLVES_TO DERIVED_FROM
export/evidence/coauthor/shard=<nnnn>.jsonl     full supporting-work list of every coauthor edge
export/semantic-units/<documentType>.jsonl      the five document types
export/export-report.json                       counters, invariants, timings (differs from run to run)
load-manifest.phase6.json                       the Phase 6 manifest, byte for byte
load-manifest.json                              schemaVersion 2
```

The job refuses to run when `export/` or `load-manifest.phase6.json` exists, and when `load-manifest.json`
is not schema 1 or names another run. No Phase 6 file is changed except `load-manifest.json`, after its backup
is written and checked by SHA-256.

Neptune CSV (Gremlin format, L14): vertex properties are declared `name:Type(single)`; edge properties have no
cardinality; no property anywhere is an array or a set (a test fails on any `[` or `]` in a header, or any value
that is a list). A list that Phase 6 wrote as `String[]` is one string with the items joined by `;` (a `;`
inside an item becomes `,`). Labels follow core's `graphLabel`. `AUTHORED` runs from the researcher to the work.
`~id` values are the Spark IDs: the node IDs of the Phase 6 tables, the job 2 edge IDs for `COAUTHORED_WITH`
(one edge per pair per window, the window is a property and is hashed into the ID), the run ID for the
`DatasetSnapshot` vertex, and `StableIds.graphEdgeId` (type, endpoints, graph version) for the other edges.
Files are written by the executors with deterministic names: rows go to a file by hash of the ID, sorted by ID in
the file, `--rows-per-file` rows per file on average (default 500,000, a layout parameter recorded in the
manifest; there is no configuration key for it). Equal inputs give byte-identical files (tested).

The coauthor edge (L6 fix): `supportingWorkIds:String` is the first `k` IDs in sorted order joined by `;`
(`k` = `cfg.spark.exports.supportingWorkIdsInline`), `supportingWorkCount:Int` is the number of all of them,
`evidencePointer:String` is `export/evidence/coauthor/shard=<nnnn>.jsonl#<edge ID>` (relative to the run root).
The shard is the first 8 bytes of the SHA-256 of the edge ID, as an unsigned number, modulo
`cfg.spark.exports.evidenceShards`. A shard file has one line per edge, `{"edgeId","window","src","dst",
"supportingWorkIds":[all, sorted]}`, sorted by edge ID. `jointPublicationCount`, `firstCollaborationYear` and
`lastCollaborationYear` are kept. A shard is sorted in memory by one task, so the shard count must make a shard
small (1,024 shards: about 2,500 edges each on r4).

Researcher metrics are on the `Researcher` vertex, one property per metric per window, `<metric>_<window label>`
(for example `publicationCount_2023`): P_r, C_r, T_r, A_r, M_r, W_r, `oversizeWorkCount`, the bridge measures,
`coreness`, and the component and community (scope `all`) ID and size. A researcher with no work in a window has
no value for it (absent, not zero). There is no ResearcherMetricCache table, because the vertex already answers
a runtime lookup of one researcher's metrics in one openCypher query and the metrics are immutable per run, so a
second store would be a second source of truth with no access pattern of its own. M_r's list of works is not a
property (it is a list); it is in the researcher unit.

Labels with no data are not written and are listed in `notExported` of the manifest with the reason: a label
whose Phase 6 table is missing or empty, `AuthorMention` and `RESOLVES_TO` when the ER output of the run is not
usable, and `SUPPORTED_BY` (needs `TextChunk` nodes, Phase 8). Phase 6 wrote no mention table, so the mention
vertices come from the ER assignments that the run read (`inputs.erDir`, checked against `inputs.erRunId`) with the
job 1 rule: an accepting match path resolves a mention to its canonical ID. A mention that is not resolved is
already a `Researcher` vertex under its own ID, so it has no `AuthorMention` vertex and no edge (counted:
`export.mentions.notExportedBecauseTheyAreTheirOwnResearcherVertex`), because Neptune vertex IDs are global.

Counted invariants (must be 0): vertex IDs unique across all vertex files; edge IDs unique across all edge files;
every edge endpoint is a vertex of the label that the edge type says (`export.edgeEndpointsMissing[label=…]`);
`supportingWorkCount` equals `jointPublicationCount`; the inline list is the first `k` IDs; no work ID contains
`;`; the evidence lines equal the coauthor edges; CSV rows written equal table rows; the tables read have the
row counts of the run manifest; every semantic unit key is unique; every ID a unit names exists as a vertex; unit
counts are within the split.

Semantic units (L9): one JSON line per unit with `documentType`, `entityId`, `window`, `windowStartYear`,
`windowEndYear`, the filter fields that apply, `runId`, `graphVersion`, `metricVersion` and `fields` (computed
values and source records). No rendered text. The vector key is `<documentType>:<entityId>:<window>`. The
document types are the index names without `-v1`:

| documentType | entity | filters | selection (widest window; ties by ID) | limit |
|---|---|---|---|---|
| `researcher-profile` | researcher | `researcherId`, `communityId` | weighted degree W_r descending | `summarySplit.researcher` |
| `collaboration-community` | community (scope `all`) | `communityId` | size descending | `community` |
| `paper-abstract` | work | `workId`, `year`, `venueId`, `source` (array) | most selected researchers as authors | `work` |
| `collaboration-path` | benchmark pair | `startResearcherId`, `endResearcherId`, `pathLength` | found paths, hops descending | `path` |
| `topic-institution-summary` | topic or institution | `topicId` or `institutionId` | see below | `topicInstitution` |

Topics are ranked by their number of works in the window, institutions by their number of researchers with a
work in the window; the two rankings are interleaved by rank (topic 1, institution 1, topic 2, …) and the first
`topicInstitution` are kept, so the code chooses no ratio between the kinds. Lists are cut at the run's
`summaryListSize` (from the run manifest), inline work IDs at `supportingWorkIdsInline`, and each cut list is
followed by its uncut total. An absent list means none. The Phase 6 data has no abstract text, so a
`paper-abstract` unit carries the title, venue, team size, authors and topics. A researcher's profile has the
metrics of every window the researcher is in. Limits: only the widest window is selected; a topic or institution
counts a researcher by authorship of a work in the window, not by affiliation date; communities are the job 6
label-propagation communities, which may not have converged.

Run ID and the fifth split field: `RunContext.configText` now hashes all five `summarySplit` fields
(`researcher,community,path,work,topicInstitution`). A new Phase 6 run with the Phase 7 defaults has a different
run ID from r4 for that reason alone (the work split also moved from 5000 to 4000). Job 10 ignores
`topicInstitution`. The r4 run ID `sc-run:v1:08187dc4…8231` is unchanged and is read, not derived, by job 12.

## Partitioning and shuffle boundaries (jobs 1 to 11)

Inputs are gzip JSON files (ER wrote one gzip file; J09 wrote several parts per table), and a gzip file is
not splittable, so the first stage of a read has as many tasks as files (observed on the real run: the largest scan stages have
1812 tasks; per-job task-count histograms are in the wave 3 evidence). Everything after
the first shuffle runs on `spark.sql.shuffle.partitions` partitions (`--shuffle-partitions`, 200 by
default). Adaptive query execution is on (Spark 3.5 default), so small shuffles coalesce.

| Step | Shuffle boundary | Key |
|---|---|---|
| assignments to one row per entity | hash exchange, aggregate | `entityId` |
| mention names, researcher records | hash exchange, aggregate | `mentionId`, `researcherId` |
| mention to node join, work map join | shuffle hash or sort-merge join (broadcast when a side is under the auto-broadcast threshold) | `mentionId`, `workId` |
| canonical work aggregation | hash exchange, aggregate | `workNodeId` |
| authored edge de-duplication | hash exchange, aggregate | (`nodeId`, `workNodeId`) |
| pair mapping | two joins against the mention-to-node table | `researcherA`, `researcherB` |
| pair de-duplication | hash exchange, `distinct` | (`nodeA`, `nodeB`, `workNodeId`, `year`) |
| windowing | broadcast of the window table (a handful of rows), no shuffle | `year` |
| edges per window | hash exchange, aggregate | (`window`, `nodeA`, `nodeB`) |
| metrics | aggregates on (`window`, `nodeId`), a full outer join of the paper side and the edge side | (`window`, `nodeId`) |
| node ranks (job 4) | range-partitioned sort, then `zipWithIndex` | `nodeId` |
| GraphX (job 4) | one `Graph` per (window, scope); Pregel supersteps exchange component labels along the edges | vertex ID |
| label propagation (job 6) | per step: join of the directed edges with the labels (shuffle on `window`, `dst`), `union` with the node's own label, aggregate on (`window`, `nodeId`, `label`), aggregate on (`window`, `nodeId`), checkpoint, one join of old and new labels for the change count. The loop runs twice, once per scope, so the resolved scope doubles the steps (on a smaller graph) | (`window`, `nodeId`) |
| community tables (job 6) | per scope: two joins of the edges with the membership, aggregates on (`window`, community) | (`window`, `nodeA`/`nodeB`) |
| bridges (job 7) | one join of the directed edges with the membership, one aggregate on (`window`, `src`, community), one on (`window`, `src`) | (`window`, `nodeId`) |
| k-core (job 8) | once: a degree aggregate. Per round: join of the directed edges with the value table, `collect_list` and h-index per (`window`, `src`), left join with the value table, one checkpoint of the values | (`window`, `nodeId`) |
| BFS (job 5) | per hop: join of the frontier with the adjacency on `node = src` (the big shuffle), aggregate on (`root`, `node`), anti-join against visited on (`root`, `node`), checkpoint | (`root`, `node`) |
| pair selection (job 5) | sort with `limit` on the hash (a top-k, no full sort) twice; cross join of the pool of at most `benchmark.poolSize` (64) nodes, at most 4096 rows | none |
| path rebuild (job 5) | one join of the pair rows with the parent table per hop of the longest path | (`root`, `node`) |
| temporal comparison (job 9) | full outer joins on `nodeId` (baseline and target sides), a full outer join of the two directed edge sets on (`nodeId`, `coauthor`), joins with the membership tables, a group by (`idBaseline`, `idTarget`) | `nodeId` |
| summaries (job 10) | `limit` after a sort for each selection, window functions (`row_number`, `count`) partitioned by the subject for the lists, joins on node and work IDs | subject ID |
| writes | `DataFrameWriter`, partitioned by `window`, `scope`, `stage` or `summaryType`; the Neptune CSV is unpartitioned | none |

Each (window, scope) of job 4 is a separate GraphX run, so 3 windows by 2 scopes is 6 runs. Job 6 runs all
windows in one loop per scope (2 loops), and jobs 7 and 8 run all windows in one loop. The tables that are read more than once (`mentionNodes`, `workMap`,
researchers, works, authored, `workPairs`, edges, metrics, components, membership, bridges, coreness, the
BFS `visited` table and the selected summaries) are persisted `MEMORY_AND_DISK`.

Checkpointing. Jobs 4 (GraphX Pregel, every `spark.checkpointInterval` supersteps), 6 (each step), 8 (each round) and 5 (each hop,
the pair table, the sample, the path rebuild) cut lineage with reliable checkpoints under
`cfg.spark.checkpointDir/run=<run>` (`Iterative`). On EMR set it to an HDFS or S3 URI.

Sealing between jobs. `Pipeline.run` reliably checkpoints ("seals") every table a job hands to the next
job. A sealed table is a plain scan of files, so a later job's query plan does not contain the plans of
all earlier jobs. This matters: with `persist` alone, a table reused in several places drags its whole
ancestry into each plan, plans and task closures grew with each job, and one fixture test did not finish
in 20 minutes. With sealing the fixture pipeline (jobs 1 to 10) runs in about 90 seconds on a laptop in
the test session. Cost: one extra write of each table into the checkpoint directory per run. `persist`
stays inside a job for tables that the job itself reads more than once.

### What reaches the driver

No table, graph, label table or path set is collected. The only driver-side data is bounded:

| Call | Why it is bounded |
|---|---|
| `head()` of one aggregate row (assignment totals, the largest component of the path window, the longest path) | one row |
| `count()` calls, including one per BFS hop, per label-propagation step and per k-core round | one scalar |
| `collect()` of a `groupBy("stage", "reason")` count | one row per reject reason, under 20 rows |
| `collect()` of per-window aggregates (edge counts, metric sums, component, community, bridge, coreness and comparison summaries, node counts, label changes per step) | one row per window, or per window and scope |
| `collect()` of the k-core count per (window, coreness) | windows x distinct coreness values (at most the maximum degree) |
| `collect()` of the hop histogram | at most `maxPathHops` rows |
| `collect()` of `groupBy` counts of pair status, presence and summary type | at most 5, 3 and 4 rows |
| the diameter row (a one-row `DataFrame` built on the driver from the histogram) | one row |
| the manifests (`_export-manifest.json`, `summary.json`), `run-manifest.json` and `load-manifest.json` | a few KB, read and written with the Hadoop file system API |

There is no `toLocalIterator` and no driver-side graph build. `zipWithIndex` runs one extra Spark job
(it counts the partitions) and keeps the data distributed. The selected benchmark pairs, the diameter
sample, and the summary selections are `DataFrame`s with `limit`; they are not collected. The tests
collect fixture-sized tables.

## Limits (jobs 1 to 4, and the repair-01 additions)

- Oversize pair candidates are excluded by default. Source teams larger than `hadoop.maxTeamSize` were not
  expanded in the main pair output, and a canonical work is labelled oversize only when all its source
  works were (repair-02, see "Identity rules" for the rule and its two known limits, including that J09's
  manifest does not record J08's cap). The authors of such a work appear in T_r, A_r and M_r (which come from the
  authored table) but not in C_r and W_r (which come from the pair graph). With
  `--include-oversize-pairs` both agree, at the price of near-cliques from one paper each. This also
  affects coreness (job 8), the communities, the bridges and the paths, which all use the pair graph.
  Since repair-01 the gap is labelled on every row (`oversizeWorkCount`), in the summary text, in the
  manifest (`methods.oversizeWorks`) and in a job-4 counter (see Job 3). On the real run A_r reaches 449 and
  M_r has a 99th percentile of 85, so rows with `oversizeWorkCount > 0` exist and their C_r and W_r do not
  include those works. The cap is the project's policy (P6-03), not a defect of one row.
- `RESEARCHER_NODE_MISSING` (affiliations, 3,966 rows on the real run) has mixed causes (P6-07, finding 7,
  deferred). An affiliation whose subject is an ORCID or dblp-homepage record ID is used verbatim as a
  node ID and is not mapped through entity resolution. The reject therefore covers both "the researcher is
  not in the graph" and "the researcher is in the graph under another canonical ID". The rows are counted
  and not silent, but the split of the 3,966 between the two causes is unknown. Mapping those subjects
  through ER would change how the ER output is used and is not done in Phase 6.
- Community labels are the state after `maxSteps`, not a fixed point (P6-08): see Job 6, Limits, for the
  change counts of the real run.
- `weightedDegree` counts joint publications, not a fractional share of each paper.
- A work whose source works carry different years takes the smallest, and the conflict is counted.
- An unresolved mention is its own node, so one real researcher who stayed unresolved can appear as
  several nodes. This under-merges by design (S2). The resolved scope of jobs 4 and 6 reports the graph
  without them. Bridges, k-core, paths, the comparison and the summaries use all nodes (scope `all`).
- Components are of the coauthorship graph restricted to a window. A researcher's component in one window
  is not comparable with another window's without stating the inclusion rule above.

## Commands

```text
# format, test, package (always with this prefix in the sandbox; -batch)
XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt -batch sparkAnalytics/scalafmt sparkAnalytics/Test/scalafmt
XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt -batch sparkAnalytics/test
XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt -batch check
XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt -batch packageJobs
```

### Local run (wave 3, S10)

Spark and GraphX are `Provided`, so `sbt run` does not have them on its classpath. The test classpath has
them, so a local run uses `sparkAnalytics/Test/runMain`. This is the route that wave 3 ran on the real
data. The test JVM is forked (`Test / fork`) and has no `-Xmx` by default, so pass one on the sbt command
line with `'set sparkAnalytics / Test / javaOptions += "-Xmx9g"'` (no change to `build.sbt`). The wave 3 run
used 9 GiB on a host with 15 GiB, 12 cores and `local[*]`. Use absolute paths: the forked JVM's working
directory is `modules/spark`, so the relative default checkpoint directory would not land under
`modules/spark/target`. Set `SCHOLARCHAIN_SPARK_CHECKPOINT_DIR` and `SPARK_LOCAL_DIRS` (Spark's shuffle
spill directory) to a directory under `target/` as well.

```text
export SCHOLARCHAIN_AWS_REGION=…            # names only; values are placeholders for a local run
export SCHOLARCHAIN_BUCKET_RAW=…            # ConfigLoader requires these although a local run uses none (Phase 7, L4):
export SCHOLARCHAIN_BUCKET_CURATED=…        # BUCKET_RAW, _CURATED, _GRAPH, _RAG, _ARTIFACTS, _LOGS, _REPORTS,
export SCHOLARCHAIN_BUCKET_GRAPH=…          # VECTOR_BUCKET, TABLE_PREFIX, NEPTUNE_ENDPOINT, NEPTUNE_LOAD_ROLE_ARN,
export SCHOLARCHAIN_BUCKET_RAG=…            # LLM_SYNTHESIS_MODEL_ID, ANTHROPIC_SECRET_ID, EMBEDDING_MODEL_ID,
export SCHOLARCHAIN_BUCKET_ARTIFACTS=…      # EMBEDDING_DIMENSION, VOYAGE_SECRET_ID (the two secret IDs are names of
export SCHOLARCHAIN_BUCKET_LOGS=…           # secrets, not secret values). The removed names SCHOLARCHAIN_DATA_BUCKET,
export SCHOLARCHAIN_BUCKET_REPORTS=…        # SCHOLARCHAIN_VECTOR_INDEX and SCHOLARCHAIN_DYNAMODB_TABLE are not read.
export SCHOLARCHAIN_VECTOR_BUCKET=…
export SCHOLARCHAIN_TABLE_PREFIX=…
export SCHOLARCHAIN_NEPTUNE_ENDPOINT=…
export SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN=…
export SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID=…
export SCHOLARCHAIN_ANTHROPIC_SECRET_ID=…
export SCHOLARCHAIN_EMBEDDING_MODEL_ID=…
export SCHOLARCHAIN_EMBEDDING_DIMENSION=…
export SCHOLARCHAIN_VOYAGE_SECRET_ID=…

XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt -batch "sparkAnalytics/Test/runMain org.scholarchain.spark.Main \
  --j09 modules/hadoop/target/tier-main-chain/run-a3/j09-graph-candidate-export/snapshot=…/run=… \
  --er modules/entity-resolution/target/resolve-b3d/er-policy-v2 \
  --out modules/spark/target/graph \
  --master local[*] --event-log-dir modules/spark/target/event-log \
  --commit-sha <sha>"
# optional overrides of configured values: --effective-diameter-percentile P --max-path-hops N
#   --summary-list-size N --checkpoint-interval N (all are in the run ID). Since repair-02 each is
#   checked with core's bounds (ConfigLoader.validate on a copy of the configuration) before the
#   session is built; --shuffle-partitions N must be a positive integer. A bad value stops the launch.
```

The event log directory must exist before the run. The event log holds the stage DAGs, the partition counts
and the shuffle read and write bytes of every stage; the wave-3 report reads them from there. On the real
data the event log is 3.4 GB (about 5000 Spark jobs, because the iterative jobs run one or more Spark jobs per
step), so summarise it, do not keep it. `RunReport.timed` sets the Spark job group to the pipeline job's name,
so the event log attributes every Spark job to its pipeline job.

Wave 3 tools (test sources, `Wave3Tools.scala`, run with `Test/runMain`): `CompareRuns <out1> <out2>
<result.json>` compares every table of two runs (row counts, and the multiset of rows in both directions
with `exceptAll`, on each row's JSON); `RunQueries <out> <queries.sql> <outDir>` runs SQL over the output
tables (views named after the table path, `/`, `=` and `-` become `_`) and writes JSON lines;
`EventLogSummary <event log> <outDir>` writes `stages.csv`, `jobs.csv` and `pipeline-jobs.csv` (tasks =
partitions, shuffle read and write bytes, parent stage IDs) without reading task events; `CopyEvidence`
copies small files and filters `INFO` lines out of a log.

What the wave 3 run showed (run ID `sc-run:v1:b63545ed…679a`, windows `all`, `2023`, `2024`, J09 run
`6b315eb3…`, ER run `f0c9d0c8…`): all invariants held in both runs, and the two runs gave equal run IDs and
equal sorted outputs for every table. The job that dominates the time is the k-core (about 32 minutes of the
54 for a run: 438 rounds, maximum coreness 49), then the paths job (about 10 minutes: 77 BFS roots, 18 hops).
Label propagation did not converge in the configured 10 steps in any window (still changing: 189, 159 and 512
nodes in 2023, 2024 and all). Nothing was tuned for this. Optional
checkpoint directory and job settings come from `cfg.spark.*` (`SCHOLARCHAIN_SPARK_*` variables) and the
job parameters above. Configuration, not code, holds the benchmark pairs file
(`SCHOLARCHAIN_SPARK_BENCHMARK_PAIRS_FILE`).

### EMR (S11: deferred to Phases 14 and 15)

The jar is built by `sbt packageJobs` (Spark and GraphX are not in it). Inputs and outputs are URIs. The
command line for the later bounded run (a human submits the step; no agent does):

```text
spark-submit --deploy-mode cluster --class org.scholarchain.spark.Main \
  s3://<code-bucket>/<jar> \
  --j09 s3://<data-bucket>/…/j09-graph-candidate-export/snapshot=…/run=… \
  --er s3://<data-bucket>/…/resolve-b3d/er-policy-v2 \
  --out s3://<data-bucket>/…/graph --commit-sha <sha> --shuffle-partitions <n>
```

with `SCHOLARCHAIN_SPARK_CHECKPOINT_DIR` set to an HDFS or S3 URI and the `SCHOLARCHAIN_*` variables
from the cluster configuration. The step is submitted by the human with the approved script.

The `exports` stage runs right after, as `--class org.scholarchain.spark.ExportsMain` with
`--out <same out> --j09 <same j09> --er <same er> --shuffle-partitions <n>` and no `--run` (decision K27); see
"Job 12" for the matching rule and the refusals.
