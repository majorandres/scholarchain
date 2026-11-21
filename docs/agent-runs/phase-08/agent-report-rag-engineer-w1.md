STATUS: COMPLETE
OWNER: rag-engineer
WORK ORDER: Phase 08 wave 1, rag part (templates V5, chunking V6, model version V7, Voyage client V8, semantic context V11, fixture and hand-written expectations V10 first half, README)

FILES CREATED (absolute):
/home/majorandres/scholarchain/modules/rag/src/main/scala/org/scholarchain/rag/{TemplateKit,Templates,Chunker,Voyage,SemanticContext}.scala
/home/majorandres/scholarchain/modules/rag/src/test/scala/org/scholarchain/rag/{RagTestSupport,TemplatesSpec,ChunkerSpec,VoyageEmbeddingPortSpec,SemanticContextSpec,FixtureSpec,RealUnitsSpec}.scala
/home/majorandres/scholarchain/modules/rag/src/test/resources/fixture/units.jsonl
/home/majorandres/scholarchain/modules/rag/src/test/resources/fixture/expectations.json
/home/majorandres/scholarchain/modules/rag/README.md
/home/majorandres/scholarchain/prompts/schemas/semantic-context.v1.schema.json
Logs: modules/rag/target/p8-w1-check.log, p8-w1-red-templates.log, p8-w1-red-voyage-context-chunks.log (also p8-w1-run1.log, run2.log, fmt.log)
FILES MODIFIED: none outside modules/rag and prompts (both new trees).

COMMANDS RUN: sbt rag/compile, rag/scalafmt, rag/Test/scalafmt, rag/Test/compile, rag/test (several), sbt check. Plus read-only ls/head/grep on the real r4 unit files and sources (I used a few shell inspection commands beyond the role list, for reading only). No git writes, no network, no AWS, VOYAGE_API_KEY never read. One guard block (K1, relative glob "run=*" in a cd path); I reran with the literal path.

TEST RESULTS: sbt check final: "[success] Total time: 774 s", "Test marker updated after 9 passing test tasks", exit 0, 0 failures. Totals 204, 212, 266 (1 ignored), 77 (rag), 57, 337, 201, 191, 50 (1 ignored). rag = 77 tests: TemplatesSpec 25, VoyageEmbeddingPortSpec 16, SemanticContextSpec 13, ChunkerSpec 12, FixtureSpec 6, RealUnitsSpec 5.
Red runs (temporary mutations, all reverted, grep MUTATION in modules/rag/src is empty):
- p8-w1-red-templates.log: 13 failing (no disclaimer, derived number added, no list sort, no text cleaning, no length budget, missing title accepted; includes the 5 real-unit tests).
- p8-w1-red-voyage-context-chunks.log: 16 failing (4xx retried with body echoed, key in body, no count check, no dimension check, no ordering by index, no truncation, no hash check, delimiters not broken, header removed, no overlap, wrong chunk ID).
- Not shown red: 429/5xx retry counting and Transient-after-last-attempt, timeout handling, concurrency test (no mutation made).

VALIDATION RESULTS:
- Real r4 units, ALL 9,550 rendered (RealUnitsSpec): 0 Left. Text lengths: profile 1134 to 1500, paper 482 to 806, topic/institution 656 to 1047, community 793 to 964, path 628 to 1077. Digit-run check (every 5th unit) found no number outside the unit. Some profiles hit exactly 1,500 (limit works by dropping lists).
- Fixture shape checks, expectations consistent with fixture keys and index names.
- Fixture sha256 (computed in FixtureSpec by test print, not by shell):
  units.jsonl        dcff6bc79dde8bb81084bc10095a305d0fae3a70524b21a5f15a6b8089e1bde3
  expectations.json  a464e79a4ee2238866943ba23ceab2c6126e820deedc9afc3c822963800fb682
  (units.jsonl unchanged since these hashes; the one Templates.scala cosmetic edit after them did not touch fixtures.) No vectors file, no Voyage call.

ASSUMPTIONS:
- Voyage response shape is the orchestrator's summary, unverified (wave 3). A response without usage.total_tokens is Permanent (fail closed, protects the token cap).
- Voyage retry uses RetryPolicy(storage.retry) only; Retry-After is not read.
- maxChars (12000) applied as the TOTAL budget of the rendered context (header + metadata lines + texts).
- Token estimate for chunking = chars/4 (estimate; no tokenizer).
- Community and topic summaries also list Topic/Institution vertex IDs in supportIds after member researchers (V9 allows it).

RISKS:
- JdkHttpTransport (the real HTTP layer) is not exercised by any test (no network allowed); first exercised in wave 3.
- Real profiles reach the 1,500 limit, so long profiles drop optional lines (recent works/coauthors) deterministically.
- supportIds must exist in the loaded graph; I did not verify (storage side).
- Vector key has no runId and text states the run ID: reruns on the same index are refused (H1 already held by the orchestrator).
- Fixture retrieval expectations are untested against real embeddings until wave 3; a query may miss top 3.
- The semantic-context test locates the schema via repo root (build.sbt walk-up); fine under unforked sbt.

MANUAL ACTION REQUIRED: none from rag. Orchestrator: record the two sha256 values above as the "expectations precede recording" evidence.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: wave 2 (EmbedMain, replay smoke test), then wave 3 human recording; code-reviewer on wave 1.

Prompt and schema versions:
- Templates: researcher-profile@1, collaboration-community@1, paper-abstract@1, collaboration-path@1, topic-institution-summary@1.
- Semantic context: semantic-context@1, schema /home/majorandres/scholarchain/prompts/schemas/semantic-context.v1.schema.json (version 1).
- Model version: EmbeddingConfig.modelVersion (voyage-4-lite@1024:float:v1), not rebuilt.
- No runtime LLM prompts yet (Phase 9).

Allowed plan operations: none in this wave (query plans are Phase 9).

Benchmark results: no benchmark or retrieval smoke run in wave 1 (no vectors exist; replay is waves 2/3). Real-unit rendering results above.

Public API for wave 2 (package org.scholarchain.rag):
- Renderer: Templates.renderer: EmbeddingQueue.Renderer (pass as `render`); Templates.all, Templates.byDocumentType, Templates.versions (docType -> version), Templates.modelVersion(cfg); each Template has documentType, version, render(rec).
- Voyage: VoyageEmbeddingPort(cfg: ScholarChainConfig, apiKey: String) (JDK transport + RetryPolicy(cfg.storage.retry)); full ctor new VoyageEmbeddingPort(cfg, apiKey, transport: HttpTransport, retry: RetryPolicy). HttpTransport.post(url, headers, body, timeoutSeconds): Either[TransportError, HttpReply]; JdkHttpTransport(client = HttpClient.newHttpClient()). Caller reads VOYAGE_API_KEY. embed(texts, InputType.Document|Query) also embeds queries. Empty input returns empty result without a call; over 1,000 texts is Permanent.
- Semantic context: new SemanticContextBuilder(objects: ObjectStore, maxChars = cfg.rag.semanticContext.maxChars).build(hits: List[SemanticHit]): SemanticContext; SemanticHit.from(VectorHit, score); context.render (prompt text), context.toJson; SemanticContextBuilder.Header/Version; TextStatus values ok|missing|fetch-failed|hash-mismatch|bad-uri.
- Chunker.chunk(key, text, maxTokens, overlapTokens): List[Chunk(id, index, text)], Chunker.estimateTokens (unused by the run).
- Test helpers (test scope): RagTestConfig.cfg, RagFiles.fixture, fixtureLines, resourceBytes, sha256.

Fixture paths: /home/majorandres/scholarchain/modules/rag/src/test/resources/fixture/units.jsonl (40 units: 12 profiles, 12 papers, 6 communities, 4 paths, 6 topic/institution), /home/majorandres/scholarchain/modules/rag/src/test/resources/fixture/expectations.json (10 queries, topK 3, one per query, covering all five indexes).

Sample rendered texts (fixture units):
researcher-profile@1 (885 chars):
Researcher profile: Alice Graphwell. Time window: all years.
Counts and figures in this text are a snapshot from run sc-run:v1:fixture; exact figures come from the graph and metric evidence, not from this text.
Window all years: publications 21, distinct coauthors 30, weighted degree 44, cross-community degree 5, participation coefficient 0.125, coreness 9, community size 40.
Window 2024: publications 5, distinct coauthors 12, weighted degree 14, cross-community degree 2, coreness 6, community size 40.
Topics: Graph Neural Networks (works 19); Node Embeddings and Link Prediction (works 7).
Institutions: Fixture University of Graph Learning (affiliation records 4).
Frequent coauthors: Bo Messagepass (joint publications 9).
Recent works: Message Passing Graph Neural Networks for Node Classification (year 2024); Over-smoothing in Deep Graph Convolutional Networks (year 2023).
supportIds: dblp:homepages/fx/gnn1, openalex:TFX01, openalex:TFX07, openalex:IFX01, dblp:homepages/fx/gnn2, dblp:conf/fx/GNN24a, dblp:conf/fx/GNN23b

collaboration-community@1 (614 chars): "Collaboration community anchored on Alice Graphwell. Time window: all years." / snapshot line / "Community size 40 members, resolved members 38, internal coauthorship edges 210, edges to other communities 55." / "Top members by weighted degree: Alice Graphwell (weighted degree 44); Bo Messagepass (weighted degree 31)." / "Main topics: Graph Neural Networks (works 60); ..." / "Main institutions: Fixture University of Graph Learning (researchers 15)."

paper-abstract@1 (about 457 chars): 'Paper summary: "Message Passing Graph Neural Networks for Node Classification" (year 2024, venue FXML, type inproceedings).' / snapshot line / "This is a compact summary (title, venue, year, topics, authors). No abstract text is stored." / "Authors: Alice Graphwell; Bo Messagepass (authors in total 2)." / "Team size 2." / "Sources: dblp."

collaboration-path@1 (460 chars): "Collaboration path between Carla Querymore and Dmitri Btree, hop distance 2. Time window: all years." / snapshot line / "Route: Carla Querymore; Pia Indexer; Dmitri Btree." / "Step 1: Carla Querymore and Pia Indexer share joint publications 4 from 2021 to 2024." / "Step 2: Pia Indexer and Dmitri Btree share joint publications 2 in 2022."

topic-institution-summary@1 (537 chars): "Topic summary: Graph Neural Networks. Time window: all years." / snapshot line / "Linked to this topic: works 60, researchers 38." / "Most active researchers: Alice Graphwell (works 19); Bo Messagepass (works 12)." / "Researchers in its largest communities: 15." / "Recent works: Message Passing ... (year 2024); Over-smoothing ... (year 2023)."
(Full texts with README: /home/majorandres/scholarchain/modules/rag/README.md.)

Verification rules (this wave): the semantic context never shows text whose sha256 differs from textHash; unfetched or mismatched entries are marked, not dropped; Voyage answers are checked for count, index and dimension; no unit text reaches a failure reason. Abstention/claim verification: Phase 9.
Known failure modes: see RISKS.
