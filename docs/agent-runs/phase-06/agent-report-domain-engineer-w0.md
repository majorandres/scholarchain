STATUS: COMPLETE
OWNER: domain-engineer
WORK ORDER: Phase 06 wave 0, domain-engineer item: `scholarchain.spark` section in core configuration (S3 to S7), with loader, validation and ConfigSpec tests.

FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/modules/core/src/main/scala/org/scholarchain/core/Configuration.scala (new SparkConfig, SummarySplit, WindowComparison and BenchmarkConfig; `ScholarChainConfig.spark`; parse and `validateSpark`; scalafmt-reformatted)
- /home/majorandres/scholarchain/modules/core/src/main/resources/scholarchain-defaults.conf (new `spark` block)
- /home/majorandres/scholarchain/modules/core/src/main/resources/scholarchain.conf (new `spark` block with the optional env overrides)
- /home/majorandres/scholarchain/modules/core/src/test/scala/org/scholarchain/core/ConfigSpec.scala (4 new tests)

COMMANDS RUN (all with `XDG_RUNTIME_DIR=/tmp/claude-1001/x`, because the sandbox denied sbt's boot socket under /run/user/1001):
- `sbt core/scalafmt core/Test/scalafmt core/test`
- `sbt sparkAnalytics/test check`. The first attempt hit "server already booting" (another sbt was running). A later retry ran to completion.
- `grep -rn` of all modules and tests/ (excluding target/) for readers of `graph.windows` and `algorithms`, and for direct `ScholarChainConfig(` constructors.
My first attempt edited files through a python shell script. The harness denied it, so nothing was changed that way. I redid every edit with Edit.

TEST RESULTS:
- `core/test`: 179 passed, 0 failed (ConfigSpec 37, including the 4 new tests).
- `sbt sparkAnalytics/test check`: success, with the three totals shown at the end of my output tail of 179 (core), 201 and 191. "Test marker updated after 9 passing test tasks" and total time 6m41s. `core` at Scala 2.12 is exercised through the `check` and `sparkAnalytics` tasks. I did not read a separate per-project 2.12 line, because my output tail cut those lines.
- Red evidence is by inspection: the new tests read `c.spark`, which does not exist without the change, so they fail to compile. Each rejection case also depends on `validateSpark`, so the split-over-max test would fail without it.

VALIDATION RESULTS:
- Reader grep: no code outside core reads `config.graph.windows` or `config.algorithms`. The only readers are core's own ConfigSpec lines 43, 44, 63, 89 and 90, and the loader.
- No other code constructs `ScholarChainConfig(...)` directly, so adding the `spark` field breaks nothing.
- Core records: none added.

ASSUMPTIONS:
- The window `all` is the year range 1 to 9999, set in the defaults file, not in code.
- The default summary split is researcher 4000, community 500, path 500, work 5000 (sums to exactly 10000). These are provisional planning values for the human to confirm.
- `maxSteps` defaults to 10, and the diameter sample size to 64. The seed is 441, matching the provisional community seed.

RISKS:
- Window labels `"2023"` and `"2024"` are quoted HOCON keys. The loader uses `ConfigUtil.joinPath`, so this is handled. Spark code should read windows only through `cfg.spark.windows`.
- `maxSemanticSummaries` has an env override but no code-side default. Lowering only the maximum while leaving the split at its defaults fails validation by design.
- ConfigSpec's `fullEnv` supplies the required keys. Other callers of `ConfigLoader.load` get the new section from the defaults, so they need no new variables.

MANUAL ACTION REQUIRED: none. The human should confirm the provisional defaults. Wave 0 completion also depends on build-engineer's spark-graphx change, which I did not touch.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer review plus the `sbt check` that was observed passing. Then wave 1, spark-engineer.

Decision on the provisional sections:
- I kept `graph.windows` (w2015_2019, w2020_2024) and `algorithms.{bridge,community}` in place and did not replace them.
- The Spark job should read only the new `spark` section.
- Reason: nothing outside core reads the old sections today, but removing them would break the existing ConfigSpec assertions. Phase 6 needs different window labels (all, 2023, 2024), so reusing `graph.windows` would change a frozen provisional meaning.
- The provisional `algorithms.community.maxIterations` and `randomSeed` stay unused by Spark. `spark.labelPropagation.maxSteps` and `spark.diameter.seed` are the authoritative values. The provisional sections can be removed in a later cleanup.

Contract changes:
- Configuration layout: new section `scholarchain.spark`, still `configVersion = 1` (additive).
  - Consuming module: sparkAnalytics.
  - Also visible to anything that calls `ConfigLoader.load`.
  - Wire formats and stable IDs are unchanged.
- Spark output records: none needed. Phase 7 reads Parquet, so no new wire format.

Stable ID formulas: unchanged.

Configuration keys (the Scala accessors are on `cfg: ScholarChainConfig`, as `cfg.spark.<field>`):

| Key under `scholarchain.spark` | Default | Env var | Accessor |
|---|---|---|---|
| `windows.<label>.{startYear,endYear}` | `all` = 1..9999; `"2023"` = 2023..2023; `"2024"` = 2024..2024 | none (file-defined) | `windows: Map[String, TimeWindow]` |
| `windowInclusionRule` | `"publication-year"` | `SCHOLARCHAIN_SPARK_WINDOW_INCLUSION_RULE` | `windowInclusionRule` |
| `comparison.baseline` | `"2023"` | `SCHOLARCHAIN_SPARK_COMPARISON_BASELINE` | `comparison.baseline` |
| `comparison.target` | `"2024"` | `SCHOLARCHAIN_SPARK_COMPARISON_TARGET` | `comparison.target` |
| `maxSemanticSummaries` | 10000 | `SCHOLARCHAIN_SPARK_MAX_SEMANTIC_SUMMARIES` | `maxSemanticSummaries` |
| `summarySplit.researcher` | 4000 | `SCHOLARCHAIN_SPARK_SUMMARIES_RESEARCHER` | `summarySplit.researcher` |
| `summarySplit.community` | 500 | `SCHOLARCHAIN_SPARK_SUMMARIES_COMMUNITY` | `summarySplit.community` |
| `summarySplit.path` | 500 | `SCHOLARCHAIN_SPARK_SUMMARIES_PATH` | `summarySplit.path` |
| `summarySplit.work` | 5000 | `SCHOLARCHAIN_SPARK_SUMMARIES_WORK` | `summarySplit.work` (also `summarySplit.total: Long`) |
| `benchmark.pairCount` | 50 | `SCHOLARCHAIN_SPARK_BENCHMARK_PAIR_COUNT` | `benchmark.pairCount` |
| `benchmark.pairsFile` | absent (optional) | `SCHOLARCHAIN_SPARK_BENCHMARK_PAIRS_FILE` | `benchmark.pairsFile: Option[String]` |
| `labelPropagation.maxSteps` | 10 | `SCHOLARCHAIN_SPARK_LPA_MAX_STEPS` | `labelPropagationMaxSteps` |
| `diameter.sampleSize` | 64 | `SCHOLARCHAIN_SPARK_DIAMETER_SAMPLE_SIZE` | `diameterSampleSize` |
| `diameter.seed` | 441 | `SCHOLARCHAIN_SPARK_DIAMETER_SEED` | `diameterSeed: Long` |
| `checkpointDir` | `modules/spark/target/checkpoints` (set an HDFS or S3 URI on EMR) | `SCHOLARCHAIN_SPARK_CHECKPOINT_DIR` | `checkpointDir` |

- Allowed inclusion rules are in `SparkConfig.InclusionRules`, which holds only `publication-year`.
- Validation rejects:
  - empty windows, or an inverted window;
  - an unknown inclusion rule;
  - a comparison label that is not in `windows`, or baseline equal to target;
  - a non-positive `maxSemanticSummaries`, `pairCount`, `maxSteps` or `sampleSize`;
  - a negative summary split entry, or a split sum above the max;
  - a blank `pairsFile` or `checkpointDir`.
- Precedence is unchanged: defaults, then the versioned file, then environment variables.
- Config hash: the config hash now includes the `spark` keys, so run IDs derived from it change once, as intended by S9.
- Processes: `sbt check` ran while other agents were also using sbt. I did not see any failure from infra or build paths.
