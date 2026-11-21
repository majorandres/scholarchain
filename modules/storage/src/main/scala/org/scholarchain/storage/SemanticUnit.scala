package org.scholarchain.storage

import org.scholarchain.core.VectorIndexesConfig

import scala.util.control.NonFatal

/** One line of Spark's `export/semantic-units/<documentType>.jsonl` (phase-07 L9), reduced to what
  * the vector store needs: the key parts and the filterable metadata. It holds no text. The text is
  * rendered in Phase 8 by rag-engineer's templates from `fields`, stored in the rag bucket, and its
  * hash goes to `textHash`.
  *
  * Mapping of the unit's top-level fields to filterable metadata (L9): `windowStartYear`,
  * `windowEndYear`, `year`, `pathLength` are whole numbers. `researcherId`, `communityId`,
  * `topicId`, `institutionId`, `workId`, `venueId`, `startResearcherId`, `endResearcherId` and
  * `runId` are strings, copied when present. `documentType` is the unit's own. `embeddingModel` is
  * added when the vector is embedded (Phase 8).
  *
  * `source` (paper-abstract) is a JSON array of dataset names in the unit, because a merged work
  * can come from several datasets. A filterable value must be one scalar, and the service's rules
  * for list values are UNVERIFIED here, so the array is stored as ONE string: the distinct names in
  * sorted order, joined with `,` (`dblp`, or `crossref,dblp,openalex`). A filter on one dataset
  * therefore needs `In` over the combinations that hold it, or is done after the query on the
  * returned metadata. The full list stays in the unit's `fields.sourceDatasets` and is rendered
  * into the stored text.
  */
final case class SemanticUnit(
    documentType: String,
    entityId: String,
    window: String,
    filterable: Map[String, MetaValue]
) {
  def vectorKey: String = VectorMetadata.vectorKey(documentType, entityId, window)
}

object SemanticUnit {

  /** The five document types, one per index. */
  val DocumentTypes: List[String] = List(
    "researcher-profile",
    "collaboration-community",
    "paper-abstract",
    "collaboration-path",
    "topic-institution-summary"
  )

  private val TextFields =
    List(
      "researcherId",
      "communityId",
      "topicId",
      "institutionId",
      "workId",
      "venueId",
      "startResearcherId",
      "endResearcherId",
      "runId"
    )
  private val WholeFields = List("windowStartYear", "windowEndYear", "year", "pathLength")

  private type Fields = upickle.core.LinkedHashMap[String, ujson.Value]

  private def objectOf(line: String): Fields =
    (
      try ujson.read(line)
      catch {
        case NonFatal(e) => throw new MalformedItem("semantic unit is not JSON: " + e.getMessage)
      }
    ) match {
      case o: ujson.Obj => o.value
      case _            => throw new MalformedItem("semantic unit is not a JSON object")
    }

  def parse(line: String): SemanticUnit = unitOf(objectOf(line))

  /** The unit with the parts the renderer needs (phase-08 D7): `fields`, and the top-level `runId`,
    * `graphVersion` and `metricVersion`. `fields` is an empty object when the line has none. The
    * unit itself is exactly what [[parse]] gives.
    */
  def parseRecord(line: String, source: UnitSource = UnitSource("", 0L)): SemanticUnitRecord = {
    val top = objectOf(line)
    val u = unitOf(top)
    def optText(n: String): Option[String] = top.get(n) match {
      case Some(ujson.Str(s)) if s.nonEmpty => Some(s)
      case _                                => None
    }
    val fields = top.get("fields") match {
      case Some(o: ujson.Obj)      => o
      case None | Some(ujson.Null) => ujson.Obj()
      case Some(_)                 =>
        throw new MalformedItem("semantic unit field fields is not an object")
    }
    SemanticUnitRecord(
      u,
      optText("runId"),
      optText("graphVersion"),
      optText("metricVersion"),
      fields,
      source
    )
  }

  private def unitOf(fields: Fields): SemanticUnit = {
    def required(n: String): String = fields.get(n) match {
      case Some(ujson.Str(s)) if s.nonEmpty => s
      case _ => throw new MalformedItem("semantic unit has no string field " + n)
    }
    val docType = required("documentType")
    if (!DocumentTypes.contains(docType))
      throw new MalformedItem("unknown documentType " + docType)
    val md = scala.collection.mutable.LinkedHashMap.empty[String, MetaValue]
    md(VectorMetadata.DocumentType) = MetaValue.Text(docType)
    TextFields.foreach { n =>
      fields.get(n) match {
        case Some(ujson.Str(s)) if s.nonEmpty              => md(n) = MetaValue.Text(s)
        case Some(ujson.Null) | Some(ujson.Str("")) | None => ()
        case Some(other)                                   =>
          throw new MalformedItem("semantic unit field " + n + " is not a string: " + other)
      }
    }
    WholeFields.foreach { n =>
      fields.get(n) match {
        case Some(ujson.Num(d)) if d.isWhole => md(n) = MetaValue.Whole(d.toLong)
        case Some(ujson.Null) | None         => ()
        case Some(other)                     =>
          throw new MalformedItem("semantic unit field " + n + " is not a whole number: " + other)
      }
    }
    fields.get("source") match {
      case Some(ujson.Arr(a)) =>
        val names = a.toList
          .map {
            case ujson.Str(s) if s.nonEmpty => s
            case other => throw new MalformedItem("semantic unit source has a non-string: " + other)
          }
          .distinct
          .sorted
        if (names.nonEmpty) md("source") = MetaValue.Text(names.mkString(","))
      case Some(ujson.Str(s)) if s.nonEmpty => md("source") = MetaValue.Text(s)
      case Some(ujson.Null) | None          => ()
      case Some(other)                      =>
        throw new MalformedItem("semantic unit field source is not a list: " + other)
    }
    SemanticUnit(docType, required("entityId"), required("window"), md.toMap)
  }
}

/** Where a unit came from: the file's base name and the 1-based line number. For reject lines. */
final case class UnitSource(file: String, line: Long)

/** A parsed unit with what the renderer needs (phase-08 D7). `fields` is the unit's `fields`
  * object, the only input of a template (V5). `runId`, `graphVersion` and `metricVersion` are the
  * unit's top-level values, when present.
  */
final case class SemanticUnitRecord(
    unit: SemanticUnit,
    runId: Option[String],
    graphVersion: Option[String],
    metricVersion: Option[String],
    fields: ujson.Obj,
    source: UnitSource
)

/** A line of a units file that could not be parsed. `reason` is a short message that holds no text
  * of the line beyond what the JSON parser quotes in its error (at most 200 characters).
  */
final case class BadUnitLine(file: String, line: Long, reason: String)

/** Streams the units of `semantic-units/<documentType>.jsonl` (a directory or prefix) or of one
  * JSONL file (phase-08 D7). A file is read line by line and never held whole. A malformed line is
  * handed to the consumer as a [[BadUnitLine]] with its line number, never dropped.
  */
object SemanticUnitReader {

  /** The `.jsonl` files at `uri` in name order. A directory lists its files, a file is itself. */
  def files(src: org.scholarchain.storage.fake.UriFileSource, uri: String): List[String] = {
    val found = src.list(uri).filter(_.endsWith(".jsonl"))
    if (found.isEmpty) throw new MalformedItem("no .jsonl semantic unit files at " + uri)
    found.sorted
  }

  private def baseName(uri: String): String = uri.substring(uri.lastIndexOf('/') + 1)

  private def clean(s: String): String =
    s.filter(c => c >= ' ' && c != '\u007f').take(200)

  def stream(src: org.scholarchain.storage.fake.UriFileSource, uri: String)(
      consume: Either[BadUnitLine, SemanticUnitRecord] => Unit
  ): Unit =
    files(src, uri).foreach { f =>
      val name = baseName(f)
      val br = new java.io.BufferedReader(
        new java.io.InputStreamReader(src.open(f), java.nio.charset.StandardCharsets.UTF_8),
        1 << 16
      )
      try {
        var lineNo = 0L
        var line = br.readLine()
        while (line != null) {
          lineNo += 1
          if (line.trim.nonEmpty)
            consume(
              try Right(SemanticUnit.parseRecord(line, UnitSource(name, lineNo)))
              catch {
                case e: MalformedItem => Left(BadUnitLine(name, lineNo, clean(e.getMessage)))
                case NonFatal(e)      =>
                  Left(BadUnitLine(name, lineNo, "unexpected " + e.getClass.getSimpleName))
              }
            )
          line = br.readLine()
        }
      } finally br.close()
    }
}

/** Which configured index holds which document type. Index names come from configuration. */
object VectorIndexNames {
  def forDocumentType(docType: String, ix: VectorIndexesConfig): String = docType match {
    case "researcher-profile"        => ix.researcherProfile
    case "collaboration-community"   => ix.community
    case "paper-abstract"            => ix.paperAbstract
    case "collaboration-path"        => ix.path
    case "topic-institution-summary" => ix.topicInstitution
    case other                       => throw new MalformedItem("unknown documentType " + other)
  }

  def all(ix: VectorIndexesConfig): Set[String] =
    Set(ix.researcherProfile, ix.community, ix.paperAbstract, ix.path, ix.topicInstitution)
}
