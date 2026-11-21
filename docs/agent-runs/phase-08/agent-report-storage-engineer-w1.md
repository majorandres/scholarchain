STATUS: COMPLETE
OWNER: storage-engineer
WORK ORDER: Phase 08 wave 1, storage part (EmbeddingPort, read-before-embed, templateVersion, units with fields, manifest-driven queue, file-backed vector fake, TextChunk/SUPPORTED_BY, README)
FILES CREATED (all under /home/majorandres/scholarchain/modules/storage/src):
 main/scala/org/scholarchain/storage/Embedding.scala
 main/scala/org/scholarchain/storage/EmbeddingQueue.scala
 main/scala/org/scholarchain/storage/TextChunks.scala
 main/scala/org/scholarchain/storage/fake/FakeEmbeddingPort.scala
 main/scala/org/scholarchain/storage/fake/FileVectorBackend.scala
 main/scala/org/scholarchain/storage/fake/VectorSearch.scala
 test/scala/org/scholarchain/storage/EmbedFixture.scala
 test/scala/org/scholarchain/storage/EmbeddingQueueSpec.scala
 test/scala/org/scholarchain/storage/TextChunkSpec.scala
 test/scala/org/scholarchain/storage/FileVectorBackendSpec.scala
 Logs: modules/storage/target/p8-w1-check.log, p8-w1-red-queue.log, p8-w1-red-chunks-files.log
FILES MODIFIED: modules/storage/README.md (Phase 8 section); main: Vectors.scala, SemanticUnit.scala, Graph.scala, LoadService.scala, LoadMain.scala, fake/InMemoryVectorBackend.scala; test: StoreHarness.scala (file-backed contract harness now uses FileVectorBackend). Nothing outside modules/storage.
COMMANDS RUN: sbt storage/compile, storage/Test/compile, storage/testOnly (new specs), storage/test, storage/scalafmt, storage/Test/scalafmt, sbt check (log above). No aws, no network, no git writes. (One guard block, W4, on a `$XDG_RUNTIME_DIR` write target; I reran with the literal path /tmp/claude-1001/x, the guard's stated alternative.)
TEST RESULTS: sbt check final: "[success] Total time: 756 s", "Test marker updated after 9 passing test tasks", exit 0. Totals 200, 212, 266 (1 ignored), 57, 333, 201, 191, 50 (1 ignored; integrationTests), 0 failures. storage was 266 (was 217 before; new: EmbeddingQueueSpec 31, TextChunkSpec 13, FileVectorBackendSpec 6 = 50 new; the contract suites also run vectors over the file backend now).
 Red runs (temporary mutations, all reverted, grep MUTATION in src is empty): p8-w1-red-queue.log: 10 of 31 EmbeddingQueueSpec failing (no read-before-embed skip, no token cap, no text object written, retries not counted, no pre-embed validation). p8-w1-red-chunks-files.log: 11 failing (line-number off by one, no SUPPORTED_BY cap, edge `(single)` cardinality, FileVectorBackend not persisting, no run guard in load-chunks). Not shown red: the stray-file prefix check test (no mutation made for it).
VALIDATION RESULTS: no text and no vector key in ledger values/log lines/problems (asserted); every unit in exactly one of written/skipped/rejected/notReached (asserted in each test and at end of run); second identical run = 0 port calls, no new object, vector, reject or chunk file (asserted); text objects exist before their vector is put (asserted via TextFirstBackend).
ASSUMPTIONS:
 - TextChunk/SUPPORTED_BY are not in core NodeType/EdgeType (WireContractSpec pins that). I did NOT need a core change: storage's GraphLabels adds the two labels to its allowlist (distinct, so harmless if core adds them later). Optional follow-up for domain-engineer: add them to core; not blocking.
 - SUPPORTED_BY edge ID formula `sc-supported-by:v1:<sha256(chunk NUL target)>` is storage-local; domain-engineer may want to register it.
 - Vector key has no runId. A second run (other runId) on the same index with different text (the V5 disclaimer puts runId in the text) will have every key rejected "key reused with different text" (no replace path from the queue). Each AWS run therefore needs its own indexes or keys; flag to the human/orchestrator.
RISKS:
 - EmbedOutcome.ok is false only for failures/stop/problems; unit-level rejects (key reuse, renderer refusals, malformed lines) leave ok=true and exit 0. rag's EmbedMain should print counts.rejected and rejectedUri and may choose a non-zero exit.
 - maxConsecutiveFailures (default 3) has no config key; rag passes it (core has no key for it).
 - Token cap can be exceeded by up to one call per concurrent slot (in-flight calls finish).
 - Chunk manifests: verification is "graph count >= manifest rows" (overlapping sets from resumed runs).
 - The embedding job needs S3 write on rag bucket semantic-context/, reports/ and graph/run=*/embedding/ (infra scope not checked by me; unverified).
 - Text objects of units whose vector later fails at put stay (no delete); rerun finds them Skipped.
 - FileVectorBackend: single writer, whole index in memory (unboxed floats; ~40 MB per 10k x 1024).
MANUAL ACTION REQUIRED: none from storage. Human-run AWS commands: none added (no AWS call made). Later (human, writes): `LoadMain load-chunks --manifest s3://<graph bucket>/graph/run=<id>/embedding/set=<set>/embedding-load-manifest.json` without --fake, after the Spark export is loaded.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: rag-engineer wave 1 (templates, chunking, Voyage EmbeddingPort, EmbedMain), then wave-1 sbt check.

## Public API for rag-engineer (package org.scholarchain.storage unless noted)
```scala
sealed abstract class InputType(val wire: String); InputType.Document ("document"), InputType.Query ("query"); InputType.parse(s)
final case class EmbeddingResult(vectors: IndexedSeq[IndexedSeq[Float]], modelVersion: String, tokens: Long, attempts: Int)
sealed trait EmbeddingFailure { def httpStatus: Option[Int]; def attempts: Int; def reason: String; def isTransient: Boolean; def describe: String }
EmbeddingFailure.Transient(httpStatus: Option[Int], attempts: Int, reason: String)   // 429, 5xx, timeout, I/O after the port's own retries
EmbeddingFailure.Permanent(httpStatus: Option[Int], attempts: Int, reason: String)   // other 4xx, count or dimension mismatch
trait EmbeddingPort { def embed(texts: Seq[String], inputType: InputType): Either[EmbeddingFailure, EmbeddingResult] }
```
Port rules: vectors in input order; modelVersion must equal cfg.embedding.modelVersion (else the queue rejects the batch); tokens = usage.total_tokens; attempts = HTTP attempts (1 = no retry); do the retries inside the port with RetryPolicy(storage.retry); thread-safe (up to embedding.maxConcurrency concurrent calls); reason is a short fixed phrase, never request text or response body.

Renderer parameter:
```scala
type Renderer = EmbeddingQueue.Renderer = SemanticUnitRecord => Either[String, RenderedUnit]
final case class RenderedUnit(text: String, templateVersion: String, supportIds: List[String])
final case class SemanticUnitRecord(unit: SemanticUnit, runId: Option[String], graphVersion: Option[String], metricVersion: Option[String], fields: ujson.Obj, source: UnitSource)
```
Left(reason) rejects the unit (reason max 200 chars, no unit text). supportIds = vertex IDs of Researcher/Work/Topic/Institution the facts came from (community/path: member researchers), most important first; they must exist in the loaded graph. Deterministic, no side effects.

Queue entry point:
```scala
new EmbeddingQueue(cfg: ScholarChainConfig, objects: ObjectStore, files: fake.UriFileSource, vectors: VectorStore,
                   ledger: RunLedger, port: EmbeddingPort, render: EmbeddingQueue.Renderer,
                   log: String => Unit = _ => (), owner: String = uuid)
  .run(EmbedOptions(runId: String, unitsUri: String, maxConsecutiveFailures: Int = 3, writeChunkManifest: Boolean = true)): EmbedOutcome
EmbedOutcome(runId, runStage, embeddingModel, counts: EmbedCounts, perIndex: Map[String, EmbedCounts], batches: Int,
             stopReason: Option[String], rejectedUri: Option[String], chunkSet: Option[WrittenChunkSet], problems: List[String]); .ok, .exitCode
EmbedCounts(units, rendered, skipped, embedded, written, rejected, notReached, tokens, retries, failures, textsWritten, textsSkipped)
```
unitsUri: a semantic-units/ directory or one .jsonl (absolute path, file://, s3://). Wiring for `--fake-store <dir>`: objects = new FileObjectStore(dir/"objects"), files = new UriFileSource(objects), ledger from the file-backed tables as LoadMain.fakeEnv does (reuse `LoadMain.fakeEnv(cfg, dir)`: gives .objects, .files, .ports.runLedger), vectors = new BackedVectorStore(new fake.FileVectorBackend(dir), VectorIndexNames.all(cfg.storage.vectorIndexes), new VectorValidator(cfg.embedding.dimension), cfg.storage.batch.s3VectorsPut, cfg.storage.batch.getVectors, RetryPolicy(cfg.storage.retry), _ => false). Do not put VOYAGE secrets/model overrides in a FakeEnv (D12): set model/dimension from real env only; LoadMain.FakeEnv sets fake-embedding-model, so EmbedMain must not reuse that map blindly.
New port method: VectorStore.getMetadata(index, keys): Map[String, VectorMetadata]. VectorMetadata.TemplateVersion = "templateVersion" (filterable text); VectorMetadata.templateVersion accessor.
Fake constructors: `new fake.FileVectorBackend(root: Path, maxBatchVectors: Int = 500)` / `FileVectorBackend.open(root)` (files `<root>/vectors/<index>.jsonl`; count(index)); `new fake.FakeEmbeddingPort(dimension, modelVersion, tokensPerText = 10, delayMillis = 0)` with calls, texts, maxInFlight, embeddedTexts, inputTypes, batches, failWhen(pred, failure), answerWith(pred)(f), respond hook, vectorOf(text). Streaming reader: SemanticUnitReader.stream(files, uri)(Either[BadUnitLine, SemanticUnitRecord] => Unit); SemanticUnit.parseRecord(line).

## Ledger stage names (run_id = Spark run ID)
`embed#<index>#<NNNNN>` (e.g. embed#researcher-profile-v1#00001), `embed#run`; repeats get `#attempt2`, `#attempt3`. Counts: units, rendered, skipped, embedded, written, rejected, notReached, tokens, retries, failures, textsWritten, textsSkipped (+ batches on embed#run). Attributes: index, batchNo, embeddingModel, templateVersions, loadMainId (owner), and on embed#run: maxTokensPerRun, batchSize, maxConcurrency, stopReason, rejectedUri, chunkManifest. Chunk load stages: `load#chunks#<set>#vertices|edges|verify|run`.

## Objects written
Text: s3://<rag bucket>/semantic-context/run=<runId with : -> ->/<index>/<sha256(vectorKey)>.txt (create-only). Rejects: <reports bucket>/reports/run=<run>/rejected-vectors.jsonl (then rejected-vectors-attempt<N>.jsonl for different content).
## TextChunk manifest location and format
<graph bucket>/graph/run=<run>/embedding/set=<16 hex>/embedding-load-manifest.json (+ neptune/vertices/TextChunk.csv, neptune/edges/SUPPORTED_BY.csv relative to it). Manifest: schemaVersion 1, kind "embedding-text-chunks", runId, embeddingModel, set, maxSupportEdges, chunks, supportEdges, supportEdgesCut, chunksWithCutEdges, chunksPerDocumentType, labels{TextChunk,SUPPORTED_BY}.rows, files[{path,format:CSV,kind,label,rows,bytes,sha256}]. Vertex header: ~id,~label,textS3Uri:String(single),textHash:String(single),embeddingModel:String(single),templateVersion:String(single),documentType:String(single),runId:String(single). Edge header: ~id,~from,~to,~label,runId:String. Load: `LoadMain plan-chunks|load-chunks --manifest <uri> [--fake <dir>] [--reload]` (run guard, file-equality check before each StartLoaderJob, count verification >= manifest rows).

## Store schemas and keys / limits
No DynamoDB key change (RunLedger run_id HASH + stage RANGE as in Phase 7; new stage names only). Vector key unchanged `<documentType>:<entityId>:<window>`; new filterable key templateVersion (indexes unchanged, no Terraform). Batch sizes: embedding.batchSize units per embed call, storage.batch.getVectors for reads, storage.batch.s3VectorsPut for writes. Retry: storage.retry.* inside port/adapters; the queue itself does not retry. Service limits: none newly recorded; existing Phase 7 limits unchanged (GetVectors batch limit unverified).
