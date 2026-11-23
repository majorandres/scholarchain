package org.scholarchain.tests

import java.nio.charset.StandardCharsets
import org.scholarchain.storage.{
  GraphLoadKind,
  GraphLoadRequest,
  GraphLoadState,
  GraphReader,
  NeighborEdgeType
}
import org.scholarchain.storage.fake.{FakeGraphLoader, InMemoryGraph, InMemoryObjectStore}

/** Phase 11, rows 7d and 8 (decision T4): the known-graph cases, read through the storage fakes.
  *
  * Spark's own logic (components, communities, k-core, bridges) is covered by spark-engineer's
  * module tests. From the tests directory Spark is reachable only through its versioned output
  * files, so this test writes such an export by hand (Gremlin CSV, the format of the Phase 7
  * loaders), loads it through `FakeGraphLoader` into an `InMemoryGraph` the way `BenchmarkWorld`
  * does, and asserts that the read side returns exactly what the rows say, and that the answers it
  * derives from edges (neighbours, paths, reachability) match numbers worked out by hand below.
  *
  * The graph (window `all`; windows 2023 and 2024 hold no edges and no values):
  * {{{
  *   K4:        A1 A2 A3 A4 (all six pairs)
  *   triangle:  B1 B2 B3
  *   joining:   A4 - B1            (the one bridge edge)
  *   pendant:   P attached to B3
  *   isolated:  Z
  *   second component: C1 - C2
  * }}}
  *
  * Hand-computed answers (nothing is read from output):
  *   - distinct degree: A1 3, A2 3, A3 3, A4 4 (A1 A2 A3 B1), B1 3 (B2 B3 A4), B2 2, B3 3 (B1 B2
  *     P), P 1, Z 0, C1 1, C2 1;
  *   - components: {A1..A4, B1..B3, P} of 8, {Z} of 1, {C1, C2} of 2;
  *   - shortest paths: A1 to P is 4 hops (A1 A4 B1 B3 P), A4 to P 3, B2 to P 2, A1 to B2 3, C1 to
  *     C2 1, and no path from A1 to Z or to C1;
  *   - coreness: 3 for the K4, 2 for the triangle, 1 for P, C1 and C2, 0 for Z;
  *   - communities (the rows' own): K4 (4), {B1 B2 B3 P} (4), {Z}, {C1 C2}; the one edge between
  *     the first two is A4 - B1; cross-community degree 1 for A4 and B1; participation coefficient
  *     of A4 is 1 - (3/4)^2 - (1/4)^2 = 0.375 and of B1 is 1 - (2/3)^2 - (1/3)^2 = 4/9 = 0.4444.
  *
  * Requirements covered: KG-1 distinct degree, KG-2 components, KG-3 shortest path and NO_PATH,
  * KG-4 bridge (cross-community) and participation, KG-5 k-core fields, KG-6 empty windows, KG-7
  * paging.
  */
class KnownGraphReadSpec extends munit.FunSuite {

  private def id(s: String): String = "dblp:homepages/k/" + s

  private val K4 = List("A1", "A2", "A3", "A4")
  private val Tri = List("B1", "B2", "B3")
  private val All = K4 ++ Tri ++ List("P", "Z", "C1", "C2")

  // edges, each with the smaller ID first (the canonical order of an undirected pair)
  private val Edges: List[(String, String)] = List(
    "A1" -> "A2",
    "A1" -> "A3",
    "A1" -> "A4",
    "A2" -> "A3",
    "A2" -> "A4",
    "A3" -> "A4",
    "B1" -> "B2",
    "B1" -> "B3",
    "B2" -> "B3",
    "A4" -> "B1",
    "B3" -> "P",
    "C1" -> "C2"
  )

  // the stored rows, by hand
  private val Degree =
    Map(
      "A1" -> 3,
      "A2" -> 3,
      "A3" -> 3,
      "A4" -> 4,
      "B1" -> 3,
      "B2" -> 2,
      "B3" -> 3,
      "P" -> 1,
      "Z" -> 0,
      "C1" -> 1,
      "C2" -> 1
    )
  private val Core =
    Map(
      "A1" -> 3,
      "A2" -> 3,
      "A3" -> 3,
      "A4" -> 3,
      "B1" -> 2,
      "B2" -> 2,
      "B3" -> 2,
      "P" -> 1,
      "Z" -> 0,
      "C1" -> 1,
      "C2" -> 1
    )
  private val Component: Map[String, String] =
    (K4 ++ Tri :+ "P").map(_ -> "A1").toMap ++ Map("Z" -> "Z", "C1" -> "C1", "C2" -> "C1")
  private val ComponentSize = Map("A1" -> 8L, "Z" -> 1L, "C1" -> 2L)
  private val Community: Map[String, String] =
    K4.map(_ -> "A1").toMap ++ (Tri :+ "P").map(_ -> "B1").toMap ++
      Map("Z" -> "Z", "C1" -> "C1", "C2" -> "C1")
  private val CommunitySize = Map("A1" -> 4L, "B1" -> 4L, "Z" -> 1L, "C1" -> 2L)
  private val CrossDegree = Map("A4" -> 1, "B1" -> 1).withDefaultValue(0)
  private val Participation = Map("A4" -> "0.375", "B1" -> "0.4444").withDefaultValue("0")

  private val Window = "all"
  private val RunId = "sc-run:v1:" + ("b" * 64)

  // ------------------------------------------------------------------ the export, as CSV

  private def q(s: String): String =
    if (s.exists(c => c == ',' || c == '"' || c == '\n')) "\"" + s.replace("\"", "\"\"") + "\""
    else s

  private def csv(header: List[String], rows: List[List[String]]): String =
    (header :: rows).map(_.map(q).mkString(",")).mkString("", "\n", "\n")

  private val Stems: List[(String, String)] = List(
    "publicationCount" -> "Long",
    "distinctCoauthorCount" -> "Long",
    "totalCoauthorOccurrences" -> "Long",
    "averageCoauthorsPerPaper" -> "Double",
    "maxCoauthorsOnOnePaper" -> "Long",
    "weightedDegree" -> "Long",
    "oversizeWorkCount" -> "Long",
    "crossCommunityDegree" -> "Long",
    "externalCommunitiesTouched" -> "Long",
    "participationCoefficient" -> "Double",
    "coreness" -> "Int",
    "componentId" -> "String",
    "componentSize" -> "Long",
    "communityId" -> "String",
    "communitySize" -> "Long"
  )

  private val cfg = ServiceFx.cfg()
  private val labels = cfg.spark.windows.keys.toList.sorted

  private def value(stem: String, n: String, label: String): String =
    if (label != Window) ""
    else
      stem match {
        case "distinctCoauthorCount"      => Degree(n).toString
        case "crossCommunityDegree"       => CrossDegree(n).toString
        case "externalCommunitiesTouched" => CrossDegree(n).toString
        case "participationCoefficient"   => Participation(n)
        case "coreness"                   => Core(n).toString
        case "componentId"                => id(Component(n))
        case "componentSize"              => ComponentSize(Component(n)).toString
        case "communityId"                => id(Community(n))
        case "communitySize"              => CommunitySize(Community(n)).toString
        case _                            => ""
      }

  private val researchersCsv: String = csv(
    List(
      "~id",
      "~label",
      "displayName:String(single)",
      "resolved:Bool(single)",
      "runId:String(single)"
    ) ++
      (for { l <- labels; (s, t) <- Stems } yield s + "_" + l + ":" + t + "(single)") ++
      List("nameKey:String(single)", "baseNameKey:String(single)"),
    All.map { n =>
      List(id(n), "Researcher", "Researcher " + n, "true", RunId) ++
        (for { l <- labels; (s, _) <- Stems } yield value(s, n, l)) ++
        List("researcher " + n.toLowerCase, "researcher " + n.toLowerCase)
    }
  )

  private val snapshotCsv: String = csv(
    List(
      "~id",
      "~label",
      "datasetSnapshot:String(single)",
      "graphVersion:String(single)",
      "metricVersion:String(single)",
      "exportVersion:String(single)",
      "runId:String(single)"
    ),
    List(
      List(RunId, "DatasetSnapshot", "kg-snapshot", "kg-graph", "kg-metrics", "kg-export", RunId)
    )
  )

  private val edgesCsv: String = csv(
    List(
      "~id",
      "~from",
      "~to",
      "~label",
      "window:String",
      "windowStart:Int",
      "windowEnd:Int",
      "jointPublicationCount:Long",
      "firstCollaborationYear:Int",
      "lastCollaborationYear:Int",
      "supportingWorkIds:String",
      "supportingWorkCount:Int",
      "evidencePointer:String",
      "bothResolved:Bool",
      "graphVersion:String",
      "runId:String"
    ),
    Edges.map { case (a, b) =>
      val eid = "edge:" + id(a) + "|" + id(b) + "|" + Window
      val range = cfg.spark.windows(Window)
      List(
        eid,
        id(a),
        id(b),
        "COAUTHORED_WITH",
        Window,
        range.startYear.toString,
        range.endYear.toString,
        "1",
        "2023",
        "2023",
        "dblp:conf/k/W" + a + b,
        "1",
        "export/evidence/coauthor/shard=0000.jsonl#" + eid,
        "true",
        "kg-graph",
        RunId
      )
    }
  )

  private def edgeId(a: String, b: String): String =
    "edge:" + id(if (a < b) a else b) + "|" + id(if (a < b) b else a) + "|" + Window

  private lazy val graph: InMemoryGraph = {
    val objects = new InMemoryObjectStore
    val bucket = "kg-export"
    def put(key: String, text: String): Unit =
      objects.putIfAbsent(bucket, key, text.getBytes(StandardCharsets.UTF_8), "kg-test")
    put("vertices/Researcher-00000.csv", researchersCsv)
    put("vertices/DatasetSnapshot-00000.csv", snapshotCsv)
    put("edges/COAUTHORED_WITH-00000.csv", edgesCsv)
    val g = new InMemoryGraph(cfg.algorithms.bridge.maxPathLength, cfg.spark.windows)
    val loader = new FakeGraphLoader(g, objects)
    def load(kind: GraphLoadKind, prefix: String): Unit = {
      val st =
        loader.status(loader.startLoad(GraphLoadRequest(kind, "s3://" + bucket + "/" + prefix)))
      if (st.state != GraphLoadState.Succeeded)
        throw new IllegalStateException("fixture did not load: " + st.state + " " + st.errors)
    }
    load(GraphLoadKind.Vertices, "vertices/")
    load(GraphLoadKind.Edges, "edges/")
    g
  }

  private def reader: GraphReader = graph

  // ------------------------------------------------------------------ KG-1 distinct degree

  test("KG-1 the graph loads: 11 researchers and 12 coauthor edges") {
    assertEquals(reader.countByLabel("Researcher"), 11L)
    assertEquals(reader.countByLabel("COAUTHORED_WITH"), 12L)
    assertEquals(reader.snapshotRunIds(), List(RunId))
  }

  test("KG-1 distinct degree: the neighbour count of every node is the hand-counted degree") {
    val got =
      All.map(n => n -> reader.neighbors(id(n), Window, 100).map(_.researcherId).toSet.size).toMap
    assertEquals(got, Degree)
  }

  test("KG-1 the neighbours of A4 are A1, A2, A3 and B1, and of the isolated node none") {
    assertEquals(
      reader.neighbors(id("A4"), Window, 100).map(_.researcherId).toSet,
      Set("A1", "A2", "A3", "B1").map(id)
    )
    assertEquals(reader.neighbors(id("Z"), Window, 100), Nil)
  }

  test(
    "KG-1 the stored distinct coauthor count is what the ranking returns, in value then ID order"
  ) {
    val ranked = reader.topResearchers("C_r", Window, 20)
    assertEquals(
      ranked.map(r => r.researcherId.stripPrefix(id("")) -> r.value.toInt),
      List(
        "A4" -> 4,
        "A1" -> 3,
        "A2" -> 3,
        "A3" -> 3,
        "B1" -> 3,
        "B3" -> 3,
        "B2" -> 2,
        "C1" -> 1,
        "C2" -> 1,
        "P" -> 1,
        "Z" -> 0
      )
    )
    assertEquals(ranked.map(_.rank), (1 to 11).toList)
    // the stored value agrees with the edges: the data holds together
    ranked.foreach { r =>
      assertEquals(
        r.value.toInt,
        reader.neighbors(r.researcherId, Window, 100).size,
        r.researcherId
      )
    }
  }

  // ------------------------------------------------------------------ KG-2 components

  test("KG-2 component membership and sizes are what the rows say") {
    val big = reader.componentMembers(id("A1"), Window, 100)
    assertEquals(big.size, Some(8L))
    assertEquals(big.members.map(_.researcherId), (K4 ++ Tri :+ "P").map(id).sorted)
    assert(!big.truncated)
    val z = reader.componentMembers(id("Z"), Window, 100)
    assertEquals(z.size, Some(1L))
    assertEquals(z.members.map(_.researcherId), List(id("Z")))
    val c = reader.componentMembers(id("C1"), Window, 100)
    assertEquals(c.size, Some(2L))
    assertEquals(c.members.map(_.researcherId), List(id("C1"), id("C2")))
  }

  test("KG-2 a limit below the size gives a truncated view with that many members") {
    val v = reader.componentMembers(id("A1"), Window, 3)
    assertEquals(v.size, Some(8L))
    assertEquals(v.members.size, 3)
    assert(v.truncated)
  }

  test("KG-2 a component id that nobody holds is an empty view, not an error") {
    val v = reader.componentMembers(id("Nobody"), Window, 10)
    assertEquals(v.members, Nil)
    assertEquals(v.size, None)
  }

  test("KG-2 reachability over the edges gives the same components as the rows") {
    def reach(start: String): Set[String] = {
      var seen = Set(start)
      var frontier = List(start)
      while (frontier.nonEmpty) {
        val next = frontier
          .flatMap(n =>
            reader.neighbors(id(n), Window, 100).map(_.researcherId.stripPrefix(id("")))
          )
          .filterNot(seen)
          .distinct
        seen = seen ++ next
        frontier = next
      }
      seen
    }
    All.foreach { n =>
      val rows =
        reader.componentMembers(id(Component(n)), Window, 100).members.map(_.researcherId).toSet
      assertEquals(reach(n).map(id), rows, "component of " + n)
    }
  }

  // ------------------------------------------------------------------ KG-3 shortest paths

  private def hops(from: String, to: String, max: Int = 4): Option[List[String]] =
    reader.boundedPath(id(from), id(to), Window, max).map(_.researchers.map(_.stripPrefix(id(""))))

  test("KG-3 shortest paths have the hand-counted hop counts and nodes") {
    assertEquals(hops("A1", "P"), Some(List("A1", "A4", "B1", "B3", "P")))
    assertEquals(hops("A2", "P").map(_.size - 1), Some(4))
    assertEquals(hops("A4", "P"), Some(List("A4", "B1", "B3", "P")))
    assertEquals(hops("B2", "P"), Some(List("B2", "B3", "P")))
    assertEquals(hops("A1", "B2"), Some(List("A1", "A4", "B1", "B2")))
    assertEquals(hops("A1", "A3"), Some(List("A1", "A3")))
    assertEquals(hops("C1", "C2"), Some(List("C1", "C2")))
  }

  test("KG-3 the edges of a path join its consecutive researchers") {
    val p = reader.boundedPath(id("A1"), id("P"), Window, 4).get
    assertEquals(p.edges.size, 4)
    assertEquals(p.researchers.size, 5)
    p.edges.zip(p.researchers.zip(p.researchers.tail)).foreach { case (e, (x, y)) =>
      assertEquals(Set(e.researcherA, e.researcherB), Set(x, y))
    }
    assertEquals(
      p.edges.map(_.edgeId),
      List(("A1", "A4"), ("A4", "B1"), ("B1", "B3"), ("B3", "P")).map { case (x, y) =>
        edgeId(x, y)
      }
    )
  }

  test("KG-3 NO_PATH: the isolated node and the other component are not reachable") {
    assertEquals(hops("A1", "Z"), None)
    assertEquals(hops("Z", "A1"), None)
    assertEquals(hops("A1", "C1"), None)
    assertEquals(hops("C2", "B1"), None)
  }

  test("KG-3 a hop bound below the distance is no path, and out-of-range bounds are refused") {
    assertEquals(hops("A1", "P", 3), None)
    assertEquals(hops("A1", "B2", 2), None)
    assertEquals(hops("A1", "B2", 3).map(_.size - 1), Some(3))
    assert(scala.util.Try(reader.boundedPath(id("A1"), id("P"), Window, 0)).isFailure)
    assert(
      scala.util
        .Try(
          reader.boundedPath(id("A1"), id("P"), Window, cfg.algorithms.bridge.maxPathLength + 1)
        )
        .isFailure
    )
  }

  // ------------------------------------------------------------------ KG-4 bridge

  test("KG-4 the one edge between the two communities is A4 - B1") {
    val x = reader.crossCommunityEdges(id("A1"), id("B1"), Window, 10)
    assertEquals(x.edgeCount, 1L)
    assertEquals(x.sample.map(_.edgeId), List(edgeId("A4", "B1")))
    assertEquals(reader.crossCommunityEdges(id("A1"), id("C1"), Window, 10).edgeCount, 0L)
    assertEquals(reader.crossCommunityEdges(id("B1"), id("Z"), Window, 10).edgeCount, 0L)
  }

  test("KG-4 neighbouring communities of K4: only the triangle's, with one edge") {
    val n = reader.neighboringCommunities(id("A1"), Window, 10)
    assertEquals(n.map(c => c.communityId -> c.edgeCount), List(id("B1") -> 1L))
    assertEquals(reader.neighboringCommunities(id("Z"), Window, 10), Nil)
  }

  test("KG-4 bridge rankings: cross-community degree and participation coefficient") {
    val cross = reader.topResearchers("crossCommunityDegree", Window, 3)
    assertEquals(
      cross.map(r => r.researcherId.stripPrefix(id("")) -> r.value.toInt),
      List("A4" -> 1, "B1" -> 1, "A1" -> 0)
    )
    val part = reader.topResearchers("participationCoefficient", Window, 3)
    assertEquals(part.map(_.researcherId.stripPrefix(id(""))), List("B1", "A4", "A1"))
    assertEquals(
      part.map(_.value),
      List(BigDecimal("0.4444"), BigDecimal("0.375"), BigDecimal("0"))
    )
  }

  // ------------------------------------------------------------------ KG-5 k-core

  test("KG-5 coreness of every node is the stored value: 3 for K4, 2 for the triangle, 1, 0") {
    val got = All.map { n =>
      val p = reader.researcherProfile(id(n), 1).get
      n -> p.windows.find(_.window == Window).flatMap(_.coreness).get
    }.toMap
    assertEquals(got, Core)
  }

  // ------------------------------------------------------------------ KG-6 empty windows

  test("KG-6 a configured window with no edges and no values is empty, never an error") {
    List("2023", "2024").foreach { w =>
      assertEquals(reader.neighbors(id("A1"), w, 10), Nil)
      assertEquals(reader.topResearchers("C_r", w, 5), Nil)
      assertEquals(reader.boundedPath(id("A1"), id("A2"), w, 2), None)
      assertEquals(reader.componentMembers(id("A1"), w, 5).members, Nil)
    }
  }

  // ------------------------------------------------------------------ KG-7 paging

  test("KG-7 coauthor edge pages of A4 cover its four neighbours once each") {
    val p1 = reader.neighborsPage(id("A4"), NeighborEdgeType.Coauthored, Window, None, 2)
    assertEquals(p1.edges.size, 2)
    assert(p1.hasMore)
    val p2 = reader.neighborsPage(id("A4"), NeighborEdgeType.Coauthored, Window, p1.nextAfter, 2)
    assertEquals(p2.edges.size, 2)
    assert(!p2.hasMore)
    val all = (p1.edges ++ p2.edges).map(_.neighborId)
    assertEquals(all.size, 4)
    assertEquals(all.toSet, Set("A1", "A2", "A3", "B1").map(id))
  }
}
