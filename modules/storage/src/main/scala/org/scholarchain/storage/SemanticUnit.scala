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

  def parse(line: String): SemanticUnit = {
    val fields = (
      try ujson.read(line)
      catch {
        case NonFatal(e) => throw new MalformedItem("semantic unit is not JSON: " + e.getMessage)
      }
    ) match {
      case o: ujson.Obj => o.value
      case _            => throw new MalformedItem("semantic unit is not a JSON object")
    }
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
