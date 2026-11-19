package org.scholarchain.hadoop

import org.scholarchain.core.{
  AffiliationLink,
  AuthorMention,
  ByteOrder,
  CanonicalResearcher,
  Hashing,
  Ids,
  Institution,
  Provenance,
  SchemaVersions,
  SourceRecordDetails,
  SourceType,
  StableIds,
  Topic,
  Validator,
  Venue,
  WorkLink,
  WorkRecord,
  WorkTopicLink
}
import scala.collection.immutable.ListMap
import scala.collection.mutable.ListBuffer
import scala.util.control.NonFatal

/** The typed enrichment records one source record yields, besides its work or researcher. */
final case class Enrichment(
    topics: List[Topic],
    institutions: List[Institution],
    workTopicLinks: List[WorkTopicLink],
    affiliationLinks: List[AffiliationLink]
)

object Enrichment {
  val Empty: Enrichment = Enrichment(Nil, Nil, Nil, Nil)
}

/** Shared helpers of the three source normalizers (J02). */
private[hadoop] object NormalizeSupport {

  def parseObject(line: String): Either[MappingFailure, ujson.Obj] =
    try
      ujson.read(line) match {
        case o: ujson.Obj => Right(o)
        case _            => Left(MappingFailure("malformed_json", "the line is not a JSON object"))
      }
    catch {
      case NonFatal(e) =>
        Left(MappingFailure("malformed_json", String.valueOf(e.getMessage).take(200)))
    }

  def value(v: ujson.Value, name: String): Option[ujson.Value] = v match {
    case o: ujson.Obj => o.value.get(name).filter(_ != ujson.Null)
    case _            => None
  }

  def str(v: Option[ujson.Value]): Option[String] =
    v.collect { case ujson.Str(s) if s.trim.nonEmpty => s.trim }

  def string(v: ujson.Value, name: String): Option[String] = str(value(v, name))

  def array(v: Option[ujson.Value]): List[ujson.Value] = v match {
    case Some(a: ujson.Arr) => a.value.toList
    case _                  => Nil
  }

  def int(v: Option[ujson.Value]): Option[Int] = v.collect {
    case ujson.Num(d) if d.isWhole && d.abs < Int.MaxValue => d.toInt
  }

  def validated[T](t: T, what: String)(implicit v: Validator[T]): Either[MappingFailure, T] =
    v.validate(t) match {
      case Nil  => Right(t)
      case errs => Left(MappingFailure("schema_failure", what + ": " + errs.mkString("; ")))
    }

  def prov(source: SourceType, snapshot: String, id: String, runId: String): Provenance =
    Provenance(source, snapshot, id, runId, PolicyVersions.J02, SchemaVersions.Records)

  /** A name from parts that may be missing. */
  def fullName(givenName: Option[String], family: Option[String]): Option[String] = {
    val s = List(givenName, family).flatten.mkString(" ").trim
    if (s.isEmpty) None else Some(s.replaceAll("\\s+", " "))
  }

  def sorted(fields: List[(String, List[String])]): Map[String, List[String]] =
    ListMap.from(
      fields
        .filter(_._2.nonEmpty)
        .groupBy(_._1)
        .map { case (k, vs) => k -> vs.flatMap(_._2) }
        .toList
        .sortBy(_._1)(ByteOrder.ordering)
    )

  /** Normalizes an identifier through core. A failure becomes a note and None. */
  def externalId(
      namespace: String,
      raw: String,
      notes: ListBuffer[MappingNote],
      what: String
  ): Option[String] =
    try Some(StableIds.researcherIdFromExternal(namespace, raw))
    catch {
      case NonFatal(e) =>
        notes += MappingNote("invalid_identifier", what + " " + raw + ": " + e.getMessage)
        None
    }

  /** An institution from its source ID (`openalex:I...`) when it has a valid one, else from its
    * name (`sc-institution`). None when it has neither.
    */
  def institution(
      rawId: Option[String],
      name: Option[String],
      country: Option[String],
      p: Provenance
  ): Option[Institution] = {
    val fromId = rawId
      .map(r => "openalex:" + StableIds.normalizeOpenAlex(r))
      .filter(Ids.isInstitutionId)
    val id = fromId.orElse(name.map(StableIds.institutionId))
    for (i <- id; n <- name.orElse(fromId))
      yield Institution(SchemaVersions.Records, i, n, country, p)
  }

  /** An OpenAlex topic or concept: its `openalex:T...` or `openalex:C...` ID, or an ID from its
    * label when the ID is missing or not valid. Needs a label.
    */
  def topic(rawId: Option[String], label: Option[String], p: Provenance): Option[Topic] = {
    val fromId = rawId
      .map(r => "openalex:" + StableIds.normalizeOpenAlex(r))
      .filter(Ids.isTopicId)
    val id = fromId.orElse(label.map(StableIds.topicId))
    for (i <- id; l <- label) yield Topic(SchemaVersions.Records, i, l, p)
  }

  /** Checks every typed record; the first violation fails the record. */
  def validateEnrichment(e: Enrichment, what: String): Either[MappingFailure, Enrichment] = {
    val all = e.topics.map(validated(_, "topic of " + what)) ++
      e.institutions.map(validated(_, "institution of " + what)) ++
      e.workTopicLinks.map(validated(_, "topic link of " + what)) ++
      e.affiliationLinks.map(validated(_, "affiliation link of " + what))
    all.collectFirst { case Left(f) => f } match {
      case Some(f) => Left(f)
      case None    => Right(e)
    }
  }

  /** The bundle of one record. Its version is `|` and the hash of the records without the run ID
    * (see [[ContentVersion]]); the sources here give no mdate.
    */
  def bundle(
      kind: String,
      id: String,
      runId: String,
      work: Option[WorkRecord],
      mentions: List[AuthorMention],
      researcher: Option[CanonicalResearcher],
      venue: Option[Venue],
      details: SourceRecordDetails,
      enrichment: Enrichment = Enrichment.Empty,
      workLinks: List[WorkLink] = Nil
  ): ExtractBundle = {
    val parts = work.map(Json.write(_)).toList ++ mentions.map(Json.write(_)) ++
      researcher.map(Json.write(_)).toList ++ venue.map(Json.write(_)).toList ++
      enrichment.topics.map(Json.write(_)) ++ enrichment.institutions.map(Json.write(_)) ++
      enrichment.workTopicLinks.map(Json.write(_)) ++
      enrichment.affiliationLinks.map(Json.write(_)) ++ workLinks.map(Json.write(_)) ++
      List(Json.write(details))
    ExtractBundle(
      SchemaVersions.Records,
      kind,
      id,
      Hashing.contentHash(parts.map(_.replace(runId, "")).mkString),
      work,
      mentions,
      researcher,
      venue,
      Some(details),
      enrichment.topics,
      enrichment.institutions,
      enrichment.workTopicLinks,
      enrichment.affiliationLinks,
      workLinks
    )
  }

  def mentionsOf(
      source: SourceType,
      snapshot: String,
      recordId: String,
      workId: String,
      runId: String,
      names: List[(Int, String, List[String], Option[String])]
  ): Either[MappingFailure, List[AuthorMention]] = {
    val p = prov(source, snapshot, recordId, runId)
    val built = names.map { case (position, rawName, ids, affiliation) =>
      AuthorMention(
        SchemaVersions.Records,
        StableIds.mentionId(source, snapshot, recordId, position),
        workId,
        position,
        rawName,
        Hashing.normalizeKey(rawName),
        ByteOrder.sortedDistinct(ids),
        affiliation,
        p
      )
    }
    val checked = built.map(m => validated(m, "mention " + m.position + " of " + recordId))
    checked.collectFirst { case Left(f) => f } match {
      case Some(f) => Left(f)
      case None    => Right(checked.collect { case Right(m) => m })
    }
  }

  /** The institutions of an author, as an affiliation link of the mention for each. */
  def linksOfMention(
      source: SourceType,
      snapshot: String,
      recordId: String,
      workId: String,
      position: Int,
      insts: List[Institution],
      p: Provenance
  ): List[AffiliationLink] =
    insts.map(i =>
      AffiliationLink(
        SchemaVersions.Records,
        StableIds.mentionId(source, snapshot, recordId, position),
        Some(workId),
        i.institutionId,
        p
      )
    )

  /** Institutions with one record for each ID (the first wins), in first-seen order. */
  def distinctInstitutions(xs: List[Institution]): List[Institution] =
    xs.foldLeft(List.empty[Institution])((acc, i) =>
      if (acc.exists(_.institutionId == i.institutionId)) acc else acc :+ i
    )
}

/** Common shape of a normalizer. */
trait SourceNormalizer {
  def source: SourceType
  def normalize(line: String, snapshot: String, runId: String): Either[MappingFailure, MappedRecord]
}

/** OpenAlex works to WorkRecord, AuthorMention, Venue and the typed records.
  *
  * The OpenAlex work ID becomes the work ID (`openalex:W...`) and the DOI an external ID, so the
  * exact-identifier jobs (J03, J04) can join it to the DBLP and Crossref works. Author IDs
  * (`openalex:A...`) and ORCIDs become external IDs of the mention. Each institution of an
  * authorship becomes an Institution (`openalex:I...`, with its country) and an AffiliationLink
  * from the mention; the institution names also form the mention's affiliation. Each topic and
  * concept becomes a Topic and a WorkTopicLink with its score. The ROR IDs and the counts go to the
  * source-record details. Abstracts are never read or carried.
  */
object OpenAlexNormalizer extends SourceNormalizer {
  import NormalizeSupport.*

  val source: SourceType = SourceType.OpenAlex

  def normalize(
      line: String,
      snapshot: String,
      runId: String
  ): Either[MappingFailure, MappedRecord] =
    for {
      o <- parseObject(line)
      rawId <- string(o, "id").toRight(MappingFailure("missing_key", "work has no id"))
      workId <-
        try Right(StableIds.workIdFromSource("openalex", rawId))
        catch { case NonFatal(e) => Left(MappingFailure("invalid_key", e.getMessage)) }
      recordId = StableIds.normalizeOpenAlex(rawId)
      title <- string(o, "title").toRight(MappingFailure("missing_title", "work has no title"))
      result <- build(o, snapshot, runId, workId, recordId, title)
    } yield result

  private def build(
      o: ujson.Obj,
      snapshot: String,
      runId: String,
      workId: String,
      recordId: String,
      title: String
  ): Either[MappingFailure, MappedRecord] = {
    val notes = ListBuffer.empty[MappingNote]
    val p = prov(source, snapshot, recordId, runId)
    val doi = string(o, "doi").flatMap { raw =>
      try {
        val d = "doi:" + StableIds.normalizeDoi(raw)
        if (Ids.isDoi(d)) Some(d)
        else {
          notes += MappingNote("invalid_identifier", "not a DOI: " + raw)
          None
        }
      } catch {
        case NonFatal(e) =>
          notes += MappingNote("invalid_identifier", "DOI " + raw + ": " + e.getMessage)
          None
      }
    }
    val primary = value(o, "primary_source")
    val venueName = primary.flatMap(string(_, "display_name"))
    val venueId = primary
      .flatMap(string(_, "id"))
      .map(StableIds.normalizeOpenAlex)
      .map("openalex:" + _)
      .filter(Ids.isVenueId)
      .orElse(venueName.map(StableIds.venueId))
    val venue =
      for (n <- venueName; id <- venueId)
        yield Venue(SchemaVersions.Records, id, n, "journal-or-conference", p)
    val work = WorkRecord(
      SchemaVersions.Records,
      workId,
      title,
      int(value(o, "publication_year")),
      venue.map(_.venueId),
      string(o, "type").getOrElse("work"),
      ByteOrder.sortedDistinct(workId :: doi.toList),
      p
    )
    val details = ListBuffer.empty[(String, List[String])]
    val institutions = ListBuffer.empty[Institution]
    val affiliationLinks = ListBuffer.empty[AffiliationLink]
    val authorships = array(value(o, "authorships"))
    val people = authorships.zipWithIndex.flatMap { case (a, position) =>
      val author = value(a, "author").getOrElse(ujson.Obj())
      val instRecords = array(value(a, "institutions")).flatMap { inst =>
        val rec = institution(
          string(inst, "id"),
          string(inst, "display_name"),
          string(inst, "country_code"),
          p
        )
        if (rec.isEmpty)
          notes += MappingNote(
            "invalid_value",
            s"authorship $position: institution without ID or name"
          )
        for (r <- rec; ror <- string(inst, "ror"))
          details += ("institution_ror" -> List(r.institutionId + "=" + ror))
        rec.toList
      }
      string(author, "display_name") match {
        case None =>
          notes += MappingNote("invalid_value", s"authorship $position has no display_name")
          None
        case Some(name) =>
          val ids = List(
            string(author, "id").flatMap(externalId("openalex", _, notes, "author id")),
            string(author, "orcid").flatMap(externalId("orcid", _, notes, "author ORCID"))
          ).flatten
          val distinct = distinctInstitutions(instRecords)
          institutions ++= distinct
          affiliationLinks ++= linksOfMention(
            source,
            snapshot,
            recordId,
            workId,
            position,
            distinct,
            p
          )
          val names = distinct.map(_.name).distinct
          Some((position, name, ids, if (names.isEmpty) None else Some(names.mkString("; "))))
      }
    }
    // topics and concepts, with their scores
    val topicRecords = ListBuffer.empty[Topic]
    val topicLinks = ListBuffer.empty[WorkTopicLink]
    (array(value(o, "topics")) ++ array(value(o, "concepts"))).foreach { t =>
      topic(string(t, "id"), string(t, "display_name"), p) match {
        case None =>
          notes += MappingNote("invalid_value", "topic without a label")
        case Some(rec) =>
          if (!topicRecords.exists(_.topicId == rec.topicId)) {
            topicRecords += rec
            val score = value(t, "score").collect {
              case ujson.Num(d) if !d.isNaN && !d.isInfinity && d >= 0 => d
            }
            topicLinks += WorkTopicLink(SchemaVersions.Records, workId, rec.topicId, score, p)
          }
      }
    }
    List("cited_by_count", "referenced_works_count").foreach { k =>
      value(o, k).foreach {
        case ujson.Num(d) => details += (k -> List(d.toLong.toString))
        case _            => ()
      }
    }
    primary.flatMap(string(_, "id")).foreach(i => details += ("primary_source:id" -> List(i)))
    primary
      .flatMap(string(_, "issn_l"))
      .foreach(i => details += ("primary_source:issn_l" -> List(i)))
    for {
      w <- validated(work, "work " + recordId)
      v <- venue match {
        case Some(vv) => validated(vv, "venue of " + recordId).map(Some(_))
        case None     => Right(None)
      }
      ms <- mentionsOf(source, snapshot, recordId, workId, runId, people)
      e <- validateEnrichment(
        Enrichment(
          topicRecords.toList,
          distinctInstitutions(institutions.toList),
          topicLinks.toList,
          affiliationLinks.toList
        ),
        recordId
      )
      links <- arxivLinks(o, workId, p)
    } yield {
      val d = SourceRecordDetails(
        SchemaVersions.Records,
        recordId,
        w.workType,
        None,
        None,
        sorted(details.toList),
        p
      )
      MappedRecord(
        bundle("publication", recordId, runId, Some(w), ms, None, v, d, e, links),
        notes.toList,
        0
      )
    }
  }

  /** The arXiv ID of the OpenAlex `ids` object, when the record has one (E5), as a WorkLink of type
    * `arxiv` that carries the value as printed; J03 normalizes it through core. The fetched
    * tier-main records do not select `ids`, so there it is absent and no link is made. The
    * 10.48550/arXiv.* DOI form needs no link: J03 reads it from the work's DOI.
    */
  private def arxivLinks(
      o: ujson.Obj,
      workId: String,
      p: Provenance
  ): Either[MappingFailure, List[WorkLink]] =
    value(o, "ids").flatMap(string(_, "arxiv")).toList match {
      case Nil => Right(Nil)
      case vs  =>
        val links = vs.map(v => WorkLink(SchemaVersions.Records, workId, "arxiv", v, p))
        val checked = links.map(validated(_, "arXiv link of " + workId))
        checked.collectFirst { case Left(f) => f } match {
          case Some(f) => Left(f)
          case None    => Right(links)
        }
    }
}

/** Crossref works to WorkRecord, AuthorMention, Venue and affiliations. The DOI is the work ID
  * (`doi:...`). Each affiliation of an author becomes an Institution (named from the affiliation
  * text) and an AffiliationLink from the mention.
  */
object CrossrefNormalizer extends SourceNormalizer {
  import NormalizeSupport.*

  val source: SourceType = SourceType.Crossref

  def normalize(
      line: String,
      snapshot: String,
      runId: String
  ): Either[MappingFailure, MappedRecord] =
    for {
      o <- parseObject(line)
      rawDoi <- string(o, "DOI").toRight(MappingFailure("missing_key", "work has no DOI"))
      workId <-
        try Right(StableIds.workIdFromSource("doi", rawDoi))
        catch { case NonFatal(e) => Left(MappingFailure("invalid_key", e.getMessage)) }
      recordId = workId.stripPrefix("doi:")
      title <- array(value(o, "title"))
        .flatMap(t => str(Some(t)))
        .headOption
        .toRight(MappingFailure("missing_title", "work has no title"))
      result <- build(o, snapshot, runId, workId, recordId, title)
    } yield result

  private def build(
      o: ujson.Obj,
      snapshot: String,
      runId: String,
      workId: String,
      recordId: String,
      title: String
  ): Either[MappingFailure, MappedRecord] = {
    val notes = ListBuffer.empty[MappingNote]
    val p = prov(source, snapshot, recordId, runId)
    val year = array(value(value(o, "issued").getOrElse(ujson.Obj()), "date-parts")).headOption
      .flatMap(first => int(array(Some(first)).headOption))
    val workType = string(o, "type").getOrElse("work")
    val venueName = array(value(o, "container-title")).flatMap(t => str(Some(t))).headOption
    val venue = venueName.map { n =>
      Venue(
        SchemaVersions.Records,
        StableIds.venueId(n),
        n,
        workType match {
          case "journal-article"     => "journal"
          case "proceedings-article" => "conference"
          case _                     => "other"
        },
        p
      )
    }
    val work = WorkRecord(
      SchemaVersions.Records,
      workId,
      title,
      year,
      venue.map(_.venueId),
      workType,
      List(workId),
      p
    )
    val details = ListBuffer.empty[(String, List[String])]
    val institutions = ListBuffer.empty[Institution]
    val affiliationLinks = ListBuffer.empty[AffiliationLink]
    details += ("ISSN" -> array(value(o, "ISSN")).flatMap(i => str(Some(i))))
    details += ("publisher" -> string(o, "publisher").toList)
    details += ("container-title" -> array(value(o, "container-title")).flatMap(i => str(Some(i))))
    List("is-referenced-by-count", "reference-count").foreach { k =>
      value(o, k).foreach {
        case ujson.Num(d) => details += (k -> List(d.toLong.toString))
        case _            => ()
      }
    }
    val people = array(value(o, "author")).zipWithIndex.flatMap { case (a, position) =>
      val affiliations = array(value(a, "affiliation"))
        .flatMap(x => str(Some(x)).orElse(string(x, "name")))
        .distinct
      fullName(string(a, "given"), string(a, "family")) match {
        case None =>
          notes += MappingNote("invalid_value", s"author $position has no name")
          None
        case Some(name) =>
          val ids = string(a, "ORCID").flatMap(externalId("orcid", _, notes, "author ORCID")).toList
          val insts = distinctInstitutions(
            affiliations.flatMap(n => institution(None, Some(n), None, p).toList)
          )
          institutions ++= insts
          affiliationLinks ++= linksOfMention(
            source,
            snapshot,
            recordId,
            workId,
            position,
            insts,
            p
          )
          Some(
            (
              position,
              name,
              ids,
              if (affiliations.isEmpty) None else Some(affiliations.mkString("; "))
            )
          )
      }
    }
    for {
      w <- validated(work, "work " + recordId)
      v <- venue match {
        case Some(vv) => validated(vv, "venue of " + recordId).map(Some(_))
        case None     => Right(None)
      }
      ms <- mentionsOf(source, snapshot, recordId, workId, runId, people)
      e <- validateEnrichment(
        Enrichment(
          Nil,
          distinctInstitutions(institutions.toList),
          Nil,
          affiliationLinks.toList
        ),
        recordId
      )
    } yield {
      val d = SourceRecordDetails(
        SchemaVersions.Records,
        recordId,
        w.workType,
        None,
        None,
        sorted(details.toList),
        p
      )
      MappedRecord(
        bundle("publication", recordId, runId, Some(w), ms, None, v, d, e),
        notes.toList,
        0
      )
    }
  }
}

/** ORCID records to CanonicalResearcher. The ORCID iD is the researcher ID (`orcid:...`). Each
  * affiliation name becomes an Institution and an AffiliationLink from the researcher.
  */
object OrcidNormalizer extends SourceNormalizer {
  import NormalizeSupport.*

  val source: SourceType = SourceType.Orcid

  def normalize(
      line: String,
      snapshot: String,
      runId: String
  ): Either[MappingFailure, MappedRecord] =
    for {
      o <- parseObject(line)
      raw <- string(o, "orcid").toRight(MappingFailure("missing_key", "record has no orcid"))
      researcherId <-
        try Right(StableIds.researcherIdFromExternal("orcid", raw))
        catch { case NonFatal(e) => Left(MappingFailure("invalid_identifier", e.getMessage)) }
      name <- fullName(string(o, "given_names"), string(o, "family_name"))
        .toRight(MappingFailure("missing_name", "record has no given or family name"))
      result <- {
        val recordId = researcherId.stripPrefix("orcid:")
        val p = prov(source, snapshot, recordId, runId)
        val institutions = distinctInstitutions(
          array(value(o, "affiliation_names"))
            .flatMap(a => str(Some(a)))
            .flatMap(n => institution(None, Some(n), None, p).toList)
        )
        val links = institutions.map(i =>
          AffiliationLink(SchemaVersions.Records, researcherId, None, i.institutionId, p)
        )
        for {
          r <- validated(
            CanonicalResearcher(
              SchemaVersions.Records,
              researcherId,
              name,
              List(researcherId),
              List(name),
              p
            ),
            "researcher " + recordId
          )
          e <- validateEnrichment(Enrichment(Nil, institutions, Nil, links), recordId)
        } yield {
          val d = SourceRecordDetails(
            SchemaVersions.Records,
            recordId,
            "orcid-record",
            None,
            None,
            Map.empty,
            p
          )
          MappedRecord(bundle("person", recordId, runId, None, Nil, Some(r), None, d, e), Nil, 0)
        }
      }
    } yield result
}
