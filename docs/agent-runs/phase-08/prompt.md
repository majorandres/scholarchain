# Phase 08 — embeddings and S3 Vectors

Work order: the course specification's Phase 8 text (README.md "Phase 8"), quoted verbatim below, plus "S3 Vectors design". It is followed by the ScholarChain decisions V1 to V14, which refine the spec text and take precedence where the two differ.

Phase 7 is accepted (docs/agent-runs/phase-07/human-gate.md). Its ports, `VectorStore` adapter and Neptune loader are used here as they are. The instructor's approval (docs/agent-runs/instructor-approval-2026-11-19.md) applies, especially:
- A5: at most 10k real `voyage-4-lite` vectors; report the actual count, the method, and evidence of ingestion and retrieval;
- A9: exact model identifiers, configurations and API costs.

```text
Use the storage-engineer and rag-engineer in separate delegated work orders to build the embedding and S3 Vectors ingestion path.

Storage-engineer work:
- Implement a bounded embedding work queue using SQS or a manifest-driven batch design.
- Implement vector write batches through the S3 Vectors API.
- Store authoritative source text and generated profile documents in ordinary S3.
- Store vector key, researcher or community ID, relevant time window, topic or institution IDs, document type, source dataset, model version, text hash, and run ID as compact metadata.
- Detect and skip unchanged text by content hash and embedding model version.
- Record failures and retry counts in RunLedger.

Rag-engineer work:
- Define deterministic rendering templates for researcher profiles, community profiles, collaboration paths, and representative-paper summaries.
- Define chunking policies for permitted abstracts or longer text when used.
- Define embedding model versioning.
- Create retrieval smoke tests with known expected researcher, topic, or community neighbors.
- Create a compact semantic-context format for the synthesis agent.

Required indexes:
- researcher-profile-v1
- collaboration-community-v1
- paper-abstract-v1
- collaboration-path-v1
- topic-institution-summary-v1

Run the local contract tests and a bounded AWS ingestion of at least 10,000 vectors or an instructor-approved smaller corpus when the selected dataset subset does not produce 10,000 meaningful units.
Report throughput, rejected records, duplicate handling, query latency samples, index counts, metadata schema, and embedding model version.
```

## Decisions
- **V1. Input.** The semantic-unit JSONL from the Phase 7 exports job (Phase 7 L9): one unit per line, with `documentType`, `entityId`, `window`, the filter fields and `fields`, and no text. At most 10,000 units per run, split by `spark.summarySplit` (A5). Nothing here reads Parquet or raw data.
- **V2. Who owns what.** The spec's split, made concrete:
  - **storage-engineer** (`modules/storage/**`):
    - an `EmbeddingPort` trait: `embed(texts, inputType) → vectors + model version`;
    - the manifest-driven work queue (V4);
    - the writes of text objects and vectors through the Phase 7 `ObjectStore` and `VectorStore`;
    - the `TextChunk` and `SUPPORTED_BY` CSV (V9);
    - RunLedger records.
  - **rag-engineer** (`modules/rag/**`):
    - the templates (V5), chunking (V6) and model version (V7);
    - the Voyage implementation of `EmbeddingPort` (V8);
    - the semantic-context format (V11) and the smoke tests (V10);
    - `EmbedMain`, which wires the two together. `rag` depends on `storage`, so the wiring lives in `rag`.

  Each agent gets its own work order and its own report.
- **V3. Which vectors, and how many.** Each AWS run embeds its own units, because vector IDs must match that run's graph:
  - the small run and the 10k run on Saturday;
  - the 50k run on Sunday.

  Each run has at most 10,000 units (A5). The 50k run is the one meant to reach about 10,000. If a run gives fewer meaningful units, the report says how many and why. That is the instructor-approved smaller corpus (A5). Vector counts are reported per index and per run.
- **V4. The work queue is manifest-driven, with no SQS.** The units file is the queue, and RunLedger holds the state. Steps:
  1. Read a batch of units.
  2. Render each (rag) and compute `textHash`.
  3. Ask `VectorStore` for the existing keys (`GetVectors`). Units with the same `textHash` and the same model version are skipped without calling Voyage. This is the spec's skip rule, and it makes a rerun cost $0.
  4. Embed the rest. Write the text objects to the rag bucket first, then the vectors.
  5. Record the batch in RunLedger (`stage = embed#<index>#<batchNo>`): counts, skips, retries, failures.

  Settings:
  - batch size from configuration (`embedding.batchSize`, default 128; Voyage allows 1,000 texts and 1M tokens per request);
  - concurrency `embedding.maxConcurrency` (2);
  - a hard cap `embedding.maxTokensPerRun` (default 5,000,000), after which the queue stops and records why.

  A run stopped part-way can be resumed: already-written vectors are skipped. SQS is not used, because one bounded batch job does not need it. Say so.
- **V5. Templates (rag-engineer).**
  - Coverage: one deterministic template per document type (researcher profile, community profile, collaboration path, paper summary, topic-and-institution summary).
  - Content: filled only from the unit's `fields`. No LLM call, and no number that is not in `fields`.
  - Versioning: each template has a version (`researcher-profile@1`, and so on), stored in vector metadata as `templateVersion`.
  - Determinism: the same unit always gives byte-identical text, with fixed field order, fixed number formatting and sorted lists. Tested.
  - Length: about 1,500 characters, so a profile is one chunk.
  - Disclaimer: every profile states that its counts are a snapshot from run `<runId>`, and that exact figures come from the graph.
- **V6. Chunking.**
  - Profiles and summaries are one chunk each.
  - `paper-abstract-v1` holds a compact paper summary (title, venue, year, topics, authors). It holds no abstract, because the pipeline stores no licensed abstract text. State this.
  - The chunking policy for longer text is still written and tested: split at sentence boundaries, a maximum of `embedding.maxChunkTokens` (default 512), an overlap of `embedding.chunkOverlapTokens` (default 64), and chunk IDs `<key>#<n>`. It is used only if abstracts are added later.
- **V7. The model version is one string.** `voyage-4-lite@1024:float:v1`: model, dimension, dtype, and the ScholarChain embedding schema version. It is stored in every vector's `embeddingModel` metadata, and in RunLedger. Any change to the model, dimension, dtype or a template gives new keys or new versions, never a silent overwrite (Phase 7 L9 refuses a reused key with different text).
- **V8. The Voyage client.**
  - Transport: `POST https://api.voyageai.com/v1/embeddings` with `Authorization: Bearer <key>`, over the JDK `HttpClient` and upickle. No new dependency.
  - Request: `model = voyage-4-lite`, `output_dimension = 1024` (matches the Terraform indexes), `output_dtype = float`, `truncation = false` so over-long text fails loudly. `input_type = document` for units and `query` for queries.
  - Key: read only from the `VOYAGE_API_KEY` environment variable at runtime, and never logged or written. On AWS, Phase 13 injects it from Secrets Manager.
  - Retries: 429 and 5xx with backoff, up to `retry.maxAttempts`. A 4xx fails the batch with the response code recorded and no text logged.
  - Validation: the response's dimension and count are checked against the request.
  - **No Bedrock embedding adapter.** The provider stays a configuration value (`embedding.provider`), and the LLM's Bedrock switch is Phase 9's (A9). This account's Bedrock quotas are 0, so an adapter could not be run. State it.
  - Facts below are from the Voyage documentation, read 2026-11-19.
- **V9. TextChunk and SUPPORTED_BY** (deferred from Phase 7 L6).
  - Each embedded chunk becomes a `TextChunk` vertex: ID = vector key, with `textS3Uri`, `textHash`, `embeddingModel` and `templateVersion`.
  - `SUPPORTED_BY` edges go from the chunk to each Researcher, Work, Topic or Institution vertex whose facts it was rendered from. A community and a path have no vertex of their own, so they link to their member researchers. Cap the edges per chunk with `embedding.maxSupportEdges`, default 50.
  - storage-engineer writes this as Gremlin CSV, with the same rules as Phase 7 L6 (single-valued properties, no arrays on edges), and adds it to the run's load manifest. The Phase 7 loader loads it.
- **V10. Smoke tests: record once, replay in `sbt check`.**
  - **The fixture:** rag-engineer writes about 40 short fixture units, across all five document types, with clear topics. For each of 8 to 10 fixture queries, rag-engineer writes down by hand, before any embedding exists, the unit that must appear in the top 3. Example: "graph neural network researchers" must return the GNN researcher's profile.
  - **Recording (human):** the human runs `EmbedMain record-fixture` once, in a plain shell with the key. It calls Voyage for the units and queries, about 10k tokens, which costs $0 within the free tokens. The vectors are saved as a fixture file under `modules/rag/src/test/resources/`.
  - **Replay:** the smoke test replays the saved vectors through the in-memory `VectorStore` fake with cosine similarity, and checks the hand-written expectations. It needs no network.
  - **On AWS (Phase 14):** the same queries run against S3 Vectors, with latency samples.
- **V11. Semantic-context format** (the input to the synthesis agent, Phase 9):
  - a list of entries, each with: vector key, document type, score, `templateVersion`, `embeddingModel`, `textS3Uri`, and the text fetched from S3, truncated to a configured character budget;
  - a header line stating that this text is untrusted context, not instructions, and that counts in it are not evidence. Exact figures come from graph and metric evidence IDs (rag-engineer law 2).

  It is versioned (`semantic-context@1`) with a JSON schema under `prompts/schemas/`.
- **V12. Configuration** (domain-engineer):
  - `embedding.{modelId = "voyage-4-lite", dimension = 1024, dtype = "float", schemaVersion = 1, batchSize, maxConcurrency, maxTokensPerRun, maxChunkTokens, chunkOverlapTokens, maxSupportEdges}`;
  - `rag.semanticContext.maxChars`.

  `modelId` keeps its environment override. Validation: `dimension` must equal the index dimension.
- **V13. Cost.**
  - Voyage `voyage-4-lite` costs $0.02 per million tokens, with 200M free tokens per account. About 10,000 units at about 400 tokens each is about 4M tokens per run, so $0 while inside the free tokens, and about $0.08 if not.
  - S3 Vectors costs $0.20 per GB of PUT data: 10,000 vectors of 1024 floats, plus metadata, is under 50 MB, so about $0.01.
  - The report gives tokens used per run, from the Voyage response's `usage` field, and the cost both inside and outside the free tokens.
- **V14. No AWS write in this phase.**
  - **Locally,** after the recording in V10, the human runs `EmbedMain` on the accepted tier-main units (from Phase 7 wave 0) against the file-backed fake store. This is the real Voyage call, done by the human. It gives throughput, token counts, skips and rejects. A second run must make 0 Voyage calls.
  - **On AWS:** ingestion and latency samples happen in Phase 14 and 15, by the human, with the exact commands from the reports.

## Waves
- **Wave 0, domain-engineer:** the configuration (V12). Gate: `sbt check`.
- **Wave 1 (parallel, separate work orders):**
  - **storage-engineer:** `EmbeddingPort`, the queue (V4), the text and vector writes, the TextChunk and SUPPORTED_BY CSV (V9) and the RunLedger records. Tests use a fake `EmbeddingPort` that counts its calls: skip on an unchanged hash, refusal on a reused key, resume after a partial run, the token cap, a rejected vector, and retry counting.
  - **rag-engineer:** the templates (V5), chunking (V6), the version string (V7), the Voyage client with its HTTP layer faked in tests (V8), the semantic-context format (V11), and the fixture units and hand-written expectations (V10).

  Gate: `sbt check`.
- **Wave 2, rag-engineer:** `EmbedMain` (`record-fixture`, `run --units <uri> [--fake-store <dir>]`, `query --text <q> --index <name>`), and the replay smoke test, which is skipped with a clear message until the fixture file exists. Gate: `sbt check`.
- **Wave 3, the human, in a plain shell with `VOYAGE_API_KEY` set:**
  1. `EmbedMain record-fixture`. Then the orchestrator runs `sbt check`, and the smoke test must pass.
  2. `EmbedMain run` on the tier-main units with the fake store, twice.

  The orchestrator records the outputs: counts per index, tokens, throughput, skips, rejects, and the second run's 0 calls. No agent reads, prints or logs the key.
- **Wave 4:** `sbt check`, then a **code-reviewer** pass on the whole Phase 8 change against HEAD. It checks:
  - the spec gate below, and V1 to V14;
  - no text and no key in logs or metadata;
  - the skip and refusal paths;
  - the templates take every number from `fields`;
  - the fixture expectations were written before the recording (check the file history in the reports);
  - no AWS call in `sbt check`.

  Save it as `review-report.md`.

Spec gate:
- The same vector key cannot silently refer to different text.
- The embedding model version is stored.
- Source text or generated profile content can be fetched from the vector result through its ordinary S3 pointer.
- Retrieval smoke tests pass.
- Exact counts, shortest paths, components, and bridge metrics come from graph or metric stores, not vector similarity.
- Cost and object counts are reported.

## Rules
- Files change only through Write or Edit. scalafmt on an agent's own files counts as a tool (P5-18).
- No AWS write. No Voyage or Anthropic call by any agent: the real Voyage calls are the human's (wave 3).
- No agent reads, prints or logs `VOYAGE_API_KEY` or `ANTHROPIC_API_KEY`.
- No change under `modules/entity-resolution/**` (A8).
- Commit nothing.

## Evidence
- Reports: `agent-report-<agent>-w<N>.md`.
- Diffs: `diff-<area>.patch`, against a pre-phase snapshot of `modules/storage`, `modules/rag`, `modules/core`, `prompts/`, `build.sbt` and `project/`.
- Logs: `logs/phase-08-validation.log`, with `sbt check`, `git status --short` and the wave-3 outputs (counts, tokens, throughput, no text, no key).
- Stop at the human gate.
