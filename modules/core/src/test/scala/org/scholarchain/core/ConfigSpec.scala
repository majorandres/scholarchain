package org.scholarchain.core

import com.typesafe.config.ConfigFactory

/** Configuration loading. The process environment is never read: tests inject an env Map. */
class ConfigSpec extends munit.FunSuite {

  // Obviously fake values, supplied only through the injected map.
  private val fullEnv: Map[String, String] = Map(
    "SCHOLARCHAIN_AWS_REGION" -> "test-region-1",
    "SCHOLARCHAIN_DATA_BUCKET" -> "test-data-bucket",
    "SCHOLARCHAIN_VECTOR_BUCKET" -> "test-vector-bucket",
    "SCHOLARCHAIN_VECTOR_INDEX" -> "test-vector-index",
    "SCHOLARCHAIN_NEPTUNE_ENDPOINT" -> "neptune.test.invalid",
    "SCHOLARCHAIN_DYNAMODB_TABLE" -> "test-table",
    "SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID" -> "test-synthesis-model",
    "SCHOLARCHAIN_LLM_ADJUDICATION_MODEL_ID" -> "test-adjudication-model",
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
    assertEquals(c.storage.dataBucket, "test-data-bucket")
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
    assertEquals(c.entityResolution.policyVersion, "er-policy-v1")
    // values only in the defaults file are kept
    assertEquals(c.entityResolution.acceptThreshold, 0.90)
    assertEquals(c.algorithms.community.randomSeed, 441L)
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
    System.setProperty("scholarchain.storage.dataBucket", "from-system-property")
    try {
      assertEquals(load(fullEnv), before)
      // the real environment lacks the required variables, so an empty injected map must fail
      assert(load(Map.empty).isLeft)
    } finally System.clearProperty("scholarchain.storage.dataBucket")
  }

  test("a missing required value fails and names the key") {
    val missing = fullEnv - "SCHOLARCHAIN_DATA_BUCKET"
    val result = load(missing)
    assert(result.isLeft)
    assert(result.left.getOrElse(Nil).exists(_.contains("dataBucket")), result.toString)
    Map(
      "SCHOLARCHAIN_AWS_REGION" -> "region",
      "SCHOLARCHAIN_VECTOR_BUCKET" -> "vectorBucket",
      "SCHOLARCHAIN_VECTOR_INDEX" -> "vectorIndex",
      "SCHOLARCHAIN_NEPTUNE_ENDPOINT" -> "neptuneEndpoint",
      "SCHOLARCHAIN_DYNAMODB_TABLE" -> "dynamoTable",
      "SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID" -> "synthesisModelId",
      "SCHOLARCHAIN_LLM_ADJUDICATION_MODEL_ID" -> "adjudicationModelId",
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
    assertNotEquals(hash(fullEnv), hash(fullEnv + ("SCHOLARCHAIN_DATA_BUCKET" -> "other-bucket")))
  }

  test("no secret value is configurable: only secret IDs are") {
    val files = List(ConfigLoader.classpathDefaults(), ConfigLoader.classpathVersioned())
    val text = files.map(_.root().render()).mkString("\n").toLowerCase
    assert(!text.contains("secretkey"))
    assert(!text.contains("password"))
    assert(!text.contains("apikey"))
    assert(!text.contains("sk-"))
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
