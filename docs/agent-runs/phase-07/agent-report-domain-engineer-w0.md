STATUS: BLOCKED-ON (partial: core work complete and green; full `sbt check` not observed passing)
OWNER: domain-engineer
WORK ORDER: docs/agent-runs/phase-07/prompt.md, wave 0: L4 (storage configuration), the core part of L6 (graph labels) and L9 (spark export keys)

FILES CREATED: none

FILES MODIFIED (all under modules/core):
- src/main/scala/org/scholarchain/core/Configuration.scala
- src/main/scala/org/scholarchain/core/Enums.scala
- src/main/scala/org/scholarchain/core/StableIds.scala (`isNodeId` handles the two new node types)
- src/main/resources/scholarchain.conf
- src/main/resources/scholarchain-defaults.conf
- src/test/scala/org/scholarchain/core/ConfigSpec.scala
- src/test/scala/org/scholarchain/core/WireContractSpec.scala

COMMANDS RUN:
- `sbt core/scalafmt core/Test/scalafmt core/test`
- `sbt sparkAnalytics/compile`
- `sbt check` (twice)
- `sbt hadoop/Test/compile entityResolution/Test/compile storage/Test/compile rag/Test/compile services/Test/compile integrationTests/Test/compile sparkAnalytics/Test/compile`
- grep and read-only inspection

TEST RESULTS:
- `core/test` passed: 191 of 191. Per suite: ConfigSpec 48, WireContractSpec 47, ValidationSpec 47, StableIdSpec 31, Phase5Spec 18. One pre-existing warning in Phase5Spec (E129), unchanged.
- `sparkAnalytics/compile` passed. It compiles `core` under Scala 2.12.18 (core's 2.12 build runs through sparkAnalytics), so the shared-subset rule holds.
- `Test/compile` passed for hadoop, entityResolution, storage, rag, services and integrationTests.
- `sparkAnalytics/Test/compile` FAILED: `Wave2Spec.scala:841` calls `SummarySplit(2, 1, 1, 2)`, and `SummarySplit` now has 5 fields. This is the expected consequence of the L9 change and belongs to spark-engineer.
- `sbt check` did not pass. Both runs stopped at `Compile / scalafmtSbtCheck` because `project/Dependencies.scala` is "not formatted properly". That is build-engineer's in-progress file, so I treat it as a race. I could not rerun after it settled. Spark's tests were therefore never reached by `sbt check`. They will also fail at run time until spark-engineer updates `Fixture.scala` (it still sets the removed env vars).
- Red evidence is by inspection. The new ConfigSpec and WireContractSpec tests reference types and fields that do not exist without this change (`BucketsConfig`, `StorageConfig.tableName`, `NodeType.graphLabel`, and so on). They cannot compile against the old code, so a literal failing run was not captured.

VALIDATION RESULTS:
- No reader of the removed keys or env vars exists under `modules/entity-resolution/**` or `modules/hadoop/**`. A8 is untouched and no key was kept as deprecated.
- Hadoop's derived output base now uses `storage.buckets.curated`. The ConfigSpec test still expects `s3://test-data-bucket/hadoop`.
- Readers of the removed keys, from a grep outside target/ and .git (docs/ excluded):
  - core (all changed here): `Configuration.scala`, both `.conf` files, `ConfigSpec`.
  - core test wire samples `modules/core/src/test/resources/wire/RunManifest.json` and `EvidenceBundle.json` contain the literal text `s3://${SCHOLARCHAIN_DATA_BUCKET}/…`. It is a sample URI string, not config, and I left it frozen.
  - `modules/spark/src/test/scala/org/scholarchain/spark/Fixture.scala:457-461` sets `SCHOLARCHAIN_DATA_BUCKET`, `SCHOLARCHAIN_VECTOR_INDEX` and `SCHOLARCHAIN_DYNAMODB_TABLE`. This is BLOCKED-ON spark-engineer: switch to the new required env vars below.
  - `modules/spark/src/test/scala/org/scholarchain/spark/Wave2Spec.scala:841` uses `SummarySplit(2, 1, 1, 2)`. This is BLOCKED-ON spark-engineer.
  - `modules/spark/src/main/scala/.../RunContext.scala:130-135` hashes only 4 summarySplit fields (the run ID depends on it). `Pipeline.scala:503-507` writes only 4 fields. SemanticSummaries.scala also reads `summarySplit`. These are spark-engineer's decision; I changed nothing. Whether the 5th field and the new `exports` keys should enter the run-ID hash is spark's call.
  - `modules/spark/README.md:365` says the split is "4000, 500, 500, 5000"; lines 550-554 list the old env vars. Spark-engineer.
  - `datasets/scripts/validate_manifest.py:232-234` requires the manifest to name `SCHOLARCHAIN_DATA_BUCKET` and mentions it as "core's bucket variable". BLOCKED-ON dataset-engineer. The env var is no longer read by core; the curated bucket variable is now `SCHOLARCHAIN_BUCKET_CURATED`.
  - `infra/terraform/envs/course/main.tf:221-229` sets `SCHOLARCHAIN_DATA_BUCKET`, `SCHOLARCHAIN_DYNAMODB_TABLE_RUNS` and `SCHOLARCHAIN_DYNAMODB_TABLE_QUERY`. BLOCKED-ON infra-engineer. Terraform already sets `SCHOLARCHAIN_BUCKET_RAW/CURATED/GRAPH/RAG/REPORTS`, `SCHOLARCHAIN_VECTOR_BUCKET`, `SCHOLARCHAIN_NEPTUNE_ENDPOINT` and `SCHOLARCHAIN_NEPTUNE_PORT`, which match my names. Infra must add: `SCHOLARCHAIN_BUCKET_ARTIFACTS`, `SCHOLARCHAIN_BUCKET_LOGS`, `SCHOLARCHAIN_TABLE_PREFIX` (the value of `module.foundation.name_prefix`) and `SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN`. It can drop `SCHOLARCHAIN_DATA_BUCKET` and the two `SCHOLARCHAIN_DYNAMODB_TABLE_*` variables.
  - `infra/terraform/README.md:413-415` describes the old single-bucket contract (infra-engineer).
- No other module (hadoop, entity-resolution, storage, rag, services, tests) constructs or matches `StorageConfig`, `SparkConfig`, `SummarySplit`, `NodeType` or `EdgeType`.
- No exhaustive match on `NodeType` or `EdgeType` exists outside core. In core only `Ids.isNodeId` matched exhaustively; I extended it. Spark's `Exports.scala` only references existing cases by name.

ASSUMPTIONS:
- Terraform names a table `"${name_prefix}-${each.key}"` (`infra/terraform/modules/dynamodb/main.tf:19`), where the key is the logical name. So full table name = `<storage.tablePrefix>-<logical name>`. `tablePrefix` is the value of Terraform's `name_prefix`. Logical names default to `RunLedger`, `EntityLinkCache`, `QuerySession`, `EvidenceBundle`, `ArtifactRegistry`. They have no env override, since they are Terraform's map keys.
- A DatasetSnapshot node's ID is the run ID (`sc-run:v1:...`), because the work order says one vertex per run carrying `runId`. `isNodeId(DatasetSnapshotNode, id)` is `isRunId(id)`. Spark-engineer must use the run ID as `~id`, or tell me to change this. An AuthorMention node's ID is a mention ID (`isMentionId`).
- Direction of `AUTHORED`: `EdgeType.AuthoredBy.sourceType` is Researcher and `targetType` is Work, as L6 says. The Phase 6 export wrote `AUTHORED_BY` from the work to the researcher. Spark-engineer should write `AUTHORED` as Researcher to Work in the new export. `sourceType` and `targetType` are informational and not validated on `GraphEdge`.
- `DERIVED_FROM` is typed Work to DatasetSnapshot, and `PUBLISHED_IN` Work to Venue. `AFFILIATED_WITH` is Researcher to Institution. `HAS_TOPIC` is Work to Topic. These are my reading of the spec graph model; confirm if wrong.
- Retry defaults are my choice: `maxAttempts` 5, `baseDelayMs` 200, `maxDelayMs` 10000. Neptune load timeout 3600 s and poll interval 10 s are also my choice.
- The service maximums (500, 25) come from L14, which I did not re-fetch.

RISKS:
- Wire formats frozen in Phases 3 to 6 are unchanged: every existing `wire` value and the order of existing enum members are the same. New members are appended.
- `NodeType.values` and `EdgeType.values` are longer. `Ids.isAnyNodeId` now also accepts a run ID, so a `GraphEdge` endpoint can be a run ID (needed for `DERIVED_FROM`).
- The `SummarySplit` default is now 4000/500/500/4000/1000, so the old default (work = 5000) no longer exists. A spark run with the old split gets a different run ID by design.
- `SparkConfig` and `StorageConfig` gained fields, so any positional construction elsewhere breaks. I found none besides the spark test above.
- The guard blocked two of my command shapes (`export XDG_RUNTIME_DIR=…` followed by a `$XDG_RUNTIME_DIR` write target, and a grep regex it read as a K2 `set`). I reran them in compliant forms and did not work around anything.

MANUAL ACTION REQUIRED: none from the human. Routing needed: spark-engineer (Fixture, Wave2Spec, README, RunContext and Pipeline summarySplit handling), infra-engineer (env vars and README), dataset-engineer (`validate_manifest.py`), build-engineer (formatting of `project/Dependencies.scala`, which currently fails `scalafmtSbtCheck`).

BLOCKED-ON OWNER: build-engineer, for the `sbt check` gate. Spark-engineer for the spark test compile errors. Infra-engineer and dataset-engineer, per the list above.
BLOCKED-ON EVIDENCE: `[error] scalafmt: /home/majorandres/scholarchain/project/Dependencies.scala isn't formatted properly!` (2 consecutive runs). `Wave2Spec.scala:841:71: not enough arguments for method apply … Unspecified value parameter topicInstitution.`
NEXT GATE: rerun `sbt check` after build-engineer's formatting is fixed and spark-engineer has updated its tests. Core is green by itself.

Contract changes (core, consumers):
- `StorageConfig` replaced `dataBucket`, `vectorIndex` and `dynamoTable` with `buckets`, `vectorIndexes`, `tablePrefix`, `tables`, `neptuneLoadRoleArn`, `batch`, `retry`, `neptune` (consumers: storage, services, rag, hadoop through `resolvedOutputBase`, spark).
- `SummarySplit` has a 5th field, `topicInstitution` (spark, storage, rag).
- `SparkConfig` has 2 new fields (spark).
- `NodeType` gained `graphLabel` and the cases `AuthorMentionNode` and `DatasetSnapshotNode`. `EdgeType` gained `graphLabel`, `sourceType` and `targetType`, and the cases `ResolvesTo` and `DerivedFrom`. Both have `fromGraphLabel`. No wire format or schema version changed. SUPPORTED_BY and TextChunk are not added; they are Phase 8.
- `configVersion` stays 1.

Stable ID formulas: unchanged. `isNodeId` now accepts a mention ID for AuthorMention and a run ID for DatasetSnapshot.

Configuration precedence: built-in defaults < `scholarchain.conf` < environment variables (injected Map; only names referenced in `scholarchain.conf` apply).

Configuration keys. Each line gives the accessor on `ScholarChainConfig`, its type, the default, and the env override.

Required, no default (the load fails if the env var is missing):
- `storage.buckets.raw` (String): `SCHOLARCHAIN_BUCKET_RAW`
- `storage.buckets.curated` (String): `SCHOLARCHAIN_BUCKET_CURATED`
- `storage.buckets.graph` (String): `SCHOLARCHAIN_BUCKET_GRAPH`
- `storage.buckets.rag` (String): `SCHOLARCHAIN_BUCKET_RAG`
- `storage.buckets.artifacts` (String): `SCHOLARCHAIN_BUCKET_ARTIFACTS`
- `storage.buckets.logs` (String): `SCHOLARCHAIN_BUCKET_LOGS`
- `storage.buckets.reports` (String): `SCHOLARCHAIN_BUCKET_REPORTS`
- `storage.vectorBucket` (String): `SCHOLARCHAIN_VECTOR_BUCKET` (unchanged)
- `storage.tablePrefix` (String): `SCHOLARCHAIN_TABLE_PREFIX`
- `storage.neptuneEndpoint` (String): `SCHOLARCHAIN_NEPTUNE_ENDPOINT` (unchanged)
- `storage.neptuneLoadRoleArn` (String): `SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN`

Defaulted:
- `storage.neptunePort` (Int), default 8182, `SCHOLARCHAIN_NEPTUNE_PORT`
- `storage.vectorIndexes.researcherProfile`, default `researcher-profile-v1`, `SCHOLARCHAIN_VECTOR_INDEX_RESEARCHER_PROFILE`
- `storage.vectorIndexes.community`, default `collaboration-community-v1`, `SCHOLARCHAIN_VECTOR_INDEX_COMMUNITY`
- `storage.vectorIndexes.paperAbstract`, default `paper-abstract-v1`, `SCHOLARCHAIN_VECTOR_INDEX_PAPER_ABSTRACT`
- `storage.vectorIndexes.path`, default `collaboration-path-v1`, `SCHOLARCHAIN_VECTOR_INDEX_PATH`
- `storage.vectorIndexes.topicInstitution`, default `topic-institution-summary-v1`, `SCHOLARCHAIN_VECTOR_INDEX_TOPIC_INSTITUTION`
- `storage.tables.runLedger` / `entityLinkCache` / `querySession` / `evidenceBundle` / `artifactRegistry`, defaults `RunLedger`, `EntityLinkCache`, `QuerySession`, `EvidenceBundle`, `ArtifactRegistry`, no env override
- `storage.batch.s3VectorsPut` (Int), default 500, validated 1 to 500, `SCHOLARCHAIN_BATCH_S3_VECTORS_PUT`
- `storage.batch.dynamoWrite` (Int), default 25, validated 1 to 25, `SCHOLARCHAIN_BATCH_DYNAMO_WRITE`
- `storage.retry.maxAttempts` (Int), default 5, validated at least 1, `SCHOLARCHAIN_RETRY_MAX_ATTEMPTS`
- `storage.retry.baseDelayMs` (Long), default 200, validated at least 1, `SCHOLARCHAIN_RETRY_BASE_DELAY_MS`
- `storage.retry.maxDelayMs` (Long), default 10000, validated at least `baseDelayMs`, `SCHOLARCHAIN_RETRY_MAX_DELAY_MS`
- `storage.neptune.loaderParallelism` (String), default `MEDIUM`, allowed LOW, MEDIUM, HIGH, OVERSUBSCRIBE (case-sensitive), `SCHOLARCHAIN_NEPTUNE_LOADER_PARALLELISM`
- `storage.neptune.loadTimeoutSeconds` (Int), default 3600, validated at least the poll interval, `SCHOLARCHAIN_NEPTUNE_LOAD_TIMEOUT_SECONDS`
- `storage.neptune.pollIntervalSeconds` (Int), default 10, validated at least 1, `SCHOLARCHAIN_NEPTUNE_POLL_INTERVAL_SECONDS`
- `spark.summarySplit.topicInstitution` (Int), default 1000, `SCHOLARCHAIN_SPARK_SUMMARIES_TOPIC_INSTITUTION`. The rest of the split is researcher 4000, community 500, path 500, work 4000; the sum must not exceed `spark.maxSemanticSummaries` (10000).
- `spark.exports.supportingWorkIdsInline` (Int, `SparkConfig.supportingWorkIdsInline`), default 10, validated at least 1, `SCHOLARCHAIN_SPARK_EXPORTS_SUPPORTING_WORK_IDS_INLINE`
- `spark.exports.evidenceShards` (Int, `SparkConfig.evidenceShards`), default 1024, validated at least 1, `SCHOLARCHAIN_SPARK_EXPORTS_EVIDENCE_SHARDS`

Exact accessor names, all on `ScholarChainConfig`:
- `cfg.storage.buckets.{raw, curated, graph, rag, artifacts, logs, reports}`
- `cfg.storage.vectorBucket`
- `cfg.storage.vectorIndexes.{researcherProfile, community, paperAbstract, path, topicInstitution}`
- `cfg.storage.tablePrefix`
- `cfg.storage.tables.{runLedger, entityLinkCache, querySession, evidenceBundle, artifactRegistry}` (logical names)
- Full table names:
  - `cfg.storage.runLedgerTable`
  - `cfg.storage.entityLinkCacheTable`
  - `cfg.storage.querySessionTable`
  - `cfg.storage.evidenceBundleTable`
  - `cfg.storage.artifactRegistryTable`
  - `cfg.storage.tableName(logical)`
  - `StorageConfig.tableName(prefix, logical)`
- `cfg.storage.neptuneEndpoint`, `cfg.storage.neptunePort`, `cfg.storage.neptuneLoadRoleArn`
- `cfg.storage.batch.{s3VectorsPut, dynamoWrite}`
- `cfg.storage.retry.{maxAttempts, baseDelayMs, maxDelayMs}`
- `cfg.storage.neptune.{loaderParallelism, loadTimeoutSeconds, pollIntervalSeconds}`
- Constants `StorageConfig.MaxS3VectorsPut` (500), `StorageConfig.MaxDynamoWrite` (25), `StorageConfig.LoaderParallelism`
- `cfg.spark.summarySplit.{researcher, community, path, work, topicInstitution}` (and `.total`)
- `cfg.spark.supportingWorkIdsInline`
- `cfg.spark.evidenceShards`
- Enums: `NodeType.X.graphLabel`, `NodeType.fromGraphLabel`, `EdgeType.X.graphLabel`, `.sourceType`, `.targetType`, `EdgeType.fromGraphLabel`
  - Labels. `NodeType`: Researcher, Work, Venue, Institution, Topic, AuthorMention, DatasetSnapshot. `EdgeType`: Coauthor is COAUTHORED_WITH; AuthoredBy is AUTHORED; PublishedIn, AffiliatedWith, HasTopic, ResolvesTo and DerivedFrom keep their names.
  - New cases: `NodeType.AuthorMentionNode` (wire `AUTHOR_MENTION`), `NodeType.DatasetSnapshotNode` (wire `DATASET_SNAPSHOT`), `EdgeType.ResolvesTo` (wire `RESOLVES_TO`), `EdgeType.DerivedFrom` (wire `DERIVED_FROM`).

Stray processes: none started in the background.
