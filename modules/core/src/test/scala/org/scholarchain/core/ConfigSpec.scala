package org.scholarchain.core

import com.typesafe.config.ConfigFactory

/** Configuration loading. The process environment is never read: tests inject an env Map. */
class ConfigSpec extends munit.FunSuite {

  // Obviously fake values, supplied only through the injected map.
  private val fullEnv: Map[String, String] = Map(
    "SCHOLARCHAIN_AWS_REGION" -> "test-region-1",
    "SCHOLARCHAIN_BUCKET_RAW" -> "test-raw-bucket",
    "SCHOLARCHAIN_BUCKET_CURATED" -> "test-data-bucket",
    "SCHOLARCHAIN_BUCKET_GRAPH" -> "test-graph-bucket",
    "SCHOLARCHAIN_BUCKET_RAG" -> "test-rag-bucket",
    "SCHOLARCHAIN_BUCKET_ARTIFACTS" -> "test-artifacts-bucket",
    "SCHOLARCHAIN_BUCKET_LOGS" -> "test-logs-bucket",
    "SCHOLARCHAIN_BUCKET_REPORTS" -> "test-reports-bucket",
    "SCHOLARCHAIN_VECTOR_BUCKET" -> "test-vector-bucket",
    "SCHOLARCHAIN_TABLE_PREFIX" -> "test-prefix",
    "SCHOLARCHAIN_NEPTUNE_ENDPOINT" -> "neptune.test.invalid",
    "SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN" -> "arn:aws:iam::000000000000:role/test-load-role",
    "SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID" -> "test-synthesis-model",
    "SCHOLARCHAIN_ANTHROPIC_SECRET_ID" -> "test/anthropic-secret-id",
    "SCHOLARCHAIN_EMBEDDING_MODEL_ID" -> "test-embedding-model",
    "SCHOLARCHAIN_EMBEDDING_DIMENSION" -> "8",
    "SCHOLARCHAIN_VOYAGE_SECRET_ID" -> "test/voyage-secret-id"
  )

  private def load(env: Map[String, String]) = ConfigLoader.load(env)

  private def loaded(env: Map[String, String]): ScholarChainConfig =
    load(env) match {
      case Right(c) => c
      case Left(es) => fail("expected a valid configuration, got " + es)
    }

  test("the versioned files plus a full environment load") {
    val c = loaded(fullEnv)
    assertEquals(c.configVersion, SchemaVersions.Config)
    assertEquals(c.storage.region, "test-region-1")
    assertEquals(c.storage.buckets.curated, "test-data-bucket")
    assertEquals(c.storage.neptuneEndpoint, "neptune.test.invalid")
    assertEquals(c.storage.neptunePort, 8182)
    assertEquals(c.storage.prefixes.raw, "raw/")
    assertEquals(c.llm.provider, LlmProvider.AnthropicLlm)
    assertEquals(c.llm.anthropicSecretId, Some("test/anthropic-secret-id"))
    assertEquals(c.embedding.provider, EmbeddingProvider.VoyageEmbedding)
    assertEquals(c.embedding.dimension, 8)
    assertEquals(c.graph.windows.keySet, Set("w2015_2019", "w2020_2024"))
    assertEquals(c.graph.windows("w2020_2024"), TimeWindow(2020, 2024))
  }

  test("dataset caps default to the values in datasets/dataset-manifest.yaml") {
    val caps = loaded(fullEnv).datasets.caps
    assertEquals(caps(SourceType.Dblp), DatasetCap(400000L, 4294967296L))
    assertEquals(caps(SourceType.OpenAlex), DatasetCap(100000L, 2147483648L))
    assertEquals(caps(SourceType.Crossref), DatasetCap(100000L, 2147483648L))
    assertEquals(caps(SourceType.Orcid), DatasetCap(50000L, 1073741824L))
  }

  test("precedence: the versioned file overrides the built-in defaults") {
    val c = loaded(fullEnv)
    // defaults say graph-policy-default / er-policy-default, the versioned file pins the v1 names
    assertEquals(c.graph.policyVersion, "graph-policy-v1")
    assertEquals(c.graph.metricVersion, "metrics-v1")
    assertEquals(c.entityResolution.policyVersion, "er-policy-v2")
    // values only in the defaults file are kept
    assertEquals(c.entityResolution.acceptThreshold, 0.90)
    assertEquals(c.algorithms.community.randomSeed, 441L)
  }

  test("P5-12: SCHOLARCHAIN_ER_POLICY_VERSION still selects er-policy-v1 over the v2 default") {
    assertEquals(loaded(fullEnv).entityResolution.policyVersion, "er-policy-v2")
    val c = loaded(fullEnv ++ Map("SCHOLARCHAIN_ER_POLICY_VERSION" -> "er-policy-v1"))
    assertEquals(c.entityResolution.policyVersion, "er-policy-v1")
  }

  test("precedence: environment variables override the versioned file and the defaults") {
    val c = loaded(
      fullEnv ++ Map(
        "SCHOLARCHAIN_GRAPH_POLICY_VERSION" -> "graph-policy-v9",
        "SCHOLARCHAIN_ER_ACCEPT_THRESHOLD" -> "0.95",
        "SCHOLARCHAIN_NEPTUNE_PORT" -> "9999",
        "SCHOLARCHAIN_PREFIX_RAW" -> "bronze/",
        "SCHOLARCHAIN_BRIDGE_TOP_K" -> "7",
        "SCHOLARCHAIN_COMMUNITY_SEED" -> "13",
        "SCHOLARCHAIN_LLM_MAX_CONCURRENCY" -> "5",
        "SCHOLARCHAIN_DATASET_ORCID_MAX_RECORDS" -> "123"
      )
    )
    assertEquals(c.graph.policyVersion, "graph-policy-v9")
    assertEquals(c.entityResolution.acceptThreshold, 0.95)
    assertEquals(c.storage.neptunePort, 9999)
    assertEquals(c.storage.prefixes.raw, "bronze/")
    assertEquals(c.algorithms.bridge.topK, 7)
    assertEquals(c.algorithms.community.randomSeed, 13L)
    assertEquals(c.llm.maxConcurrency, 5)
    assertEquals(c.datasets.caps(SourceType.Orcid).maxRecords, 123L)
    assertEquals(c.datasets.caps(SourceType.Orcid).maxBytes, 1073741824L)
  }

  test("precedence is defaults < versioned file < environment (three synthetic layers)") {
    val defaults = ConfigFactory.parseString("scholarchain.x { a = 1, b = 1, c = 1 }")
    val versioned =
      ConfigFactory.parseString("scholarchain.x { b = 2, c = 2, c = ${?SCHOLARCHAIN_VAR_C} }")
    val env = Map("SCHOLARCHAIN_VAR_C" -> "3")
    val r = ConfigLoader.resolve(defaults, versioned, env)
    assertEquals(r.getInt("scholarchain.x.a"), 1)
    assertEquals(r.getInt("scholarchain.x.b"), 2)
    assertEquals(r.getInt("scholarchain.x.c"), 3)
    assertEquals(
      ConfigLoader.resolve(defaults, versioned, Map.empty).getInt("scholarchain.x.c"),
      2
    )
  }

  test("the process environment and system properties are not consulted") {
    val before = load(fullEnv)
    System.setProperty("scholarchain.storage.buckets.curated", "from-system-property")
    try {
      assertEquals(load(fullEnv), before)
      // the real environment lacks the required variables, so an empty injected map must fail
      assert(load(Map.empty).isLeft)
    } finally System.clearProperty("scholarchain.storage.buckets.curated")
  }

  test("a missing required value fails and names the key") {
    val missing = fullEnv - "SCHOLARCHAIN_BUCKET_CURATED"
    val result = load(missing)
    assert(result.isLeft)
    assert(result.left.getOrElse(Nil).exists(_.contains("buckets")), result.toString)
    Map(
      "SCHOLARCHAIN_AWS_REGION" -> "region",
      "SCHOLARCHAIN_BUCKET_RAW" -> "buckets",
      "SCHOLARCHAIN_BUCKET_GRAPH" -> "buckets",
      "SCHOLARCHAIN_BUCKET_RAG" -> "buckets",
      "SCHOLARCHAIN_BUCKET_ARTIFACTS" -> "buckets",
      "SCHOLARCHAIN_BUCKET_LOGS" -> "buckets",
      "SCHOLARCHAIN_BUCKET_REPORTS" -> "buckets",
      "SCHOLARCHAIN_VECTOR_BUCKET" -> "vectorBucket",
      "SCHOLARCHAIN_TABLE_PREFIX" -> "tablePrefix",
      "SCHOLARCHAIN_NEPTUNE_ENDPOINT" -> "neptuneEndpoint",
      "SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN" -> "neptuneLoadRoleArn",
      "SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID" -> "synthesisModelId",
      "SCHOLARCHAIN_EMBEDDING_MODEL_ID" -> "modelId",
      "SCHOLARCHAIN_EMBEDDING_DIMENSION" -> "dimension"
    ).foreach { case (variable, key) =>
      val r = load(fullEnv - variable)
      assert(r.isLeft, variable + " must be required")
      assert(r.left.getOrElse(Nil).exists(_.contains(key)), variable + " -> " + r)
    }
  }

  test("a required secret ID is enforced for the selected provider only") {
    assert(load(fullEnv - "SCHOLARCHAIN_ANTHROPIC_SECRET_ID").isLeft)
    assert(load(fullEnv - "SCHOLARCHAIN_VOYAGE_SECRET_ID").isLeft)
    // Bedrock for both: no external secret is needed
    val bedrock =
      fullEnv - "SCHOLARCHAIN_ANTHROPIC_SECRET_ID" - "SCHOLARCHAIN_VOYAGE_SECRET_ID" ++ Map(
        "SCHOLARCHAIN_LLM_PROVIDER" -> "bedrock",
        "SCHOLARCHAIN_EMBEDDING_PROVIDER" -> "bedrock"
      )
    val c = loaded(bedrock)
    assertEquals(c.llm.provider, LlmProvider.BedrockLlm)
    assertEquals(c.embedding.provider, EmbeddingProvider.BedrockEmbedding)
  }

  test("an unknown provider is rejected") {
    assert(load(fullEnv + ("SCHOLARCHAIN_LLM_PROVIDER" -> "openai")).isLeft)
    assert(load(fullEnv + ("SCHOLARCHAIN_EMBEDDING_PROVIDER" -> "other")).isLeft)
  }

  test("invalid values are rejected") {
    assert(load(fullEnv + ("SCHOLARCHAIN_ER_ACCEPT_THRESHOLD" -> "1.5")).isLeft)
    assert(
      load(fullEnv + ("SCHOLARCHAIN_ER_REJECT_THRESHOLD" -> "0.95")).isLeft
    ) // reject >= accept
    assert(load(fullEnv + ("SCHOLARCHAIN_EMBEDDING_DIMENSION" -> "0")).isLeft)
    assert(load(fullEnv + ("SCHOLARCHAIN_EMBEDDING_DIMENSION" -> "many")).isLeft)
    assert(load(fullEnv + ("SCHOLARCHAIN_DATASET_DBLP_MAX_RECORDS" -> "0")).isLeft)
    assert(load(fullEnv + ("SCHOLARCHAIN_LLM_MAX_OUTPUT_TOKENS" -> "-1")).isLeft)
  }

  test("a graph window whose start year exceeds its end year is rejected") {
    val bad = ConfigFactory.parseString(
      "scholarchain.graph.windows.bad { startYear = 2025, endYear = 2020 }"
    )
    val result = ConfigLoader.load(
      ConfigLoader.classpathDefaults(),
      bad.withFallback(ConfigLoader.classpathVersioned()),
      fullEnv
    )
    assert(result.left.getOrElse(Nil).exists(_.contains("after end year")), result.toString)
  }

  test("an unsupported configuration version is rejected") {
    val v2 = ConfigFactory.parseString("scholarchain.configVersion = 2")
    assert(
      ConfigLoader
        .load(
          v2.withFallback(ConfigLoader.classpathDefaults()),
          ConfigLoader.classpathVersioned(),
          fullEnv
        )
        .isLeft
    )
  }

  test("variables outside the versioned file's references are ignored") {
    val c = loaded(fullEnv ++ Map("PATH" -> "/x", "NOT_REFERENCED" -> "1", "bad.name" -> "v"))
    assertEquals(c, loaded(fullEnv))
  }

  test("config hash is stable, content-addressed, and changes with the environment") {
    def hash(env: Map[String, String]): String =
      ConfigLoader.configHash(
        ConfigLoader.resolve(
          ConfigLoader.classpathDefaults(),
          ConfigLoader.classpathVersioned(),
          env
        )
      )
    assertEquals(hash(fullEnv), hash(fullEnv))
    assert(Ids.isContentHash(hash(fullEnv)))
    assertNotEquals(
      hash(fullEnv),
      hash(fullEnv + ("SCHOLARCHAIN_BUCKET_CURATED" -> "other-bucket"))
    )
  }

  test("no secret value is configurable: only secret IDs are") {
    val files = List(ConfigLoader.classpathDefaults(), ConfigLoader.classpathVersioned())
    val text = files.map(_.root().render()).mkString("\n").toLowerCase
    assert(!text.contains("secretkey"))
    assert(!text.contains("password"))
    assert(!text.contains("apikey"))
    assert(!text.contains("sk-"))
  }

  test("S4 to S7: spark section defaults") {
    val k = loaded(fullEnv).spark
    assertEquals(
      k.windows,
      Map(
        "all" -> TimeWindow(1, 9999),
        "2023" -> TimeWindow(2023, 2023),
        "2024" -> TimeWindow(2024, 2024)
      )
    )
    assertEquals(k.windowInclusionRule, "publication-year")
    assertEquals(k.comparison, WindowComparison("2023", "2024"))
    assertEquals(k.maxSemanticSummaries, 10000)
    assertEquals(k.summarySplit, SummarySplit(4000, 500, 500, 4000, 1000))
    assertEquals(k.summarySplit.total, k.maxSemanticSummaries.toLong)
    assertEquals(k.benchmark, BenchmarkConfig(50, 64, None))
    assertEquals(k.labelPropagationMaxSteps, 10)
    assertEquals(k.diameterSampleSize, 64)
    assertEquals(k.diameterSeed, 441L)
    assertEquals(k.checkpointDir, "modules/spark/target/checkpoints")
  }

  test("S4 to S7: spark environment overrides") {
    val k = loaded(
      fullEnv ++ Map(
        "SCHOLARCHAIN_SPARK_MAX_SEMANTIC_SUMMARIES" -> "100",
        "SCHOLARCHAIN_SPARK_SUMMARIES_RESEARCHER" -> "40",
        "SCHOLARCHAIN_SPARK_SUMMARIES_COMMUNITY" -> "10",
        "SCHOLARCHAIN_SPARK_SUMMARIES_PATH" -> "10",
        "SCHOLARCHAIN_SPARK_SUMMARIES_WORK" -> "30",
        "SCHOLARCHAIN_SPARK_SUMMARIES_TOPIC_INSTITUTION" -> "10",
        "SCHOLARCHAIN_SPARK_BENCHMARK_PAIR_COUNT" -> "5",
        "SCHOLARCHAIN_SPARK_BENCHMARK_PAIRS_FILE" -> "/tmp/pairs.txt",
        "SCHOLARCHAIN_SPARK_LPA_MAX_STEPS" -> "3",
        "SCHOLARCHAIN_SPARK_DIAMETER_SAMPLE_SIZE" -> "8",
        "SCHOLARCHAIN_SPARK_DIAMETER_SEED" -> "7",
        "SCHOLARCHAIN_SPARK_CHECKPOINT_DIR" -> "s3://test-bucket/ckpt/",
        "SCHOLARCHAIN_SPARK_COMPARISON_BASELINE" -> "2024",
        "SCHOLARCHAIN_SPARK_COMPARISON_TARGET" -> "2023"
      )
    ).spark
    assertEquals(k.maxSemanticSummaries, 100)
    assertEquals(k.summarySplit, SummarySplit(40, 10, 10, 30, 10))
    assertEquals(k.benchmark, BenchmarkConfig(5, 64, Some("/tmp/pairs.txt")))
    assertEquals(k.labelPropagationMaxSteps, 3)
    assertEquals(k.diameterSampleSize, 8)
    assertEquals(k.diameterSeed, 7L)
    assertEquals(k.checkpointDir, "s3://test-bucket/ckpt/")
    assertEquals(k.comparison, WindowComparison("2024", "2023"))
  }

  test("S7: a summary split above the maximum is rejected; equal to it is accepted") {
    val ok = Map(
      "SCHOLARCHAIN_SPARK_MAX_SEMANTIC_SUMMARIES" -> "100",
      "SCHOLARCHAIN_SPARK_SUMMARIES_RESEARCHER" -> "40",
      "SCHOLARCHAIN_SPARK_SUMMARIES_COMMUNITY" -> "10",
      "SCHOLARCHAIN_SPARK_SUMMARIES_PATH" -> "10",
      "SCHOLARCHAIN_SPARK_SUMMARIES_WORK" -> "30",
      "SCHOLARCHAIN_SPARK_SUMMARIES_TOPIC_INSTITUTION" -> "10"
    )
    assert(load(fullEnv ++ ok).isRight)
    val over = load(fullEnv ++ ok + ("SCHOLARCHAIN_SPARK_SUMMARIES_TOPIC_INSTITUTION" -> "11"))
    assert(over.isLeft)
    assert(over.left.toOption.get.exists(_.contains("spark.summarySplit sums to 101")))
    assert(load(fullEnv + ("SCHOLARCHAIN_SPARK_SUMMARIES_PATH" -> "-1")).isLeft)
    // the default split (10000) is rejected when only the maximum is lowered
    assert(load(fullEnv + ("SCHOLARCHAIN_SPARK_MAX_SEMANTIC_SUMMARIES" -> "9999")).isLeft)
  }

  test("S4 to S6: invalid spark values are rejected") {
    def bad(k: String, v: String) = assert(load(fullEnv + (k -> v)).isLeft, k + "=" + v)
    bad("SCHOLARCHAIN_SPARK_WINDOW_INCLUSION_RULE", "any-year")
    bad("SCHOLARCHAIN_SPARK_COMPARISON_TARGET", "2022")
    bad("SCHOLARCHAIN_SPARK_COMPARISON_TARGET", "2023")
    bad("SCHOLARCHAIN_SPARK_BENCHMARK_PAIR_COUNT", "0")
    bad("SCHOLARCHAIN_SPARK_BENCHMARK_PAIRS_FILE", " ")
    bad("SCHOLARCHAIN_SPARK_LPA_MAX_STEPS", "0")
    bad("SCHOLARCHAIN_SPARK_DIAMETER_SAMPLE_SIZE", "0")
    bad("SCHOLARCHAIN_SPARK_CHECKPOINT_DIR", " ")
    val inverted = ConfigFactory
      .parseString("scholarchain.spark.windows.\"2023\" { startYear = 2024, endYear = 2023 }")
      .withFallback(ConfigLoader.classpathDefaults())
    assert(ConfigLoader.load(inverted, ConfigLoader.classpathVersioned(), fullEnv).isLeft)
  }

  test("P6-05: new spark keys have the decided defaults") {
    val k = loaded(fullEnv).spark
    assertEquals(k.diameterPercentile, 0.9)
    assertEquals(k.pathsMaxHops, 20)
    assertEquals(k.summariesListSize, 3)
    assertEquals(k.checkpointInterval, 5)
    assertEquals(k.benchmark.poolSize, 64)
    assertEquals(k.benchmark.pairCount, 50)
  }

  test("P6-05: new spark keys take environment overrides") {
    val k = loaded(
      fullEnv ++ Map(
        "SCHOLARCHAIN_SPARK_DIAMETER_PERCENTILE" -> "1.0",
        "SCHOLARCHAIN_SPARK_PATHS_MAX_HOPS" -> "7",
        "SCHOLARCHAIN_SPARK_SUMMARIES_LIST_SIZE" -> "4",
        "SCHOLARCHAIN_SPARK_CHECKPOINT_INTERVAL" -> "2",
        "SCHOLARCHAIN_SPARK_BENCHMARK_POOL_SIZE" -> "100"
      )
    ).spark
    assertEquals(k.diameterPercentile, 1.0)
    assertEquals(k.pathsMaxHops, 7)
    assertEquals(k.summariesListSize, 4)
    assertEquals(k.checkpointInterval, 2)
    assertEquals(k.benchmark.poolSize, 100)
  }

  test("P6-05: invalid new spark values are rejected, boundaries accepted") {
    def bad(k: String, v: String) = assert(load(fullEnv + (k -> v)).isLeft, k + "=" + v)
    def good(k: String, v: String) = assert(load(fullEnv + (k -> v)).isRight, k + "=" + v)
    bad("SCHOLARCHAIN_SPARK_DIAMETER_PERCENTILE", "0")
    bad("SCHOLARCHAIN_SPARK_DIAMETER_PERCENTILE", "-0.1")
    bad("SCHOLARCHAIN_SPARK_DIAMETER_PERCENTILE", "1.01")
    good("SCHOLARCHAIN_SPARK_DIAMETER_PERCENTILE", "1")
    good("SCHOLARCHAIN_SPARK_DIAMETER_PERCENTILE", "0.01")
    bad("SCHOLARCHAIN_SPARK_PATHS_MAX_HOPS", "0")
    good("SCHOLARCHAIN_SPARK_PATHS_MAX_HOPS", "1")
    bad("SCHOLARCHAIN_SPARK_SUMMARIES_LIST_SIZE", "0")
    good("SCHOLARCHAIN_SPARK_SUMMARIES_LIST_SIZE", "1")
    bad("SCHOLARCHAIN_SPARK_CHECKPOINT_INTERVAL", "0")
    good("SCHOLARCHAIN_SPARK_CHECKPOINT_INTERVAL", "1")
    bad("SCHOLARCHAIN_SPARK_BENCHMARK_POOL_SIZE", "1")
    bad("SCHOLARCHAIN_SPARK_BENCHMARK_POOL_SIZE", "0")
  }

  test("P6-05: the benchmark pool must hold at least pairCount distinct pairs") {
    def env(pool: String, pairs: String) = fullEnv ++ Map(
      "SCHOLARCHAIN_SPARK_BENCHMARK_POOL_SIZE" -> pool,
      "SCHOLARCHAIN_SPARK_BENCHMARK_PAIR_COUNT" -> pairs
    )
    // 10 * 9 / 2 = 45 < 50
    val small = load(env("10", "50"))
    assert(small.isLeft)
    assert(small.left.toOption.get.exists(_.contains("spark.benchmark.poolSize")))
    // 45 pairs fit exactly in a pool of 10
    assert(load(env("10", "45")).isRight)
    assert(load(env("10", "46")).isLeft)
    // the default pair count 50 needs a pool of at least 11 (55); 10 is too small
    assert(load(fullEnv + ("SCHOLARCHAIN_SPARK_BENCHMARK_POOL_SIZE" -> "10")).isLeft)
    assert(load(fullEnv + ("SCHOLARCHAIN_SPARK_BENCHMARK_POOL_SIZE" -> "11")).isRight)
  }

  test("P7 L4: storage defaults: vector indexes, tables, batch, retry, Neptune loader") {
    val s = loaded(fullEnv).storage
    assertEquals(
      s.buckets,
      BucketsConfig(
        "test-raw-bucket",
        "test-data-bucket",
        "test-graph-bucket",
        "test-rag-bucket",
        "test-artifacts-bucket",
        "test-logs-bucket",
        "test-reports-bucket"
      )
    )
    assertEquals(s.vectorBucket, "test-vector-bucket")
    assertEquals(
      s.vectorIndexes,
      VectorIndexesConfig(
        "researcher-profile-v1",
        "collaboration-community-v1",
        "paper-abstract-v1",
        "collaboration-path-v1",
        "topic-institution-summary-v1"
      )
    )
    assertEquals(
      s.tables,
      TableNamesConfig(
        "RunLedger",
        "EntityLinkCache",
        "QuerySession",
        "EvidenceBundle",
        "ArtifactRegistry"
      )
    )
    assertEquals(s.neptuneLoadRoleArn, "arn:aws:iam::000000000000:role/test-load-role")
    assertEquals(s.batch, BatchConfig(500, 25, 100))
    assertEquals(s.load, LoadConfig(200, 1000, 1000, 100000))
    assertEquals(s.prefixes.reports, "reports/")
    assertEquals(s.retry, RetryConfig(5, 200L, 10000L))
    assertEquals(s.neptune, NeptuneLoaderConfig("MEDIUM", 3600, 10))
  }

  test("P7 L4: a full table name is <tablePrefix>-<logical name>, as Terraform names it") {
    val s = loaded(fullEnv).storage
    assertEquals(s.runLedgerTable, "test-prefix-RunLedger")
    assertEquals(s.entityLinkCacheTable, "test-prefix-EntityLinkCache")
    assertEquals(s.querySessionTable, "test-prefix-QuerySession")
    assertEquals(s.evidenceBundleTable, "test-prefix-EvidenceBundle")
    assertEquals(s.artifactRegistryTable, "test-prefix-ArtifactRegistry")
    assertEquals(StorageConfig.tableName("p", "X"), "p-X")
  }

  test("P7 L4: the removed single-name storage keys are gone") {
    val resolved = ConfigLoader.resolve(
      ConfigLoader.classpathDefaults(),
      ConfigLoader.classpathVersioned(),
      fullEnv ++ Map(
        "SCHOLARCHAIN_DATA_BUCKET" -> "old",
        "SCHOLARCHAIN_VECTOR_INDEX" -> "old",
        "SCHOLARCHAIN_DYNAMODB_TABLE" -> "old"
      )
    )
    List("dataBucket", "vectorIndex", "dynamoTable").foreach { k =>
      assert(!resolved.hasPath("scholarchain.storage." + k), k)
    }
  }

  test("P7 L4: storage overrides take effect") {
    val s = loaded(
      fullEnv ++ Map(
        "SCHOLARCHAIN_VECTOR_INDEX_PATH" -> "p-v2",
        "SCHOLARCHAIN_BATCH_S3_VECTORS_PUT" -> "100",
        "SCHOLARCHAIN_BATCH_DYNAMO_WRITE" -> "10",
        "SCHOLARCHAIN_RETRY_MAX_ATTEMPTS" -> "3",
        "SCHOLARCHAIN_RETRY_BASE_DELAY_MS" -> "50",
        "SCHOLARCHAIN_RETRY_MAX_DELAY_MS" -> "50",
        "SCHOLARCHAIN_NEPTUNE_LOADER_PARALLELISM" -> "LOW",
        "SCHOLARCHAIN_NEPTUNE_LOAD_TIMEOUT_SECONDS" -> "60",
        "SCHOLARCHAIN_NEPTUNE_POLL_INTERVAL_SECONDS" -> "5"
      )
    ).storage
    assertEquals(s.vectorIndexes.path, "p-v2")
    assertEquals(s.batch, BatchConfig(100, 10, 100))
    assertEquals(s.retry, RetryConfig(3, 50L, 50L))
    assertEquals(s.neptune, NeptuneLoaderConfig("LOW", 60, 5))
  }

  test("P7 L4: batch sizes are validated against the service maximums (500 and 25)") {
    def bad(k: String, v: String) = assert(load(fullEnv + (k -> v)).isLeft, k + "=" + v)
    def good(k: String, v: String) = assert(load(fullEnv + (k -> v)).isRight, k + "=" + v)
    good("SCHOLARCHAIN_BATCH_S3_VECTORS_PUT", "500")
    bad("SCHOLARCHAIN_BATCH_S3_VECTORS_PUT", "501")
    bad("SCHOLARCHAIN_BATCH_S3_VECTORS_PUT", "0")
    good("SCHOLARCHAIN_BATCH_DYNAMO_WRITE", "25")
    bad("SCHOLARCHAIN_BATCH_DYNAMO_WRITE", "26")
    bad("SCHOLARCHAIN_BATCH_DYNAMO_WRITE", "0")
  }

  test("P7 repair 01: storage.load, storage.batch.getVectors and prefixes.reports are validated") {
    def withKey(path: String, v: Int) = {
      val over = ConfigFactory
        .parseString("scholarchain." + path + " = " + v)
        .withFallback(ConfigLoader.classpathDefaults())
      ConfigLoader.load(over, ConfigLoader.classpathVersioned(), fullEnv)
    }
    def good(path: String, v: Int) =
      assert(withKey(path, v).isRight, path + "=" + v)
    def bad(path: String, v: Int) = withKey(path, v) match {
      case Right(_) => fail(path + "=" + v + " should be rejected")
      case Left(es) =>
        assert(es.exists(_.contains(path)), es.toString)
    }
    good("storage.batch.getVectors", 1)
    good("storage.batch.getVectors", 100)
    bad("storage.batch.getVectors", 0)
    bad("storage.batch.getVectors", 101)
    good("storage.load.verifySample", 1)
    bad("storage.load.verifySample", 0)
    good("storage.load.ledgerPageSize", 1000)
    bad("storage.load.ledgerPageSize", 0)
    bad("storage.load.ledgerPageSize", 1001)
    good("storage.load.entityLinkChunkSize", 100000)
    bad("storage.load.entityLinkChunkSize", 0)
    bad("storage.load.entityLinkChunkSize", 100001)
    good("storage.load.rejectListCap", 1)
    bad("storage.load.rejectListCap", 0)
  }

  test("P7 L4/L6: retry and Neptune loader settings are validated") {
    def bad(k: String, v: String) = assert(load(fullEnv + (k -> v)).isLeft, k + "=" + v)
    bad("SCHOLARCHAIN_RETRY_MAX_ATTEMPTS", "0")
    bad("SCHOLARCHAIN_RETRY_BASE_DELAY_MS", "0")
    bad("SCHOLARCHAIN_RETRY_MAX_DELAY_MS", "100") // below the 200 ms base
    StorageConfig.LoaderParallelism.foreach { p =>
      assert(load(fullEnv + ("SCHOLARCHAIN_NEPTUNE_LOADER_PARALLELISM" -> p)).isRight, p)
    }
    bad("SCHOLARCHAIN_NEPTUNE_LOADER_PARALLELISM", "medium")
    bad("SCHOLARCHAIN_NEPTUNE_LOADER_PARALLELISM", "EXTREME")
    bad("SCHOLARCHAIN_NEPTUNE_POLL_INTERVAL_SECONDS", "0")
    bad("SCHOLARCHAIN_NEPTUNE_LOAD_TIMEOUT_SECONDS", "5") // below the 10 s poll interval
  }

  test("P7 L6: spark.exports defaults, overrides and validation") {
    val k = loaded(fullEnv).spark
    assertEquals(k.supportingWorkIdsInline, 10)
    assertEquals(k.evidenceShards, 1024)
    val o = loaded(
      fullEnv ++ Map(
        "SCHOLARCHAIN_SPARK_EXPORTS_SUPPORTING_WORK_IDS_INLINE" -> "3",
        "SCHOLARCHAIN_SPARK_EXPORTS_EVIDENCE_SHARDS" -> "8"
      )
    ).spark
    assertEquals(o.supportingWorkIdsInline, 3)
    assertEquals(o.evidenceShards, 8)
    def bad(k: String, v: String) = assert(load(fullEnv + (k -> v)).isLeft, k + "=" + v)
    bad("SCHOLARCHAIN_SPARK_EXPORTS_SUPPORTING_WORK_IDS_INLINE", "0")
    bad("SCHOLARCHAIN_SPARK_EXPORTS_EVIDENCE_SHARDS", "0")
    assert(load(fullEnv + ("SCHOLARCHAIN_SPARK_EXPORTS_EVIDENCE_SHARDS" -> "1")).isRight)
  }

  test("hadoop caps default, can be overridden by environment, and are validated (H5, H6)") {
    val d = loaded(fullEnv).hadoop
    assertEquals(
      d,
      HadoopConfig(50, 1000, 2, None, 16777216, 65536, 262144L, 5000000, true, true)
    )
    val o = loaded(
      fullEnv ++ Map(
        "SCHOLARCHAIN_HADOOP_MAX_TEAM_SIZE" -> "3",
        "SCHOLARCHAIN_HADOOP_MAX_BLOCK_SIZE" -> "4",
        "SCHOLARCHAIN_HADOOP_NUM_REDUCERS" -> "1",
        "SCHOLARCHAIN_HADOOP_OUTPUT_BASE" -> "/tmp/sc-out/"
      )
    )
    assertEquals(
      o.hadoop,
      d.copy(maxTeamSize = 3, maxBlockSize = 4, numReducers = 1, outputBase = Some("/tmp/sc-out/"))
    )
    assert(load(fullEnv + ("SCHOLARCHAIN_HADOOP_MAX_TEAM_SIZE" -> "1")).isLeft)
    assert(load(fullEnv + ("SCHOLARCHAIN_HADOOP_MAX_BLOCK_SIZE" -> "0")).isLeft)
    assert(load(fullEnv + ("SCHOLARCHAIN_HADOOP_NUM_REDUCERS" -> "0")).isLeft)
    assert(load(fullEnv + ("SCHOLARCHAIN_HADOOP_OUTPUT_BASE" -> " ")).isLeft)
  }

  test("hadoop DBLP, side-table and same-work settings default to today's values (P4-10)") {
    val h = loaded(fullEnv).hadoop
    assertEquals(h.dblpMaxRecordBytes, 16 * 1024 * 1024)
    assertEquals(h.dblpMaxMarkupBytes, 64 * 1024)
    assertEquals(h.dblpLookBehindBytes, 4L * 64 * 1024)
    assertEquals(h.maxSideTableEntries, 5000000)
    assertEquals(h.skipSameWorkPairs, true)
  }

  test("hadoop DBLP, side-table and same-work settings take environment overrides (P4-10)") {
    val h = loaded(
      fullEnv ++ Map(
        "SCHOLARCHAIN_HADOOP_DBLP_MAX_RECORD_BYTES" -> "1000",
        "SCHOLARCHAIN_HADOOP_DBLP_MAX_MARKUP_BYTES" -> "100",
        "SCHOLARCHAIN_HADOOP_DBLP_LOOK_BEHIND_BYTES" -> "400",
        "SCHOLARCHAIN_HADOOP_MAX_SIDE_TABLE_ENTRIES" -> "7",
        "SCHOLARCHAIN_HADOOP_SKIP_SAME_WORK_PAIRS" -> "false"
      )
    ).hadoop
    assertEquals(h.dblpMaxRecordBytes, 1000)
    assertEquals(h.dblpMaxMarkupBytes, 100)
    assertEquals(h.dblpLookBehindBytes, 400L)
    assertEquals(h.maxSideTableEntries, 7)
    assertEquals(h.skipSameWorkPairs, false)
  }

  test("E2: hadoop.skipSameSourcePairs defaults to true and takes an environment override") {
    assertEquals(loaded(fullEnv).hadoop.skipSameSourcePairs, true)
    val off = loaded(fullEnv + ("SCHOLARCHAIN_HADOOP_SKIP_SAME_SOURCE_PAIRS" -> "false"))
    assertEquals(off.hadoop.skipSameSourcePairs, false)
    // independent of the same-work key
    assertEquals(off.hadoop.skipSameWorkPairs, true)
    assert(load(fullEnv + ("SCHOLARCHAIN_HADOOP_SKIP_SAME_SOURCE_PAIRS" -> "maybe")).isLeft)
  }

  test("P5-6: entityResolution.maxFamilyNameKeysPerIdGroup defaults to 2, overrides, validates") {
    assertEquals(loaded(fullEnv).entityResolution.maxFamilyNameKeysPerIdGroup, 2)
    val o = loaded(fullEnv + ("SCHOLARCHAIN_ER_MAX_FAMILY_NAME_KEYS_PER_ID_GROUP" -> "5"))
    assertEquals(o.entityResolution.maxFamilyNameKeysPerIdGroup, 5)
    assertEquals(
      loaded(
        fullEnv + ("SCHOLARCHAIN_ER_MAX_FAMILY_NAME_KEYS_PER_ID_GROUP" -> "1")
      ).entityResolution.maxFamilyNameKeysPerIdGroup,
      1
    )
    List("0", "-1", "abc", "").foreach { v =>
      val r = load(fullEnv + ("SCHOLARCHAIN_ER_MAX_FAMILY_NAME_KEYS_PER_ID_GROUP" -> v))
      assert(r.isLeft, v)
    }
    val msg = load(fullEnv + ("SCHOLARCHAIN_ER_MAX_FAMILY_NAME_KEYS_PER_ID_GROUP" -> "0")).left
      .getOrElse(Nil)
      .mkString(" ")
    assert(msg.contains("maxFamilyNameKeysPerIdGroup"), msg)
  }

  test("P5-9: llm.adjudicationModelId is removed: not required, not in the resolved config") {
    // fullEnv no longer supplies SCHOLARCHAIN_LLM_ADJUDICATION_MODEL_ID and still loads
    assert(!fullEnv.contains("SCHOLARCHAIN_LLM_ADJUDICATION_MODEL_ID"))
    assert(load(fullEnv).isRight, load(fullEnv).toString)
    val resolved = ConfigLoader.resolve(
      ConfigLoader.classpathDefaults(),
      ConfigLoader.classpathVersioned(),
      fullEnv + ("SCHOLARCHAIN_LLM_ADJUDICATION_MODEL_ID" -> "ignored")
    )
    assert(!resolved.hasPath("scholarchain.llm.adjudicationModelId"), resolved.toString)
    assert(resolved.hasPath("scholarchain.llm.adjudicationModel"))
    // a stray value for the removed variable is ignored, not an error
    val c = loaded(fullEnv + ("SCHOLARCHAIN_LLM_ADJUDICATION_MODEL_ID" -> "ignored"))
    assertEquals(c.llm.adjudicationModel, "claude-haiku-5-5")
  }

  test("E9: llm.adjudicationModel,llm.adjudicationEffort and entityResolution.promptVersion") {
    val c = loaded(fullEnv)
    assertEquals(c.llm.adjudicationModel, "claude-haiku-5-5")
    assertEquals(c.llm.adjudicationEffort, "low")
    assertEquals(c.entityResolution.promptVersion, "prompt-v1")
    // maxAdjudicationsPerRun defaults to the E9 run value (P5-21); the env override still applies
    assertEquals(c.entityResolution.maxAdjudicationsPerRun, 300)
    val o = loaded(
      fullEnv ++ Map(
        "SCHOLARCHAIN_LLM_ADJUDICATION_MODEL" -> "test-model",
        "SCHOLARCHAIN_LLM_ADJUDICATION_EFFORT" -> "medium",
        "SCHOLARCHAIN_ER_PROMPT_VERSION" -> "prompt-v2"
      )
    )
    assertEquals(o.llm.adjudicationModel, "test-model")
    assertEquals(o.llm.adjudicationEffort, "medium")
    assertEquals(o.entityResolution.promptVersion, "prompt-v2")
    LlmConfig.AllowedEfforts.foreach { e =>
      assert(load(fullEnv + ("SCHOLARCHAIN_LLM_ADJUDICATION_EFFORT" -> e)).isRight, e)
    }
    List("", "LOW", "max", "extreme").foreach { e =>
      val r = load(fullEnv + ("SCHOLARCHAIN_LLM_ADJUDICATION_EFFORT" -> e))
      assert(r.left.exists(_.exists(_.contains("llm.adjudicationEffort"))), e)
    }
    assert(load(fullEnv + ("SCHOLARCHAIN_LLM_ADJUDICATION_MODEL" -> " ")).isLeft)
    assert(load(fullEnv + ("SCHOLARCHAIN_ER_PROMPT_VERSION" -> " ")).isLeft)
  }

  test("P4-26 8b: look-behind must be greater than the markup limit") {
    def problems(markup: String, lookBehind: String): Option[List[String]] =
      load(
        fullEnv ++ Map(
          "SCHOLARCHAIN_HADOOP_DBLP_MAX_MARKUP_BYTES" -> markup,
          "SCHOLARCHAIN_HADOOP_DBLP_LOOK_BEHIND_BYTES" -> lookBehind
        )
      ) match {
        case Left(es) => Some(es)
        case Right(_) => None
      }
    // raising only the markup limit above the default look-behind (262144) is rejected
    val raised =
      problems("300000", "262144").getOrElse(fail("markup 300000 over look-behind accepted"))
    assert(raised.exists(_.contains("hadoop.dblpLookBehindBytes must be greater than")), raised)
    // equal and below are rejected
    assert(problems("100", "100").isDefined)
    assert(problems("100", "99").isDefined)
    assert(problems("100", "0").isDefined)
    // a valid pair passes, and the shipped defaults are a valid pair
    assertEquals(problems("100", "101"), None)
    assertEquals(problems("300000", "1200000"), None)
    val d = loaded(fullEnv).hadoop
    assert(d.dblpLookBehindBytes > d.dblpMaxMarkupBytes.toLong)
    // the direct validation path rejects it as well
    val cfg = loaded(fullEnv)
    val bad = cfg.copy(hadoop = cfg.hadoop.copy(dblpMaxMarkupBytes = 10, dblpLookBehindBytes = 10L))
    assert(ConfigLoader.validate(bad).exists(_.contains("hadoop.dblpLookBehindBytes")))
  }

  test("P4-26 8b: Hadoop defaults live only in HOCON (no case-class default arguments)") {
    // Scala emits a `$default$` method per default argument on the companion; there must be none.
    val defaultMethods =
      HadoopConfig.getClass.getMethods.map(_.getName).filter(_.contains("$default$"))
    assertEquals(defaultMethods.toList, Nil)
    // The loaded values are the file values: change the defaults file and the change is observed.
    val file = ConfigLoader.classpathDefaults()
    val changed = ConfigFactory
      .parseString(
        "scholarchain.hadoop { dblpMaxMarkupBytes = 11, dblpLookBehindBytes = 55, " +
          "maxSideTableEntries = 3, skipSameWorkPairs = false, dblpMaxRecordBytes = 9 }"
      )
      .withFallback(file)
    val h = ConfigLoader.load(changed, ConfigLoader.classpathVersioned(), fullEnv) match {
      case Right(c) => c.hadoop
      case Left(es) => fail("expected a valid configuration, got " + es)
    }
    assertEquals(h.dblpMaxMarkupBytes, 11)
    assertEquals(h.dblpLookBehindBytes, 55L)
    assertEquals(h.maxSideTableEntries, 3)
    assertEquals(h.skipSameWorkPairs, false)
    assertEquals(h.dblpMaxRecordBytes, 9)
    // and the file values are exactly the ones the test above documents
    val fromFile = file.getConfig("scholarchain.hadoop")
    val loadedH = loaded(fullEnv).hadoop
    assertEquals(loadedH.dblpMaxMarkupBytes, fromFile.getInt("dblpMaxMarkupBytes"))
    assertEquals(loadedH.dblpLookBehindBytes, fromFile.getLong("dblpLookBehindBytes"))
  }

  test("invalid hadoop DBLP, side-table and same-work settings are rejected (P4-10)") {
    def problems(k: String, v: String): List[String] =
      load(fullEnv + (k -> v)) match {
        case Left(es) => es
        case Right(_) => fail(k + "=" + v + " was accepted")
      }
    assert(
      problems("SCHOLARCHAIN_HADOOP_DBLP_MAX_RECORD_BYTES", "0").exists(
        _.contains("hadoop.dblpMaxRecordBytes")
      )
    )
    assert(
      problems("SCHOLARCHAIN_HADOOP_DBLP_MAX_MARKUP_BYTES", "-1").exists(
        _.contains("hadoop.dblpMaxMarkupBytes")
      )
    )
    assert(
      problems("SCHOLARCHAIN_HADOOP_DBLP_LOOK_BEHIND_BYTES", "-1").exists(
        _.contains("hadoop.dblpLookBehindBytes")
      )
    )
    assert(
      problems("SCHOLARCHAIN_HADOOP_MAX_SIDE_TABLE_ENTRIES", "0").exists(
        _.contains("hadoop.maxSideTableEntries")
      )
    )
    assert(load(fullEnv + ("SCHOLARCHAIN_HADOOP_SKIP_SAME_WORK_PAIRS" -> "maybe")).isLeft)
  }

  test("hadoop output base is derived from the bucket and prefix unless set (H6)") {
    val c = loaded(fullEnv)
    assertEquals(
      HadoopConfig.resolvedOutputBase(c.hadoop, c.storage),
      "s3://test-data-bucket/hadoop"
    )
    val local = loaded(fullEnv + ("SCHOLARCHAIN_HADOOP_OUTPUT_BASE" -> "/tmp/sc-out/"))
    val base = HadoopConfig.resolvedOutputBase(local.hadoop, local.storage)
    assertEquals(base, "/tmp/sc-out")
    assertEquals(
      HadoopConfig.jobOutputPath(base, "j01-parse", "dblp.xml.2026-11-01", Samples.RunId),
      "/tmp/sc-out/j01-parse/snapshot=dblp.xml.2026-11-01/run=" +
        Samples.RunId.replace(':', '-') + "/"
    )
  }

  test("the run segment has no ':' and is injective for valid run IDs (repair-01)") {
    val ids = (1 to 200).toList.map(i =>
      StableIds.runId(Samples.Commit, Samples.ConfigHash, "stage-" + i, i, Samples.Snapshots)
    )
    assertEquals(ids.distinct.size, ids.size)
    val segments = ids.map(HadoopConfig.runSegment)
    segments.foreach { s =>
      assert(!s.contains(":"), s)
      assert(!s.contains("/"), s)
    }
    assertEquals(segments.distinct.size, ids.size)
    // the provenance run ID is recoverable and unchanged
    ids.zip(segments).foreach { case (id, s) =>
      assertEquals(HadoopConfig.runIdFromSegment(s), Some(id))
      assert(Ids.isRunId(id))
    }
    assertEquals(
      Samples.RunId,
      StableIds.runId(Samples.Commit, Samples.ConfigHash, "hadoop-parse", 1, Samples.Snapshots)
    )
    // idempotent on an existing segment, so a caller that already replaced ':' keeps working
    assertEquals(HadoopConfig.runSegment(segments.head), segments.head)
  }

  test("the run segment rejects anything that is not a run ID or run segment (repair-01)") {
    List("sc-run:v1:abc", "", "run-1", "sc-run:v1:" + "A" * 64, "sc-run-v1-abc", "a:b").foreach(s =>
      intercept[IllegalArgumentException](HadoopConfig.runSegment(s))
    )
    assertEquals(HadoopConfig.runIdFromSegment("sc-run:v1:" + "a" * 64), None)
    assertEquals(HadoopConfig.runIdFromSegment("x"), None)
    intercept[IllegalArgumentException](
      HadoopConfig.jobOutputPath("/b", "j", "s", "sc-run:v1:abc")
    )
  }

  test("a job output path component can be read as a Hadoop-safe path (repair-01)") {
    val p = HadoopConfig.jobOutputPath("s3://b/hadoop", "j07", "snap", Samples.RunId)
    val last = p.split("/").filter(_.nonEmpty).last
    assert(last.startsWith("run="))
    assert(!last.contains(":"))
    assert(p.startsWith("s3://b/hadoop/"))
  }

  test("dataset caps exist for every external source token") {
    val c = loaded(fullEnv)
    assertEquals(
      c.datasets.caps.keySet.map(_.wire),
      Set("dblp", "openalex", "crossref", "orcid")
    )
  }

  test(
    "an always-set process variable referenced in a versioned file is not resolved (finding 6)"
  ) {
    // PATH is set in every environment. If resolution fell back to the real environment, x.p
    // would be present.
    assert(sys.env.contains("PATH"), "test precondition: PATH is set")
    val versioned = ConfigFactory.parseString("scholarchain { p = ${?PATH}, q = 1 }")
    val r = ConfigLoader.resolve(ConfigFactory.empty(), versioned, Map.empty)
    assert(!r.hasPath("scholarchain.p"))
    assertEquals(r.getInt("scholarchain.q"), 1)
    // the same name supplied in the injected map is also ignored: it lacks the prefix
    val r2 = ConfigLoader.resolve(ConfigFactory.empty(), versioned, Map("PATH" -> "/fake"))
    assert(!r2.hasPath("scholarchain.p"))
  }

  test("resolve returns only the scholarchain subtree (finding 8)") {
    val secret = "SCHOLARCHAIN_OPENALEX_API_KEY"
    val r = ConfigLoader.resolve(
      ConfigLoader.classpathDefaults(),
      ConfigLoader.classpathVersioned(),
      fullEnv + (secret -> "fake-not-a-real-key")
    )
    assertEquals(r.root().keySet().size(), 1)
    assert(r.root().keySet().contains(ConfigLoader.Root))
    assert(!r.hasPath(secret))
    assert(!r.root().render().contains("fake-not-a-real-key"))
  }
}
