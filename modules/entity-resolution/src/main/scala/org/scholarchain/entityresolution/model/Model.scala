package org.scholarchain.entityresolution.model

import org.scholarchain.core.{EntityKind, Ids, SourceType}

import scala.collection.mutable

/** The two resolution problems, reported separately everywhere. Researcher resolution compares
  * author mentions; work resolution compares works.
  */
sealed trait PairKind {
  def label: String
}
object PairKind {
  case object Researcher extends PairKind { val label = "researcher" }
  case object Work extends PairKind { val label = "work" }

  val all: List[PairKind] = List(Researcher, Work)

  /** The pair kind an endpoint ID belongs to. A researcher-kind endpoint (a person ID) counts as
    * researcher resolution.
    */
  def of(id: String): Option[PairKind] = Ids.entityKindOf(id).map {
    case EntityKind.WorkEntity => Work
    case _                     => Researcher
  }
}

/** The compact view of one author mention that matching needs. Strings are source data. */
final case class MentionRec(
    id: String,
    workId: String,
    position: Int,
    rawName: String,
    source: SourceType,
    externalIds: List[String]
)

/** The compact view of one source work. */
final case class WorkRec(id: String, source: SourceType, externalIds: List[String])

/** Classification of authoritative identifiers (the E7 canonical order and the cannot-links). */
object Identity {

  def isOpenAlexAuthor(id: String): Boolean = id.matches("^openalex:A[0-9]{1,15}$")
  def isOpenAlexWork(id: String): Boolean = id.matches("^openalex:W[0-9]{1,15}$")

  /** dblp homepage IDs among `ids`, sorted and distinct. */
  def dblpPersons(ids: Iterable[String]): List[String] =
    ids.filter(Ids.isDblpResearcher).toList.distinct.sorted

  def orcids(ids: Iterable[String]): List[String] =
    ids.filter(Ids.isOrcid).toList.distinct.sorted

  def openAlexAuthors(ids: Iterable[String]): List[String] =
    ids.filter(isOpenAlexAuthor).toList.distinct.sorted

  def dois(ids: Iterable[String]): List[String] = ids.filter(Ids.isDoi).toList.distinct.sorted

  def dblpKeys(ids: Iterable[String]): List[String] =
    ids.filter(Ids.isDblpWork).toList.distinct.sorted

  def openAlexWorks(ids: Iterable[String]): List[String] =
    ids.filter(isOpenAlexWork).toList.distinct.sorted
}

/** Maps entity IDs to dense integers, so the union-find and the edge list use arrays of ints. */
final class IdIndex {
  private val byName = mutable.HashMap.empty[String, Int]
  private val names = mutable.ArrayBuffer.empty[String]

  def size: Int = names.size

  def get(id: String): Option[Int] = byName.get(id)

  def idOf(id: String): Int = byName.getOrElseUpdate(
    id, {
      names += id
      names.size - 1
    }
  )

  def name(i: Int): String = names(i)
}

/** Array-based union-find with path halving. Sizes grow with `ensure`. */
final class UnionFind {
  private var parent = new Array[Int](0)

  def ensure(n: Int): Unit =
    if (n > parent.length) {
      val grown = new Array[Int](math.max(n, parent.length * 2 + 16))
      System.arraycopy(parent, 0, grown, 0, parent.length)
      var i = parent.length
      while (i < grown.length) { grown(i) = i; i += 1 }
      parent = grown
    }

  def find(x: Int): Int = {
    ensure(x + 1)
    var a = x
    while (parent(a) != a) {
      parent(a) = parent(parent(a))
      a = parent(a)
    }
    a
  }

  /** Unites the two sets and returns the new root. */
  def union(a: Int, b: Int): Int = {
    val ra = find(a)
    val rb = find(b)
    if (ra == rb) ra
    else {
      if (ra < rb) { parent(rb) = ra; ra }
      else { parent(ra) = rb; rb }
    }
  }
}
