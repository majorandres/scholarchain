STATUS: COMPLETE
OWNER: domain-engineer
WORK ORDER: Phase 06 repair-01, wave R1 (P6-05 new spark keys, P6-08 PROVISIONAL wording, finding 13 LPA doc)
FILES CREATED: none (logs only: /home/majorandres/scholarchain/modules/core/target/r1-red.log, r1-green.log, r1-check.log)
FILES MODIFIED:
- /home/majorandres/scholarchain/modules/core/src/main/scala/org/scholarchain/core/Configuration.scala
- /home/majorandres/scholarchain/modules/core/src/main/resources/scholarchain-defaults.conf
- /home/majorandres/scholarchain/modules/core/src/main/resources/scholarchain.conf
- /home/majorandres/scholarchain/modules/core/src/test/scala/org/scholarchain/core/ConfigSpec.scala
COMMANDS RUN (all with XDG_RUNTIME_DIR=/tmp/claude-1001/x, -batch):
- sbt "core/testOnly *ConfigSpec" (red, before implementation) -> r1-red.log, exit 1
- sbt core/scalafmt core/Test/scalafmt -> exit 0
- sbt core/test -> r1-green.log, exit 0
- sbt sparkAnalytics/Test/compile -> success
- sbt check -> r1-check.log, exit 0
TEST RESULTS:
- Red: the new ConfigSpec cases fail to compile against the old code ("Found: 64 Required: Option[String]" on BenchmarkConfig(50, 64, None), plus the missing accessors). The contract did not exist yet.
- Green: core/test passed 183/183 (ConfigSpec 41 total).
- sbt check: success, no [error] lines in r1-check.log. Final totals 241, 201 and 191 passed and 0 failed. Earlier totals in the same run include core 183, 212 and 57. Total time 550 s.
- sparkAnalytics/Test/compile succeeded under Scala 2.12 (core is rebuilt for 2.12 as a dependency).
VALIDATION RESULTS: Core uses only the common subset (case classes, no defaults, plain if/else). The new ConfigSpec cases cover:
- defaults;
- environment overrides;
- rejected values: percentile 0, -0.1 and 1.01; maxHops 0; listSize 0; interval 0; poolSize 1 and 0;
- accepted boundaries: percentile 1 and 0.01; maxHops, listSize and interval equal to 1;
- the pool-versus-pairCount rule: poolSize 10 with pairCount 50 rejected (45<50), poolSize 10 with pairCount 45 accepted, poolSize 10 with pairCount 46 rejected. With the default pairCount of 50, poolSize 10 is rejected and 11 is accepted.
ASSUMPTIONS:
- poolSize is placed in `BenchmarkConfig`, as the second field.
- The red run is a compile failure on the missing contract, not individual assertion failures.
- I found no other constructor call sites for SparkConfig or BenchmarkConfig in modules/spark or tests, so nothing outside core broke.
RISKS: BenchmarkConfig's positional shape changed to (pairCount, poolSize, pairsFile), and SparkConfig has four new fields. Any code that builds these directly must be updated. I found no such code, and sparkAnalytics compiles.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: wave R2 (spark-engineer) reads the new keys. Then the code-reviewer re-review in R4.

Contract changes:
- `SparkConfig` gains `diameterPercentile`, `pathsMaxHops`, `summariesListSize` and `checkpointInterval`, placed before `checkpointDir`.
- `BenchmarkConfig(pairCount, poolSize, pairsFile)` gains `poolSize`.
- Consumers: spark-engineer (JobParams, SparkSupport, PathsJob, RunContext, Pipeline, Fixture) and the integrationTests config tests (these don't depend on sparkAnalytics).
- The config version is unchanged. The change is additive in the .conf files, and the old keys keep their values.

Stable ID formulas: unchanged.

Configuration keys (key, default, env var, accessor):
- scholarchain.spark.diameter.percentile, 0.9, SCHOLARCHAIN_SPARK_DIAMETER_PERCENTILE, `cfg.spark.diameterPercentile: Double`. Valid when 0 < p <= 1.
- scholarchain.spark.paths.maxHops, 20, SCHOLARCHAIN_SPARK_PATHS_MAX_HOPS, `cfg.spark.pathsMaxHops: Int`. Valid when >= 1.
- scholarchain.spark.summaries.listSize, 3, SCHOLARCHAIN_SPARK_SUMMARIES_LIST_SIZE, `cfg.spark.summariesListSize: Int`. Valid when >= 1.
- scholarchain.spark.checkpointInterval, 5, SCHOLARCHAIN_SPARK_CHECKPOINT_INTERVAL, `cfg.spark.checkpointInterval: Int`. Valid when >= 1.
- scholarchain.spark.benchmark.poolSize, 64, SCHOLARCHAIN_SPARK_BENCHMARK_POOL_SIZE, `cfg.spark.benchmark.poolSize: Int`. Valid when >= 2 and poolSize*(poolSize-1)/2 >= benchmark.pairCount.
- The validation error text for the pool rule names "spark.benchmark.poolSize" and gives the distinct pair count.
- `cfg.spark.benchmark.pairCount` is the existing key, now second to poolSize in the same case class.

Other changes:
- P6-08: the Spark section comment in scholarchain-defaults.conf now says "These values were confirmed at the Phase 6 gate (decisions.md P6-08)". The older provisional `graph.windows` and `algorithms.*` sections are untouched.
- Finding 13: the `SparkConfig` doc for `labelPropagationMaxSteps` now says LPA uses DataFrame joins and aggregations, not Pregel. The comment in the defaults file says the same.
- Nothing was changed under modules/entity-resolution/**, gold/ or adjudications/. Nothing was committed, and there was no AWS use.
