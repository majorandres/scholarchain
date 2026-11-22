package org.scholarchain.storage

import org.scholarchain.storage.aws.NeptuneCypherExecutor
import org.scholarchain.storage.fake.{
  FakeGraphLoader,
  FileGraph,
  InMemoryGraph,
  InMemoryObjectStore,
  UriFileSource
}
import software.amazon.awssdk.core.exception.{
  ApiCallAttemptTimeoutException,
  ApiCallTimeoutException
}
import software.amazon.awssdk.services.neptunedata.NeptunedataClient
import software.amazon.awssdk.services.neptunedata.model.{
  ExecuteOpenCypherQueryRequest,
  ExecuteOpenCypherQueryResponse,
  TimeLimitExceededException
}

import java.nio.file.{Files, Path}
import java.time.Duration
import scala.collection.mutable.ListBuffer
import scala.jdk.CollectionConverters._

/** Phase 9 wave 1: the runtime reads of [[GraphReader]] (Q5, K7) on the hand-written
  * [[ReadsFixture]]. The in-memory graph, the file-backed graph and the Cypher reader (over a stub
  * executor) must all give the expected answers, which are written by hand from the fixture tables,
  * not computed from the code under test.
  */
class Phase9ReadsSpec extends munit.FunSuite {

  private val Windows = ReadsFixture.Windows
  private val Run = ReadsFixture.Run
  private val templates = new CypherTemplates(4, Windows)

  private lazy val root: Path = ReadsFixture.write(Files.createTempDirectory("p9reads-"))

  private lazy val mem: InMemoryGraph = {
    val objects = new InMemoryObjectStore
    val g = new InMemoryGraph(4, Windows, Some(10000L))
    val loader = new FakeGraphLoader(g, objects, strictSingle = true)
    List("vertices", "edges").foreach { d =>
      Files
        .list(root.resolve("export/neptune/" + d))
        .iterator()
        .asScala
        .foreach(p =>
          objects.putIfAbsent(
            "b",
            "p/export/neptune/" + d + "/" + p.getFileName,
            Files.readAllBytes(p),
            "t"
          )
        )
    }
    val v = loader.startLoad(
      GraphLoadRequest(GraphLoadKind.Vertices, "s3://b/p/export/neptune/vertices/")
    )
    assertEquals(loader.status(v).state, GraphLoadState.Succeeded)
    val e =
      loader.startLoad(GraphLoadRequest(GraphLoadKind.Edges, "s3://b/p/export/neptune/edges/"))
    assertEquals(loader.status(e).state, GraphLoadState.Succeeded)
    g
  }

  private def openFile(
      state: Path,
      timeout: Option[Long] = None,
      clock: () => Long = () => System.nanoTime()
  ) = {
    val g =
      FileGraph.open(state, 4, new UriFileSource(new InMemoryObjectStore), Windows, timeout, clock)
    val v = g.loader.startLoad(
      GraphLoadRequest(
        GraphLoadKind.Vertices,
        root.resolve("export/neptune/vertices/").toUri.toString
      )
    )
    assertEquals(g.loader.status(v).state, GraphLoadState.Succeeded)
    val e = g.loader.startLoad(
      GraphLoadRequest(GraphLoadKind.Edges, root.resolve("export/neptune/edges/").toUri.toString)
    )
    assertEquals(g.loader.status(e).state, GraphLoadState.Succeeded)
    g
  }

  private lazy val fileGraph: FileGraph = openFile(Files.createTempDirectory("p9state-"))
  private lazy val stub = new GraphStubExecutor(mem, templates)
  private lazy val cypher = new CypherGraphReader(stub, templates)

  private def readers: List[(String, GraphReader)] =
    List("in-memory" -> mem, "file" -> fileGraph.reader, "cypher" -> cypher)

  private def each(body: (String, GraphReader) => Unit): Unit =
    readers.foreach { case (n, r) => body(n, r) }

  // ------------------------------------------------------------------ expected values

  private def direct(p: NameProperty) = NameMatch(MatchVia.Direct, p, 0L, None, Nil)
  private def viaMention(p: NameProperty, hits: Long, first: String, paths: List[String]) =
    NameMatch(MatchVia.ByMention, p, hits, Some(first), paths)

  private val r1Wei = NameCandidate(
    "R1",
    "Wei Wang 0001",
    resolved = true,
    List(
      direct(NameProperty.BaseNameKey),
      viaMention(NameProperty.BaseNameKey, 1, "m-c", List("exact_id"))
    )
  )
  private val r2Wei = NameCandidate(
    "R2",
    "Wang Wei",
    resolved = true,
    List(
      viaMention(NameProperty.NameKey, 2, "m-a", List("exact_id", "name_orcid")),
      viaMention(NameProperty.BaseNameKey, 2, "m-a", List("exact_id", "name_orcid"))
    )
  )

  private def edgeIds(ns: List[CoauthorNeighbor]): List[String] = ns.map(_.edge.edgeId)

  // ------------------------------------------------------------------ 1. name lookup

  test("name lookup: baseNameKey finds the homonyms, directly and through a mention (Q4, D17)") {
    each { (n, r) =>
      assertEquals(r.researchersByNameKey("wei wang", 10), List(r1Wei, r2Wei), n)
    }
  }

  test("name lookup: the full key with a homonym number resolves to one researcher") {
    each { (n, r) =>
      assertEquals(
        r.researchersByNameKey("wei wang 0001", 10),
        List(
          NameCandidate(
            "R1",
            "Wei Wang 0001",
            resolved = true,
            List(
              direct(NameProperty.NameKey),
              viaMention(NameProperty.NameKey, 1, "m-c", List("exact_id"))
            )
          )
        ),
        n
      )
      assertEquals(
        r.researchersByNameKey("ada lovelace", 10),
        List(
          NameCandidate(
            "R4",
            "Ada Lovelace",
            resolved = true,
            List(direct(NameProperty.NameKey), direct(NameProperty.BaseNameKey))
          )
        ),
        n
      )
    }
  }

  test("name lookup: bounded by the limit, ordered by ID, so a caller can probe with limit + 1") {
    each { (n, r) =>
      assertEquals(r.researchersByNameKey("wei wang", 1).map(_.researcherId), List("R1"), n)
      assertEquals(r.researchersByNameKey("wei wang", 2).map(_.researcherId), List("R1", "R2"), n)
    }
  }

  test("name lookup: a blank key never matches, a vertex without the property is not dropped") {
    each { (n, r) =>
      assertEquals(r.researchersByNameKey("quiet person", 10), Nil, n)
      assertEquals(r.researchersByNameKey("nobody", 10), Nil, n)
      // R3 has blank keys and a blank mention m-d resolves to it: it is still in the graph
      assertEquals(r.researcherProfile("R3", 5).map(_.displayName), Some("Quiet Person"), n)
    }
  }

  test("name lookup: an empty key and a bad limit are refused, before any query") {
    each { (n, r) =>
      intercept[MalformedItem](r.researchersByNameKey("", 5))
      intercept[MalformedItem](r.researchersByNameKey("wei wang", 0))
      intercept[MalformedItem](r.researchersByNameKey("wei wang", CypherTemplates.MaxLimit + 1))
      intercept[MalformedItem](r.researchersByNameKey("x" * 2000, 5))
    }
  }

  test("an export without the key columns (a Phase 7 file) answers no match and does not fail") {
    val old = FixtureExport.write(Files.createTempDirectory("p9old-"))
    val g = FileGraph.open(
      Files.createTempDirectory("p9oldstate-"),
      4,
      new UriFileSource(new InMemoryObjectStore),
      Windows
    )
    g.loader.startLoad(
      GraphLoadRequest(
        GraphLoadKind.Vertices,
        old.root.resolve("export/neptune/vertices/").toUri.toString
      )
    )
    assertEquals(g.reader.researchersByNameKey("name of r1", 10), Nil)
    val p = g.reader.researcherProfile("R1", 5).get
    assertEquals(p.displayName, "Name of R1")
    assertEquals(p.nameKey, None)
    assertEquals(p.windows.map(_.publicationCount), List(None, None, None))
  }

  // ------------------------------------------------------------------ 2. profile

  private val r1All = WindowMetrics(
    "all",
    Some(10L),
    Some(3L),
    Some(11L),
    Some(BigDecimal("2.5")),
    Some(5L),
    Some(11L),
    None,
    Some(2L),
    Some(1L),
    Some(BigDecimal("0.5")),
    Some(2),
    Some("cmp-1"),
    Some(4L),
    Some("com-1"),
    Some(2L)
  )
  private val r1y2023 = WindowMetrics(
    "2023",
    None,
    Some(2L),
    None,
    None,
    None,
    None,
    None,
    None,
    None,
    None,
    None,
    Some("cmp-9"),
    Some(2L),
    Some("com-1"),
    Some(1L)
  )
  private val emptyWindow = (l: String) =>
    WindowMetrics(
      l,
      None,
      None,
      None,
      None,
      None,
      None,
      None,
      None,
      None,
      None,
      None,
      None,
      None,
      None,
      None
    )

  test("profile: the vertex properties, every window, and the bounded affiliations") {
    each { (n, r) =>
      val expected = ResearcherProfile(
        "R1",
        "Wei Wang 0001",
        resolved = true,
        Some(7L),
        Some(true),
        Some("dblp:homepages/1/1;orcid:0000-0000-0000-0001"),
        Some("wei wang 0001"),
        Some("wei wang"),
        Some("spark-graph-v1"),
        Some(Run),
        List(r1y2023, emptyWindow("2024"), r1All),
        List(
          Affiliation("I3", Some("Other Lab"), None, 9L),
          Affiliation("I1", Some("University of Graphs"), Some("US"), 4L)
        )
      )
      assertEquals(r.researcherProfile("R1", 2), Some(expected), n)
      assertEquals(r.researcherProfile("nobody", 2), None, n)
      assertEquals(
        r.researcherProfile("R1", 3).map(_.affiliations.map(_.institutionId)),
        Some(List("I3", "I1", "I2")),
        n
      )
    }
  }

  test("profile: a blank key is no property; the batch read answers like the single read") {
    each { (n, r) =>
      val p = r.researcherProfile("R3", 5).get
      assertEquals(p.nameKey, None, n)
      assertEquals(p.baseNameKey, None, n)
      assertEquals(p.windows.last.componentId, Some("cmp-2"), n)
      assertEquals(
        r.researcherProfiles(Set("R1", "R3", "nobody"), 2).keySet,
        Set("R1", "R3"),
        n
      )
      assertEquals(r.researcherProfiles(Set("R3"), 5)("R3"), p, n)
    }
  }

  // ------------------------------------------------------------------ 3. ranking

  private def ranked(rows: (String, String, Boolean, String)*)(stem: String, window: String) =
    rows.toList.zipWithIndex.map { case ((id, name, res, v), i) =>
      RankedResearcher(i + 1, id, name, res, stem, window, BigDecimal(v))
    }

  test("ranking: C_r in window all, ties by researcher ID") {
    each { (n, r) =>
      assertEquals(
        r.topResearchers("C_r", "all", 10),
        ranked(
          ("R2", "Wang Wei", true, "5"),
          ("R3", "Quiet Person", true, "5"),
          ("R1", "Wei Wang 0001", true, "3"),
          ("R4", "Ada Lovelace", true, "1"),
          ("R5", "Ed Fifth", false, "1")
        )("distinctCoauthorCount", "all"),
        n
      )
      assertEquals(r.topResearchers("C_r", "all", 3).map(_.researcherId), List("R2", "R3", "R1"), n)
      // a stem name is the same as the metric name
      assertEquals(
        r.topResearchers("distinctCoauthorCount", "all", 3),
        r.topResearchers("C_r", "all", 3),
        n
      )
    }
  }

  test("ranking: every metric maps to its property stem; a missing property is not ranked") {
    each { (n, r) =>
      assertEquals(
        r.topResearchers("P_r", "all", 2).map(x => (x.researcherId, x.value)),
        List(("R1", BigDecimal(10)), ("R2", BigDecimal(7))),
        n
      )
      assertEquals(
        r.topResearchers("A_r", "all", 10).map(x => (x.researcherId, x.value)),
        List(
          ("R3", BigDecimal("3.0")),
          ("R1", BigDecimal("2.5")),
          ("R2", BigDecimal("1.75")),
          ("R4", BigDecimal("1.0"))
        ),
        n
      )
      assertEquals(r.topResearchers("W_r", "all", 1).map(_.researcherId), List("R1"), n)
      assertEquals(r.topResearchers("T_r", "all", 5).map(_.researcherId), List("R1", "R2"), n)
      assertEquals(r.topResearchers("M_r", "all", 5).map(_.researcherId), List("R1", "R2"), n)
      assertEquals(r.topResearchers("C_r", "2023", 5).map(_.researcherId), List("R1", "R2"), n)
      assertEquals(r.topResearchers("C_r", "2024", 5), Nil, n)
    }
  }

  test("ranking: the three bridge stems") {
    each { (n, r) =>
      assertEquals(
        r.topResearchers("externalCommunitiesTouched", "all", 10)
          .map(x => (x.researcherId, x.value)),
        List(
          ("R2", BigDecimal(3)),
          ("R3", BigDecimal(2)),
          ("R1", BigDecimal(1)),
          ("R4", BigDecimal(0))
        ),
        n
      )
      assertEquals(
        r.topResearchers("crossCommunityDegree", "all", 2).map(x => (x.researcherId, x.value)),
        List(("R2", BigDecimal(4)), ("R1", BigDecimal(2))),
        n
      )
      assertEquals(
        r.topResearchers("participationCoefficient", "all", 10).map(x => (x.researcherId, x.value)),
        List(
          ("R2", BigDecimal("0.64")),
          ("R1", BigDecimal("0.5")),
          ("R3", BigDecimal("0.32")),
          ("R4", BigDecimal("0.0"))
        ),
        n
      )
    }
  }

  test("ranking: a metric or window outside the allowlists is refused, before any query") {
    val ex = new GraphStubExecutor(mem, templates)
    val c = new CypherGraphReader(ex, templates)
    val bad = List(
      "bogus",
      "",
      "C_r; DETACH DELETE n",
      "weightedDegree_all",
      "oversizeWorkCount",
      "coreness",
      "c_r",
      "publicationCount) RETURN 1 //"
    )
    (("in-memory" -> (mem: GraphReader)) :: ("file" -> fileGraph.reader) :: ("cypher" -> (c: GraphReader)) :: Nil)
      .foreach { case (n, r) =>
        bad.foreach(m => intercept[MalformedItem](r.topResearchers(m, "all", 5)))
        List("2025", "", "all'", "ALL", "all) //").foreach(w =>
          intercept[MalformedItem](r.topResearchers("C_r", w, 5))
        )
        intercept[MalformedItem](r.topResearchers("C_r", "all", 0))
        intercept[MalformedItem](r.topResearchers("C_r", "all", CypherTemplates.MaxLimit + 1))
        assert(n.nonEmpty)
      }
    assertEquals(ex.sent.size, 0)
  }

  test("ranking: the metric mapping is the six Phase 6 metrics and the three bridge stems") {
    assertEquals(
      GraphReads.MetricStems,
      List(
        "P_r" -> "publicationCount",
        "C_r" -> "distinctCoauthorCount",
        "T_r" -> "totalCoauthorOccurrences",
        "A_r" -> "averageCoauthorsPerPaper",
        "M_r" -> "maxCoauthorsOnOnePaper",
        "W_r" -> "weightedDegree"
      )
    )
    assertEquals(
      GraphReads.BridgeStems,
      List("crossCommunityDegree", "externalCommunitiesTouched", "participationCoefficient")
    )
    assertEquals(GraphReads.RankingStems.size, 9)
    assertEquals(GraphReads.rankingStem("W_r"), "weightedDegree")
    assertEquals(GraphReads.rankingStem("participationCoefficient"), "participationCoefficient")
  }

  // ------------------------------------------------------------------ 4. direct coauthors, paths

  test(
    "direct coauthors: strongest first (ties by edge ID), both directions; neighbors keeps edge order"
  ) {
    each { (n, r) =>
      val all = r.strongestCoauthors("R1", "all", 10)
      assertEquals(edgeIds(all), List("e2-r3r1-all", "e1-r1r2-all", "e3-r1r4-all"), n)
      assertEquals(all.map(_.researcherId), List("R3", "R2", "R4"), n)
      assertEquals(
        edgeIds(r.strongestCoauthors("R1", "all", 2)),
        List("e2-r3r1-all", "e1-r1r2-all"),
        n
      )
      assertEquals(edgeIds(r.strongestCoauthors("R1", "2023", 10)), List("e6-r1r2-2023"), n)
      assertEquals(edgeIds(r.strongestCoauthors("R5", "all", 10)), List("e5-r4r5-all"), n)
      assertEquals(r.strongestCoauthors("nobody", "all", 10), Nil, n)
      // the full edge is carried
      val e = all.head.edge
      assertEquals(e.jointPublicationCount, 5L, n)
      assertEquals(e.supportingWorkCount, 5L, n)
      assertEquals(e.supportingWorkIds, List("W1", "W2", "W3", "W4", "W5"), n)
      assertEquals(e.evidencePointer, "export/evidence/coauthor/shard=0000.jsonl#e2-r3r1-all", n)
      assertEquals((e.firstCollaborationYear, e.lastCollaborationYear), (2023, 2024), n)
      assertEquals(
        edgeIds(r.neighbors("R1", "all", 10)),
        List("e1-r1r2-all", "e2-r3r1-all", "e3-r1r4-all"),
        n
      )
    }
  }

  test("shortest path: every hop returns the weight, supporting works, count, pointer and years") {
    each { (n, r) =>
      val p = r.boundedPath("R4", "R2", "all", 4).get
      assertEquals(p.researchers, List("R4", "R1", "R2"), n)
      assertEquals(p.edges.map(_.edgeId), List("e3-r1r4-all", "e1-r1r2-all"), n)
      p.edges.foreach { e =>
        assertEquals(e.jointPublicationCount, 3L, n)
        assertEquals(e.supportingWorkIds, List("W1", "W2", "W3"), n)
        assertEquals(e.supportingWorkCount, 3L, n)
        assert(e.evidencePointer.startsWith("export/evidence/coauthor/"), n)
        assertEquals((e.firstCollaborationYear, e.lastCollaborationYear), (2023, 2024), n)
      }
      assertEquals(r.boundedPath("R4", "R2", "all", 1), None, n)
      assertEquals(r.boundedPath("R4", "R2", "2023", 4), None, n)
    }
  }

  // ------------------------------------------------------------------ 5. max team size

  private def tw(id: String, title: String, year: Option[Int], size: Long) =
    TeamWork(id, title, year, size)
  private val w1 = tw("W1", "Alpha, the \"first\"", Some(2023), 3)
  private val w2 = tw("W2", "Beta", Some(2024), 5)
  private val w3 = tw("W3", "Gamma", Some(2023), 5)

  test(
    "max team size: by teamSize, ties by work ID, window by publication year; no year is in no window"
  ) {
    each { (n, r) =>
      assertEquals(r.largestTeams("R1", "all", 10), List(w2, w3, w1), n) // W4 has no year
      assertEquals(r.largestTeams("R1", "all", 1), List(w2), n)
      assertEquals(r.largestTeams("R1", "2023", 10), List(w3, w1), n)
      assertEquals(r.largestTeams("R1", "2024", 10), List(w2), n)
      assertEquals(
        r.largestTeams("R2", "all", 10).map(x => (x.workId, x.teamSize)),
        List(("W2", 5L), ("W1", 3L), ("W5", 2L)),
        n
      )
      assertEquals(r.largestTeams("R4", "all", 10), Nil, n)
      intercept[MalformedItem](r.largestTeams("R1", "2025", 10))
      intercept[MalformedItem](r.largestTeams("R1", "all", 0))
    }
  }

  // ------------------------------------------------------------------ 6. components, communities

  private def m(id: String, name: String) = GroupMember(id, name)

  test("component lookup: the stored size and the first members by ID, with a truncation flag") {
    each { (n, r) =>
      val all = r.componentMembers("cmp-1", "all", 10)
      assertEquals(all.size, Some(4L), n)
      assertEquals(
        all.members,
        List(
          m("R1", "Wei Wang 0001"),
          m("R2", "Wang Wei"),
          m("R4", "Ada Lovelace"),
          m("R5", "Ed Fifth")
        ),
        n
      )
      assert(!all.truncated, n)
      val two = r.componentMembers("cmp-1", "all", 2)
      assertEquals(two.members.map(_.researcherId), List("R1", "R2"), n)
      assert(two.truncated, n)
      assertEquals(two.size, Some(4L), n)
      val exactly = r.componentMembers("cmp-1", "all", 4)
      assert(!exactly.truncated, n)
      assertEquals(
        r.componentMembers("cmp-2", "all", 10).members.map(_.researcherId),
        List("R3"),
        n
      )
      assertEquals(
        r.componentMembers("cmp-9", "2023", 10).members.map(_.researcherId),
        List("R1", "R2"),
        n
      )
      assertEquals(
        r.componentMembers("cmp-9", "all", 10),
        GroupView("cmp-9", "all", None, Nil, truncated = false),
        n
      )
      intercept[MalformedItem](r.componentMembers("cmp-1", "2025", 10))
      intercept[MalformedItem](r.componentMembers("cmp-1", "all", CypherTemplates.MaxLimit))
    }
  }

  test("community members: the stored size and the first members by ID") {
    each { (n, r) =>
      assertEquals(
        r.communityMembers("com-2", "all", 10),
        GroupView(
          "com-2",
          "all",
          Some(2L),
          List(m("R2", "Wang Wei"), m("R3", "Quiet Person")),
          truncated = false
        ),
        n
      )
      assertEquals(
        r.communityMembers("com-1", "all", 10).members.map(_.researcherId),
        List("R1", "R4"),
        n
      )
      assertEquals(r.communityMembers("com-3", "all", 10).size, Some(1L), n)
      assertEquals(
        r.communityMembers("com-1", "2023", 10).members.map(_.researcherId),
        List("R1"),
        n
      )
      assertEquals(r.communityMembers("com-1", "all", 1).truncated, true, n)
    }
  }

  test("cross-community edges: exact count, strongest sample, either argument order") {
    each { (n, r) =>
      val x = r.crossCommunityEdges("com-1", "com-2", "all", 10)
      assertEquals(x.edgeCount, 2L, n)
      assertEquals(x.sample.map(_.edgeId), List("e2-r3r1-all", "e1-r1r2-all"), n)
      val y = r.crossCommunityEdges("com-2", "com-1", "all", 10)
      assertEquals((y.edgeCount, y.sample.map(_.edgeId)), (x.edgeCount, x.sample.map(_.edgeId)), n)
      val one = r.crossCommunityEdges("com-1", "com-2", "all", 1)
      assertEquals((one.edgeCount, one.sample.map(_.edgeId)), (2L, List("e2-r3r1-all")), n)
      assertEquals(
        r.crossCommunityEdges("com-1", "com-3", "all", 10).sample.map(_.edgeId),
        List("e5-r4r5-all"),
        n
      )
      assertEquals(r.crossCommunityEdges("com-2", "com-3", "all", 10).edgeCount, 0L, n)
      assertEquals(r.crossCommunityEdges("com-2", "com-3", "all", 10).sample, Nil, n)
      assertEquals(
        r.crossCommunityEdges("com-1", "com-2", "2023", 10).sample.map(_.edgeId),
        List("e6-r1r2-2023"),
        n
      )
      intercept[MalformedItem](r.crossCommunityEdges("com-1", "com-1", "all", 10))
      intercept[MalformedItem](r.crossCommunityEdges("com-1", "com-2", "nope", 10))
    }
  }

  test("neighboring communities: edge counts, count descending, ties by community ID") {
    each { (n, r) =>
      assertEquals(
        r.neighboringCommunities("com-1", "all", 10),
        List(NeighborCommunity("com-2", 2L), NeighborCommunity("com-3", 1L)),
        n
      )
      assertEquals(
        r.neighboringCommunities("com-1", "all", 1),
        List(NeighborCommunity("com-2", 2L)),
        n
      )
      assertEquals(
        r.neighboringCommunities("com-2", "all", 10),
        List(NeighborCommunity("com-1", 2L)),
        n
      )
      assertEquals(
        r.neighboringCommunities("com-3", "all", 10),
        List(NeighborCommunity("com-1", 1L)),
        n
      )
      assertEquals(r.neighboringCommunities("com-1", "2024", 10), Nil, n)
    }
  }

  // ------------------------------------------------------------------ 7. topics, institutions

  test("topic and institution lookup: case-insensitive equality or containment, equal first") {
    each { (n, r) =>
      assertEquals(
        r.findTopics("graph", 10),
        List(
          NamedEntity("T3", "Graph Databases", false, None),
          NamedEntity("T1", "Graph Theory", false, None)
        ),
        n
      )
      assertEquals(
        r.findTopics("GRAPH THEORY", 10),
        List(NamedEntity("T1", "Graph Theory", true, None)),
        n
      )
      assertEquals(r.findTopics("  machine ", 10).map(_.entityId), List("T2"), n)
      assertEquals(r.findTopics("zzz", 10), Nil, n)
      assertEquals(r.findTopics("graph", 1).map(_.entityId), List("T3"), n)
      assertEquals(
        r.findInstitutions("graph", 10),
        List(
          NamedEntity("I2", "Graph Institute", false, Some("DE")),
          NamedEntity("I1", "University of Graphs", false, Some("US"))
        ),
        n
      )
      assertEquals(
        r.findInstitutions("OTHER LAB", 10),
        List(NamedEntity("I3", "Other Lab", true, None)),
        n
      )
      intercept[MalformedItem](r.findTopics("   ", 10))
      intercept[MalformedItem](r.findInstitutions("x" * 300, 10))
      intercept[MalformedItem](r.findTopics("graph", 0))
    }
  }

  test("institution filter: researchers by affiliation count, then ID") {
    each { (n, r) =>
      assertEquals(
        r.researchersAtInstitution("I1", 10),
        List(
          AffiliatedResearcher("R3", "Quiet Person", 7L),
          AffiliatedResearcher("R1", "Wei Wang 0001", 4L),
          AffiliatedResearcher("R2", "Wang Wei", 2L)
        ),
        n
      )
      assertEquals(r.researchersAtInstitution("I1", 2).map(_.researcherId), List("R3", "R1"), n)
      assertEquals(
        r.researchersAtInstitution("I3", 10),
        List(AffiliatedResearcher("R1", "Wei Wang 0001", 9L)),
        n
      )
      assertEquals(r.researchersAtInstitution("nowhere", 10), Nil, n)
    }
  }

  test("topic filter: researchers with works of the topic in the window, by distinct work count") {
    each { (n, r) =>
      assertEquals(
        r.researchersWithTopic("T1", "all", 10),
        List(
          TopicResearcher("R2", "Wang Wei", 3L),
          TopicResearcher("R1", "Wei Wang 0001", 2L)
        ), // W4 has no year
        n
      )
      assertEquals(
        r.researchersWithTopic("T1", "2023", 10),
        List(TopicResearcher("R1", "Wei Wang 0001", 1L), TopicResearcher("R2", "Wang Wei", 1L)),
        n
      )
      assertEquals(
        r.researchersWithTopic("T1", "2024", 10),
        List(TopicResearcher("R2", "Wang Wei", 2L), TopicResearcher("R1", "Wei Wang 0001", 1L)),
        n
      )
      assertEquals(
        r.researchersWithTopic("T2", "all", 10),
        List(TopicResearcher("R1", "Wei Wang 0001", 1L)),
        n
      )
      assertEquals(r.researchersWithTopic("T3", "all", 10), Nil, n)
      assertEquals(r.researchersWithTopic("T1", "all", 1).map(_.researcherId), List("R2"), n)
      intercept[MalformedItem](r.researchersWithTopic("T1", "2025", 10))
    }
  }

  // ------------------------------------------------------------------ 8. works, snapshots

  test("publication support: works by ID, bounded by the set") {
    each { (n, r) =>
      assertEquals(
        r.worksByIds(Set("W4", "W1", "nope")),
        List(
          WorkSupport("W1", "Alpha, the \"first\"", Some(2023), Some(3L), Some("V1")),
          WorkSupport("W4", "Delta (no year)", None, Some(9L), Some("V2"))
        ),
        n
      )
      assertEquals(
        r.worksByIds(Set("W5")),
        List(WorkSupport("W5", "Epsilon", Some(2024), Some(2L), None)),
        n
      )
      assertEquals(r.worksByIds(Set.empty), Nil, n)
      intercept[MalformedItem](r.worksByIds((1 to GraphReads.MaxWorkIds + 1).map("W" + _).toSet))
    }
  }

  test("snapshots: run, graph version and metric version of the DatasetSnapshot vertex") {
    each { (n, r) =>
      assertEquals(
        r.snapshots(),
        List(
          SnapshotInfo(
            Run,
            Some("dblp.reads"),
            Some("spark-graph-v1"),
            Some("spark-metrics-v1"),
            Some("spark-exports-v1")
          )
        ),
        n
      )
    }
  }

  // ------------------------------------------------------------------ 9. templates

  test(
    "every new template: constant text, MATCH only, a LIMIT, at most two relationships, no write word"
  ) {
    val texts = templates.phase9Texts
    // 14 fixed + 6 per window + 9 stems per window, three windows
    assertEquals(texts.size, 14 + 3 * 6 + 3 * 9)
    texts.foreach { t =>
      assert(t.startsWith("MATCH "), t)
      assert("\\bLIMIT (\\$limit|\\d+)".r.findFirstIn(t).isDefined, "no LIMIT in " + t)
      assert(!t.contains("'") && !t.contains("\""), "a literal in " + t)
      assert("-\\[".r.findAllIn(t).size <= 2, "more than two relationships in " + t)
      assert(!t.contains("*"), "a variable-length pattern in " + t)
      CypherTemplates.WriteWords.foreach { w =>
        assert(!("(?i)\\b" + w + "\\b").r.findFirstIn(t).isDefined, w + " in " + t)
      }
    }
    assert(texts.subsetOf(templates.allTexts))
  }

  test("exact template texts and parameters of the fixed reads") {
    val cols =
      "id(e) AS edgeId, id(x) AS fromId, id(y) AS toId, e.window AS window, " +
        "e.jointPublicationCount AS jointPublicationCount, " +
        "e.firstCollaborationYear AS firstCollaborationYear, " +
        "e.lastCollaborationYear AS lastCollaborationYear, " +
        "e.supportingWorkIds AS supportingWorkIds, e.supportingWorkCount AS supportingWorkCount, " +
        "e.evidencePointer AS evidencePointer"
    def p(kv: (String, ParamValue)*) = kv.toMap
    def t(s: String) = ParamValue.Text(s)
    def w(n: Long) = ParamValue.Whole(n)

    val nd = templates.nameDirect("wei wang", 6)
    assertEquals(
      nd.text,
      "MATCH (r:Researcher) WHERE r.nameKey = $key OR r.baseNameKey = $key " +
        "RETURN id(r) AS researcherId, r.displayName AS displayName, r.resolved AS resolved, " +
        "r.nameKey = $key AS byNameKey, r.baseNameKey = $key AS byBaseNameKey " +
        "ORDER BY researcherId LIMIT $limit"
    )
    assertEquals(nd.parameters, p("key" -> t("wei wang"), "limit" -> w(6)))
    val nm = templates.nameMentionsByBaseNameKey("wei wang", 6)
    assertEquals(
      nm.text,
      "MATCH (m:AuthorMention)-[rt:RESOLVES_TO]->(r:Researcher) WHERE m.baseNameKey = $key " +
        "RETURN id(r) AS researcherId, r.displayName AS displayName, r.resolved AS resolved, " +
        "count(m) AS mentionHits, min(id(m)) AS firstMentionId, " +
        "collect(DISTINCT rt.matchPath) AS matchPaths ORDER BY researcherId LIMIT $limit"
    )
    assertEquals(nm.parameters, nd.parameters)
    assertEquals(
      templates.nameMentionsByNameKey("k", 1).text,
      nm.text.replace("m.baseNameKey", "m.nameKey")
    )
    assertEquals(
      templates.affiliations("R1", 2).text,
      "MATCH (r:Researcher)-[a:AFFILIATED_WITH]->(i:Institution) WHERE id(r) = $researcherId " +
        "RETURN id(i) AS institutionId, i.name AS name, i.country AS country, " +
        "a.affiliationRecordCount AS affiliationRecordCount " +
        "ORDER BY affiliationRecordCount DESC, institutionId LIMIT $limit"
    )
    assertEquals(
      templates.affiliations("R1", 2).parameters,
      p("researcherId" -> t("R1"), "limit" -> w(2))
    )
    val prof = templates.profile("R1")
    assert(
      prof.text.startsWith(
        "MATCH (r:Researcher) WHERE id(r) = $researcherId RETURN id(r) AS researcherId, r.displayName AS displayName, r.resolved AS resolved, r.mentionCount AS mentionCount, r.hasResearcherRecord AS hasResearcherRecord, r.externalIds AS externalIds, r.nameKey AS nameKey, r.baseNameKey AS baseNameKey, r.graphVersion AS graphVersion, r.runId AS runId, r.publicationCount_2023 AS publicationCount_2023, "
      ),
      prof.text
    )
    assert(prof.text.endsWith("r.communitySize_all AS communitySize_all LIMIT 1"), prof.text)
    assertEquals("AS [A-Za-z]+_(2023|2024|all)".r.findAllIn(prof.text).size, 45)
    assertEquals(prof.parameters, p("researcherId" -> t("R1")))
    assertEquals(
      templates.strongestOut("R1", "all", 5).text,
      "MATCH (x:Researcher)-[e:COAUTHORED_WITH]->(y:Researcher) " +
        "WHERE id(x) = $researcherId AND e.window = $window RETURN " + cols +
        " ORDER BY jointPublicationCount DESC, edgeId LIMIT $limit"
    )
    assertEquals(
      templates.strongestIn("R1", "all", 5).text,
      "MATCH (x:Researcher)-[e:COAUTHORED_WITH]->(y:Researcher) " +
        "WHERE id(y) = $researcherId AND e.window = $window RETURN " + cols +
        " ORDER BY jointPublicationCount DESC, edgeId LIMIT $limit"
    )
    assertEquals(
      templates.strongestOut("R1", "all", 5).parameters,
      p("researcherId" -> t("R1"), "window" -> t("all"), "limit" -> w(5))
    )
    val lt = templates.largestTeams("R1", "2023", 3)
    assertEquals(
      lt.text,
      "MATCH (r:Researcher)-[:AUTHORED]->(w:Work) WHERE id(r) = $researcherId " +
        "AND w.year >= $startYear AND w.year <= $endYear AND w.teamSize IS NOT NULL " +
        "RETURN id(w) AS workId, w.title AS title, w.year AS year, w.teamSize AS teamSize " +
        "ORDER BY teamSize DESC, workId LIMIT $limit"
    )
    assertEquals(
      lt.parameters,
      p("researcherId" -> t("R1"), "startYear" -> w(2023), "endYear" -> w(2023), "limit" -> w(3))
    )
    assertEquals(templates.largestTeams("R1", "all", 3).parameters("endYear"), w(9999))
    assertEquals(
      templates.findTopics("  Graph ", 7).text,
      "MATCH (t:Topic) WHERE toLower(t.name) CONTAINS $needle " +
        "RETURN id(t) AS entityId, t.name AS name, " +
        "CASE WHEN toLower(t.name) = $needle THEN 0 ELSE 1 END AS matchRank " +
        "ORDER BY matchRank, name, entityId LIMIT $limit"
    )
    assertEquals(
      templates.findTopics("  Graph ", 7).parameters,
      p("needle" -> t("graph"), "limit" -> w(7))
    )
    assertEquals(
      templates.findInstitutions("Graph", 7).text,
      "MATCH (i:Institution) WHERE toLower(i.name) CONTAINS $needle " +
        "RETURN id(i) AS entityId, i.name AS name, i.country AS country, " +
        "CASE WHEN toLower(i.name) = $needle THEN 0 ELSE 1 END AS matchRank " +
        "ORDER BY matchRank, name, entityId LIMIT $limit"
    )
    assertEquals(
      templates.researchersAtInstitution("I1", 4).text,
      "MATCH (r:Researcher)-[a:AFFILIATED_WITH]->(i:Institution) WHERE id(i) = $institutionId " +
        "RETURN id(r) AS researcherId, r.displayName AS displayName, " +
        "a.affiliationRecordCount AS affiliationRecordCount " +
        "ORDER BY affiliationRecordCount DESC, researcherId LIMIT $limit"
    )
    assertEquals(
      templates.researchersAtInstitution("I1", 4).parameters,
      p("institutionId" -> t("I1"), "limit" -> w(4))
    )
    val rt = templates.researchersWithTopic("T1", "2024", 4)
    assertEquals(
      rt.text,
      "MATCH (r:Researcher)-[:AUTHORED]->(w:Work)-[:HAS_TOPIC]->(t:Topic) " +
        "WHERE id(t) = $topicId AND w.year >= $startYear AND w.year <= $endYear " +
        "RETURN id(r) AS researcherId, r.displayName AS displayName, " +
        "count(DISTINCT w) AS workCount ORDER BY workCount DESC, researcherId LIMIT $limit"
    )
    assertEquals(
      rt.parameters,
      p("topicId" -> t("T1"), "startYear" -> w(2024), "endYear" -> w(2024), "limit" -> w(4))
    )
    val wb = templates.worksByIds(Set("W2", "W1"))
    assertEquals(
      wb.text,
      "MATCH (w:Work) WHERE id(w) IN $workIds " +
        "RETURN id(w) AS workId, w.title AS title, w.year AS year, w.teamSize AS teamSize, " +
        "w.venueId AS venueId ORDER BY workId LIMIT $limit"
    )
    assertEquals(
      wb.parameters,
      p("workIds" -> ParamValue.TextList(List("W1", "W2")), "limit" -> w(2))
    )
    assertEquals(
      ujson.read(ParamsJson.write(wb.parameters)).obj("workIds").arr.map(_.str).toList,
      List("W1", "W2")
    )
    assertEquals(
      templates.snapshotInfo.text,
      "MATCH (s:DatasetSnapshot) RETURN s.runId AS runId, s.datasetSnapshot AS datasetSnapshot, " +
        "s.graphVersion AS graphVersion, s.metricVersion AS metricVersion, " +
        "s.exportVersion AS exportVersion ORDER BY runId LIMIT 100"
    )
  }

  test("exact template texts and parameters of the per-window reads") {
    def p(kv: (String, ParamValue)*) = kv.toMap
    def t(s: String) = ParamValue.Text(s)
    def w(n: Long) = ParamValue.Whole(n)
    val rk = templates.ranking("C_r", "2023", 5)
    assertEquals(
      rk.text,
      "MATCH (r:Researcher) WHERE r.distinctCoauthorCount_2023 IS NOT NULL " +
        "RETURN id(r) AS researcherId, r.displayName AS displayName, r.resolved AS resolved, " +
        "r.distinctCoauthorCount_2023 AS value ORDER BY value DESC, researcherId LIMIT $limit"
    )
    assertEquals(rk.parameters, p("limit" -> w(5)))
    assertEquals(
      templates.ranking("participationCoefficient", "all", 1).text,
      "MATCH (r:Researcher) WHERE r.participationCoefficient_all IS NOT NULL " +
        "RETURN id(r) AS researcherId, r.displayName AS displayName, r.resolved AS resolved, " +
        "r.participationCoefficient_all AS value ORDER BY value DESC, researcherId LIMIT $limit"
    )
    // 27 distinct ranking texts: nine stems in three windows
    val ranking = for {
      s <- GraphReads.RankingStems; l <- List("all", "2023", "2024")
    } yield templates.ranking(s, l, 1).text
    assertEquals(ranking.distinct.size, 27)
    val cm = templates.componentMembers("cmp-1", "all", 11)
    assertEquals(
      cm.text,
      "MATCH (r:Researcher) WHERE r.componentId_all = $groupId " +
        "RETURN id(r) AS researcherId, r.displayName AS displayName, r.componentSize_all AS size " +
        "ORDER BY researcherId LIMIT $limit"
    )
    assertEquals(cm.parameters, p("groupId" -> t("cmp-1"), "limit" -> w(11)))
    assertEquals(
      templates.communityMembers("com-1", "2024", 3).text,
      "MATCH (r:Researcher) WHERE r.communityId_2024 = $groupId " +
        "RETURN id(r) AS researcherId, r.displayName AS displayName, r.communitySize_2024 AS size " +
        "ORDER BY researcherId LIMIT $limit"
    )
    val cc = templates.crossCount("com-1", "com-2", "all")
    assertEquals(
      cc.text,
      "MATCH (x:Researcher)-[e:COAUTHORED_WITH]-(y:Researcher) " +
        "WHERE x.communityId_all = $communityA AND y.communityId_all = $communityB AND e.window = $window " +
        "RETURN count(e) AS c LIMIT 1"
    )
    assertEquals(
      cc.parameters,
      p("communityA" -> t("com-1"), "communityB" -> t("com-2"), "window" -> t("all"))
    )
    val so = templates.crossSampleOut("com-1", "com-2", "all", 5)
    assert(
      so.text.startsWith(
        "MATCH (x:Researcher)-[e:COAUTHORED_WITH]->(y:Researcher) " +
          "WHERE x.communityId_all = $communityA AND y.communityId_all = $communityB AND e.window = $window RETURN id(e) AS edgeId"
      ),
      so.text
    )
    assert(so.text.endsWith("ORDER BY jointPublicationCount DESC, edgeId LIMIT $limit"), so.text)
    assertEquals(
      so.parameters,
      p(
        "communityA" -> t("com-1"),
        "communityB" -> t("com-2"),
        "window" -> t("all"),
        "limit" -> w(5)
      )
    )
    assert(
      templates
        .crossSampleIn("com-1", "com-2", "all", 5)
        .text
        .contains("WHERE x.communityId_all = $communityB AND y.communityId_all = $communityA")
    )
    val nc = templates.neighborCommunities("com-1", "2024", 4)
    assertEquals(
      nc.text,
      "MATCH (x:Researcher)-[e:COAUTHORED_WITH]-(y:Researcher) " +
        "WHERE x.communityId_2024 = $communityId AND y.communityId_2024 <> $communityId AND e.window = $window " +
        "RETURN y.communityId_2024 AS communityId, count(e) AS edgeCount " +
        "ORDER BY edgeCount DESC, communityId LIMIT $limit"
    )
    assertEquals(
      nc.parameters,
      p("communityId" -> t("com-1"), "window" -> t("2024"), "limit" -> w(4))
    )
  }

  private val hostile: List[String] = List(
    "x' OR 1=1 //",
    "R1\" RETURN 1 //",
    "`n`) DETACH DELETE (n",
    "}) MATCH (m) DETACH DELETE m //",
    "a\nMATCH (n) DELETE n",
    "R1 ; CALL db.labels()",
    "MERGE (x:Evil) SET x.a = 1",
    "R1' UNION MATCH (n) RETURN n.secret AS edgeId //",
    "all) MATCH (n) DETACH DELETE n //",
    "\\\\ ' \" ` { } ( ) $ ; \u0000 \r\n"
  )

  test("no new query text ever contains a caller value; hostile values reach only the parameters") {
    val sent = ListBuffer.empty[OpenCypherQuery]
    val reader = new CypherGraphReader(
      q => { sent += q; Nil },
      templates
    )
    def tryRead(f: => Any): Unit =
      try { f; () }
      catch { case _: MalformedItem => () }
    hostile.foreach { v =>
      tryRead(reader.researchersByNameKey(v, 5))
      tryRead(reader.researcherProfile(v, 5))
      tryRead(reader.topResearchers(v, "all", 5))
      tryRead(reader.topResearchers("C_r", v, 5))
      tryRead(reader.strongestCoauthors(v, v, 5))
      tryRead(reader.strongestCoauthors(v, "all", 5))
      tryRead(reader.largestTeams(v, v, 5))
      tryRead(reader.largestTeams(v, "all", 5))
      tryRead(reader.componentMembers(v, v, 5))
      tryRead(reader.componentMembers(v, "all", 5))
      tryRead(reader.communityMembers(v, "2023", 5))
      tryRead(reader.crossCommunityEdges(v, v + "x", "all", 5))
      tryRead(reader.crossCommunityEdges(v, "com-2", "all", 5))
      tryRead(reader.neighboringCommunities(v, "all", 5))
      tryRead(reader.neighboringCommunities("com-1", v, 5))
      tryRead(reader.findTopics(v, 5))
      tryRead(reader.findInstitutions(v, 5))
      tryRead(reader.researchersAtInstitution(v, 5))
      tryRead(reader.researchersWithTopic(v, "2024", 5))
      tryRead(reader.researchersWithTopic("T1", v, 5))
      tryRead(reader.worksByIds(Set(v)))
      // Phase 10 (S10): the node read and the neighbour pages
      tryRead(reader.node(v))
      NeighborEdgeType.all.foreach { et =>
        tryRead(reader.neighborsPage(v, et, "all", None, 5))
        tryRead(reader.neighborsPage("R1", et, v, None, 5))
        tryRead(reader.neighborsPage("R1", et, "all", Some(v), 5))
      }
    }
    assert(sent.size > 60, "too few queries were sent: " + sent.size)
    sent.foreach { q =>
      assert(templates.allTexts.contains(q.text), "text is not a template: " + q.text)
    }
    val texts = templates.allTexts
    hostile.foreach(h => assert(!texts.exists(_.contains(h)), h))
    sent.foreach { q =>
      val json = ujson.read(ParamsJson.write(q.parameters)).obj
      q.parameters.foreach {
        case (k, ParamValue.Text(s))      => assertEquals(json(k).str, s)
        case (k, ParamValue.Whole(n))     => assertEquals(json(k).num.toLong, n)
        case (k, ParamValue.TextList(vs)) => assertEquals(json(k).arr.map(_.str).toList, vs)
      }
    }
  }

  test("the window labels must be safe identifiers, before any template is built") {
    List("a b", "all) //", "w-1", "", "a" * 33, "all'", "é", "w.1").foreach { l =>
      intercept[IllegalArgumentException](
        new CypherTemplates(4, Map(l -> org.scholarchain.core.TimeWindow(1, 2)))
      )
      intercept[IllegalArgumentException](
        new GraphWindows(Map(l -> org.scholarchain.core.TimeWindow(1, 2)))
      )
      intercept[IllegalArgumentException](
        new InMemoryGraph(4, Map(l -> org.scholarchain.core.TimeWindow(1, 2)))
      )
    }
    // a safe label is accepted, and a different configuration gives its own constant texts
    val other =
      new CypherTemplates(4, Map("w2015_2019" -> org.scholarchain.core.TimeWindow(2015, 2019)))
    assert(other.ranking("W_r", "w2015_2019", 3).text.contains("weightedDegree_w2015_2019"))
    intercept[MalformedItem](other.ranking("W_r", "all", 3))
    assertEquals(other.phase9Texts.size, 14 + 6 + 9)
    // no window configured: every window-dependent read is refused
    val none = new CypherTemplates(4)
    intercept[MalformedItem](none.ranking("C_r", "all", 3))
    intercept[MalformedItem](none.largestTeams("R1", "all", 3))
  }

  test("limits and parameter sizes are refused before any query") {
    val ex = new GraphStubExecutor(mem, templates)
    val c = new CypherGraphReader(ex, templates)
    intercept[MalformedItem](c.researchersByNameKey("wei wang", 0))
    intercept[MalformedItem](c.strongestCoauthors("R1", "all", CypherTemplates.MaxLimit + 1))
    intercept[MalformedItem](c.communityMembers("com-1", "all", CypherTemplates.MaxLimit))
    intercept[MalformedItem](c.researcherProfile("R1", 0))
    intercept[MalformedItem](c.crossCommunityEdges("a", "a", "all", 5))
    intercept[MalformedItem](c.worksByIds((1 to GraphReads.MaxWorkIds + 1).map("W" + _).toSet))
    intercept[MalformedItem](c.findTopics("y" * (GraphReads.MaxNeedleChars + 1), 5))
    intercept[MalformedItem](c.researchersAtInstitution("i" * 2000, 5))
    assertEquals(ex.sent.size, 0)
  }

  // ------------------------------------------------------------------ 10. timeout

  private final class StubNeptune(
      onQuery: ExecuteOpenCypherQueryRequest => ExecuteOpenCypherQueryResponse
  ) extends NeptunedataClient {
    val requests: ListBuffer[ExecuteOpenCypherQueryRequest] = ListBuffer.empty
    override def serviceName(): String = "neptune-db"
    override def close(): Unit = ()
    override def executeOpenCypherQuery(
        r: ExecuteOpenCypherQueryRequest
    ): ExecuteOpenCypherQueryResponse = {
      requests += r
      onQuery(r)
    }
  }

  test("the Neptune request carries the graph timeout as the SDK's call timeouts") {
    val client = new StubNeptune(_ => ExecuteOpenCypherQueryResponse.builder().build())
    val exec = new NeptuneCypherExecutor(client, TestRetry.policy(new RecordingSleeper), 7500L)
    val req = exec.request(templates.ranking("C_r", "all", 5))
    val cfg = req.overrideConfiguration().get()
    assertEquals(cfg.apiCallTimeout().get(), Duration.ofMillis(7500))
    assertEquals(cfg.apiCallAttemptTimeout().get(), Duration.ofMillis(7500))
    assertEquals(req.openCypherQuery(), templates.ranking("C_r", "all", 5).text)
    intercept[IllegalArgumentException](
      new NeptuneCypherExecutor(client, TestRetry.policy(new RecordingSleeper), 0L)
    )
  }

  test("a query that times out is a typed GraphTimeout and is not retried") {
    List[(String, () => Throwable)](
      "call" -> (() => ApiCallTimeoutException.create(10000L)),
      "attempt" -> (() => ApiCallAttemptTimeoutException.create(10000L)),
      "service" -> (() => TimeLimitExceededException.builder().message("slow").build())
    ).foreach { case (name, err) =>
      var calls = 0
      val client = new StubNeptune(_ => { calls += 1; throw err() })
      val sleeper = new RecordingSleeper
      val reader = new CypherGraphReader(
        new NeptuneCypherExecutor(client, TestRetry.policy(sleeper), 10000L),
        templates
      )
      val t = intercept[GraphTimeout](reader.topResearchers("C_r", "all", 5))
      assertEquals(t.timeoutMs, 10000L, name)
      assertEquals(calls, 1, name)
      assertEquals(sleeper.waits.toList, Nil, name)
      // never an empty result
      intercept[GraphTimeout](reader.researchersByNameKey("wei wang", 5))
    }
    // a throttled query is still retried: only timeouts are special
    var n = 0
    val flaky = new StubNeptune(_ => {
      n += 1
      if (n < 2) throw AwsTestErrors.service(400, "ThrottlingException")
      ExecuteOpenCypherQueryResponse.builder().build()
    })
    val r = new CypherGraphReader(
      new NeptuneCypherExecutor(flaky, TestRetry.policy(new RecordingSleeper), 10000L),
      templates
    )
    assertEquals(r.findTopics("graph", 5), Nil)
    assertEquals(n, 2)
  }

  test(
    "the file-backed graph respects the timeout, as a typed error; the next call has a fresh budget"
  ) {
    var now = 0L
    var step = 0L
    val g = openFile(Files.createTempDirectory("p9time-"), Some(3L), () => { now += step; now })
    // 1 ms of the fake clock per CSV row read: the Researcher file has 5 rows, the budget is 3 ms
    step = 1000000L
    intercept[GraphTimeout](g.reader.topResearchers("C_r", "all", 5))
    intercept[GraphTimeout](g.reader.researchersByNameKey("wei wang", 5))
    // no time passes: the same reads finish
    step = 0L
    assertEquals(g.reader.topResearchers("C_r", "all", 1).map(_.researcherId), List("R2"))
    // the loader's own scans and boundedPath are not timed
    step = 1000000L
    assertEquals(
      g.reader.boundedPath("R4", "R2", "all", 4).map(_.researchers),
      Some(List("R4", "R1", "R2"))
    )
    assertEquals(g.reader.snapshotRunIds(), List(Run))
  }

  test("the in-memory graph accepts the timeout and answers") {
    val g = new InMemoryGraph(4, Windows, Some(1L))
    assertEquals(g.snapshots(), Nil)
  }

  // ------------------------------------------------------------------ 11. read-only

  private def listing(dir: Path): List[(String, Long, Long)] = {
    val s = Files.walk(dir)
    try
      s.iterator()
        .asScala
        .toList
        .map(p =>
          (
            dir.relativize(p).toString,
            if (Files.isRegularFile(p)) Files.size(p) else -1L,
            Files.getLastModifiedTime(p).toMillis
          )
        )
        .sorted
    finally s.close()
  }

  test("the file-backed graph never writes to its directory when it is only read") {
    val state = Files.createTempDirectory("p9ro-")
    val g = openFile(state)
    val before = listing(state)
    val jobs = Files.readAllBytes(state.resolve("graph/jobs.jsonl")).toList
    val reopened = FileGraph.open(state, 4, new UriFileSource(new InMemoryObjectStore), Windows)
    val r = reopened.reader
    assertEquals(r.researchersByNameKey("wei wang", 5).size, 2)
    r.topResearchers("C_r", "all", 3)
    r.researcherProfile("R1", 3)
    r.strongestCoauthors("R1", "all", 3)
    r.largestTeams("R1", "all", 3)
    r.componentMembers("cmp-1", "all", 3)
    r.communityMembers("com-1", "all", 3)
    r.crossCommunityEdges("com-1", "com-2", "all", 3)
    r.neighboringCommunities("com-1", "all", 3)
    r.findTopics("graph", 3)
    r.findInstitutions("graph", 3)
    r.researchersAtInstitution("I1", 3)
    r.researchersWithTopic("T1", "all", 3)
    r.worksByIds(Set("W1"))
    r.snapshots()
    r.boundedPath("R4", "R2", "all", 4)
    assertEquals(listing(state), before)
    assertEquals(Files.readAllBytes(state.resolve("graph/jobs.jsonl")).toList, jobs)
    assert(g.history.nonEmpty)
  }
}
