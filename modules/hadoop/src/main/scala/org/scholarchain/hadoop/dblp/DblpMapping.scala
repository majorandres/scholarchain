package org.scholarchain.hadoop.dblp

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
  Validator,
  Venue,
  WorkLink,
  WorkRecord
}
import org.scholarchain.hadoop.{
  BundleKinds,
  C,
  ContentVersion,
  ExtractBundle,
  Json,
  MappedRecord,
  MappingFailure,
  MappingNote
}
import scala.collection.immutable.ListMap
import scala.util.control.NonFatal

/** Turns a parsed DBLP record into core records. Pure and deterministic.
  *
  * Identifier normalization is core's (`StableIds`), never repeated here: DOIs and ORCIDs go
  * through `StableIds.normalizeDoi`, `StableIds.workIdFromSource` and
  * `StableIds.researcherIdFromExternal`.
  */
object DblpMapping {

  private val DoiUrl = "(?i)^https?://(dx\\.)?doi\\.org/.+$".r
  private val OrcidUrl = "(?i)^https?://(www\\.)?orcid\\.org/.+$".r

  private def prov(
      key: String,
      snapshot: String,
      runId: String,
      policy: String
  ): Provenance =
    Provenance(SourceType.Dblp, snapshot, key, runId, policy, SchemaVersions.Records)

  private def validated[T](t: T, what: String)(implicit
      v: Validator[T]
  ): Either[MappingFailure, T] =
    v.validate(t) match {
      case Nil  => Right(t)
      case errs => Left(MappingFailure("schema_failure", what + ": " + errs.mkString("; ")))
    }

  private def venueType(recordType: String): String = recordType match {
    case "article"                       => "journal"
    case "inproceedings" | "proceedings" => "conference"
    case "incollection" | "book"         => "book"
    case _                               => "other"
  }

  /** The field a `<note type="affiliation">` becomes in [[detailFields]]. It is not carried: an
    * affiliation is an Institution record and an AffiliationLink (core's privacy rule: no raw
    * affiliation strings in the details).
    */
  private val AffiliationField = "note:affiliation"

  private def fieldName(f: DblpField): String =
    f.attrs.get("type").filter(_.nonEmpty).map(t => f.name + ":" + t).getOrElse(f.name)

  /** The detail fields: every child except author, title and the affiliation notes, grouped by name
    * in sorted order. A `type` attribute is appended to the name (`note:award`, `ee:oa`).
    */
  def detailFields(rec: DblpRecord): Map[String, List[String]] = {
    val grouped = rec.fields
      .filterNot(f => f.name == "author" || f.name == "title")
      .map(f => fieldName(f) -> f.text)
      .filterNot(_._1 == AffiliationField)
      .groupBy(_._1)
      .map { case (k, vs) => k -> vs.map(_._2) }
    ListMap.from(grouped.toList.sortBy(_._1)(ByteOrder.ordering))
  }

  /** The values of the fields that become typed links of a work: `ee`, `url` and `crossref`. */
  private val LinkFields = List("ee", "url", "crossref")

  def map(
      rec: DblpRecord,
      snapshot: String,
      runId: String,
      policy: String
  ): Either[MappingFailure, MappedRecord] =
    if (DblpRecordTypes.PersonTypes.contains(rec.recordType))
      if (isNonPerson(rec)) mapNonPerson(rec, snapshot, runId, policy)
      else mapPerson(rec, snapshot, runId, policy)
    else mapPublication(rec, snapshot, runId, policy)

  /** A homepage record with any `publtype` is not a person (P4-24): `disambiguation` pages list
    * people who share a name, `group` pages describe a group, `noshow` pages are hidden. Only a
    * homepage without a `publtype` is a person.
    */
  def isNonPerson(rec: DblpRecord): Boolean = rec.publtype.exists(_.trim.nonEmpty)

  /** The record of a non-person homepage: its [[SourceRecordDetails]] (which carries the
    * `publtype`, and the page's author names in the field `author`) and nothing else. No
    * researcher, no affiliation link and no institution is made, so the record reaches no
    * identifier index, no exact group and no blocking input (P4-24).
    */
  private def mapNonPerson(
      rec: DblpRecord,
      snapshot: String,
      runId: String,
      policy: String
  ): Either[MappingFailure, MappedRecord] = {
    // the details are built as for every other record (they are not validated: a blank value of a
    // `rel` field in a source record would otherwise reject the whole record)
    val base = details(rec, prov(rec.key, snapshot, runId, policy))
    // The names of the page are kept in the details field `author`, because J03 must leave exactly
    // these names out of the dblpname index (E1). An ordinary record carries its authors as
    // mentions; this record has none.
    val names = rec.authors.map(_.text).filter(_.nonEmpty).distinct
    val d =
      if (names.isEmpty) base
      else
        base.copy(fields =
          ListMap.from((base.fields + ("author" -> names)).toList.sortBy(_._1)(ByteOrder.ordering))
        )
    Right(
      MappedRecord(
        ExtractBundle(
          SchemaVersions.Records,
          BundleKinds.NonPersonHomepage,
          rec.key,
          contentVersion(rec, runId, List(Json.write(d))),
          None,
          Nil,
          None,
          None,
          Some(d)
        ),
        Nil,
        0
      )
    )
  }

  /** `mdate|hash`. The hash is of the records without the run ID, so the same input gives the same
    * version in every run, and a tie between two copies with one mdate is decided the same way.
    */
  private def contentVersion(rec: DblpRecord, runId: String, parts: List[String]): String =
    ContentVersion.of(rec.mdate.getOrElse(""), runId, parts)

  private def mapPublication(
      rec: DblpRecord,
      snapshot: String,
      runId: String,
      policy: String
  ): Either[MappingFailure, MappedRecord] = {
    val notes = scala.collection.mutable.ListBuffer.empty[MappingNote]
    val p = prov(rec.key, snapshot, runId, policy)
    val workId =
      try Right(StableIds.workIdFromSource("dblp", rec.key))
      catch { case NonFatal(e) => Left(MappingFailure("invalid_key", e.getMessage)) }
    for {
      id <- workId
      title <- rec.title.toRight(MappingFailure("missing_title", "record has no title"))
      work <- {
        val year = rec.first("year").flatMap { y =>
          y.trim.toIntOption match {
            case Some(v) => Some(v)
            case None    =>
              notes += MappingNote(
                "invalid_value",
                "year is not a number: " + y,
                Some(C.InvalidYears)
              )
              None
          }
        }
        val venueName = (if (rec.recordType == "article") rec.first("journal") else None)
          .orElse(rec.first("booktitle"))
          .orElse(rec.first("journal"))
          .map(_.trim)
          .filter(_.nonEmpty)
        val venue = venueName.map { n =>
          Venue(
            SchemaVersions.Records,
            StableIds.venueId(n),
            n,
            venueType(rec.recordType),
            p
          )
        }
        val dois = rec.all("ee").flatMap { ee =>
          if (DoiUrl.findFirstIn(ee).isEmpty) Nil
          else
            try {
              val d = "doi:" + StableIds.normalizeDoi(ee)
              if (Ids.isDoi(d)) List(d)
              else {
                notes += MappingNote("invalid_identifier", "not a DOI: " + ee)
                Nil
              }
            } catch {
              case NonFatal(e) =>
                notes += MappingNote("invalid_identifier", "DOI " + ee + ": " + e.getMessage)
                Nil
            }
        }
        val w = WorkRecord(
          SchemaVersions.Records,
          id,
          title,
          year,
          venue.map(_.venueId),
          rec.recordType,
          ByteOrder.sortedDistinct(id :: dois),
          p
        )
        validated(w, "work " + rec.key).map(ok => (ok, venue))
      }
      mentions <- {
        val authors = rec.authors.zipWithIndex.filter(_._1.text.nonEmpty)
        val skipped = rec.authors.size - authors.size
        if (skipped > 0)
          notes += MappingNote(
            "invalid_value",
            s"$skipped empty author element(s)",
            Some(C.EmptyAuthorElements)
          )
        val built = authors.map { case (a, position) =>
          val orcid = a.attrs.get("orcid").map(_.trim).filter(_.nonEmpty).flatMap { raw =>
            try Some(StableIds.researcherIdFromExternal("orcid", raw))
            catch {
              case NonFatal(e) =>
                notes += MappingNote(
                  "invalid_identifier",
                  "ORCID of author " + position + ": " + e.getMessage
                )
                None
            }
          }
          AuthorMention(
            SchemaVersions.Records,
            StableIds.mentionId(SourceType.Dblp, snapshot, rec.key, position),
            id,
            position,
            a.text,
            Hashing.normalizeKey(a.text),
            orcid.toList,
            None,
            p
          )
        }
        val checked = built.map(m => validated(m, "mention " + m.position + " of " + rec.key))
        checked.collectFirst { case Left(f) => f } match {
          case Some(f) => Left(f)
          case None    => Right(checked.collect { case Right(m) => m })
        }
      }
      links <- {
        val built = LinkFields.flatMap { name =>
          rec
            .all(name)
            .map(_.trim)
            .filter(_.nonEmpty)
            .distinct
            .map(v => WorkLink(SchemaVersions.Records, id, name, v, p))
        }
        val checked = built.map(l => validated(l, "link " + l.linkType + " of " + rec.key))
        checked.collectFirst { case Left(f) => f } match {
          case Some(f) => Left(f)
          case None    => Right(checked.collect { case Right(l) => l })
        }
      }
    } yield {
      val (workRecord, venue) = work
      val d = details(rec, p)
      val parts = List(Json.write(workRecord)) ++ mentions.map(Json.write(_)) ++
        venue.map(Json.write(_)).toList ++ links.map(Json.write(_)) ++ List(Json.write(d))
      MappedRecord(
        ExtractBundle(
          SchemaVersions.Records,
          "publication",
          rec.key,
          contentVersion(rec, runId, parts),
          Some(workRecord),
          mentions,
          None,
          venue,
          Some(d),
          workLinks = links
        ),
        notes.toList,
        rec.editors.size
      )
    }
  }

  private def details(rec: DblpRecord, p: Provenance): SourceRecordDetails =
    SourceRecordDetails(
      SchemaVersions.Records,
      rec.key,
      rec.recordType,
      rec.mdate,
      rec.publtype,
      detailFields(rec),
      p
    )

  private def mapPerson(
      rec: DblpRecord,
      snapshot: String,
      runId: String,
      policy: String
  ): Either[MappingFailure, MappedRecord] = {
    val notes = scala.collection.mutable.ListBuffer.empty[MappingNote]
    val p = prov(rec.key, snapshot, runId, policy)
    val id =
      try Right(StableIds.researcherIdFromExternal("dblp", rec.key))
      catch { case NonFatal(e) => Left(MappingFailure("invalid_key", e.getMessage)) }
    for {
      researcherId <- id
      names = rec.authors.map(_.text).filter(_.nonEmpty)
      displayName <- names.headOption.toRight(
        MappingFailure("missing_name", "person record has no author (name) element")
      )
      researcher <- {
        val orcids = rec.all("url").filter(u => OrcidUrl.findFirstIn(u).isDefined).flatMap { u =>
          try List(StableIds.researcherIdFromExternal("orcid", u))
          catch {
            case NonFatal(e) =>
              notes += MappingNote("invalid_identifier", "ORCID url " + u + ": " + e.getMessage)
              Nil
          }
        }
        validated(
          CanonicalResearcher(
            SchemaVersions.Records,
            researcherId,
            displayName,
            ByteOrder.sortedDistinct(researcherId :: orcids),
            names.distinct,
            p
          ),
          "person " + rec.key
        )
      }
      affiliations <- {
        // <note type="affiliation"> becomes an Institution and an AffiliationLink to the person
        val institutionNames = rec.fields
          .filter(f => f.name == "note" && fieldName(f) == AffiliationField)
          .map(_.text.trim)
          .filter(_.nonEmpty)
          .distinct
        val insts = institutionNames.map(n =>
          Institution(SchemaVersions.Records, StableIds.institutionId(n), n, None, p)
        )
        val links = insts.map(i =>
          AffiliationLink(SchemaVersions.Records, researcherId, None, i.institutionId, p)
        )
        val checkedI = insts.map(i => validated(i, "institution of " + rec.key))
        val checkedL = links.map(l => validated(l, "affiliation of " + rec.key))
        (checkedI ++ checkedL).collectFirst { case Left(f) => f } match {
          case Some(f) => Left(f)
          case None    => Right((insts, links))
        }
      }
    } yield {
      val (insts, links) = affiliations
      val d = details(rec, p)
      val parts = List(Json.write(researcher)) ++ insts.map(Json.write(_)) ++
        links.map(Json.write(_)) ++ List(Json.write(d))
      MappedRecord(
        ExtractBundle(
          SchemaVersions.Records,
          "person",
          rec.key,
          contentVersion(rec, runId, parts),
          None,
          Nil,
          Some(researcher),
          None,
          Some(d),
          institutions = insts,
          affiliationLinks = links
        ),
        notes.toList,
        0
      )
    }
  }
}
