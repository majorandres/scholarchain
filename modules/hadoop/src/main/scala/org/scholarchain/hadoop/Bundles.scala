package org.scholarchain.hadoop

import org.apache.hadoop.io.Text
import org.scholarchain.core.{ByteOrder, Hashing, Institution, Provenance, SourceType, Topic, Venue}
import scala.collection.mutable.ArrayBuffer

/** The version of a source record, for duplicate and conflict decisions. */
object ContentVersion {

  /** `mdate|hash`. The hash is of the JSON of the records the source record yields, with the run ID
    * removed. A run ID is not part of a record's content, so the same input has the same version in
    * every run: a tie between two copies with one mdate is decided the same way in every run, and a
    * reject detail that names a version does not change between runs.
    */
  def of(mdate: String, runId: String, jsonParts: Seq[String]): String =
    mdate + "|" + Hashing.contentHash(jsonParts.map(_.replace(runId, "")).mkString)
}

/** Key prefixes of the extract jobs (J01, J02). A map-output key is `W|<source>|<record ID>` for a
  * source record and `V|<venue ID>`, `I|<institution ID>` or `T|<topic ID>` for a shared entity.
  * The reducer sees every copy of one source record, so duplicates and conflicts are decided in one
  * place.
  */
object BundleKeys {
  val Work = "W|"
  val VenuePrefix = "V|"
  val InstitutionPrefix = "I|"
  val TopicPrefix = "T|"

  def forRecord(source: SourceType, sourceRecordId: String): String =
    Work + source.wire + "|" + sourceRecordId

  def forVenue(venueId: String): String = VenuePrefix + venueId
  def forInstitution(id: String): String = InstitutionPrefix + id
  def forTopic(id: String): String = TopicPrefix + id

  /** The shared entities of a bundle as (key, bundle) pairs: one bundle per entity, so the reducer
    * de-duplicates each entity ID across all records that mention it.
    */
  def entityBundles(b: ExtractBundle): List[(String, ExtractBundle)] = {
    val empty = b.copy(
      version = "",
      work = None,
      mentions = Nil,
      researcher = None,
      venue = None,
      details = None,
      topics = Nil,
      institutions = Nil,
      workTopicLinks = Nil,
      affiliationLinks = Nil,
      workLinks = Nil
    )
    b.venue.toList.map(v => forVenue(v.venueId) -> empty.copy(kind = "venue", venue = Some(v))) ++
      b.institutions.map(i =>
        forInstitution(i.institutionId) -> empty.copy(kind = "institution", institutions = List(i))
      ) ++
      b.topics.map(t => forTopic(t.topicId) -> empty.copy(kind = "topic", topics = List(t)))
  }

  /** The record bundle without the shared entities, which travel under their own keys. */
  def recordBundle(b: ExtractBundle): ExtractBundle =
    b.copy(venue = None, institutions = Nil, topics = Nil)
}

/** The `kind` values of an [[ExtractBundle]] that the reducer treats specially. */
object BundleKinds {

  /** A homepage with a `publtype` (P4-24): details only, no researcher. */
  val NonPersonHomepage = "non-person-homepage"
}

object BundleSupport {

  /** The dataset a bundle came from. */
  def source(b: ExtractBundle): SourceType =
    b.work
      .map(_.provenance.sourceDataset)
      .orElse(b.researcher.map(_.provenance.sourceDataset))
      .orElse(b.venue.map(_.provenance.sourceDataset))
      .getOrElse(SourceType.ScholarChain)

  def provenance(b: ExtractBundle): Option[Provenance] =
    b.work
      .map(_.provenance)
      .orElse(b.researcher.map(_.provenance))
      .orElse(b.venue.map(_.provenance))

  /** The content of a version for a reject: the JSON of its work or researcher (or venue). The run
    * ID is replaced by `<run>`: it is not part of a record's content (see [[ContentVersion]]), and
    * a clip of the excerpt could otherwise cut it in two, so that the excerpt would differ between
    * runs. The reject clips the text like every excerpt.
    */
  def content(b: ExtractBundle): String = {
    def text[T](t: T, runId: String)(implicit w: upickle.default.Writer[T]): String =
      Json.write(t).replace(runId, "<run>")
    b.work
      .map(w => text(w, w.provenance.runId))
      .orElse(b.researcher.map(r => text(r, r.provenance.runId)))
      .orElse(b.venue.map(v => text(v, v.provenance.runId)))
      .getOrElse(b.sourceRecordId)
  }
}

/** Reducer of the extract jobs. For one source record it keeps one version and sends every other
  * copy to a reject directory:
  *
  *   - an identical copy goes to `rejects/duplicate_record/` (DUPLICATE_RECORDS);
  *   - a copy with different content goes to `rejects/conflicting_record/` (CONFLICT_RECORDS); the
  *     version with the latest mdate wins, a tie is broken by content hash (which does not contain
  *     the run ID), so the choice is deterministic and equal in every run.
  *
  * Venues, institutions and topics are de-duplicated by their ID; the kept entity has the
  * provenance of the byte-order smallest source record ID.
  */
abstract class BundleReducer extends BaseReducer {

  override def reduce(key: Text, values: java.lang.Iterable[Text], context: RCtx): Unit = {
    val k = key.toString
    val bundles = ArrayBuffer.empty[ExtractBundle]
    val it = values.iterator()
    while (it.hasNext) bundles += upickle.default.read[ExtractBundle](it.next().toString)
    if (k.startsWith(BundleKeys.VenuePrefix)) reduceEntity(bundles.toList, context)
    else if (k.startsWith(BundleKeys.InstitutionPrefix)) reduceEntity(bundles.toList, context)
    else if (k.startsWith(BundleKeys.TopicPrefix)) reduceEntity(bundles.toList, context)
    else reduceRecord(bundles.toList, context)
  }

  private def smallest[T](bundles: List[ExtractBundle], pick: ExtractBundle => Option[T]): Option[
    (String, T)
  ] =
    bundles
      .flatMap(b => pick(b).map(t => (b.sourceRecordId, t)))
      .sortBy(_._1)(ByteOrder.ordering)
      .headOption

  private def stamp(p: Provenance, recordId: String): Provenance = p.copy(sourceRecordId = recordId)

  private def reduceEntity(bundles: List[ExtractBundle], context: RCtx): Unit = {
    smallest(bundles, _.venue).foreach { case (recordId, v) =>
      val stamped: Venue = v.copy(provenance = stamp(v.provenance, recordId))
      sink.writeJson("venues", stamped)
      count(context, C.VenuesEmitted)
    }
    smallest(bundles, _.institutions.headOption).foreach { case (recordId, i) =>
      val stamped: Institution = i.copy(provenance = stamp(i.provenance, recordId))
      sink.writeJson("institutions", stamped)
      count(context, C.InstitutionsEmitted)
    }
    smallest(bundles, _.topics.headOption).foreach { case (recordId, t) =>
      val stamped: Topic = t.copy(provenance = stamp(t.provenance, recordId))
      sink.writeJson("topics", stamped)
      count(context, C.TopicsEmitted)
    }
  }

  private def reduceRecord(bundles: List[ExtractBundle], context: RCtx): Unit =
    if (bundles.nonEmpty) {
      val byVersion = bundles.groupBy(_.version)
      val winnerVersion = byVersion.keys.max // lexicographic: mdate first, then content hash
      val winners = byVersion(winnerVersion)
      val winner = winners.head
      val source = BundleSupport.source(winner)
      val id = Some(winner.sourceRecordId)
      // the label of the kept version's input (J01 labels each input, P4-3)
      val label = BundleSupport.provenance(winner).map(_.snapshot)

      winners.tail.foreach { _ =>
        count(context, C.DuplicateRecords)
        rejector.reject(
          "duplicate_record",
          source,
          id,
          "identical copy of version " + winnerVersion,
          winner.sourceRecordId,
          label
        )
      }
      byVersion.toList.filter(_._1 != winnerVersion).sortBy(_._1).foreach { case (v, copies) =>
        copies.foreach { loser =>
          count(context, C.ConflictRecords)
          // the excerpt is the losing version's own content (P4-13, item 9), bounded like every
          // excerpt; the kept version is named by its ID in the detail
          rejector.reject(
            "conflicting_record",
            source,
            id,
            "content differs from the kept version " + winnerVersion + "; this version is " + v,
            BundleSupport.content(loser),
            BundleSupport.provenance(loser).map(_.snapshot).orElse(label)
          )
        }
      }

      count(context, C.AcceptedRecords)
      winner.work.foreach { w =>
        sink.writeJson("works", w)
        count(context, C.WorksEmitted)
      }
      winner.mentions.foreach { m =>
        sink.writeJson("author-mentions", m)
        count(context, C.MentionsEmitted)
      }
      winner.researcher.foreach { r =>
        sink.writeJson("researchers", r)
        count(context, C.ResearchersEmitted)
      }
      winner.details.foreach { d =>
        sink.writeJson("source-record-details", d)
        count(context, C.DetailsEmitted)
        if (winner.kind == BundleKinds.NonPersonHomepage) {
          sink.writeJson("non-person-homepages", d)
          count(context, C.NonPersonHomepages)
          count(context, C.nonPersonHomepageCounter(d.publtype))
        }
      }
      winner.workTopicLinks.foreach { l =>
        sink.writeJson("work-topic-links", l)
        count(context, C.WorkTopicLinksEmitted)
      }
      winner.affiliationLinks.foreach { l =>
        sink.writeJson("affiliation-links", l)
        count(context, C.AffiliationLinksEmitted)
      }
      winner.workLinks.foreach { l =>
        sink.writeJson("work-links", l)
        count(context, C.WorkLinksEmitted)
      }
    }
}
