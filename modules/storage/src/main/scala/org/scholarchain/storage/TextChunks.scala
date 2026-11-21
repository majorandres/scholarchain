package org.scholarchain.storage

import org.scholarchain.core.Hashing

import java.nio.charset.StandardCharsets
import scala.collection.mutable.ListBuffer
import scala.util.control.NonFatal

/** One embedded text as a graph vertex (phase-08 V9): the vector key is the vertex ID. `supportIds`
  * are the IDs of the Researcher, Work, Topic or Institution vertices the rendered facts came from,
  * in the renderer's order of importance. A community or a path lists its member researchers.
  */
final case class ChunkRow(
    key: String,
    documentType: String,
    textS3Uri: String,
    textHash: String,
    embeddingModel: String,
    templateVersion: String,
    supportIds: List[String]
)

/** What the files of one chunk set hold. `edgesCut` is the number of `SUPPORTED_BY` edges left out
  * by the cap `embedding.maxSupportEdges`, `chunksCut` the chunks that lost at least one.
  */
final case class ChunkSetSummary(chunks: Int, edges: Int, edgesCut: Long, chunksCut: Int)

/** The embedding run's own load manifest (phase-08 D10), version 1. It is NOT Spark's
  * `load-manifest.json` and never edits it. Paths are relative to the manifest's directory. It
  * lists one TextChunk vertex file and, when any chunk has support, one SUPPORTED_BY edge file.
  * `set` is a hash of the content, so the same chunks always give the same set directory and a
  * different set (after a resume that wrote more vectors) gets its own directory.
  */
final case class EmbeddingLoadManifest(
    runId: String,
    embeddingModel: String,
    set: String,
    maxSupportEdges: Int,
    summary: ChunkSetSummary,
    chunksPerDocumentType: Map[String, Long],
    files: List[ManifestEntry]
) {
  def vertexFiles: List[ManifestEntry] = files.filter(_.kind == "vertex")
  def edgeFiles: List[ManifestEntry] = files.filter(_.kind == "edge")

  /** Rows the graph must hold per label after the load. */
  def labelRows: Map[String, Long] =
    Map(
      GraphLabels.TextChunk -> vertexFiles.map(_.rows).sum,
      GraphLabels.SupportedBy -> edgeFiles.map(_.rows).sum
    )
}

object EmbeddingLoadManifest {
  val SchemaVersion = 1
  val Kind = "embedding-text-chunks"
  val FileName = "embedding-load-manifest.json"

  private val Sha = "^[0-9a-f]{64}$".r
  private val SetId = "^[0-9a-f]{16}$".r

  private def fail(msg: String): Nothing =
    throw new MalformedItem("embedding load manifest: " + msg)

  def toJson(m: EmbeddingLoadManifest): String = {
    def entry(e: ManifestEntry): ujson.Value =
      ujson.Obj(
        "path" -> e.path,
        "format" -> e.format,
        "kind" -> e.kind,
        "label" -> e.label,
        "rows" -> e.rows.toDouble,
        "bytes" -> e.bytes.toDouble,
        "sha256" -> e.sha256
      )
    val root = ujson.Obj(
      "schemaVersion" -> SchemaVersion,
      "kind" -> Kind,
      "runId" -> m.runId,
      "embeddingModel" -> m.embeddingModel,
      "set" -> m.set,
      "maxSupportEdges" -> m.maxSupportEdges,
      "chunks" -> m.summary.chunks,
      "supportEdges" -> m.summary.edges,
      "supportEdgesCut" -> m.summary.edgesCut.toDouble,
      "chunksWithCutEdges" -> m.summary.chunksCut,
      "chunksPerDocumentType" -> ujson.Obj.from(
        m.chunksPerDocumentType.toList.sortBy(_._1).map { case (k, v) =>
          k -> ujson.Num(v.toDouble)
        }
      ),
      "labels" -> ujson.Obj(
        GraphLabels.TextChunk -> ujson.Obj("rows" -> m.labelRows(GraphLabels.TextChunk).toDouble),
        GraphLabels.SupportedBy -> ujson.Obj(
          "rows" -> m.labelRows(GraphLabels.SupportedBy).toDouble
        )
      ),
      "files" -> ujson.Arr.from(m.files.map(entry))
    )
    ujson.write(root, indent = 2) + "\n"
  }

  def parse(text: String): EmbeddingLoadManifest = {
    val root = (
      try ujson.read(text)
      catch { case NonFatal(e) => fail("not JSON: " + e.getMessage) }
    ) match {
      case o: ujson.Obj => o
      case _            => fail("not an object")
    }
    def str(o: ujson.Obj, n: String): String = o.value.get(n) match {
      case Some(ujson.Str(s)) if s.nonEmpty => s
      case _                                => fail("field " + n + " is missing or not a string")
    }
    def whole(o: ujson.Obj, n: String): Long = o.value.get(n) match {
      case Some(ujson.Num(d)) if d.isWhole && d >= 0 => d.toLong
      case _ => fail("field " + n + " is missing or not a whole number")
    }
    root.value.get("schemaVersion") match {
      case Some(ujson.Num(d)) if d.isWhole && d.toInt == SchemaVersion => ()
      case other                                                       =>
        fail(
          "schemaVersion " + other.map(ujson.write(_)).getOrElse("(missing)") +
            " is not supported, expected " + SchemaVersion
        )
    }
    if (str(root, "kind") != Kind) fail("kind is not " + Kind)
    val set = str(root, "set")
    if (!SetId.matches(set)) fail("set is not 16 lowercase hex digits")
    val files = root.value.get("files") match {
      case Some(ujson.Arr(a)) =>
        a.toList.map {
          case o: ujson.Obj =>
            val e = ManifestEntry(
              str(o, "path"),
              str(o, "format"),
              str(o, "kind"),
              str(o, "label"),
              whole(o, "rows"),
              whole(o, "bytes"),
              str(o, "sha256")
            )
            val parts = e.path.split("/", -1).toList
            if (!Sha.matches(e.sha256))
              fail("sha256 of " + e.path + " is not 64 lowercase hex digits")
            if (e.format != "CSV") fail("file " + e.path + " is not CSV")
            if (
              e.path.startsWith("/") || e.path.contains("\\") ||
              parts.exists(p => p.isEmpty || p == "." || p == "..")
            ) fail("path is not a clean relative path: " + e.path)
            e.kind match {
              case "vertex" =>
                if (!e.path.startsWith("neptune/vertices/") || e.label != GraphLabels.TextChunk)
                  fail(
                    "vertex file " + e.path + " must be a TextChunk file under neptune/vertices/"
                  )
              case "edge" =>
                if (!e.path.startsWith("neptune/edges/") || e.label != GraphLabels.SupportedBy)
                  fail("edge file " + e.path + " must be a SUPPORTED_BY file under neptune/edges/")
              case other => fail("file " + e.path + " has kind " + other)
            }
            e
          case _ => fail("a file entry is not an object")
        }
      case _ => fail("files is missing")
    }
    if (files.map(_.path).distinct.size != files.size) fail("a path is listed twice")
    if (!files.exists(_.kind == "vertex")) fail("no TextChunk vertex file")
    val per = root.value.get("chunksPerDocumentType") match {
      case Some(o: ujson.Obj) =>
        o.value.toList.map {
          case (k, ujson.Num(d)) => k -> d.toLong
          case (k, _)            => fail("chunksPerDocumentType." + k + " is not a number")
        }.toMap
      case _ => Map.empty[String, Long]
    }
    EmbeddingLoadManifest(
      str(root, "runId"),
      str(root, "embeddingModel"),
      set,
      whole(root, "maxSupportEdges").toInt,
      ChunkSetSummary(
        whole(root, "chunks").toInt,
        whole(root, "supportEdges").toInt,
        whole(root, "supportEdgesCut"),
        whole(root, "chunksWithCutEdges").toInt
      ),
      per,
      files
    )
  }
}

/** The result of [[TextChunks.write]]: where the manifest is and what it holds. */
final case class WrittenChunkSet(manifestUri: String, manifest: EmbeddingLoadManifest)

/** The TextChunk vertex CSV and the SUPPORTED_BY edge CSV of an embedding run (phase-08 V9), in the
  * Gremlin format with the Phase 7 L6 rules ([[org.scholarchain.storage.fake.GremlinCsv]]):
  *   - every vertex property is declared `(single)`, so a reload replaces it and never grows a set;
  *   - an edge has no array property and no cardinality;
  *   - vertex ID = the vector key; edge ID = `sc-supported-by:v1:<sha256(from NUL to)>`, so the
  *     same chunk and target always give the same edge, and a reload changes nothing.
  *
  * Rows are sorted, so the bytes do not depend on batch order or concurrency. The edges of one
  * chunk are its distinct support IDs in the renderer's order, cut to `maxSupportEdges`.
  */
object TextChunks {
  val VertexHeader: String =
    "~id,~label,textS3Uri:String(single),textHash:String(single),embeddingModel:String(single)," +
      "templateVersion:String(single),documentType:String(single),runId:String(single)"
  val EdgeHeader: String = "~id,~from,~to,~label,runId:String"
  val VertexPath: String = "neptune/vertices/TextChunk.csv"
  val EdgePath: String = "neptune/edges/SUPPORTED_BY.csv"

  def edgeId(from: String, to: String): String =
    "sc-supported-by:v1:" +
      Hashing.sha256Hex((from + "\u0000" + to).getBytes(StandardCharsets.UTF_8))

  private def q(s: String): String =
    if (s.exists(c => c == ',' || c == '"' || c == '\n' || c == '\r'))
      "\"" + s.replace("\"", "\"\"") + "\""
    else s

  /** The supported vertex IDs of one chunk after dedup and cap, and how many were cut. */
  def capped(supportIds: List[String], maxSupportEdges: Int): (List[String], Int) = {
    val distinct = supportIds.filter(_.nonEmpty).distinct
    (distinct.take(maxSupportEdges), math.max(0, distinct.size - maxSupportEdges))
  }

  final case class Built(
      vertexCsv: Array[Byte],
      edgeCsv: Array[Byte],
      summary: ChunkSetSummary
  )

  def build(rows: Seq[ChunkRow], runId: String, maxSupportEdges: Int): Built = {
    require(maxSupportEdges >= 0, "maxSupportEdges must not be negative")
    val sorted = rows.sortBy(_.key)
    val vs = new java.lang.StringBuilder(VertexHeader).append('\n')
    val es = new java.lang.StringBuilder(EdgeHeader).append('\n')
    var edges = 0
    var cut = 0L
    var chunksCut = 0
    sorted.foreach { r =>
      vs.append(
        List(
          r.key,
          GraphLabels.TextChunk,
          r.textS3Uri,
          r.textHash,
          r.embeddingModel,
          r.templateVersion,
          r.documentType,
          runId
        ).map(q).mkString(",")
      ).append('\n')
      val (kept, dropped) = capped(r.supportIds, maxSupportEdges)
      if (dropped > 0) { cut += dropped; chunksCut += 1 }
      kept.sorted.foreach { to =>
        es.append(
          List(edgeId(r.key, to), r.key, to, GraphLabels.SupportedBy, runId).map(q).mkString(",")
        ).append('\n')
        edges += 1
      }
    }
    Built(
      vs.toString.getBytes(StandardCharsets.UTF_8),
      es.toString.getBytes(StandardCharsets.UTF_8),
      ChunkSetSummary(sorted.size, edges, cut, chunksCut)
    )
  }

  /** The set ID: a hash of both files, the model version and the run. */
  def setId(built: Built, runId: String, model: String): String =
    Hashing
      .sha256Hex(
        built.vertexCsv ++ Array[Byte](0) ++ built.edgeCsv ++ Array[Byte](0) ++
          (model + "\u0000" + runId).getBytes(StandardCharsets.UTF_8)
      )
      .take(16)

  /** Writes the two CSV files and the manifest, create-only, under
    * `<graph prefix>/run=<runId>/embedding/set=<id>/` in the graph bucket. The same rows give the
    * same set, and every file is then `Skipped`, so a second identical run writes nothing. `Left`
    * when a key holds different content (nothing is overwritten).
    */
  def write(
      objects: ObjectStore,
      graphBucket: String,
      graphSegment: String,
      runId: String,
      model: String,
      rows: Seq[ChunkRow],
      maxSupportEdges: Int
  ): Either[String, Option[WrittenChunkSet]] =
    if (rows.isEmpty) Right(None)
    else {
      val built = build(rows, runId, maxSupportEdges)
      val set = setId(built, runId, model)
      val dir = "embedding/set=" + set + "/"
      def put(relative: String, bytes: Array[Byte]): Either[String, (Long, String)] =
        objects.putIfAbsent(
          graphBucket,
          ObjectKeys.runKey(graphSegment, runId, dir + relative),
          bytes,
          "embedding-run"
        ) match {
          case w: ObjectPutResult.Written  => Right((w.sizeBytes, w.sha256))
          case s: ObjectPutResult.Skipped  => Right((s.sizeBytes, s.sha256))
          case _: ObjectPutResult.Conflict =>
            Left(
              "the object " + dir + relative + " already holds different content; nothing was overwritten"
            )
        }
      val files = ListBuffer.empty[ManifestEntry]
      val problem =
        put(VertexPath, built.vertexCsv).map { case (size, sha) =>
          files += ManifestEntry(
            VertexPath,
            "CSV",
            "vertex",
            GraphLabels.TextChunk,
            built.summary.chunks.toLong,
            size,
            sha
          )
        } match {
          case Left(p)  => Some(p)
          case Right(_) =>
            if (built.summary.edges == 0) None
            else
              put(EdgePath, built.edgeCsv).fold(
                p => Some(p),
                { case (size, sha) =>
                  files += ManifestEntry(
                    EdgePath,
                    "CSV",
                    "edge",
                    GraphLabels.SupportedBy,
                    built.summary.edges.toLong,
                    size,
                    sha
                  )
                  None
                }
              )
        }
      problem match {
        case Some(p) => Left(p)
        case None    =>
          val manifest = EmbeddingLoadManifest(
            runId,
            model,
            set,
            maxSupportEdges,
            built.summary,
            rows.groupBy(_.documentType).map { case (k, v) => k -> v.size.toLong },
            files.toList
          )
          val key = ObjectKeys.runKey(graphSegment, runId, dir + EmbeddingLoadManifest.FileName)
          objects.putIfAbsent(
            graphBucket,
            key,
            EmbeddingLoadManifest.toJson(manifest).getBytes(StandardCharsets.UTF_8),
            "embedding-run"
          ) match {
            case _: ObjectPutResult.Conflict =>
              Left(
                "the embedding load manifest already holds different content; nothing was overwritten"
              )
            case _ => Right(Some(WrittenChunkSet("s3://" + graphBucket + "/" + key, manifest)))
          }
      }
    }
}
