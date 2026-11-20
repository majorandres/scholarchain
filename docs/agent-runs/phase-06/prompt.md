# Phase 06 — temporal coauthorship graph and Spark analytics

Work order: the course specification's Phase 6 text (README.md "Phase 6"), quoted verbatim below, plus "Detailed Spark requirements". It is followed by the ScholarChain decisions S1 to S12, which refine the spec text and take precedence where the two differ.

Phase 5 is accepted (docs/agent-runs/phase-05/human-gate.md). Its decisions still apply, especially P5-18 (no two kept-apart clusters share a `canonicalId`), P5-22 finding 7 and P5-24 N1.

```text
Use the spark-engineer agent to implement the ScholarChain Spark collaboration-analysis pipeline.

Required jobs:

1. Canonical researcher and authorship builder
- Read accepted researcher and work entity links plus Hadoop author-paper outputs.
- Construct canonical Researcher, Work, AUTHORED, Topic, Institution, and Venue tables.
- Preserve unresolved author mentions without forcing a merge.
- Validate that every canonical authorship edge points to existing nodes.

2. Temporal weighted coauthorship graph builder
- Map Hadoop pair candidates onto canonical researcher IDs.
- Drop self-pairs created by identity resolution.
- Canonicalize pair order so each logical undirected pair has one identity.
- Aggregate duplicate pairs.
- Store jointPublicationCount, firstCollaborationYear, lastCollaborationYear, and supporting work IDs or a stable pointer to them.
- Support configurable year windows.

3. Researcher collaboration breadth and team-size statistics
For each researcher and time window compute:
- publicationCount P_r
- distinctCoauthorCount C_r
- totalCoauthorOccurrences T_r
- averageCoauthorsPerPaper A_r
- maximumCoauthorsOnOnePaper M_r
- weightedDegree W_r
- the work IDs responsible for M_r
Keep every component visible. Do not replace these measures with one opaque collaboration score.

4. Connected components
- Compute connected components of the researcher coauthorship graph.
- Store component ID and component size.
- Report the fraction of researchers in the largest component and the number of singleton researchers when applicable.

5. Researcher connectivity and path support
- Provide a scalable method for shortest paths between selected researcher pairs.
- Materialize or cache bounded path evidence for benchmark queries.
- Where feasible, estimate component-level average path length or effective diameter using sampling or another documented scalable method.
- Never compute all-pairs shortest paths by collecting the graph on the driver.

6. Collaboration communities
- Compute a documented community method appropriate to the selected Spark stack, such as label propagation or another justified algorithm.
- Store community membership, community size, and cross-community edges.

7. Bridge analysis
- Compute at least one documented bridge measure such as exact or approximate betweenness centrality, cross-community degree, or participation coefficient.
- Record algorithm parameters and approximation strategy when exact computation is impractical.
- Report the number of distinct communities directly connected by each selected researcher when derivable.

8. K-core or equivalent dense-subgraph measure
- Compute coreness or a justified alternative that captures whether a researcher is embedded in a dense collaboration structure.
- Test against small hand-checkable graphs.

9. Temporal collaboration analysis
- Recompute selected metrics over configured time windows or yearly snapshots.
- Measure changes in distinct coauthors, team sizes, component membership, community membership, and bridge behavior.
- Do not compare windows with incompatible inclusion rules without stating the limitation.

10. Semantic-context preparation
- Produce researcher-profile summaries, community summaries, collaboration-path summaries, and selected paper or topic summaries for later embedding.
- Summaries must be generated from computed data and source records, not invented metrics.

11. Export
- Write partitioned Parquet node, edge, metric, community, component, path-evidence, and semantic-summary tables.
- Produce load manifests for Neptune, DynamoDB, S3 Vectors, and ordinary S3.

Operational requirements:
- Explain partitioning and shuffle boundaries.
- Avoid collecting the full graph on the driver.
- Configure checkpointing where iterative algorithms require it.
- Emit counts and invariant failures.
- Make every run reproducible from a run manifest.

Run sbt check, a local or small-cluster Spark integration test, and a bounded EMR Spark run.
Report stage DAGs, partition counts, shuffle metrics, graph counts, component counts, community counts, metric distributions, path-test results, temporal windows, rejected integrity violations, and output paths.
```

## Decisions
- **S1. Inputs.** Spark reads only:
  - the J09 export of `modules/hadoop/target/tier-main-chain/run-a3/j09-graph-candidate-export/`, with explicit schemas from core's records;
  - the Phase 5 `resolve` output `modules/entity-resolution/target/resolve-b3d/er-policy-v2/` (`assignments/`, plus `summary.json` for the run ID and `adjudicationCache`, P5-24 N1).

  It never reparses raw data. The run manifest records every input directory, the J09 `_export-manifest.json`, the ER run ID and the cache sha256.
- **S2. Identity.**
  - A mention or work maps to its `EntityAssignment.canonicalId`.
  - A mention with no ACCEPTED link keeps its own entity ID as its node, marked `resolved=false`. It is never merged.
  - Metrics are computed over all nodes, and the component and community counts are reported both over all nodes and over resolved nodes only.
  - A pair that maps to one canonical ID is a self-pair: dropped and counted.
  - A canonical ID that the ER output does not hold is an integrity violation: written to a rejects table and counted, never dropped silently.
- **S3. GraphX is allowed** (instructor ruling, Phase 2 gate). build-engineer adds `spark-graphx` as a Provided `_2.12` dependency at the same Spark version (3.5.8), in wave 0. If GraphX is not used for an item, the DataFrame method is documented.
- **S4. Methods (each documented with parameters and limits, each tested on the hand-checkable fixture):**
  - components: GraphX `connectedComponents`;
  - communities: label propagation with a configured `maxSteps`, and a deterministic tie-break (the smallest label). Check that two runs give equal output;
  - bridges: cross-community degree, the number of distinct communities a researcher touches, and the participation coefficient. All are exact and cheap. Betweenness is not computed; say so;
  - k-core: iterative degree pruning, with checkpointing;
  - paths: BFS hop distance for selected pairs, with the path's researchers and the supporting work IDs of each edge as evidence. Effective diameter is estimated from a fixed, seeded sample of BFS sources, with the sample size recorded.
- **S5. Benchmark pairs** for path evidence: 50 pairs chosen deterministically (by sha256 of the pair of IDs) inside the largest component, plus pairs from an optional list file. The count is configured.
- **S6. Windows.** tier-main covers 2023 and 2024. Windows are `all`, `2023` and `2024`, from configuration. Every metric and output row carries its window. The inclusion rule (a work counts in a window by its publication year) is stated. The comparison is 2023 against 2024.
- **S7. Semantic summaries are bounded**, because S3 Vectors holds at most 10k vectors (the instructor's guidance).
  - The total is at most `scholarchain.spark.maxSemanticSummaries`, default 10,000, split by type in configuration.
  - The selection is deterministic: researchers by weighted degree with ties by ID, communities by size, the benchmark paths, and works of selected researchers.
  - The text is a template filled only from computed fields and source records. No LLM is called in this phase.
- **S8. Exports.**
  - Parquet under `modules/spark/target/graph/run=<runId>/` in the spec's layout (`nodes/type=…`, `edges/type=…`, `metrics/type=…/window=…`, `path-evidence/`, `semantic-summaries/`).
  - Neptune bulk-load CSV (Gremlin format) for the researcher and work nodes and the authored and coauthored-with edges, because the Neptune loader reads only CSV from S3.
  - `load-manifest.json`: for each store (Neptune, DynamoDB, S3 Vectors, plain S3), its tables, paths, row counts and schema versions. The store loaders themselves are Phase 7.
- **S9. Run IDs.** A run ID derived from the input run IDs, the ER run ID, the cache sha256 and the Spark configuration, so equal inputs give an equal run ID. Two runs over the same inputs give equal sorted outputs; test it.
- **S10. Observability.** The local run enables the Spark event log under `modules/spark/target/`. The report takes stage DAGs, partition counts and shuffle read and write from it.
- **S11. The bounded EMR Spark run is deferred** to Phases 14 and 15 with the other AWS runs, because no infrastructure is applied yet (as H8 was for Hadoop). The job jar and its command line are made EMR-ready now (`sbt packageJobs`; inputs and outputs as URIs). The gate records the deferral.
- **S12. Parallel work.** infra-engineer runs Phase 12 in another session in this checkout at the same time. It writes only `infra/terraform/**` and `scripts/**`. Do not touch those paths. If a Stop or SubagentStop check names files under `infra/` or `scripts/`, they are not yours: report it and go on.

## Waves
- **Wave 0 (parallel):**
  - **build-engineer:** add `spark-graphx` (S3). Check that `sparkAnalytics` still compiles at Scala 2.12.18 and that `packageJobs` still leaves Spark out of the jar.
  - **domain-engineer:** add a `scholarchain.spark` section to core configuration, with loader, validation and ConfigSpec tests: the windows (S6), `maxSemanticSummaries` and its split by type (S7), the benchmark pair count and list path (S5), the label-propagation `maxSteps`, the diameter sample size and seed (S4), and the checkpoint directory. Add core records for the Spark outputs only if spark-engineer's tables need them on the wire later (Phase 7 reads Parquet, so likely none now).

  Gate: `sbt check`.
- **Wave 1, spark-engineer:** jobs 1 to 4. First the hand-checkable fixture graph (about 12 researchers, 3 components, a singleton, one repeated pair across years, one self-pair after resolution, one unresolved mention), with its expected values written by hand in the test. Then the jobs, each tested on it. Gate: `sbt check`.
- **Wave 2, spark-engineer:** jobs 5 to 11, each tested on the fixture: paths, communities, bridges, k-core, the window comparison, summaries and exports. Gate: `sbt check`.
- **Wave 3, spark-engineer:** the local run on the S1 inputs with `local[*]`, twice, and a comparison of the two outputs. Report everything the spec's last line asks for, per window, plus the integrity violations and the time each job took. Keep the small outputs (manifest, counts, distributions, the event-log summary) for evidence; the Parquet stays under `target/`.
- **Wave 4:** `sbt check`, then a **code-reviewer** pass on the whole Phase 6 change against HEAD. It checks:
  - the spec gate below and S1 to S12;
  - no `collect`, `toLocalIterator` or driver-side graph build over unbounded data;
  - the fixture values are computed by hand, not copied from the code's output;
  - every bridge and community method states its limits.

  Save it as `review-report.md`.

Spec gate:
- Spark performs real distributed transformations and graph analytics.
- No complete graph is collected to the driver.
- Distinct coauthor counts and pair weights pass small known-graph tests.
- Connected components, community assignment behavior, path queries, and k-core or equivalent tests are demonstrated on hand-checkable fixtures.
- Every bridge measure is defined and its limitations are stated.
- Time windows are explicit in outputs.
- Partition and shuffle behavior are documented.
- Code review returns APPROVE.

## Rules
- Files change only through Write or Edit. sbt scalafmt on an agent's own files is a tool (P5-18).
- No AWS write, no EMR step and no S3 write (spark-engineer law 7).
- Commit nothing.

## Evidence
- Reports: `agent-report-<agent>-w<N>.md`.
- Diffs: `diff-<area>.patch`, against a pre-phase snapshot of `modules/spark`, `build.sbt` and `project/`.
- Logs: `logs/phase-06-validation.log`, with `sbt check` and `git status --short`, and the wave-3 run logs.
- Stop at the human gate.
