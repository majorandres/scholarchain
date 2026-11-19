package org.scholarchain.entityresolution

import java.nio.file.Path

import org.scholarchain.core._
import org.scholarchain.entityresolution.clustering.{ClusterData, Clusterer}
import org.scholarchain.entityresolution.config.ErSettings
import org.scholarchain.entityresolution.io.JsonLines
import org.scholarchain.entityresolution.model.PairKind
import org.scholarchain.entityresolution.policy.Policy
import org.scholarchain.entityresolution.resolve.{ResolveOptions, ResolveResult, Resolver}

import TestData._

/** P5-18: two clusters that clustering keeps apart never share a `canonicalId`, for researchers and
  * works, at every step of the E7 canonical order. When several clusters claim one identifier, none
  * of them takes it; each falls to its next identifier or to its hashed (researcher) or smallest
  * member (work) ID. Small synthetic chains only.
  */
class CanonicalIdSpec extends munit.FunSuite {

  private val policy = Policy.loadResource(Policy.resourceFor("er-policy-v2"))
  private val settings = ErSettings
    .fromEnv(Map("SCHOLARCHAIN_ER_POLICY_VERSION" -> "er-policy-v2"))
    .fold(e => fail(e.mkString), identity)

  private val Orcid = "orcid:0000-0002-1825-0097"
  private val OrcidOther = "orcid:0000-0001-5109-3700"
  private val Home = "dblp:homepages/p/HannaPoe"

  // ORCID: o1 and o2 sit in a CONFLICT group (kept apart), o3 is a loose third claimant
  private val o1 =
    m(SourceType.Dblp, Dblp, "conf/c/One", 0, "Ann One", "dblp:conf/c/One", List(Orcid))
  private val o2 =
    m(SourceType.OpenAlex, OpenAlex, "W1", 0, "Ann One", "openalex:W1", List(Orcid, "openalex:A11"))
  private val o3 =
    m(SourceType.Crossref, Crossref, "10.1000/c3", 0, "Ann One", "doi:10.1000/c3", List(Orcid))
  // an ORCID that only one cluster holds keeps it
  private val u1 =
    m(SourceType.Dblp, Dblp, "conf/c/Uni", 0, "Uma Unique", "dblp:conf/c/Uni", List(OrcidOther))
  // a dblp homepage claimed by two mentions that a conflict group keeps apart
  private val h1 =
    m(SourceType.Dblp, Dblp, "conf/c/H1", 0, "Hanna Poe", "dblp:conf/c/H1", List(Home))
  private val h2 =
    m(SourceType.Dblp, Dblp, "conf/c/H2", 0, "Hanna Poe", "dblp:conf/c/H2", List(Home, Orcid))
  // an OpenAlex author ID claimed by two loose mentions (the last step of the researcher order)
  private val x1 =
    m(SourceType.OpenAlex, OpenAlex, "W7", 0, "Xi Chen", "openalex:W7", List("openalex:A77"))
  private val x2 =
    m(SourceType.OpenAlex, OpenAlex, "W8", 0, "Xi Chen", "openalex:W8", List("openalex:A77"))

  private val wA = work(
    "dblp:conf/c/WA",
    "A shared doi claimed twice",
    2020,
    List("dblp:conf/c/WA", "doi:10.1000/shared"),
    SourceType.Dblp,
    Dblp,
    "conf/c/WA"
  )
  private val wB = work(
    "openalex:W900",
    "A shared doi claimed twice",
    2020,
    List("openalex:W900", "doi:10.1000/shared"),
    SourceType.OpenAlex,
    OpenAlex,
    "W900"
  )
  // no DOI, a DBLP key claimed twice
  private val wC = work(
    "openalex:W901",
    "Same key twice",
    2021,
    List("openalex:W901", "dblp:conf/c/Key"),
    SourceType.OpenAlex,
    OpenAlex,
    "W901"
  )
  private val wD = work(
    "openalex:W902",
    "Same key twice",
    2021,
    List("openalex:W902", "dblp:conf/c/Key"),
    SourceType.Crossref,
    Crossref,
    "10.1/k"
  )
  private val wU = work(
    "doi:10.1000/alone",
    "Alone",
    2019,
    List("doi:10.1000/alone"),
    SourceType.Crossref,
    Crossref,
    "10.1000/alone"
  )

  private val mentions = List(o1, o2, o3, u1, h1, h2, x1, x2)
  private val works = List(wA, wB, wC, wD, wU)

  private lazy val chain = writeChain(
    tempDir("er-canon-chain"),
    mentions.map(_.record),
    works,
    conflicts = List(
      group(
        Orcid,
        List(EntityKind.MentionEntity -> o1.id, EntityKind.MentionEntity -> o2.id),
        conflict = List("dblp")
      ),
      group(
        "dblpname:Hanna Poe",
        List(EntityKind.MentionEntity -> h1.id, EntityKind.MentionEntity -> h2.id),
        conflict = List("orcid")
      ),
      group(
        "doi:10.1000/shared",
        List(EntityKind.WorkEntity -> wA.workId, EntityKind.WorkEntity -> wB.workId),
        conflict = List("dblp")
      ),
      group(
        "dblp:conf/c/Key",
        List(EntityKind.WorkEntity -> wC.workId, EntityKind.WorkEntity -> wD.workId),
        conflict = List("openalex")
      )
    )
  )

  private def run(): (Path, ResolveResult) = {
    val out = tempDir("er-canon-out").resolve("run")
    val r = Resolver
      .run(ResolveOptions(chain, out, None, None), settings, policy)
      .fold(e => fail(e.mkString), identity)
    (out, r)
  }

  private lazy val first = run()

  private def assignments(out: Path): Map[String, EntityAssignment] =
    JsonLines
      .readAll(out.resolve("assignments"))
      .map(l => Wire.read[EntityAssignment](l).fold(e => fail(e.mkString), identity))
      .map(a => a.entityId -> a)
      .toMap

  test("no two clusters that clustering keeps apart share a canonicalId") {
    val a = assignments(first._1)
    // every fixture record is its own cluster: the conflict groups give no must-link
    assert(a.values.forall(_.clusterSize == 1))
    val byCanon = a.values.groupBy(_.canonicalId).filter(_._2.size > 1)
    assertEquals(byCanon.map { case (c, xs) => c -> xs.map(_.entityId).toList.sorted }, Map.empty)
  }

  test("a cluster that holds an identifier alone keeps it, at each step of the order") {
    val a = assignments(first._1)
    assertEquals(a(u1.id).canonicalId, OrcidOther)
    assertEquals(a(wU.workId).canonicalId, "doi:10.1000/alone")
  }

  test("a shared identifier is taken by no cluster; each falls to its next rule") {
    val a = assignments(first._1)
    val hashed =
      (mm: M) => StableIds.researcherIdFromIdentity(policy.policyVersion, List(mm.id))
    // o1 and o3 hold only the shared ORCID: they fall to the hashed ID of their own member
    assertEquals(a(o1.id).canonicalId, hashed(o1))
    assertEquals(a(o3.id).canonicalId, hashed(o3))
    // o2 falls from the shared ORCID to its OpenAlex author ID
    assertEquals(a(o2.id).canonicalId, "openalex:A11")
    // h1 and h2 share the homepage; h2 also holds the shared ORCID, so it hashes
    assertEquals(a(h1.id).canonicalId, hashed(h1))
    assertEquals(a(h2.id).canonicalId, hashed(h2))
    // x1 and x2 share an OpenAlex author ID, the last step of the order
    assertEquals(a(x1.id).canonicalId, hashed(x1))
    assertEquals(a(x2.id).canonicalId, hashed(x2))
    // works: the shared DOI is dropped, the DBLP key or the OpenAlex ID follows
    assertEquals(a(wA.workId).canonicalId, "dblp:conf/c/WA")
    assertEquals(a(wB.workId).canonicalId, "openalex:W900")
    // the shared DBLP key is dropped; each falls to its own OpenAlex ID
    assertEquals(a(wC.workId).canonicalId, "openalex:W901")
    assertEquals(a(wD.workId).canonicalId, "openalex:W902")
  }

  test("the rule is deterministic: a second run gives byte-equal assignments") {
    val second = run()
    assertEquals(
      JsonLines.readAll(second._1.resolve("assignments")).sorted,
      JsonLines.readAll(first._1.resolve("assignments")).sorted
    )
  }

  test("summary.json counts the clusters that lost an identifier, per entity kind") {
    val s = ujson.read(java.nio.file.Files.readString(first._1.resolve("summary.json")))
    val c = s("canonicalIdCollisions")
    // researchers: the ORCID, the homepage and the OpenAlex author ID; works: the DOI, the DBLP key
    assertEquals(c("researcher")("sharedIdentifiers").num.toInt, 3)
    assertEquals(c("researcher")("displacedClusters").num.toInt, 7)
    assertEquals(c("researcher")("displacedRecords").num.toInt, 7)
    assertEquals(c("work")("sharedIdentifiers").num.toInt, 2)
    assertEquals(c("work")("displacedClusters").num.toInt, 4)
    assertEquals(c("researcher")("sharedBySteps")("orcid").num.toInt, 1)
    assertEquals(c("researcher")("sharedBySteps")("dblp").num.toInt, 1)
    assertEquals(c("researcher")("sharedBySteps")("openalex").num.toInt, 1)
  }

  test("a cluster of several members is one claimant: it does not make its own ID shared") {
    // the World fixture links dm1 and cm1 through one homepage; no ID there is shared
    val chain2 = World.build(tempDir("er-canon-world"))
    val out = tempDir("er-canon-world-out").resolve("run")
    val r = Resolver
      .run(ResolveOptions(chain2, out, None, None), settings, policy)
      .fold(e => fail(e.mkString), identity)
    val a = assignments(out)
    assertEquals(a(World.dm1.id).canonicalId, World.homeJS)
    assertEquals(a(World.cm1.id).canonicalId, World.homeJS)
    assertEquals(a(World.wD1.workId).canonicalId, "doi:10.1000/deep")
    val c = r.summary("canonicalIdCollisions")
    assertEquals(c("researcher")("sharedIdentifiers").num.toInt, 0)
    assertEquals(c("work")("displacedClusters").num.toInt, 0)
  }

  test("the helper: the order, a shared identifier skipped, the fallback for each kind") {
    val d = ClusterData(
      PairKind.Researcher,
      Set("dblp:homepages/a/A"),
      Set("orcid:0000-0002-1825-0097"),
      Set("openalex:A1", "openalex:A2"),
      Set("w"),
      1,
      Some("m1")
    )
    val pv = "er-policy-v2"
    val h = "dblp:homepages/a/A"
    val o = "orcid:0000-0002-1825-0097"
    assertEquals(Clusterer.canonical(d, pv), h)
    assertEquals(Clusterer.canonical(d, pv, Set(h)), o)
    assertEquals(Clusterer.canonical(d, pv, Set(h, o)), "openalex:A1")
    assertEquals(Clusterer.canonical(d, pv, Set(h, o, "openalex:A1")), "openalex:A2")
    assertEquals(
      Clusterer.canonical(d, pv, d.id1 ++ d.id2 ++ d.id3),
      StableIds.researcherIdFromIdentity(pv, List("m1"))
    )
    assert(Clusterer.displaced(d, Set(h)))
    assert(!Clusterer.displaced(d, Set(o)))
    val w = d.copy(
      kind = PairKind.Work,
      id1 = Set("doi:10.1/x"),
      id2 = Set(),
      id3 = Set(),
      minEntity = Some("work:min")
    )
    assertEquals(Clusterer.canonical(w, pv, Set("doi:10.1/x")), "work:min")
  }
}
