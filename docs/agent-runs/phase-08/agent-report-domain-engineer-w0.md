STATUS: COMPLETE
OWNER: domain-engineer
WORK ORDER: Phase 08 wave 0 (V12): embedding and rag configuration in core
FILES CREATED:
- /home/majorandres/scholarchain/modules/core/src/test/scala/org/scholarchain/core/EmbeddingConfigSpec.scala (8 tests)
FILES MODIFIED:
- /home/majorandres/scholarchain/modules/core/src/main/resources/scholarchain-defaults.conf
- /home/majorandres/scholarchain/modules/core/src/main/resources/scholarchain.conf
- /home/majorandres/scholarchain/modules/core/src/main/scala/org/scholarchain/core/Configuration.scala
- /home/majorandres/scholarchain/modules/core/src/test/scala/org/scholarchain/core/ConfigSpec.scala (removed EMBEDDING_MODEL_ID and EMBEDDING_DIMENSION from the "required variable" list, because they now have defaults)
COMMANDS RUN:
- sbt "core/testOnly org.scholarchain.core.EmbeddingConfigSpec": the red run, with a temporary mutation. Log: modules/core/target/p8-w0-red.log.
- sbt core/Test/scalafmt
- sbt check: log at modules/core/target/p8-w0-check.log.
- Every sbt run used XDG_RUNTIME_DIR=/tmp/claude-1001/x. Without it, the sbt launcher failed with AccessDenied on /run/user/1001 in this environment.
TEST RESULTS:
- Red run: 8 tests, 2 failed, 6 passed. I temporarily set the default dimension to 768 and MaxBatchSize to 5000. The failures were the defaults test (dimension) and the batchSize test (1001 accepted). I reverted both mutations. The other new tests stay green because the mutation was narrow. Without the whole change they would not compile.
- Final `sbt check`: the log ends with "[info] Test marker updated after 9 passing test tasks" and "[success] Total time: 744 s".
- core: ConfigSpec 49 passed, EmbeddingConfigSpec 8 passed. The ConfigSpec count was not measured before my change.
- Per-project totals in the log: 200, 212, 217 (1 ignored), 57, 333, 201, 191 and 50 (1 ignored); 0 failures in all of them. I did not map these totals to projects.
VALIDATION RESULTS:
- No other module broke. A grep for `EmbeddingConfig(` and `ScholarChainConfig(` found no construction outside core. Storage, spark, hadoop and `tests/**` only supply embedding environment variables, and those still work.
- The `tests/**` and `modules/storage` suites passed in `sbt check`.
- Scala 3 and 2.12 cross-build: `sbt check` ran green, and `sparkAnalytics` (2.12) depends on core. I did not run a separate 2.12 compile of core by itself.
ASSUMPTIONS:
- `rag.semanticContext.maxChars` is read as the total character budget for fetched text in one semantic context. I chose 12000: about 8 profiles of 1,500 characters each. V11 says "the text ... truncated to a configured character budget" per entry. rag-engineer should read the comment in the defaults file and say if a per-entry meaning is wanted. The default would then be about 2000.
- The allowed dtype list is `float` only. Its source is V7 and V8 in prompt.md. I cited no Voyage fact for any other dtype.
- The batchSize upper bound of 1000 comes from the work order (Voyage's per-request text limit), not from a repository source.
RISKS:
- Because the model ID and dimension now have defaults, a deployment that forgets the override silently gets voyage-4-lite at 1024. That is what D4 asks for. The dimension is enforced only at runtime (see "Dimension equality" below).
- Local runs must not set SCHOLARCHAIN_EMBEDDING_MODEL_ID or SCHOLARCHAIN_EMBEDDING_DIMENSION (D12).
MANUAL ACTION REQUIRED: none. I worked around two guard blocks. First, a python heredoc that edited files was blocked (W4); I redid the edits with the Edit tool. Second, a relative redirect target after `cd` was blocked; I used absolute paths.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: wave 1 (storage-engineer and rag-engineer), gate `sbt check`.

Contract changes
- `EmbeddingConfig` now has these fields, in order: provider, modelId, dimension, dtype, schemaVersion, batchSize, maxConcurrency, maxTokensPerRun (Long), maxChunkTokens, chunkOverlapTokens, maxSupportEdges, voyageSecretId. It also has `modelVersion`, which returns for example `voyage-4-lite@1024:float:v1` (V7).
- A companion `EmbeddingConfig` holds `MaxBatchSize` (1000), `AllowedDtypes` (`List("float")`) and `modelVersion(e)`.
- New records: `RagConfig(semanticContext: SemanticContextConfig)` and `SemanticContextConfig(maxChars: Int)`.
- `ScholarChainConfig` gained `rag: RagConfig`, placed after `embedding`.
- Consumers: storage (`S3VectorsBackend.preflight`, `LoadMain`), rag (Voyage client, `EmbedMain`, semantic context), and test and adversarial code that builds an environment. Nothing outside core calls the case-class constructors today.

Stable ID formulas: unchanged. No ID or wire format changed.

Configuration keys. Each has an environment override in `scholarchain.conf`.
- `embedding.modelId`: default "voyage-4-lite", env SCHOLARCHAIN_EMBEDDING_MODEL_ID (existing).
- `embedding.dimension`: default 1024, env SCHOLARCHAIN_EMBEDDING_DIMENSION (existing).
- `embedding.dtype`: default "float", env SCHOLARCHAIN_EMBEDDING_DTYPE.
- `embedding.schemaVersion`: default 1, env SCHOLARCHAIN_EMBEDDING_SCHEMA_VERSION.
- `embedding.batchSize`: default 128, env SCHOLARCHAIN_EMBEDDING_BATCH_SIZE.
- `embedding.maxConcurrency`: default 2, env SCHOLARCHAIN_EMBEDDING_MAX_CONCURRENCY (unchanged).
- `embedding.maxTokensPerRun`: default 5000000 (Long), env SCHOLARCHAIN_EMBEDDING_MAX_TOKENS_PER_RUN.
- `embedding.maxChunkTokens`: default 512, env SCHOLARCHAIN_EMBEDDING_MAX_CHUNK_TOKENS.
- `embedding.chunkOverlapTokens`: default 64, env SCHOLARCHAIN_EMBEDDING_CHUNK_OVERLAP_TOKENS.
- `embedding.maxSupportEdges`: default 50, env SCHOLARCHAIN_EMBEDDING_MAX_SUPPORT_EDGES.
- `embedding.provider` and `embedding.voyageSecretId`: unchanged, and the D5 rule that the secret ID is required for voyage is kept (tested).
- `rag.semanticContext.maxChars`: default 12000 (PROVISIONAL, marked in the comment), env SCHOLARCHAIN_RAG_SEMANTIC_CONTEXT_MAX_CHARS.
- I updated the defaults-file header comment, and `llm.*` is untouched.

Validations. Each message names the key.
- `batchSize` must be between 1 and 1000.
- `maxConcurrency`, `maxChunkTokens`, `maxSupportEdges`, `schemaVersion` and `dimension` must be positive.
- `maxTokensPerRun` must be greater than 0.
- `chunkOverlapTokens` must be >= 0 and below `maxChunkTokens`. This is checked against the overridden chunk size too.
- `dtype` must be in `AllowedDtypes`, which holds `float` only.
- `rag.semanticContext.maxChars` must be positive.

Dimension equality: core has no index-dimension key, and I found no existing Terraform-derived key, so I added none. Core validates only that `dimension` is positive. The equality with the deployed 1024-dimension indexes is enforced at runtime by storage's `S3VectorsBackend.preflight`. The model version string carries the dimension, and L9 refuses a reused key with different text.
