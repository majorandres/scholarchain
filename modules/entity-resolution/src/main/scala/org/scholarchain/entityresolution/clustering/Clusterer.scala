package org.scholarchain.entityresolution.clustering

import org.scholarchain.core.{ByteOrder, Ids, MatchPath, StableIds}
import org.scholarchain.entityresolution.model._

/** What the cannot-link rules and the canonical ID need to know about one node. `ids` holds the
  * authoritative identifiers in three classes. For a researcher cluster they are the dblp homepage,
  * ORCID and OpenAlex author IDs. For a work cluster they are the DOIs, DBLP keys and OpenAlex work
  * IDs. `unit` is the mention's source work (a cluster may not hold two mentions of one work) or
  * the work's source dataset (a cluster may not hold two works of one source). `isEntity` is false
  * for a person node that is only an identifier holder (a dblp homepage).
  */
final case class NodeAttrs(
    kind: PairKind,
    id1: List[String],
    id2: List[String],
    id3: List[String],
    unit: Option[String],
    isEntity: Boolean
)

/** The merged state of a cluster. */
final case class ClusterData(
    kind: PairKind,
    id1: Set[String],
    id2: Set[String],
    id3: Set[String],
    units: Set[String],
    entities: Int,
    minEntity: Option[String]
)

/** An edge that would be a must-link. `score` orders the union; `tie` breaks equal scores by byte
  * order (the candidate ID). Exact-group edges have score 1.0 and a derived candidate ID.
  */
final case class Edge(
    score: Double,
    tie: String,
    a: Int,
    b: Int,
    path: MatchPath,
    decisionId: Option[String]
)

/** A must-link edge that was not merged because it would break a cannot-link (E7). */
final case class Demoted(edge: Edge, reason: String)

object Clusterer {

  /** `strongest` of a node that no merged edge touches. */
  val NoLink: Int = Int.MaxValue

  /** Ranks the paths from the strongest evidence to the weakest. */
  def rank(p: MatchPath): Int = p match {
    case MatchPath.ExactId                    => 0
    case MatchPath.DeterministicBibliographic => 1
    case MatchPath.Probabilistic              => 2
    case _                                    => 3
  }

  def mergeData(x: ClusterData, y: ClusterData): ClusterData =
    ClusterData(
      x.kind,
      x.id1 ++ y.id1,
      x.id2 ++ y.id2,
      x.id3 ++ y.id3,
      if (x.units.size >= y.units.size) x.units ++ y.units else y.units ++ x.units,
      x.entities + y.entities,
      (x.minEntity.toList ++ y.minEntity.toList).sorted(ByteOrder.ordering).headOption
    )

  /** The cannot-link that the union of two clusters would break, if any (E7):
    *   - researchers: two different dblp homepages, two different ORCIDs, two different OpenAlex
    *     author IDs, or two mentions of the same source work;
    *   - works: two different DOIs, DBLP keys or OpenAlex IDs, or two works of one source.
    */
  def cannotLink(
      x: ClusterData,
      y: ClusterData,
      openAlexAuthorWithinWorkOnly: Boolean = false
  ): Option[String] = {
    val m = mergeData(x, y)
    val (n1, n2, n3) = x.kind match {
      case PairKind.Researcher => ("two_dblp_homepages", "two_orcids", "two_openalex_author_ids")
      case PairKind.Work       => ("two_dois", "two_dblp_keys", "two_openalex_work_ids")
    }
    // P5-5: OpenAlex author IDs are algorithmic clusters. Two of them block a merge only inside one
    // work, which the `same_source_work` rule below already covers (each OpenAlex author ID of a
    // work is its own mention), so the researcher rule on them is dropped.
    val skipId3 = openAlexAuthorWithinWorkOnly && x.kind == PairKind.Researcher
    if (m.id1.size > 1) Some(n1)
    else if (m.id2.size > 1) Some(n2)
    else if (!skipId3 && m.id3.size > 1) Some(n3)
    else if (m.units.size < x.units.size + y.units.size)
      Some(
        if (x.kind == PairKind.Researcher) "same_source_work" else "same_source_dataset"
      )
    else None
  }

  /** The E7 canonical ID of a cluster. Researchers: dblp homepage, else ORCID, else OpenAlex author
    * ID, else the hashed ID of the smallest member mention. Works: DOI, else DBLP key, else
    * OpenAlex ID, else the smallest member work ID.
    */
  def canonical(d: ClusterData, policyVersion: String): String =
    canonical(d, policyVersion, NotShared)

  /** `shared` is true for an identifier that two or more clusters hold. */
  val NotShared: String => Boolean = _ => false

  /** The identifiers a cluster could be named by, in the E7 order: the first class, then the
    * second, then the third, each sorted.
    */
  def claims(d: ClusterData): List[String] =
    d.id1.toList.sorted ++ d.id2.toList.sorted ++ d.id3.toList.sorted

  /** Every identifier the cluster holds, in no particular order, for counting claimants. */
  def claimedIds(d: ClusterData): Iterator[String] =
    d.id1.iterator ++ d.id2.iterator ++ d.id3.iterator

  /** P5-18: whether the identifier that the E7 order would pick first is shared with another
    * cluster, so that this cluster must not take it.
    */
  def displaced(d: ClusterData, shared: String => Boolean): Boolean =
    claims(d).headOption.exists(shared)

  /** The E7 canonical ID of a cluster, with the P5-18 rule: an identifier that another cluster also
    * holds is skipped, so two clusters that clustering keeps apart never get the same ID. A cluster
    * takes the first identifier of the order that no other cluster holds. With none left it takes
    * the fallback: the hashed ID of its smallest member mention (researchers) or its smallest
    * member work ID (works). Both fallbacks name one member, so two clusters never take the same
    * fallback. For works the fallback can still be an identifier that another cluster holds (a
    * Crossref work `doi:X` whose DOI a kept-apart cluster also holds): it is still unique to this
    * cluster, because no other cluster may take a shared identifier (P5-22, review finding 7b).
    */
  def canonical(d: ClusterData, policyVersion: String, shared: String => Boolean): String =
    claims(d).find(id => !shared(id)).getOrElse {
      d.kind match {
        case PairKind.Researcher =>
          StableIds.researcherIdFromIdentity(policyVersion, d.minEntity.toList)
        case PairKind.Work =>
          d.minEntity.getOrElse(throw new IllegalStateException("empty work cluster"))
      }
    }

  def single(id: String, a: NodeAttrs): ClusterData =
    ClusterData(
      a.kind,
      a.id1.toSet,
      a.id2.toSet,
      a.id3.toSet,
      a.unit.toSet,
      if (a.isEntity) 1 else 0,
      if (a.isEntity) Some(id) else None
    )

  /** Attributes of a node from its ID and, for a mention or work, its record. */
  def attrsOf(
      id: String,
      mention: Option[MentionRec],
      work: Option[WorkRec]
  ): NodeAttrs =
    if (Ids.isMentionId(id)) {
      val ids = mention.map(_.externalIds).getOrElse(Nil)
      NodeAttrs(
        PairKind.Researcher,
        Identity.dblpPersons(ids),
        Identity.orcids(ids),
        Identity.openAlexAuthors(ids),
        mention.map(_.workId),
        isEntity = true
      )
    } else if (Ids.isWorkId(id)) {
      val ids = id :: work.map(_.externalIds).getOrElse(Nil)
      NodeAttrs(
        PairKind.Work,
        Identity.dois(ids),
        Identity.dblpKeys(ids),
        Identity.openAlexWorks(ids),
        work.map(_.source.wire),
        isEntity = true
      )
    } else
      NodeAttrs(
        PairKind.Researcher,
        Identity.dblpPersons(List(id)),
        Identity.orcids(List(id)),
        Identity.openAlexAuthors(List(id)),
        None,
        isEntity = false
      )
}

/** The result of one clustering: the union-find over node indices and the per-node facts. */
final class ClusterResult(
    val uf: UnionFind,
    val data: Array[ClusterData],
    val strongest: Array[Int],
    val decisions: Array[List[String]],
    val demoted: List[Demoted],
    val mergedEdges: Long
) {
  def clusterOf(i: Int): ClusterData = data(uf.find(i))
}

/** Deterministic clustering with cannot-links (E7). Edges are unioned by descending score, equal
  * scores by candidate ID in byte order. An edge that would break a cannot-link becomes a demotion
  * (a CONFLICT output) and is not merged. An edge inside a cluster is merged trivially.
  */
final class Clusterer(
    index: IdIndex,
    attrs: String => NodeAttrs,
    openAlexAuthorWithinWorkOnly: Boolean = false
) {

  def run(edges: Seq[Edge]): ClusterResult = {
    val n = index.size
    val uf = new UnionFind
    uf.ensure(n)
    val data = new Array[ClusterData](n)
    val strongest = Array.fill(n)(Clusterer.NoLink)
    val decisions = Array.fill[List[String]](n)(Nil)
    def init(i: Int): Unit =
      if (data(i) == null) data(i) = Clusterer.single(index.name(i), attrs(index.name(i)))

    val ordered = edges.sortWith { (x, y) =>
      if (x.score != y.score) x.score > y.score else ByteOrder.compare(x.tie, y.tie) < 0
    }
    val demoted = List.newBuilder[Demoted]
    var merged = 0L
    ordered.foreach { e =>
      init(e.a)
      init(e.b)
      val ra = uf.find(e.a)
      val rb = uf.find(e.b)
      val verdict =
        if (ra == rb) None
        else Clusterer.cannotLink(data(ra), data(rb), openAlexAuthorWithinWorkOnly)
      verdict match {
        case Some(reason) => demoted += Demoted(e, reason)
        case None         =>
          if (ra != rb) {
            val m = Clusterer.mergeData(data(ra), data(rb))
            val root = uf.union(ra, rb)
            data(root) = m
          }
          merged += 1
          val r = Clusterer.rank(e.path)
          strongest(e.a) = math.min(strongest(e.a), r)
          strongest(e.b) = math.min(strongest(e.b), r)
          e.decisionId.foreach { d =>
            decisions(e.a) = d :: decisions(e.a)
            decisions(e.b) = d :: decisions(e.b)
          }
      }
    }
    new ClusterResult(uf, data, strongest, decisions, demoted.result(), merged)
  }
}
