package org.scholarchain.core

/** Phase 8 (V12): embedding and rag configuration. The process environment is never read. */
class EmbeddingConfigSpec extends munit.FunSuite {

  // Required values only. The embedding model ID and dimension are deliberately absent.
  private val baseEnv: Map[String, String] = Map(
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
    "SCHOLARCHAIN_VOYAGE_SECRET_ID" -> "test/voyage-secret-id"
  )

  private def loaded(env: Map[String, String]): ScholarChainConfig =
    ConfigLoader.load(env) match {
      case Right(c) => c
      case Left(es) => fail("expected a valid configuration, got " + es)
    }

  private def errors(k: String, v: String): List[String] =
    ConfigLoader.load(baseEnv + (k -> v)) match {
      case Left(es) => es
      case Right(_) => fail(k + "=" + v + " must be rejected")
    }

  private def bad(k: String, v: String, key: String): Unit = {
    val es = errors(k, v)
    assert(es.exists(_.contains(key)), k + "=" + v + " -> " + es)
  }

  test("V12: embedding and rag defaults load without a model ID or dimension in the environment") {
    val e = loaded(baseEnv).embedding
    assertEquals(e.provider, EmbeddingProvider.VoyageEmbedding)
    assertEquals(e.modelId, "voyage-4-lite")
    assertEquals(e.dimension, 1024)
    assertEquals(e.dtype, "float")
    assertEquals(e.schemaVersion, 1)
    assertEquals(e.batchSize, 128)
    assertEquals(e.maxConcurrency, 2)
    assertEquals(e.maxTokensPerRun, 5000000L)
    assertEquals(e.maxChunkTokens, 512)
    assertEquals(e.chunkOverlapTokens, 64)
    assertEquals(e.maxSupportEdges, 50)
    assertEquals(e.modelVersion, "voyage-4-lite@1024:float:v1")
    assertEquals(loaded(baseEnv).rag.semanticContext.maxChars, 12000)
  }

  test("V12: every embedding and rag key has an environment override") {
    val c = loaded(
      baseEnv ++ Map(
        "SCHOLARCHAIN_EMBEDDING_MODEL_ID" -> "other-model",
        "SCHOLARCHAIN_EMBEDDING_DIMENSION" -> "256",
        "SCHOLARCHAIN_EMBEDDING_DTYPE" -> "float",
        "SCHOLARCHAIN_EMBEDDING_SCHEMA_VERSION" -> "2",
        "SCHOLARCHAIN_EMBEDDING_BATCH_SIZE" -> "10",
        "SCHOLARCHAIN_EMBEDDING_MAX_CONCURRENCY" -> "4",
        "SCHOLARCHAIN_EMBEDDING_MAX_TOKENS_PER_RUN" -> "9000000000",
        "SCHOLARCHAIN_EMBEDDING_MAX_CHUNK_TOKENS" -> "100",
        "SCHOLARCHAIN_EMBEDDING_CHUNK_OVERLAP_TOKENS" -> "0",
        "SCHOLARCHAIN_EMBEDDING_MAX_SUPPORT_EDGES" -> "7",
        "SCHOLARCHAIN_RAG_SEMANTIC_CONTEXT_MAX_CHARS" -> "3000"
      )
    )
    val e = c.embedding
    assertEquals(e.modelId, "other-model")
    assertEquals(e.dimension, 256)
    assertEquals(e.schemaVersion, 2)
    assertEquals(e.batchSize, 10)
    assertEquals(e.maxConcurrency, 4)
    assertEquals(e.maxTokensPerRun, 9000000000L)
    assertEquals(e.maxChunkTokens, 100)
    assertEquals(e.chunkOverlapTokens, 0)
    assertEquals(e.maxSupportEdges, 7)
    assertEquals(e.modelVersion, "other-model@256:float:v2")
    assertEquals(c.rag.semanticContext.maxChars, 3000)
  }

  test("V12: embedding.batchSize must be between 1 and 1000") {
    bad("SCHOLARCHAIN_EMBEDDING_BATCH_SIZE", "0", "embedding.batchSize")
    bad("SCHOLARCHAIN_EMBEDDING_BATCH_SIZE", "1001", "embedding.batchSize")
    assertEquals(
      loaded(baseEnv + ("SCHOLARCHAIN_EMBEDDING_BATCH_SIZE" -> "1")).embedding.batchSize,
      1
    )
    assertEquals(
      loaded(baseEnv + ("SCHOLARCHAIN_EMBEDDING_BATCH_SIZE" -> "1000")).embedding.batchSize,
      1000
    )
  }

  test("V12: positive-only embedding keys reject zero and negative values") {
    bad("SCHOLARCHAIN_EMBEDDING_DIMENSION", "0", "embedding.dimension")
    bad("SCHOLARCHAIN_EMBEDDING_MAX_CONCURRENCY", "0", "embedding.maxConcurrency")
    bad("SCHOLARCHAIN_EMBEDDING_MAX_CHUNK_TOKENS", "0", "embedding.maxChunkTokens")
    bad("SCHOLARCHAIN_EMBEDDING_MAX_SUPPORT_EDGES", "0", "embedding.maxSupportEdges")
    bad("SCHOLARCHAIN_EMBEDDING_SCHEMA_VERSION", "0", "embedding.schemaVersion")
    bad("SCHOLARCHAIN_EMBEDDING_SCHEMA_VERSION", "-1", "embedding.schemaVersion")
    bad("SCHOLARCHAIN_EMBEDDING_MAX_TOKENS_PER_RUN", "0", "embedding.maxTokensPerRun")
    bad("SCHOLARCHAIN_EMBEDDING_MAX_TOKENS_PER_RUN", "-5", "embedding.maxTokensPerRun")
  }

  test("V12: chunkOverlapTokens is >= 0 and below maxChunkTokens") {
    bad("SCHOLARCHAIN_EMBEDDING_CHUNK_OVERLAP_TOKENS", "-1", "embedding.chunkOverlapTokens")
    bad("SCHOLARCHAIN_EMBEDDING_CHUNK_OVERLAP_TOKENS", "512", "embedding.chunkOverlapTokens")
    bad("SCHOLARCHAIN_EMBEDDING_CHUNK_OVERLAP_TOKENS", "600", "embedding.chunkOverlapTokens")
    val c = loaded(baseEnv + ("SCHOLARCHAIN_EMBEDDING_CHUNK_OVERLAP_TOKENS" -> "511"))
    assertEquals(c.embedding.chunkOverlapTokens, 511)
    // the overlap is compared with the (overridden) chunk size
    bad("SCHOLARCHAIN_EMBEDDING_MAX_CHUNK_TOKENS", "64", "embedding.chunkOverlapTokens")
  }

  test("V12: embedding.dtype allows only float") {
    assertEquals(EmbeddingConfig.AllowedDtypes, List("float"))
    bad("SCHOLARCHAIN_EMBEDDING_DTYPE", "int8", "embedding.dtype")
    bad("SCHOLARCHAIN_EMBEDDING_DTYPE", "", "embedding.dtype")
  }

  test("V12: rag.semanticContext.maxChars must be positive") {
    bad("SCHOLARCHAIN_RAG_SEMANTIC_CONTEXT_MAX_CHARS", "0", "rag.semanticContext.maxChars")
    bad("SCHOLARCHAIN_RAG_SEMANTIC_CONTEXT_MAX_CHARS", "-1", "rag.semanticContext.maxChars")
  }

  test("P8-r1: voyageEndpoint, requestTimeoutSeconds and maxConsecutiveFailures have defaults") {
    val e = loaded(baseEnv).embedding
    assertEquals(e.voyageEndpoint, "https://api.voyageai.com/v1/embeddings")
    assertEquals(e.requestTimeoutSeconds, 60)
    assertEquals(e.maxConsecutiveFailures, 3)
  }

  test("P8-r1: the three new embedding keys have environment overrides") {
    val e = loaded(
      baseEnv ++ Map(
        "SCHOLARCHAIN_EMBEDDING_VOYAGE_ENDPOINT" -> "https://voyage.test.invalid/v9/embed",
        "SCHOLARCHAIN_EMBEDDING_REQUEST_TIMEOUT_SECONDS" -> "5",
        "SCHOLARCHAIN_EMBEDDING_MAX_CONSECUTIVE_FAILURES" -> "7"
      )
    ).embedding
    assertEquals(e.voyageEndpoint, "https://voyage.test.invalid/v9/embed")
    assertEquals(e.requestTimeoutSeconds, 5)
    assertEquals(e.maxConsecutiveFailures, 7)
  }

  test("P8-r1: voyageEndpoint must be a non-empty https URL") {
    bad("SCHOLARCHAIN_EMBEDDING_VOYAGE_ENDPOINT", "", "embedding.voyageEndpoint")
    bad(
      "SCHOLARCHAIN_EMBEDDING_VOYAGE_ENDPOINT",
      "http://api.voyageai.com/v1",
      "embedding.voyageEndpoint"
    )
    bad("SCHOLARCHAIN_EMBEDDING_VOYAGE_ENDPOINT", "api.voyageai.com", "embedding.voyageEndpoint")
  }

  test("P8-r1: requestTimeoutSeconds and maxConsecutiveFailures must be positive") {
    bad("SCHOLARCHAIN_EMBEDDING_REQUEST_TIMEOUT_SECONDS", "0", "embedding.requestTimeoutSeconds")
    bad("SCHOLARCHAIN_EMBEDDING_REQUEST_TIMEOUT_SECONDS", "-1", "embedding.requestTimeoutSeconds")
    bad("SCHOLARCHAIN_EMBEDDING_MAX_CONSECUTIVE_FAILURES", "0", "embedding.maxConsecutiveFailures")
    bad("SCHOLARCHAIN_EMBEDDING_MAX_CONSECUTIVE_FAILURES", "-2", "embedding.maxConsecutiveFailures")
  }

  test("D5: embedding.voyageSecretId is still required when the provider is voyage") {
    val r = ConfigLoader.load(baseEnv - "SCHOLARCHAIN_VOYAGE_SECRET_ID")
    assert(r.left.getOrElse(Nil).exists(_.contains("embedding.voyageSecretId")), r.toString)
  }
}
