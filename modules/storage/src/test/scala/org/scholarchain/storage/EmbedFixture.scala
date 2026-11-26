package org.scholarchain.storage

import org.scholarchain.core.ScholarChainConfig
import org.scholarchain.storage.fake.{
  FakeEmbeddingPort,
  InMemoryItemTable,
  InMemoryObjectStore,
  InMemoryVectorBackend,
  UriFileSource
}

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.time.Instant
import scala.collection.mutable.ListBuffer

/** A vector backend that notes a vector whose text object does not exist yet when it is put (the
  * text objects must be written first).
  */
final class TextFirstBackend(inner: VectorIndexBackend, objects: ObjectStore)
    extends VectorIndexBackend {
  val violations: ListBuffer[String] = ListBuffer.empty
  var puts = 0

  def getVectors(index: String, keys: Seq[String]): Map[String, VectorMetadata] =
    inner.getVectors(index, keys)

  def putVectors(index: String, batch: Seq[VectorRecord]): Unit = {
    puts += 1
    batch.foreach { v =>
      val rest = v.metadata.textS3Uri.drop("s3://".length)
      val bucket = rest.takeWhile(_ != '/')
      val key = rest.drop(bucket.length + 1)
      if (objects.head(bucket, key).isEmpty) violations += v.key
    }
    inner.putVectors(index, batch)
  }

  def query(index: String, v: IndexedSeq[Float], k: Int, f: Option[MetaFilter]): List[VectorHit] =
    inner.query(index, v, k, f)
}

/** Everything the embedding queue tests share: the fake stores and ledger, and the units writer.
  * Placeholder names only. One `EmbedFixture` can run the queue more than once (a second run, a
  * resume), over the same stores.
  */
final class EmbedFixture(
    val batchSize: Int = 2,
    val maxConcurrency: Int = 2,
    val maxTokens: Long = 5000000L,
    val maxSupport: Int = 50,
    val schemaVersion: Int = 1,
    val inner: VectorIndexBackend = new InMemoryVectorBackend(),
    val objects: InMemoryObjectStore = new InMemoryObjectStore,
    val table: ItemTable = new InMemoryItemTable(TableSchemas.RunLedger, 25)
) {
  import EmbedFixture._

  val cfg: ScholarChainConfig = {
    val base = TestConfig.cfg
    base.copy(
      embedding = base.embedding.copy(
        batchSize = batchSize,
        maxConcurrency = maxConcurrency,
        maxTokensPerRun = maxTokens,
        maxSupportEdges = maxSupport,
        schemaVersion = schemaVersion
      )
    )
  }

  val backend = new TextFirstBackend(inner, objects)
  val store = new BackedVectorStore(
    backend,
    VectorIndexNames.all(cfg.storage.vectorIndexes),
    new VectorValidator(cfg.embedding.dimension),
    cfg.storage.batch.s3VectorsPut,
    cfg.storage.batch.getVectors,
    TestRetry.policy(new RecordingSleeper),
    _ => false
  )
  val ledger = new TableRunLedger(table, () => Instant.parse("2026-11-21T00:00:00Z"))
  val logs: ListBuffer[String] = ListBuffer.empty
  val model: String = cfg.embedding.modelVersion
  val researcherIndex: String = cfg.storage.vectorIndexes.researcherProfile

  def newPort(tokensPerText: Long = 10L, delayMillis: Long = 0L): FakeEmbeddingPort =
    new FakeEmbeddingPort(cfg.embedding.dimension, model, tokensPerText, delayMillis)

  def queue(
      port: EmbeddingPort,
      render: EmbeddingQueue.Renderer = defaultRender
  ): EmbeddingQueue =
    new EmbeddingQueue(
      cfg,
      objects,
      new UriFileSource(objects),
      store,
      ledger,
      port,
      render,
      logs += _
    )

  def run(
      port: EmbeddingPort,
      units: Path,
      render: EmbeddingQueue.Renderer = defaultRender,
      runId: String = Run,
      maxConsecutiveFailures: Int = 3,
      maxUnits: Option[Int] = None
  ): EmbedOutcome =
    queue(port, render).run(
      EmbedOptions(
        runId,
        units.toAbsolutePath.toString,
        maxConsecutiveFailures,
        maxUnits = maxUnits
      )
    )

  def stages(runId: String = Run): Map[String, LedgerRecord] =
    ledger.stages(runId, 500).map(r => r.stage -> r).toMap

  /** Every (bucket, key, size) the object store holds, in a stable order. */
  def objectListing: List[(String, Long)] =
    cfg.storage.buckets.productIterator
      .collect { case b: String => b }
      .toList
      .distinct
      .flatMap(b => objects.list(b, "", Int.MaxValue).map(e => (b + "/" + e.key, e.sizeBytes)))
      .sorted

  def rejectLines(runId: String = Run, name: String = "rejected-vectors.jsonl"): List[ujson.Value] =
    objects
      .get(cfg.storage.buckets.reports, "reports/run=" + runId.replace(':', '-') + "/" + name)
      .map(o => new String(o.bytes, StandardCharsets.UTF_8).linesIterator.toList.map(ujson.read(_)))
      .getOrElse(Nil)
}

object EmbedFixture {
  val Run = "run-1"

  def tmp(): Path = Files.createTempDirectory("embed-queue-")

  /** One line of `semantic-units/<documentType>.jsonl`. */
  def unitLine(
      docType: String,
      id: String,
      runId: Option[String] = Some(Run),
      fields: String = """{"n":1}""",
      extra: String = ""
  ): String =
    "{\"documentType\":\"" + docType + "\",\"entityId\":\"" + id + "\",\"window\":\"all\"," +
      "\"windowStartYear\":1,\"windowEndYear\":9999," +
      (if (docType == "researcher-profile") "\"researcherId\":\"" + id + "\"," else "") +
      runId.map(r => "\"runId\":\"" + r + "\",").getOrElse("") +
      "\"graphVersion\":\"g1\",\"metricVersion\":\"m1\"," + extra + "\"fields\":" + fields + "}"

  /** Writes `<dir>/<docType>.jsonl` and returns `dir`. */
  def writeUnits(dir: Path, docType: String, lines: Seq[String]): Path = {
    Files.write(
      dir.resolve(docType + ".jsonl"),
      lines.mkString("", "\n", "\n").getBytes(StandardCharsets.UTF_8)
    )
    dir
  }

  def researchers(ids: Seq[String], runId: Option[String] = Some(Run)): Path =
    writeUnits(tmp(), "researcher-profile", ids.map(unitLine("researcher-profile", _, runId)))

  /** The text of a unit under [[defaultRender]]. */
  def textOf(id: String): String = "Profile of " + id + ", n=1"

  /** Deterministic renderer: the text from `fields`, a fixed template version, support = the unit.
    */
  val defaultRender: EmbeddingQueue.Renderer = rec =>
    Right(
      RenderedUnit(
        "Profile of " + rec.unit.entityId + ", n=" + rec.fields("n").num.toInt,
        "researcher-profile@1",
        List(rec.unit.entityId)
      )
    )

  def keyOf(id: String): String = "researcher-profile:" + id + ":all"
}
