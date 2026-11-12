package org.scholarchain.hadoop

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.Path
import org.apache.hadoop.io.{LongWritable, Text}
import org.apache.hadoop.mapreduce.Job
import org.apache.hadoop.mapreduce.lib.input.{FileInputFormat, MultipleInputs, TextInputFormat}
import org.scholarchain.core.{
  AuthorMention,
  CanonicalResearcher,
  EntityKind,
  ExactIdentifierGroup,
  GroupMember,
  IdentifierIndexEntry,
  Ids,
  OversizeGroupMember,
  Provenance,
  SchemaVersions,
  SourceType,
  Validator,
  Wire,
  WorkRecord
}
import scala.collection.mutable
import upickle.default.Reader

/** Exact identifier namespaces. Normalization of DOI, ORCID and OpenAlex values is core's
  * (`StableIds`) and was applied by J01 and J02; this object only checks that a value is in a known
  * namespace and well formed (`Ids`).
  *
  * Selected sources: DBLP (`dblp:`), OpenAlex (`openalex:`), Crossref (`doi:`) and ORCID
  * (`orcid:`). arXiv and Semantic Scholar are not selected sources, so no value in those namespaces
  * exists; a new namespace is added in [[namespaceOf]] and core's `Ids`.
  */
object IdentifierKeys {
  private val OpenAlexRe = "^openalex:[A-Z][0-9]{1,15}$".r

  def namespaceOf(id: String): Option[String] =
    if (Ids.isDoi(id)) Some("doi")
    else if (Ids.isOrcid(id)) Some("orcid")
    else if (Ids.isDblp(id)) Some("dblp")
    else if (OpenAlexRe.findFirstIn(id).isDefined) Some("openalex")
    else None

  val Namespaces: List[String] = Ids.IdentifierNamespaces

  /** Composite map key of J03: identifier, kind and entity, separated by U+0000. */
  def compositeKey(identifier: String, kind: EntityKind, entityId: String): String =
    identifier + "\u0000" + kind.wire + "\u0000" + entityId
}

/** J03 map: one normalized record to one (identifier, entity) pair per exact identifier.
  *
  * Input: key = byte offset, value = one JSON record (WorkRecord, AuthorMention or
  * CanonicalResearcher) of J01 or J02. Output: key = `<identifier>\u0000<kind>\u0000<entity ID>`,
  * value = IdentifierIndexEntry JSON.
  */
abstract class IndexMapper[T](kind: EntityKind)(implicit r: Reader[T], v: Validator[T])
    extends BaseMapper {
  override protected def jobName: String = JobNames.J03
  override protected def policyVersion: String = PolicyVersions.J03

  protected def entityId(t: T): String
  protected def externalIds(t: T): List[String]
  protected def provenanceOf(t: T): Provenance

  override def map(key: LongWritable, value: Text, context: Ctx): Unit = {
    val line = value.toString
    if (line.trim.nonEmpty) {
      count(context, C.InputRecords)
      Wire.read[T](line) match {
        case Left(errors) =>
          count(context, C.SchemaFailures)
          rejector.reject(
            "schema_failure",
            SourceType.ScholarChain,
            None,
            errors.mkString("; "),
            line
          )
        case Right(t) =>
          val id = entityId(t)
          val p = provenanceOf(t)
          val ids = externalIds(t)
          count(context, C.AcceptedRecords)
          ids.foreach { identifier =>
            IdentifierKeys.namespaceOf(identifier) match {
              case None if identifier.startsWith("sc-") =>
                // a ScholarChain-derived ID (hash of title/year/author, or an identity cluster) is
                // not an exact external identifier; it is counted, not indexed
                count(context, "SKIPPED_DERIVED_IDENTIFIERS")
              case None =>
                count(context, C.InvalidIdentifiers)
                rejector.reject(
                  "invalid_identifier",
                  p.sourceDataset,
                  Some(p.sourceRecordId),
                  "identifier in no known namespace: " + identifier,
                  line
                )
              case Some(ns) =>
                val entry = IdentifierIndexEntry(
                  SchemaVersions.Records,
                  identifier,
                  ns,
                  kind,
                  id,
                  ids,
                  p.copy(runId = params.runId, policyVersion = policyVersion)
                )
                Checked.validate(entry) match {
                  case Left(errors) =>
                    count(context, C.SchemaFailures)
                    rejector.reject(
                      "schema_failure",
                      p.sourceDataset,
                      Some(p.sourceRecordId),
                      "index entry: " + errors.mkString("; "),
                      line
                    )
                  case Right(ok) =>
                    context.write(
                      new Text(IdentifierKeys.compositeKey(identifier, kind, id)),
                      new Text(Json.write(ok))
                    )
                }
            }
          }
      }
    }
  }
}

class WorkIndexMapper extends IndexMapper[WorkRecord](EntityKind.WorkEntity) {
  protected def entityId(t: WorkRecord): String = t.workId
  protected def externalIds(t: WorkRecord): List[String] = t.externalIds
  protected def provenanceOf(t: WorkRecord): Provenance = t.provenance
}

class MentionIndexMapper extends IndexMapper[AuthorMention](EntityKind.MentionEntity) {
  protected def entityId(t: AuthorMention): String = t.mentionId
  protected def externalIds(t: AuthorMention): List[String] = t.externalIds
  protected def provenanceOf(t: AuthorMention): Provenance = t.provenance
}

class ResearcherIndexMapper extends IndexMapper[CanonicalResearcher](EntityKind.ResearcherEntity) {
  protected def entityId(t: CanonicalResearcher): String = t.researcherId
  protected def externalIds(t: CanonicalResearcher): List[String] = t.externalIds
  protected def provenanceOf(t: CanonicalResearcher): Provenance = t.provenance
}

/** J03 reduce: one call per (identifier, kind, entity). More than one value means the entity was
  * read more than once: an identical copy is a duplicate; a copy with a different identifier set is
  * a conflict (the version with the larger JSON text is kept, so the choice is deterministic).
  * Nothing is dropped silently: every other copy goes to `rejects/`.
  */
class IndexReducer extends BaseReducer {
  override protected def jobName: String = JobNames.J03
  override protected def policyVersion: String = PolicyVersions.J03

  override def reduce(key: Text, values: java.lang.Iterable[Text], context: RCtx): Unit = {
    val lines = mutable.ArrayBuffer.empty[String]
    val it = values.iterator()
    while (it.hasNext) lines += it.next().toString
    val distinct = lines.distinct.sorted
    val kept = distinct.last
    val entry = upickle.default.read[IdentifierIndexEntry](kept)
    val source = entry.provenance.sourceDataset
    val id = Some(entry.provenance.sourceRecordId)
    sink.writeLine("identifier-index", kept)
    count(context, C.IndexEntries)
    (lines.size - distinct.size) match {
      case 0 => ()
      case n =>
        count(context, C.DuplicateRecords, n.toLong)
        (0 until n).foreach(_ =>
          rejector.reject(
            "duplicate_index_entry",
            source,
            id,
            "identical copy of " + key.toString.replace('\u0000', '|'),
            kept
          )
        )
    }
    distinct.dropRight(1).foreach { other =>
      count(context, C.ConflictRecords)
      rejector.reject(
        "conflicting_index_entry",
        source,
        id,
        "same identifier and entity with a different identifier set; kept the other version",
        other
      )
    }
  }
}

/** J03 ExactIdentifierIndexJob: normalized records to identifier-keyed index entries.
  *
  * Output `<base>/j03-exact-identifier-index/snapshot=<s>/run=<r>/identifier-index/`, sorted by
  * identifier, kind and entity within each part file.
  */
object ExactIdentifierIndexJob {

  def configure(
      base: Configuration,
      params: JobParams,
      works: Seq[String],
      mentions: Seq[String],
      researchers: Seq[String]
  ): (Job, String) = {
    val job = Jobs.newJob(base, JobNames.J03, params)
    job.setJarByClass(classOf[IndexReducer])
    job.setReducerClass(classOf[IndexReducer])
    works.foreach(p =>
      MultipleInputs.addInputPath(
        job,
        new Path(p),
        classOf[TextInputFormat],
        classOf[WorkIndexMapper]
      )
    )
    mentions.foreach(p =>
      MultipleInputs
        .addInputPath(job, new Path(p), classOf[TextInputFormat], classOf[MentionIndexMapper])
    )
    researchers.foreach(p =>
      MultipleInputs
        .addInputPath(job, new Path(p), classOf[TextInputFormat], classOf[ResearcherIndexMapper])
    )
    (job, Jobs.setOutput(job, params, JobNames.J03))
  }

  def run(
      base: Configuration,
      params: JobParams,
      works: Seq[String],
      mentions: Seq[String],
      researchers: Seq[String]
  ): JobResult = {
    val (job, out) = configure(base, params, works, mentions, researchers)
    Jobs.run(job, JobNames.J03, out)
  }

  def drive(conf: Configuration, cli: Cli): Either[String, JobResult] =
    cli.jobParams(sys.env).flatMap { params =>
      val (w, m, r) = (cli.list("works"), cli.list("mentions"), cli.list("researchers"))
      if (w.isEmpty && m.isEmpty && r.isEmpty)
        Left("give at least one of --works, --mentions, --researchers")
      else Right(run(conf, params, w, m, r))
    }

  def main(args: Array[String]): Unit = Cli.exit(Cli.runTool(args)(drive))
}

/** J04 map: an index entry to (identifier, kind and entity, entry).
  *
  * Input: key = byte offset, value = IdentifierIndexEntry JSON (J03 output). Output: key =
  * `<identifier>\u0000<kind>\u0000<entity ID>`, value = the same entry. The partitioner and the
  * grouping comparator use the identifier; the sort puts the entities of one identifier in byte
  * order of (kind, ID), so the reducer sees them in that order and copies of one entity are
  * adjacent (a secondary sort).
  */
class IdentifierJoinMapper extends BaseMapper {
  override protected def jobName: String = JobNames.J04
  override protected def policyVersion: String = PolicyVersions.J04

  override def map(key: LongWritable, value: Text, context: Ctx): Unit = {
    val line = value.toString
    if (line.trim.nonEmpty) {
      count(context, C.InputRecords)
      Wire.read[IdentifierIndexEntry](line) match {
        case Left(errors) =>
          count(context, C.SchemaFailures)
          rejector.reject(
            "schema_failure",
            SourceType.ScholarChain,
            None,
            errors.mkString("; ").take(400),
            line
          )
        case Right(e) =>
          context.write(
            new Text(IdentifierKeys.compositeKey(e.identifierKey, e.entityKind, e.entityId)),
            new Text(line)
          )
      }
    }
  }
}

/** J04 reduce: all entities that share one identifier.
  *
  * The entities arrive in byte order of (kind, ID) (secondary sort), so a copy of an entity is next
  * to the first one and counts as DUPLICATE_RECORDS only. The first `maxBlockSize` distinct
  * entities are held and written in the group record; they are the smallest, whatever the arrival
  * order of the map output. Every later entity goes once to `oversize-groups/` and counts in the
  * group's `memberCount`. A group with fewer than two distinct entities is not a match and writes
  * nothing (counted as UNMATCHED_KEYS).
  *
  * The group goes to one of three directories (P4-1):
  *   - `exact-conflicts/`: two listed members of the same kind hold disjoint, non-empty sets of
  *     another identifier namespace (for example two DBLP persons that share an ORCID but have
  *     different DBLP keys). A conflict is not merged. A group over the cap whose listed members
  *     clash is here too, with `truncated = true`: the clash is evidence whatever the cap.
  *   - `exact-truncated/`: more entities than `maxBlockSize` and no clash among the listed members.
  *     The record lists only the smallest members and is `truncated`, so it is never a complete
  *     exact match.
  *   - `exact-matches/`: complete and without conflict. Only these are must-link evidence.
  * A group over the cap is never in `exact-matches/`.
  */
class IdentifierJoinReducer extends BaseReducer {
  override protected def jobName: String = JobNames.J04
  override protected def policyVersion: String = PolicyVersions.J04

  private var largest = 0L

  override protected def taskMaxima: Map[String, Long] = Map(C.LargestBlock -> largest)

  override def reduce(key: Text, values: java.lang.Iterable[Text], context: RCtx): Unit = {
    val composite = key.toString
    val identifier = composite.substring(0, composite.indexOf('\u0000'))
    val kept = mutable.ArrayBuffer.empty[IdentifierIndexEntry]
    var total = 0L
    var overflow = 0L
    var previous: String = null
    val it = values.iterator()
    while (it.hasNext) {
      val e = upickle.default.read[IdentifierIndexEntry](it.next().toString)
      val memberKey = e.entityKind.wire + "\u0000" + e.entityId
      if (memberKey == previous) count(context, C.DuplicateRecords)
      else {
        previous = memberKey
        total += 1
        if (kept.size < params.maxBlockSize) kept += e
        else {
          overflow += 1
          sink.writeJson(
            "oversize-groups",
            OversizeGroupMember(
              SchemaVersions.Records,
              identifier,
              e.entityKind,
              e.entityId,
              e.provenance
            )
          )
        }
      }
    }
    if (total > largest) largest = total
    if (overflow > 0) count(context, C.OversizeBlocks)
    if (total < 2) count(context, "UNMATCHED_KEYS")
    else {
      val members = kept.toList
      val conflicts = IdentifierJoinReducer.conflictNamespaces(members)
      val first = members.head
      val group = ExactIdentifierGroup(
        SchemaVersions.Records,
        identifier,
        first.namespace,
        members.map(m => GroupMember(m.entityKind, m.entityId)),
        total.toInt,
        overflow > 0,
        members.map(_.provenance.sourceDataset).distinct.sortBy(_.wire),
        conflicts,
        Provenance(
          SourceType.ScholarChain,
          params.snapshot,
          identifier,
          params.runId,
          policyVersion,
          SchemaVersions.Records
        )
      )
      Checked.validate(group) match {
        case Left(errors) =>
          count(context, C.SchemaFailures)
          rejector.reject(
            "schema_failure",
            SourceType.ScholarChain,
            Some(identifier),
            errors.mkString("; ").take(400),
            Json.write(group)
          )
        case Right(g) =>
          if (g.isConflict) {
            // an exact conflict is evidence of a clash and is never merged. A clash among the
            // listed members of a truncated group is reported here too (the record keeps
            // `truncated = true`), so the evidence is not hidden by the cap.
            sink.writeJson("exact-conflicts", g)
            count(context, C.ExactConflictGroups)
            count(context, C.ConflictRecords)
          } else if (g.truncated) {
            // incomplete: some members are only in oversize-groups/, so this is never a must-link
            sink.writeJson("exact-truncated", g)
            count(context, C.ExactTruncatedGroups)
          } else {
            sink.writeJson("exact-matches", g)
            count(context, C.ExactMatchGroups)
          }
          count(context, C.AcceptedRecords)
      }
    }
  }
}

object IdentifierJoinReducer {

  /** Namespaces in which two members of one kind hold disjoint, non-empty identifier sets. */
  def conflictNamespaces(members: List[IdentifierIndexEntry]): List[String] =
    IdentifierKeys.Namespaces.filter { ns =>
      members.groupBy(_.entityKind).values.exists { sameKind =>
        val sets = sameKind
          .map(_.entityExternalIds.filter(i => IdentifierKeys.namespaceOf(i).contains(ns)).toSet)
          .filter(_.nonEmpty)
          .distinct
        sets.combinations(2).exists { case List(a, b) => a.intersect(b).isEmpty; case _ => false }
      }
    }
}

/** J04 ExactIdentifierJoinJob: index entries to exact matches and exact conflicts.
  *
  * Outputs under `<base>/j04-exact-identifier-join/snapshot=<s>/run=<r>/`: `exact-matches/`
  * (complete groups without conflict: the only must-link evidence), `exact-conflicts/` (complete
  * groups with a conflict), `exact-truncated/` (groups above `maxBlockSize`), `oversize-groups/`
  * (the members of truncated groups that the group record does not list) and `rejects/<reason>/`.
  */
object ExactIdentifierJoinJob {

  /** The three group directories of the output root. */
  val GroupDirs: List[String] = List("exact-matches", "exact-conflicts", "exact-truncated")

  def configure(base: Configuration, params: JobParams, index: Seq[String]): (Job, String) = {
    val job = Jobs.newJob(base, JobNames.J04, params)
    job.setJarByClass(classOf[IdentifierJoinReducer])
    job.setInputFormatClass(classOf[TextInputFormat])
    job.setMapperClass(classOf[IdentifierJoinMapper])
    job.setGroupingComparatorClass(classOf[NaturalKeyGroupingComparator])
    job.setReducerClass(classOf[IdentifierJoinReducer])
    index.foreach(p => FileInputFormat.addInputPath(job, new Path(p)))
    (job, Jobs.setOutput(job, params, JobNames.J04))
  }

  def run(base: Configuration, params: JobParams, index: Seq[String]): JobResult = {
    val (job, out) = configure(base, params, index)
    Jobs.run(job, JobNames.J04, out)
  }

  def drive(conf: Configuration, cli: Cli): Either[String, JobResult] =
    for {
      params <- cli.jobParams(sys.env)
      index <- cli.required("index").map(_.split(",").toSeq)
    } yield run(conf, params, index)

  def main(args: Array[String]): Unit = Cli.exit(Cli.runTool(args)(drive))
}
