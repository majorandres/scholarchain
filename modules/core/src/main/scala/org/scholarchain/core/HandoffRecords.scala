package org.scholarchain.core

import upickle.default.{macroRW, ReadWriter}

/*
 * Records handed from Hadoop (Phase 4) to entity resolution (Phase 5), Spark (Phase 6) and the
 * loaders. Wire contract: schema version 1 (SchemaVersions.Records), same encoding rules as
 * Records.scala. Every record carries provenance.
 *
 *   - Mention-level publication teams: MentionTeam, TeamMember, AuthorPaperRecord (J07).
 *   - Exact identifier links: IdentifierIndexEntry, GroupMember, ExactIdentifierGroup,
 *     OversizeGroupMember (J03, J04).
 *   - Source-field carriers for the Spark export (J09): SourceRecordDetails, WorkTopicLink,
 *     AffiliationLink, WorkLink. Topic, Institution and Venue reuse the existing records.
 */

/** One author of a team: the 0-based position in the author sequence, the mention ID and the name
  * as printed.
  */
final case class TeamMember(position: Int, mentionId: String, rawName: String)

object TeamMember {
  implicit val rw: ReadWriter[TeamMember] = macroRW
  implicit val validator: Validator[TeamMember] = new Validator[TeamMember] {
    def validate(r: TeamMember): List[String] = Checks.all(
      Checks.nonNegative("position", r.position),
      Checks.idCheck("mentionId", r.mentionId, Ids.isMentionId),
      Checks.nonEmpty("rawName", r.rawName)
    )
  }
}

/** The ordered author mentions of one retained work (J07 output), before identity resolution.
  * Unlike [[PublicationTeam]], which holds sorted researcher IDs after resolution, `members` keeps
  * the author order: positions strictly increase and mention IDs are distinct. `teamSize` equals
  * the number of members. A work with no author has an empty team. `oversize` is true when
  * `teamSize` exceeds the configured `hadoop.maxTeamSize`: the team is still written, only its pair
  * expansion goes to the oversize output.
  */
final case class MentionTeam(
    schemaVersion: Int,
    workId: String,
    year: Option[Int],
    teamSize: Int,
    oversize: Boolean,
    members: List[TeamMember],
    provenance: Provenance
)

object MentionTeam {
  implicit val rw: ReadWriter[MentionTeam] = macroRW
  implicit val validator: Validator[MentionTeam] = new Validator[MentionTeam] {
    def validate(r: MentionTeam): List[String] = Checks.all(
      Checks.schema(r.schemaVersion),
      Checks.idCheck("workId", r.workId, Ids.isWorkId),
      Checks.nonNegative("teamSize", r.teamSize),
      if (r.teamSize == r.members.size) Nil
      else List("teamSize " + r.teamSize + " does not equal the member count " + r.members.size),
      Checks.each("members", r.members),
      if (r.members.map(_.position).sliding(2).forall(w => w.size < 2 || w(0) < w(1))) Nil
      else List("member positions must strictly increase (author order)"),
      Checks.unique("members.mentionId", r.members.map(_.mentionId)),
      Checks.nested("provenance", r.provenance)
    )
  }
}

/** One author-paper record keyed by (mentionId, workId) (J07 output): the mention's position in the
  * team, the team size, the work's year and venue, and the normalized name. It is the mention-level
  * counterpart of [[AuthorshipRecord]], which needs a resolved researcher.
  */
final case class AuthorPaperRecord(
    schemaVersion: Int,
    mentionId: String,
    workId: String,
    position: Int,
    teamSize: Int,
    year: Option[Int],
    venueId: Option[String],
    normalizedName: String,
    provenance: Provenance
)

object AuthorPaperRecord {
  implicit val rw: ReadWriter[AuthorPaperRecord] = macroRW
  implicit val validator: Validator[AuthorPaperRecord] = new Validator[AuthorPaperRecord] {
    def validate(r: AuthorPaperRecord): List[String] = Checks.all(
      Checks.schema(r.schemaVersion),
      Checks.idCheck("mentionId", r.mentionId, Ids.isMentionId),
      Checks.idCheck("workId", r.workId, Ids.isWorkId),
      Checks.nonNegative("position", r.position),
      Checks.positive("teamSize", r.teamSize),
      r.venueId.toList.flatMap(v => Checks.idCheck("venueId", v, Ids.isVenueId)),
      Checks.nonEmpty("normalizedName", r.normalizedName),
      Checks.nested("provenance", r.provenance)
    )
  }
}

/** Shared rules of the exact-identifier records. */
private[core] object ExactIdentifierRules {

  /** The key is `<namespace>:<value>` in a known namespace. */
  def key(name: String, namespace: String, identifierKey: String): List[String] =
    Checks.all(
      if (Ids.IdentifierNamespaces.contains(namespace)) Nil
      else
        List("namespace " + namespace + " is not one of " + Ids.IdentifierNamespaces.mkString(",")),
      if (
        identifierKey != null && identifierKey.startsWith(namespace + ":") &&
        identifierKey.length > namespace.length + 1
      ) Nil
      else List(name + " must be '" + namespace + ":<value>', got " + identifierKey),
      // Phase 5 namespaces (E5): the value must already be in canonical form
      if (Ids.Phase5Namespaces.contains(namespace) && !Ids.isCanonicalPhase5Key(identifierKey))
        List(name + " is not a canonical " + namespace + " key: " + identifierKey)
      else Nil
    )

  /** The entity ID must be of its kind. */
  def entity(name: String, kind: EntityKind, id: String): List[String] =
    Checks.idCheck(name + " (" + kind.wire + ")", id, Ids.isEntityId(kind, _))

  /** The sort key of a group member: kind wire, U+0000, entity ID (byte order). */
  def memberKey(kind: EntityKind, id: String): String = kind.wire + "\u0000" + id
}

/** One (identifier, entity) pair (J03 output, J04 input). `entityKind` is WORK, MENTION or
  * RESEARCHER; `entityId` is the work, mention or researcher ID. `entityExternalIds` is the full
  * authoritative identifier set of the entity (work IDs for a work, researcher IDs for a mention or
  * researcher), so a reader can see conflicting authoritative IDs. The same shape links works (a
  * DOI shared by DBLP, OpenAlex and Crossref works) and people (an ORCID, a dblp homepage key).
  */
final case class IdentifierIndexEntry(
    schemaVersion: Int,
    identifierKey: String,
    namespace: String,
    entityKind: EntityKind,
    entityId: String,
    entityExternalIds: List[String],
    provenance: Provenance
)

object IdentifierIndexEntry {
  implicit val rw: ReadWriter[IdentifierIndexEntry] = macroRW
  implicit val validator: Validator[IdentifierIndexEntry] = new Validator[IdentifierIndexEntry] {
    def validate(r: IdentifierIndexEntry): List[String] = Checks.all(
      Checks.schema(r.schemaVersion),
      ExactIdentifierRules.key("identifierKey", r.namespace, r.identifierKey),
      ExactIdentifierRules.entity("entityId", r.entityKind, r.entityId),
      Checks.idsCheck(
        "entityExternalIds",
        r.entityExternalIds,
        Ids.isEntityId(
          if (r.entityKind == EntityKind.WorkEntity) EntityKind.WorkEntity
          else EntityKind.ResearcherEntity,
          _
        )
      ),
      Checks.nested("provenance", r.provenance)
    )
  }
}

/** A member of an exact-identifier group. */
final case class GroupMember(entityKind: EntityKind, entityId: String)

object GroupMember {
  implicit val rw: ReadWriter[GroupMember] = macroRW
  implicit val validator: Validator[GroupMember] = new Validator[GroupMember] {
    def validate(r: GroupMember): List[String] =
      ExactIdentifierRules.entity("entityId", r.entityKind, r.entityId)
  }
}

/** The entities that share one exact identifier (J04 output). Members are in byte order of (kind
  * wire, U+0000, ID), distinct, at least two. `memberCount` is the full count and `truncated` is
  * true exactly when it exceeds `members.size` (the rest are [[OversizeGroupMember]] records).
  *
  * `conflictNamespaces` is empty for an exact match. For an exact conflict it lists, sorted, the
  * identifier namespaces in which two members of one kind hold disjoint, non-empty values. A
  * conflict group is evidence of a clash, never a merge: no stage may merge its members on the
  * shared identifier alone (CLAUDE.md, entity resolution). Test with [[isConflict]]; only a group
  * that is neither a conflict nor truncated is a complete exact match.
  */
final case class ExactIdentifierGroup(
    schemaVersion: Int,
    identifierKey: String,
    namespace: String,
    members: List[GroupMember],
    memberCount: Int,
    truncated: Boolean,
    sourceDatasets: List[SourceType],
    conflictNamespaces: List[String],
    provenance: Provenance
) {
  def isConflict: Boolean = conflictNamespaces.nonEmpty
}

object ExactIdentifierGroup {
  implicit val rw: ReadWriter[ExactIdentifierGroup] = macroRW
  implicit val validator: Validator[ExactIdentifierGroup] = new Validator[ExactIdentifierGroup] {
    def validate(r: ExactIdentifierGroup): List[String] = {
      val keys = r.members.map(m => ExactIdentifierRules.memberKey(m.entityKind, m.entityId))
      Checks.all(
        Checks.schema(r.schemaVersion),
        ExactIdentifierRules.key("identifierKey", r.namespace, r.identifierKey),
        if (r.members.size >= 2) Nil
        else List("a group needs at least two members, got " + r.members.size),
        Checks.each("members", r.members),
        if (keys == ByteOrder.sortedDistinct(keys)) Nil
        else List("members must be distinct and sorted by byte order of (kind, entityId)"),
        if (r.memberCount >= r.members.size) Nil
        else List("memberCount " + r.memberCount + " is below the member count " + r.members.size),
        if (r.truncated == (r.memberCount > r.members.size)) Nil
        else List("truncated must be true exactly when memberCount exceeds the listed members"),
        if (r.sourceDatasets.nonEmpty) Nil else List("sourceDatasets must not be empty"),
        if (r.sourceDatasets.distinct.size == r.sourceDatasets.size) Nil
        else List("sourceDatasets must not contain duplicates"),
        r.conflictNamespaces.flatMap(n =>
          if (Ids.IdentifierNamespaces.contains(n)) Nil
          else List("conflictNamespaces has unknown namespace " + n)
        ),
        if (r.conflictNamespaces == ByteOrder.sortedDistinct(r.conflictNamespaces)) Nil
        else List("conflictNamespaces must be sorted and distinct"),
        Checks.nested("provenance", r.provenance)
      )
    }
  }
}

/** A group member beyond `hadoop.maxBlockSize` (J04 oversize output). Nothing is dropped. */
final case class OversizeGroupMember(
    schemaVersion: Int,
    identifierKey: String,
    entityKind: EntityKind,
    entityId: String,
    provenance: Provenance
)

object OversizeGroupMember {
  implicit val rw: ReadWriter[OversizeGroupMember] = macroRW
  implicit val validator: Validator[OversizeGroupMember] = new Validator[OversizeGroupMember] {
    def validate(r: OversizeGroupMember): List[String] = Checks.all(
      Checks.schema(r.schemaVersion),
      Checks.nonEmpty("identifierKey", r.identifierKey),
      ExactIdentifierRules.entity("entityId", r.entityKind, r.entityId),
      Checks.nested("provenance", r.provenance)
    )
  }
}

/** The source fields of one source record that the core entity records do not carry, for the Spark
  * export (J09): for DBLP pages, volume, publisher, editors and note text; for OpenAlex counts and
  * source IDs; for Crossref ISSN, publisher and counts; for ORCID affiliation names. `fields` maps
  * a field name to its values. The authors are not repeated here (they are [[AuthorMention]]).
  *
  * Privacy rule (Phase 3, dataset-manifest privacy_notes): abstracts are copyrighted text and raw
  * affiliation strings are personal data, and neither may reach anything bound for S3. The
  * validator therefore rejects a field name that contains `abstract` or `raw_affiliation`
  * (case-insensitive, so `abstract`, `abstract_inverted_index` and `raw_affiliation_strings` are
  * all refused). Abstracts stay only in the gitignored local cache. Topics, institutions and
  * identifiers travel as typed records ([[WorkTopicLink]], [[AffiliationLink]], [[WorkLink]]), not
  * here.
  */
final case class SourceRecordDetails(
    schemaVersion: Int,
    recordKey: String,
    recordType: String,
    mdate: Option[String],
    publtype: Option[String],
    fields: Map[String, List[String]],
    provenance: Provenance
)

object SourceRecordDetails {
  implicit val rw: ReadWriter[SourceRecordDetails] = macroRW

  /** Lower-case markers a field name must not contain. */
  val ForbiddenFieldMarkers: List[String] = List("abstract", "raw_affiliation")

  implicit val validator: Validator[SourceRecordDetails] = new Validator[SourceRecordDetails] {
    def validate(r: SourceRecordDetails): List[String] = Checks.all(
      Checks.schema(r.schemaVersion),
      Checks.nonEmpty("recordKey", r.recordKey),
      Checks.nonEmpty("recordType", r.recordType),
      r.fields.toList.sortBy(_._1).flatMap { case (k, vs) =>
        val lower = k.toLowerCase(java.util.Locale.ROOT)
        Checks.all(
          Checks.nonEmpty("field name", k),
          ForbiddenFieldMarkers.filter(lower.contains).map { m =>
            "field " + k + " is not allowed: '" + m + "' fields must not be carried"
          },
          if (vs.forall(v => v != null && v.trim.nonEmpty)) Nil
          else List("field " + k + " has a blank value")
        )
      },
      Checks.nested("provenance", r.provenance)
    )
  }
}

/** Work to topic link (OpenAlex topics and concepts). `topicId` is an `openalex:T...` ID or an
  * `sc-topic` ID; the [[Topic]] record carries the label. `score` is the source's relevance score
  * when it gives one.
  */
final case class WorkTopicLink(
    schemaVersion: Int,
    workId: String,
    topicId: String,
    score: Option[Double],
    provenance: Provenance
)

object WorkTopicLink {
  implicit val rw: ReadWriter[WorkTopicLink] = macroRW
  implicit val validator: Validator[WorkTopicLink] = new Validator[WorkTopicLink] {
    def validate(r: WorkTopicLink): List[String] = Checks.all(
      Checks.schema(r.schemaVersion),
      Checks.idCheck("workId", r.workId, Ids.isWorkId),
      Checks.idCheck("topicId", r.topicId, Ids.isTopicId),
      r.score.toList.flatMap(s => Checks.finiteNonNegative("score", s)),
      Checks.nested("provenance", r.provenance)
    )
  }
}

/** Affiliation of an author to an institution. `subjectId` is a mention ID (an affiliation stated
  * on one work) or a researcher ID (an affiliation stated on a person record, such as ORCID).
  * `workId` is required for a mention and absent for a researcher. `institutionId` is an
  * `openalex:I...` ID or an `sc-institution` ID; the [[Institution]] record carries the name and
  * country. Raw affiliation strings are never carried (see [[SourceRecordDetails]]).
  */
final case class AffiliationLink(
    schemaVersion: Int,
    subjectId: String,
    workId: Option[String],
    institutionId: String,
    provenance: Provenance
)

object AffiliationLink {
  implicit val rw: ReadWriter[AffiliationLink] = macroRW
  implicit val validator: Validator[AffiliationLink] = new Validator[AffiliationLink] {
    def validate(r: AffiliationLink): List[String] = Checks.all(
      Checks.schema(r.schemaVersion),
      Checks.idCheck(
        "subjectId",
        r.subjectId,
        id => Ids.isMentionId(id) || Ids.isResearcherId(id)
      ),
      r.workId.toList.flatMap(w => Checks.idCheck("workId", w, Ids.isWorkId)),
      if (r.subjectId != null && Ids.isMentionId(r.subjectId) && r.workId.isEmpty)
        List("workId is required when subjectId is a mention")
      else Nil,
      if (r.subjectId != null && Ids.isResearcherId(r.subjectId) && r.workId.isDefined)
        List("workId must be absent when subjectId is a researcher")
      else Nil,
      Checks.idCheck("institutionId", r.institutionId, Ids.isInstitutionId),
      Checks.nested("provenance", r.provenance)
    )
  }
}

/** A work to external location link: an electronic edition (`ee`), a landing-page URL, or the key
  * of the parent record (`crossref`). `linkType` is a lower-case token (`ee`, `url`, `crossref`;
  * new tokens need no schema change). Authoritative work identifiers (DOI, OpenAlex ID, DBLP key)
  * are not links: they are in `WorkRecord.externalIds`.
  */
final case class WorkLink(
    schemaVersion: Int,
    workId: String,
    linkType: String,
    value: String,
    provenance: Provenance
)

object WorkLink {
  implicit val rw: ReadWriter[WorkLink] = macroRW
  implicit val validator: Validator[WorkLink] = new Validator[WorkLink] {
    def validate(r: WorkLink): List[String] = Checks.all(
      Checks.schema(r.schemaVersion),
      Checks.idCheck("workId", r.workId, Ids.isWorkId),
      if (r.linkType != null && r.linkType.matches("^[a-z][a-z0-9_]*$")) Nil
      else List("linkType must be a lower-case token, got " + r.linkType),
      Checks.nonEmpty("value", r.value),
      Checks.nested("provenance", r.provenance)
    )
  }
}

/** The result of entity resolution for one author mention or one source work (Phase 5, E8): which
  * canonical entity it belongs to and how that was decided. Phase 6 reads it to build the graph.
  * One record per mention and per source work, every one of them (nothing is dropped): an entity
  * with no accepted link, or never compared, is its own canonical entity.
  *
  *   - `entityId`: a mention ID or a work ID. A researcher ID is already canonical and has no
  *     assignment.
  *   - `canonicalId`: a researcher ID when `entityId` is a mention, a work ID when it is a work.
  *     Chosen by E7: researchers by dblp homepage, ORCID, OpenAlex author ID, else
  *     `StableIds.researcherIdFromIdentity`; works by DOI, DBLP key, OpenAlex ID, else
  *     `StableIds.workIdFallback`.
  *   - `matchPath`: see [[MatchPath]]. `singleton`, `oversize_block_not_compared` and
  *     `missing_blocking_key` mean no link was accepted, so `clusterSize` is 1 and `decisionIds` is
  *     empty. `deterministic_bibliographic` applies to mentions only.
  *   - `clusterSize`: members of the canonical cluster, this entity included (at least 1).
  *   - `decisionIds`: the `sc-decision` IDs of the accepted decisions that link it, sorted and
  *     distinct. May be empty on `exact_id` (a group is not a decision).
  *   - `reasons`: short free-text notes, for example why an entity was left apart; no blank entry.
  *   - `policyVersion`: the entity-resolution policy version (`er-policy-v1`). Must equal
  *     `provenance.policyVersion`, so the two cannot disagree.
  */
final case class EntityAssignment(
    schemaVersion: Int,
    entityId: String,
    canonicalId: String,
    matchPath: MatchPath,
    clusterSize: Int,
    decisionIds: List[String],
    reasons: List[String],
    policyVersion: String,
    provenance: Provenance
)

object EntityAssignment {
  implicit val rw: ReadWriter[EntityAssignment] = macroRW
  implicit val validator: Validator[EntityAssignment] = new Validator[EntityAssignment] {
    def validate(r: EntityAssignment): List[String] = {
      val kind = Ids.entityKindOf(r.entityId)
      val noLink = r.matchPath == MatchPath.Singleton || r.matchPath.neverCompared
      Checks.all(
        Checks.schema(r.schemaVersion),
        kind match {
          case Some(EntityKind.MentionEntity) =>
            Checks.idCheck("canonicalId (researcher)", r.canonicalId, Ids.isResearcherId)
          case Some(EntityKind.WorkEntity) =>
            Checks.idCheck("canonicalId (work)", r.canonicalId, Ids.isWorkId)
          case _ =>
            List("entityId must be a mention ID or a work ID, got " + r.entityId)
        },
        Checks.positive("clusterSize", r.clusterSize),
        if (noLink && r.clusterSize != 1)
          List("a " + r.matchPath.wire + " assignment must have clusterSize 1")
        else Nil,
        if (noLink && r.decisionIds.nonEmpty)
          List("a " + r.matchPath.wire + " assignment must have no decisionIds")
        else Nil,
        if (
          r.matchPath == MatchPath.DeterministicBibliographic && kind != Some(
            EntityKind.MentionEntity
          )
        )
          List("deterministic_bibliographic applies to mentions only")
        else Nil,
        Checks.idsCheck("decisionIds", r.decisionIds, Ids.isHashed("sc-decision", _)),
        if (r.decisionIds == ByteOrder.sortedDistinct(r.decisionIds)) Nil
        else List("decisionIds must be sorted by byte order and distinct"),
        r.reasons.flatMap(x => Checks.nonEmpty("reasons entry", x)),
        Checks.nonEmpty("policyVersion", r.policyVersion),
        if (r.provenance != null && r.policyVersion == r.provenance.policyVersion) Nil
        else List("policyVersion must equal provenance.policyVersion"),
        Checks.nested("provenance", r.provenance)
      )
    }
  }
}
