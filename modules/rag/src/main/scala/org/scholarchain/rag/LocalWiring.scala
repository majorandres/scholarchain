package org.scholarchain.rag

import org.scholarchain.core.ScholarChainConfig
import org.scholarchain.storage.{
  BackedVectorStore,
  EmbeddingPort,
  GraphReader,
  RetryPolicy,
  TableEvidenceBundles,
  TableQuerySessions,
  TableSchemas,
  VectorIndexNames,
  VectorValidator
}
import org.scholarchain.storage.fake.{
  FileGraph,
  FileItemTable,
  FileObjectStore,
  FileVectorBackend,
  UriFileSource
}

import java.nio.file.{Files, Path}

/** The file-backed wiring of the runtime (Phase 10, item 6): the graph, vectors, text objects and
  * audit tables of a local run, as `AskMain ask` has always built them. It is public so the
  * service's local mode builds the same runtime. `AskMain` calls it, so there is one definition.
  *
  *   - graph: [[FileGraph]] over `<graphDir>/graph` and `<graphDir>/objects`, read only (it writes
  *     only when it loads), and WITHOUT a graph timeout (D18): it streams a large CSV export per
  *     call, which is not Neptune and cannot meet a Neptune query budget;
  *   - vectors and the text of the semantic stage: `<vectorsDir>/vectors` and
  *     `<vectorsDir>/objects`, read only;
  *   - audit: `<auditDir>/tables`, the two audit tables as [[FileItemTable]]s. This is the only
  *     directory that is written.
  *
  * The runtime takes its settings from `cfg` and the injected `llm` and `embedder`; no key or
  * endpoint is read here.
  */
object LocalWiring {

  /** What was built: the runtime, the graph reader behind it (for a caller that prints the run),
    * and the audit ports it writes through.
    */
  final case class Built(runtime: Runtime, reader: GraphReader, audit: AuditPorts)

  /** The problems of a graph directory and a vectors directory, in the words `AskMain` prints. */
  def layoutProblems(graphDir: Path, vectorsDir: Path): List[String] =
    (if (!Files.isRegularFile(graphDir.resolve("graph").resolve("jobs.jsonl")))
       List("no graph under " + graphDir + " (graph/jobs.jsonl is missing)")
     else Nil) ++
      (if (!Files.isDirectory(vectorsDir.resolve("vectors")))
         List("no vectors under " + vectorsDir + " (vectors/ is missing)")
       else Nil)

  def fileBacked(
      cfg: ScholarChainConfig,
      assets: PromptAssets,
      llm: LlmPort,
      embedder: EmbeddingPort,
      graphDir: Path,
      vectorsDir: Path,
      auditDir: Path,
      clock: RuntimeClock = RuntimeClock.system
  ): Built = {
    val files = new UriFileSource(new FileObjectStore(graphDir.resolve("objects")))
    // FileGraph reads its CSV files at query time and never writes unless it loads. No graph
    // timeout (D18): its latency is not Neptune's.
    val graph =
      FileGraph.open(graphDir, cfg.algorithms.bridge.maxPathLength, files, cfg.spark.windows)
    val ix = cfg.storage.vectorIndexes
    val vectors = new BackedVectorStore(
      new FileVectorBackend(vectorsDir),
      VectorIndexNames.all(ix),
      new VectorValidator(cfg.embedding.dimension),
      cfg.storage.batch.s3VectorsPut,
      cfg.storage.batch.getVectors,
      RetryPolicy(cfg.storage.retry),
      _ => false
    )
    val textObjects = new FileObjectStore(vectorsDir.resolve("objects"))
    Files.createDirectories(auditDir.resolve("tables"))
    val ports = AuditPorts(
      new TableEvidenceBundles(
        FileItemTable.open(
          TableSchemas.EvidenceBundle,
          cfg.storage.batch.dynamoWrite,
          auditDir.resolve("tables")
        )
      ),
      new TableQuerySessions(
        FileItemTable.open(
          TableSchemas.QuerySession,
          cfg.storage.batch.dynamoWrite,
          auditDir.resolve("tables")
        ),
        clock.instant
      )
    )
    val reader = graph.reader
    val runtime = new Runtime(
      RuntimeDeps(
        cfg,
        assets,
        llm,
        reader,
        SemanticRetrieval.forRuntime(cfg, Some(embedder), Some(vectors), Some(textObjects)),
        Some(ports),
        clock
      )
    )
    Built(runtime, reader, ports)
  }
}
