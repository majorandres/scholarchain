package org.scholarchain.entityresolution.exact

import java.nio.file.Path

import org.scholarchain.core._
import org.scholarchain.entityresolution.io.{Chain, JsonLines}
import org.scholarchain.entityresolution.keys.Names
import org.scholarchain.entityresolution.model._
import org.scholarchain.entityresolution.policy.PolicyFile

import scala.collection.mutable

/** A conflict or truncated exact group, with the members that J04 evicted to `oversize-groups/`
  * (`extra`). Neither kind is ever a merge (P4-1, P4-20).
  */
final case class GroupInfo(
    key: String,
    namespace: String,
    members: Vector[GroupMember],
    extra: Vector[GroupMember],
    memberCount: Int,
    truncated: Boolean,
    conflictNamespaces: List[String],
    snapshot: String
) {
  def isConflict: Boolean = conflictNamespaces.nonEmpty

  /** All known members of one kind, in byte order of the ID. */
  def membersOf(kind: EntityKind): Vector[String] =
    (members ++ extra)
      .filter(_.entityKind == kind)
      .map(_.entityId)
      .distinct
      .sorted(ByteOrder.ordering)
}

/** One must-link edge of a complete exact group: a star from the group's smallest member. */
final case class ExactEdge(a: Int, b: Int, tie: String, groupKey: String)

/** The suspect-identifier guard (P5-6). A complete ORCID or OpenAlex-author exact group whose
  * mention members span more than `maxFamilyNameKeys` distinct family-name keys is not trusted.
  * `familyKeyOf` gives the family-name key of a mention ID (None when it has no name); it is a
  * function so that the guard needs no table and tests can pass any names.
  */
final case class SuspectGuard(maxFamilyNameKeys: Int, familyKeyOf: String => Option[String]) {

  /** The groups the guard looks at: the ORCID groups and the OpenAlex author groups. */
  def covers(g: ExactIdentifierGroup): Boolean =
    g.namespace == "orcid" || (g.namespace == "openalex" && Identity.isOpenAlexAuthor(
      g.identifierKey
    ))

  /** The distinct family-name keys of the mention members. */
  def familyKeys(g: ExactIdentifierGroup): Set[String] =
    g.members
      .filter(_.entityKind == EntityKind.MentionEntity)
      .flatMap(m => familyKeyOf(m.entityId))
      .toSet

  def isSuspect(g: ExactIdentifierGroup): Boolean =
    covers(g) && familyKeys(g).size > maxFamilyNameKeys
}

/** The exact-identifier evidence of E6 path 1. Only complete groups (`exact-matches/`) are
  * must-link. Conflict and truncated groups are kept apart and never merged. A suspect group (P5-6)
  * is a complete group that the guard does not trust: it gives no must-link and its members are
  * UNRESOLVED.
  */
final class ExactLinks {
  val index = new IdIndex
  val uf = new UnionFind
  val edges = mutable.ArrayBuffer.empty[ExactEdge]
  val conflictGroups = mutable.ArrayBuffer.empty[GroupInfo]
  val truncatedGroups = mutable.ArrayBuffer.empty[GroupInfo]
  val suspectGroups = mutable.ArrayBuffer.empty[GroupInfo]

  /** Works that two complete doi or arxiv groups declare to be one work (path 2 needs this). */
  val workIndex = new IdIndex
  val workUf = new UnionFind

  private val conflictOf = mutable.HashMap.empty[String, List[Int]]
  private val truncatedOf = mutable.HashMap.empty[String, List[Int]]
  private val suspectOf = mutable.HashMap.empty[String, List[Int]]

  /** The suspect group that holds both entities, if any. */
  def sharedSuspectGroup(a: String, b: String): Option[GroupInfo] =
    sharedSuspectIndex(a, b).map(suspectGroups(_))

  /** The position in `suspectGroups` of the first group that holds both entities. */
  def sharedSuspectIndex(a: String, b: String): Option[Int] = shared(suspectOf, a, b)

  /** Keys of the suspect groups that hold this entity. */
  def suspectKeys(id: String): List[String] =
    suspectOf.getOrElse(id, Nil).map(suspectGroups(_).key).distinct

  def sameExact(a: String, b: String): Boolean =
    (index.get(a), index.get(b)) match {
      case (Some(x), Some(y)) => uf.find(x) == uf.find(y)
      case _                  => false
    }

  /** The key of a conflict group that holds both entities, if any. */
  def sharedConflictGroup(a: String, b: String): Option[GroupInfo] =
    sharedConflictIndex(a, b).map(conflictGroups(_))

  def sharedTruncatedGroup(a: String, b: String): Option[GroupInfo] =
    sharedTruncatedIndex(a, b).map(truncatedGroups(_))

  /** The position in `conflictGroups` of the first group that holds both entities. */
  def sharedConflictIndex(a: String, b: String): Option[Int] = shared(conflictOf, a, b)

  /** The position in `truncatedGroups` of the first group that holds both entities. */
  def sharedTruncatedIndex(a: String, b: String): Option[Int] = shared(truncatedOf, a, b)

  private def shared(of: mutable.HashMap[String, List[Int]], a: String, b: String): Option[Int] =
    for {
      la <- of.get(a)
      lb <- of.get(b)
      common = la.filter(lb.contains)
      if common.nonEmpty
    } yield common.min

  /** Keys of the truncated groups that hold this entity (listed or evicted). */
  def truncatedKeys(id: String): List[String] =
    truncatedOf.getOrElse(id, Nil).map(truncatedGroups(_).key).distinct

  /** Keys of the conflict groups that hold this entity (listed or evicted). */
  def conflictKeys(id: String): List[String] =
    conflictOf.getOrElse(id, Nil).map(conflictGroups(_).key).distinct

  def sameWork(a: String, b: String): Boolean =
    a == b || ((workIndex.get(a), workIndex.get(b)) match {
      case (Some(x), Some(y)) => workUf.find(x) == workUf.find(y)
      case _                  => false
    })

  /** Works that sit in a work cluster of two or more works. */
  def multiWorkMembers: Set[String] = {
    val roots = mutable.HashMap.empty[Int, Int]
    (0 until workIndex.size).foreach(i =>
      roots.update(workUf.find(i), roots.getOrElse(workUf.find(i), 0) + 1)
    )
    (0 until workIndex.size).filter(i => roots(workUf.find(i)) > 1).map(workIndex.name).toSet
  }

  /** The member pairs of a conflict or truncated group, per entity kind and in byte order: all
    * pairs for at most 8 members, else a star from the smallest member. Each pair is a candidate
    * for a CONFLICT or UNRESOLVED decision. Evicted members are included.
    */
  def groupPairs(g: GroupInfo): List[(String, String)] =
    List(EntityKind.MentionEntity, EntityKind.ResearcherEntity, EntityKind.WorkEntity).flatMap {
      kind =>
        val ms = g.membersOf(kind)
        if (ms.size < 2) Nil
        else if (ms.size <= 8)
          (for (i <- ms.indices; j <- (i + 1) until ms.size) yield (ms(i), ms(j))).toList
        else ms.tail.map(m => (ms.head, m)).toList
    }

  private def register(
      of: mutable.HashMap[String, List[Int]],
      pos: Int,
      g: GroupInfo
  ): Unit =
    (g.members ++ g.extra).foreach(m => of.update(m.entityId, pos :: of.getOrElse(m.entityId, Nil)))

  /** Loads the four J04 directories. Counts every group and member, by namespace. */
  def load(
      matches: Iterable[Path],
      conflicts: Iterable[Path],
      truncated: Iterable[Path],
      oversize: Iterable[Path],
      counters: Counters,
      guard: Option[SuspectGuard] = None,
      openAlexOnlyConflictIsComplete: Boolean = false
  ): Unit = {
    def completeGroup(g: ExactIdentifierGroup): Unit = {
      counters.inc("exact.complete.groups." + g.namespace)
      counters.inc("exact.complete.members." + g.namespace, g.members.size.toLong)
      if (guard.exists(_.covers(g))) counters.inc("exact.guard.checked_groups")
      if (guard.exists(_.isSuspect(g))) {
        counters.inc("exact.suspect.groups." + g.namespace)
        counters.inc("exact.suspect.members." + g.namespace, g.members.size.toLong)
        addSuspect(g)
      } else addComplete(g)
    }
    JsonLines.foreachLine(matches) { line =>
      Wire.read[ExactIdentifierGroup](line) match {
        case Right(g) if !g.isConflict && !g.truncated => completeGroup(g)
        case Right(g)                                  =>
          // an exact-matches line that is a conflict or truncated is a Hadoop contract breach
          counters.inc("exact.misplaced.groups")
          addIncomplete(g, conflict = g.isConflict)
        case Left(_) => counters.inc("invalid.exact-matches")
      }
    }
    JsonLines.foreachLine(conflicts) { line =>
      Wire.read[ExactIdentifierGroup](line) match {
        case Right(g) if openAlexOnlyConflictIsComplete && ExactLinks.isOpenAlexOnlyConflict(g) =>
          // P5-10: OpenAlex split one author; the group is complete evidence, not a conflict
          counters.inc("exact.openalex_only_conflict.groups")
          counters.inc("exact.openalex_only_conflict.members", g.members.size.toLong)
          completeGroup(g)
        case Right(g) =>
          counters.inc("exact.conflict.groups." + g.namespace)
          counters.inc("exact.conflict.members." + g.namespace, g.memberCount.toLong)
          addIncomplete(g, conflict = true)
        case Left(_) => counters.inc("invalid.exact-conflicts")
      }
    }
    JsonLines.foreachLine(truncated) { line =>
      Wire.read[ExactIdentifierGroup](line) match {
        case Right(g) =>
          counters.inc("exact.truncated.groups." + g.namespace)
          counters.inc("exact.truncated.members." + g.namespace, g.memberCount.toLong)
          addIncomplete(g, conflict = g.isConflict)
        case Left(_) => counters.inc("invalid.exact-truncated")
      }
    }
    // evicted members of conflict and truncated groups
    val byKey = mutable.HashMap.empty[String, mutable.ArrayBuffer[GroupMember]]
    JsonLines.foreachLine(oversize) { line =>
      Wire.read[OversizeGroupMember](line) match {
        case Right(o) =>
          byKey.getOrElseUpdate(o.identifierKey, mutable.ArrayBuffer.empty) +=
            GroupMember(o.entityKind, o.entityId)
          counters.inc("exact.oversize.members")
        case Left(_) => counters.inc("invalid.oversize-groups")
      }
    }
    attachExtras(conflictGroups, conflictOf, byKey, counters)
    attachExtras(truncatedGroups, truncatedOf, byKey, counters)
    val known = (conflictGroups ++ truncatedGroups).map(_.key).toSet
    byKey.keys.foreach(k => if (!known.contains(k)) counters.inc("exact.oversize.groups-unknown"))
  }

  private def attachExtras(
      groups: mutable.ArrayBuffer[GroupInfo],
      of: mutable.HashMap[String, List[Int]],
      byKey: mutable.HashMap[String, mutable.ArrayBuffer[GroupMember]],
      counters: Counters
  ): Unit =
    groups.indices.foreach { i =>
      val g = groups(i)
      byKey.get(g.key).foreach { ex =>
        val listed = g.members.map(_.entityId).toSet
        val extra = ex.toVector.filterNot(m => listed.contains(m.entityId)).distinct
        groups(i) = g.copy(extra = extra)
        extra.foreach(m => of.update(m.entityId, i :: of.getOrElse(m.entityId, Nil)))
        counters.inc("exact.evicted.members." + g.namespace, extra.size.toLong)
      }
    }

  private def addIncomplete(g: ExactIdentifierGroup, conflict: Boolean): Unit = {
    val info = GroupInfo(
      g.identifierKey,
      g.namespace,
      g.members.toVector,
      Vector.empty,
      g.memberCount,
      g.truncated,
      g.conflictNamespaces,
      g.provenance.snapshot
    )
    val (buf, of) =
      if (conflict) (conflictGroups, conflictOf) else (truncatedGroups, truncatedOf)
    buf += info
    register(of, buf.size - 1, info)
  }

  /** A complete group that the guard does not trust: kept apart, no edge, no union. */
  private def addSuspect(g: ExactIdentifierGroup): Unit = {
    val info = GroupInfo(
      g.identifierKey,
      g.namespace,
      g.members.toVector,
      Vector.empty,
      g.memberCount,
      g.truncated,
      Nil,
      g.provenance.snapshot
    )
    suspectGroups += info
    register(suspectOf, suspectGroups.size - 1, info)
  }

  private def addComplete(g: ExactIdentifierGroup): Unit = {
    val ids = g.members.map(_.entityId)
    val head = index.idOf(ids.head)
    uf.ensure(index.size)
    ids.tail.foreach { m =>
      val i = index.idOf(m)
      uf.ensure(index.size)
      uf.union(head, i)
      edges += ExactEdge(
        head,
        i,
        StableIds.matchCandidateId(ids.head, m, ExactLinks.exactBlockingKey(g.identifierKey)),
        g.identifierKey
      )
    }
    if (g.namespace == "doi" || g.namespace == "arxiv") {
      val works = g.members.filter(_.entityKind == EntityKind.WorkEntity).map(_.entityId)
      if (works.size >= 2) {
        val h = workIndex.idOf(works.head)
        workUf.ensure(workIndex.size)
        works.tail.foreach { w =>
          val i = workIndex.idOf(w)
          workUf.ensure(workIndex.size)
          workUf.union(h, i)
        }
      }
    }
  }
}

object ExactLinks {

  /** The guard of P5-6 for a mention table: the family-name key of a mention is
    * `Names.parse(rawName).familyKey` from `entityResolutionKeys` (the dblp four-digit suffix is
    * not part of it). A mention with no family-name key adds nothing.
    */
  def guardFor(
      mentions: scala.collection.Map[String, MentionRec],
      maxFamilyNameKeys: Int
  ): SuspectGuard =
    SuspectGuard(
      maxFamilyNameKeys,
      id =>
        mentions
          .get(id)
          .map(m => Names.parse(m.rawName).familyKey)
          .filter(_.nonEmpty)
    )

  /** Loads the four J04 directories of a chain. The suspect-identifier guard is applied only when
    * the policy turns it on (`rules.suspectIdentifierGuard`); `maxFamilyNameKeys` is the core key
    * `entityResolution.maxFamilyNameKeysPerIdGroup`.
    */
  def loadChain(
      chain: Chain,
      mentions: scala.collection.Map[String, MentionRec],
      policy: PolicyFile,
      maxFamilyNameKeys: Int,
      counters: Counters
  ): ExactLinks = {
    val exact = new ExactLinks
    exact.load(
      chain.exactMatches,
      chain.exactConflicts,
      chain.exactTruncated,
      chain.oversizeGroups,
      counters,
      if (policy.rules.suspectIdentifierGuard) Some(guardFor(mentions, maxFamilyNameKeys))
      else None,
      policy.rules.openAlexOnlyConflictIsComplete
    )
    exact
  }

  /** P5-10: a conflict group that is not truncated and clashes only on OpenAlex author IDs. */
  def isOpenAlexOnlyConflict(g: ExactIdentifierGroup): Boolean =
    !g.truncated && g.conflictNamespaces.nonEmpty && g.conflictNamespaces.forall(_ == "openalex")

  /** The pseudo blocking key of a pair that an exact group links, used for its candidate ID. */
  def exactBlockingKey(identifierKey: String): String = "exact|" + identifierKey
}
