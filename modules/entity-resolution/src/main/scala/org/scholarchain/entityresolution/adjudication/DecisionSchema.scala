package org.scholarchain.entityresolution.adjudication

import scala.util.control.NonFatal

/** The adjudication output: a pairwise decision, the input fields it rests on, a confidence and
  * reason codes. There is no identifier field, so no identifier can enter through the model.
  */
final case class AdjOutput(
    decision: String,
    citedFields: List[String],
    confidence: Double,
    reasonCodes: List[String]
)

/** The strict output schema and the validation of every model response (E9).
  *
  * The schema file `adjudication/decision-schema-v1.json` is what the API receives
  * (`output_config.format`). It uses only the keywords that structured outputs support (type,
  * properties, required, additionalProperties, enum, items, minItems 1). The remaining constraints
  * (confidence within [0, 1], cited fields present in the input, no ID-like value) are enforced
  * here, on every response, before any use.
  */
object DecisionSchema {

  val ResourcePath: String = "adjudication/decision-schema-v1.json"

  val Decisions: List[String] = List("accept", "reject", "abstain")

  val ReasonCodes: List[String] = List(
    "NAME_COMPATIBLE",
    "NAME_CONFLICT",
    "COAUTHOR_OVERLAP",
    "NO_COAUTHOR_OVERLAP",
    "VENUE_MATCH",
    "VENUE_MISMATCH",
    "YEAR_CONSISTENT",
    "YEAR_INCONSISTENT",
    "AFFILIATION_MATCH",
    "AFFILIATION_MISMATCH",
    "TITLE_MATCH",
    "TITLE_MISMATCH",
    "AUTHOR_LIST_MATCH",
    "AUTHOR_LIST_MISMATCH",
    "COMMON_NAME_RISK",
    "INSUFFICIENT_EVIDENCE"
  )

  private val Required = Set("decision", "citedFields", "confidence", "reasonCodes")
  private val MaxCited = 16
  private val MaxReasons = 8

  /** The schema file as text. */
  def schemaText(): String = resource(ResourcePath)

  def schema(): ujson.Value = ujson.read(schemaText())

  private[adjudication] def resource(path: String): String = {
    val in = getClass.getClassLoader.getResourceAsStream(path)
    if (in == null) throw new IllegalStateException("resource not found: " + path)
    try new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)
    finally in.close()
  }

  /** Text that looks like an identifier: a ScholarChain hashed ID, a namespace prefix, a DOI, an
    * ORCID, an OpenAlex ID or a dblp key. Such a value in a response is invalid, wherever it is.
    */
  private val IdLike =
    ("(?i)(sc-[a-z]+:v[0-9]+:[0-9a-f]{8,})|(\\b(doi|orcid|dblp|openalex|arxiv|s2|repo|dblpname):)|" +
      "(\\b10\\.[0-9]{4,9}/\\S+)|(\\b[0-9]{4}-[0-9]{4}-[0-9]{4}-[0-9]{3}[0-9X]\\b)|" +
      "(\\b[WAICST][0-9]{6,}\\b)|(homepages/[0-9a-z]+/)").r

  def idLike(s: String): Boolean = IdLike.findFirstIn(s).isDefined

  private def strings(v: ujson.Value): List[String] = v match {
    case ujson.Str(s) => List(s)
    case ujson.Arr(a) => a.toList.flatMap(strings)
    case ujson.Obj(o) => o.toList.flatMap { case (k, x) => k :: strings(x) }
    case _            => Nil
  }

  /** Validates a response text against the schema and the input. Left carries the reason, a short
    * code followed by detail. The model's text is data: it is parsed, never executed.
    */
  def validate(text: String, inputFields: Set[String]): Either[String, AdjOutput] =
    try {
      val v =
        try ujson.read(text.trim)
        catch { case NonFatal(e) => return Left("not_json: " + e.getClass.getSimpleName) }
      val o = v match {
        case ujson.Obj(m) => m
        case _            => return Left("schema: top-level value is not an object")
      }
      if (strings(v).exists(idLike)) return Left("id_like_value")
      val extra = o.keySet.diff(Required)
      if (extra.nonEmpty) return Left("schema: unexpected field " + extra.toList.sorted.head)
      val missing = Required.diff(o.keySet)
      if (missing.nonEmpty) return Left("schema: missing field " + missing.toList.sorted.head)
      val decision = o("decision") match {
        case ujson.Str(s) if Decisions.contains(s) => s
        case _ => return Left("schema: decision is not accept, reject or abstain")
      }
      val cited = o("citedFields") match {
        case ujson.Arr(a)
            if a.nonEmpty && a.size <= MaxCited && a.forall(_.isInstanceOf[ujson.Str]) =>
          a.toList.map(_.str)
        case _ => return Left("schema: citedFields must be a non-empty list of strings")
      }
      val confidence = o("confidence") match {
        case ujson.Num(d) if !d.isNaN && !d.isInfinity && d >= 0.0 && d <= 1.0 => d
        case _ => return Left("schema: confidence must be a number within [0, 1]")
      }
      val codes = o("reasonCodes") match {
        case ujson.Arr(a) if a.size <= MaxReasons && a.forall(_.isInstanceOf[ujson.Str]) =>
          a.toList.map(_.str)
        case _ => return Left("schema: reasonCodes must be a list of strings")
      }
      val badCode = codes.find(c => !ReasonCodes.contains(c))
      if (badCode.isDefined)
        return Left("schema: reason code not in the enum: " + badCode.get.take(40))
      val badField = cited.find(f => !inputFields.contains(f))
      if (badField.isDefined)
        return Left("cited_field_not_in_input: " + badField.get.take(60))
      Right(AdjOutput(decision, cited, confidence, codes))
    } catch {
      case NonFatal(e) => Left("schema: " + e.getClass.getSimpleName)
    }
}
