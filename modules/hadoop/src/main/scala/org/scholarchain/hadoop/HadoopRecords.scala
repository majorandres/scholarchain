package org.scholarchain.hadoop

import org.scholarchain.core.{
  AffiliationLink,
  AuthorMention,
  CanonicalResearcher,
  Institution,
  Provenance,
  SourceRecordDetails,
  Topic,
  Venue,
  WorkLink,
  WorkRecord,
  WorkTopicLink
}
import upickle.default.{macroRW, ReadWriter}

/*
 * Records that belong to the Hadoop stage only: rejects, the map-output bundle, statistics, the
 * blocking inputs and the blocks of J05, and the export manifest. Every record that crosses a module
 * boundary (teams, author-paper records, exact-identifier records, match candidates, typed links,
 * source-record details) is defined in core and is used from there. Each record here carries
 * `schemaVersion = SchemaVersions.Records` and is written as JSON by uPickle, the same wire format
 * as core.
 */

/** A record that a job could not accept. Rejects are versioned output, never silent drops. */
final case class RejectRecord(
    schemaVersion: Int,
    job: String,
    reason: String,
    sourceDataset: String,
    snapshot: String,
    sourceRecordId: Option[String],
    detail: String,
    excerpt: String,
    runId: String,
    policyVersion: String
)

object RejectRecord {
  implicit val rw: ReadWriter[RejectRecord] = macroRW
}

/** A problem found while mapping that does not stop the record: a value was left out and written to
  * the reject output with this reason. `counter` names an extra counter to increment for this note
  * (None for none), so a counter counts only its own kind of problem.
  */
final case class MappingNote(reason: String, detail: String, counter: Option[String] = None)

/** Why a record is rejected as a whole. `reason` is a reject reason (a path segment). */
final case class MappingFailure(reason: String, detail: String)

/** Result of normalizing one source record. */
final case class MappedRecord(
    bundle: ExtractBundle,
    notes: List[MappingNote],
    editorsNotEmitted: Int
)

/** What one source record yields. It travels from mapper to reducer, so a duplicate or conflicting
  * source record is detected in one place. It is a map-output value and never a file. The typed
  * link records (topics, institutions, affiliations, work links) are written with the record that
  * produced them.
  */
final case class ExtractBundle(
    schemaVersion: Int,
    kind: String,
    sourceRecordId: String,
    version: String,
    work: Option[WorkRecord],
    mentions: List[AuthorMention],
    researcher: Option[CanonicalResearcher],
    venue: Option[Venue],
    details: Option[SourceRecordDetails],
    topics: List[Topic] = Nil,
    institutions: List[Institution] = Nil,
    workTopicLinks: List[WorkTopicLink] = Nil,
    affiliationLinks: List[AffiliationLink] = Nil,
    workLinks: List[WorkLink] = Nil
)

object ExtractBundle {
  implicit val rw: ReadWriter[ExtractBundle] = macroRW
}

/** Largest team and largest pair expansion seen by a map task (J08 stats output). */
final case class TeamStats(
    schemaVersion: Int,
    largestTeamSize: Int,
    largestTeamWorkId: Option[String],
    largestPairExpansion: Long,
    teams: Long,
    pairsEmitted: Long,
    oversizeTeams: Long,
    oversizePairs: Long,
    maxTeamSize: Int,
    provenance: Provenance
)

object TeamStats {
  implicit val rw: ReadWriter[TeamStats] = macroRW
}

/** The blocking input of one author mention (J07 output, J05 input): the mention's name and the
  * context of its work. `coauthors` are the printed names of the other authors in author order, cut
  * to `maxTeamSize`. `venueId` is resolved to a name by J05.
  */
final case class MentionBlockingInput(
    schemaVersion: Int,
    mentionId: String,
    workId: String,
    name: String,
    year: Option[Int],
    venueId: Option[String],
    coauthors: List[String],
    affiliation: Option[String],
    externalIds: List[String],
    provenance: Provenance
)

object MentionBlockingInput {
  implicit val rw: ReadWriter[MentionBlockingInput] = macroRW
}

/** The blocking input of one retained work (J07 output, J05 input). `authors` are the printed
  * author names in author order, cut to `maxTeamSize`.
  */
final case class WorkBlockingInput(
    schemaVersion: Int,
    workId: String,
    title: String,
    year: Option[Int],
    venueId: Option[String],
    authors: List[String],
    externalIds: List[String],
    provenance: Provenance
)

object WorkBlockingInput {
  implicit val rw: ReadWriter[WorkBlockingInput] = macroRW
}

/** One member of a blocking group, in the form the key and feature functions need. For a mention
  * `name` is the printed name and `people` the coauthors; for a work `name` is the title and
  * `people` the authors. `venue` is a venue name. `workId` is the mention's work, or the work
  * itself. `source` is the wire name of the member's source dataset (from its provenance); J06 uses
  * it to skip same-source pairs (E2). An empty value (a record written before Phase 5) means
  * unknown, and such a member is never skipped.
  */
final case class BlockMember(
    entityId: String,
    workId: String,
    name: String,
    year: Option[Int],
    venue: Option[String],
    people: List[String],
    affiliation: Option[String],
    externalIds: List[String],
    source: String = ""
)

object BlockMember {
  implicit val rw: ReadWriter[BlockMember] = macroRW
}

/** A member on its way to a block (the J05 map-output value and the `pending/` output). `kind` is
  * `researcher` or `work`; `level` is the key level it is to be blocked at. `pending/` is
  * intermediate data, but it carries `schemaVersion` and the provenance of the record that the
  * member came from (restamped with the J05 run ID and policy version), like every other output
  * (P4-13, item 11).
  */
final case class BlockEntry(
    schemaVersion: Int,
    kind: String,
    level: Int,
    member: BlockMember,
    provenance: Provenance
)

object BlockEntry {
  implicit val rw: ReadWriter[BlockEntry] = macroRW
}

/** A bounded block: 2 to `maxBlockSize` members that share one blocking key (J05 output, J06
  * input). Members are in byte order of their IDs.
  */
final case class BlockRecord(
    schemaVersion: Int,
    blockingKey: String,
    kind: String,
    level: Int,
    memberCount: Int,
    members: List[BlockMember],
    provenance: Provenance
)

object BlockRecord {
  implicit val rw: ReadWriter[BlockRecord] = macroRW
}

/** A member that could not be put in a bounded block (J05 oversize output). Nothing is dropped.
  * `reason` is `no_finer_key` (the record has no key at a finer level) or `last_level_oversize`
  * (the block is still above the cap at the finest level).
  */
final case class OversizeBlockMember(
    schemaVersion: Int,
    blockingKey: String,
    kind: String,
    level: Int,
    entityId: String,
    reason: String,
    provenance: Provenance
)

object OversizeBlockMember {
  implicit val rw: ReadWriter[OversizeBlockMember] = macroRW
}

/** One record per blocking group that was above `maxBlockSize` (J05 `oversize-block-summaries/`):
  * the group's size, how many members were re-keyed to a finer level and how many went to the
  * oversize output. `blockSize = rekeyedMembers + oversizeMembers`.
  */
final case class OversizeBlockSummary(
    schemaVersion: Int,
    blockingKey: String,
    kind: String,
    level: Int,
    blockSize: Long,
    rekeyedMembers: Long,
    oversizeMembers: Long,
    provenance: Provenance
)

object OversizeBlockSummary {
  implicit val rw: ReadWriter[OversizeBlockSummary] = macroRW
}

/** A summary of the J09 export, written once by the driver next to the export datasets. */
final case class ExportManifest(
    schemaVersion: Int,
    snapshot: String,
    runId: String,
    policyVersion: String,
    matchDecisionsIncluded: Boolean,
    datasets: List[ExportManifestEntry]
)

final case class ExportManifestEntry(
    dataset: String,
    directory: String,
    partitioning: String,
    records: Long,
    inputs: List[String]
)

object ExportManifestEntry {
  implicit val rw: ReadWriter[ExportManifestEntry] = macroRW
}

object ExportManifest {
  implicit val rw: ReadWriter[ExportManifest] = macroRW
}
