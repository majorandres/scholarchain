package org.scholarchain.storage

import org.scholarchain.storage.aws.NeptuneCypherExecutor
import org.scholarchain.storage.fake.{
  FakeGraphLoader,
  FileGraph,
  InMemoryGraph,
  InMemoryObjectStore,
  UriFileSource
}
import software.amazon.awssdk.core.exception.ApiCallTimeoutException
import software.amazon.awssdk.services.neptunedata.NeptunedataClient
import software.amazon.awssdk.services.neptunedata.model.{
  ExecuteOpenCypherQueryRequest,
  ExecuteOpenCypherQueryResponse
}

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import scala.collection.mutable.ListBuffer
import scala.jdk.CollectionConverters._

/** Phase 10 wave 1 (S10, R-8): `GraphReader.node` and `neighborsPage`, on the hand-written
  * [[ReadsFixture]] with an `AUTHORED` file that carries the edge years. The in-memory graph, the
  * file-backed graph and the Cypher reader (over a stub executor) must give the same answers, and
  * the expected values are written by hand from the fixture tables.
  */
class Phase10GraphSpec extends munit.FunSuite {

  private val Windows = ReadsFixture.Windows
  private val Run = ReadsFixture.Run
  private val templates = new CypherTemplates(4, Windows)

  /** AUTHORED edges au0..au6 with the work year, as the real export writes it. W4 has no year. */
  private val authoredCsv: String =
    "~id,~from,~to,~label,position:Int,year:Int,mentionCount:Long,resolved:Bool,runId:String\n" +
      List(
        List("au0", "R1", "W1", "AUTHORED", "0", "2023", "1", "true", Run),
        List("au1", "R1", "W2", "AUTHORED", "1", "2024", "", "true", Run),
        List("au2", "R1", "W3", "AUTHORED", "2", "2023", "2", "false", Run),
        List("au3", "R1", "W4", "AUTHORED", "3", "", "", "", Run),
        List("au4", "R2", "W1", "AUTHORED", "4", "2023", "1", "true", Run),
        List("au5", "R2", "W2", "AUTHORED", "5", "2024", "1", "true", Run),
        List("au6", "R2", "W5", "AUTHORED", "6", "2024", "1", "true", Run)
      ).map(_.mkString(",")).mkString("", "\n", "\n")

  private lazy val root: Path = {
    val dir = ReadsFixture.write(Files.createTempDirectory("p10graph-"))
    Files.write(
      dir.resolve("export/neptune/edges/AUTHORED-00000.csv"),
      authoredCsv.getBytes(StandardCharsets.UTF_8)
    )
    // an unresolved author is a Researcher vertex whose ID is a mention ID (as in the r4 graph)
    Files.write(
      dir.resolve("export/neptune/vertices/Researcher-00001.csv"),
      ("~id,~label,displayName:String(single),resolved:Bool(single)\n" +
        UnresolvedId + ",Researcher,Unresolved Person,false\n").getBytes(StandardCharsets.UTF_8)
    )
    dir
  }

  private val UnresolvedId: String = "sc-mention:v1:" + "ab" * 32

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
      timeout: Option[Long] = None,
      clock: () => Long = () => System.nanoTime()
  ): FileGraph = {
    val g = FileGraph.open(
      Files.createTempDirectory("p10state-"),
      4,
      new UriFileSource(new InMemoryObjectStore),
      Windows,
      timeout,
      clock
    )
    List("vertices", "edges").foreach { d =>
      val kind = if (d == "vertices") GraphLoadKind.Vertices else GraphLoadKind.Edges
      val id = g.loader.startLoad(
        GraphLoadRequest(kind, root.resolve("export/neptune/" + d + "/").toUri.toString)
      )
      assertEquals(g.loader.status(id).state, GraphLoadState.Succeeded)
    }
    g
  }

  private lazy val fileGraph: FileGraph = openFile()
  private lazy val stub = new GraphStubExecutor(mem, templates)
  private lazy val cypher = new CypherGraphReader(stub, templates)

  private def readers: List[(String, GraphReader)] =
    List("in-memory" -> mem, "file" -> fileGraph.reader, "cypher" -> cypher)

  private def each(body: (String, GraphReader) => Unit): Unit =
    readers.foreach { case (n, r) => body(n, r) }

  private def ids(p: NeighborPage): List[(String, String)] =
    p.edges.map(e => e.edgeId -> e.neighborId)

  // ------------------------------------------------------------------------- node

  private val r1Keys: Set[String] = Set(
    "displayName",
    "resolved",
    "mentionCount",
    "hasResearcherRecord",
    "publicationCount_all",
    "distinctCoauthorCount_all",
    "totalCoauthorOccurrences_all",
    "averageCoauthorsPerPaper_all",
    "maxCoauthorsOnOnePaper_all",
    "weightedDegree_all",
    "crossCommunityDegree_all",
    "externalCommunitiesTouched_all",
    "participationCoefficient_all",
    "coreness_all",
    "componentId_all",
    "componentSize_all",
    "communityId_all",
    "communitySize_all",
    "distinctCoauthorCount_2023",
    "communityId_2023",
    "communitySize_2023",
    "componentId_2023",
    "componentSize_2023"
  )

  test("node: a researcher has its label, ID and display and window properties only") {
    each { (n, r) =>
      val node = r.node("R1").getOrElse(fail(n + ": no node"))
      assertEquals(node.id, "R1", n)
      assertEquals(node.label, "Researcher", n)
      assertEquals(node.properties.keySet, r1Keys, n)
      assertEquals(node.properties("displayName"), "Wei Wang 0001", n)
      assertEquals(node.properties("resolved"), "true", n)
      assertEquals(node.properties("mentionCount"), "7", n)
      assertEquals(node.properties("publicationCount_all"), "10", n)
      assertEquals(node.properties("averageCoauthorsPerPaper_all"), "2.5", n)
      assertEquals(node.properties("communityId_2023"), "com-1", n)
    }
  }

  test("node: no internal load field, key, external ID or long text is ever returned") {
    val forbidden = Set(
      "nameKey",
      "baseNameKey",
      "externalIds",
      "graphVersion",
      "runId",
      "sourceWorkIds",
      "sourceDatasets",
      "evidencePointer"
    )
    each { (n, r) =>
      List("R1", "R2", "W1", "T1", "I1", "m-a", Run).foreach { id =>
        val node = r.node(id).getOrElse(fail(n + ": no node " + id))
        // the snapshot's own run and version fields are its display properties
        if (node.label != "DatasetSnapshot")
          assertEquals(node.properties.keySet.intersect(forbidden), Set(), n + " " + id)
      }
    }
  }

  test(
    "node: a work, a topic, an institution, a mention and the snapshot (empty cells are absent)"
  ) {
    each { (n, r) =>
      assertEquals(
        r.node("W1"),
        Some(
          GraphNode(
            "W1",
            "Work",
            Map(
              "title" -> "Alpha, the \"first\"",
              "year" -> "2023",
              "teamSize" -> "3",
              "venueId" -> "V1"
            )
          )
        ),
        n
      )
      assertEquals(
        r.node("W5").map(_.properties),
        Some(Map("title" -> "Epsilon", "year" -> "2024", "teamSize" -> "2")),
        n
      )
      assertEquals(r.node("T1"), Some(GraphNode("T1", "Topic", Map("name" -> "Graph Theory"))), n)
      assertEquals(
        r.node("I3"),
        Some(GraphNode("I3", "Institution", Map("name" -> "Other Lab"))),
        n
      )
      assertEquals(
        r.node("m-a"),
        Some(
          GraphNode("m-a", "AuthorMention", Map("matchPath" -> "name_orcid", "clusterSize" -> "2"))
        ),
        n
      )
      assertEquals(
        r.node(Run).map(_.properties),
        Some(
          Map(
            "datasetSnapshot" -> "dblp.reads",
            "graphVersion" -> "spark-graph-v1",
            "metricVersion" -> "spark-metrics-v1",
            "exportVersion" -> "spark-exports-v1",
            "runId" -> Run
          )
        ),
        n
      )
    }
  }

  test("node: an unresolved author (a Researcher vertex with a mention-format ID) is found") {
    each { (n, r) =>
      assertEquals(
        r.node(UnresolvedId),
        Some(
          GraphNode(
            UnresolvedId,
            "Researcher",
            Map("displayName" -> "Unresolved Person", "resolved" -> "false")
          )
        ),
        n
      )
    }
  }

  test("node: an unknown, empty or implausible ID is None, and a malformed ID is not an error") {
    each { (n, r) =>
      assertEquals(r.node("nope"), None, n)
      assertEquals(r.node("r1"), None, n) // IDs are case sensitive
      assertEquals(r.node(""), None, n)
      assertEquals(r.node("x" * (CypherTemplates.MaxParamChars + 1)), None, n)
      assertEquals(r.node("R1' OR 1=1 //"), None, n)
    }
  }

  test("node: the Cypher reader sends no query for an implausible ID") {
    val ex = new GraphStubExecutor(mem, templates)
    val r = new CypherGraphReader(ex, templates)
    assertEquals(r.node(""), None)
    assertEquals(r.node("x" * 5000), None)
    assertEquals(ex.sent.toList, Nil)
    assertEquals(r.node("R1").map(_.id), Some("R1"))
    assertEquals(ex.sent.size, 1)
  }

  test(
    "node: the Cypher reader decodes numbers and booleans as stored text, and TextChunk is no node"
  ) {
    val rows = List(
      Map[String, ujson.Value](
        "nodeId" -> ujson.Str("R9"),
        "labels" -> ujson.Arr(ujson.Str("Researcher")),
        "displayName" -> ujson.Str("Nine"),
        "resolved" -> ujson.Bool(true),
        "mentionCount" -> ujson.Num(3),
        "averageCoauthorsPerPaper_all" -> ujson.Num(2.5),
        "nameKey" -> ujson.Str("nine"),
        "title" -> ujson.Null
      )
    )
    val one = new CypherGraphReader(_ => rows, templates)
    assertEquals(
      one.node("R9"),
      Some(
        GraphNode(
          "R9",
          "Researcher",
          Map(
            "displayName" -> "Nine",
            "resolved" -> "true",
            "mentionCount" -> "3",
            "averageCoauthorsPerPaper_all" -> "2.5"
          )
        )
      )
    )
    val chunk = new CypherGraphReader(
      _ =>
        List(
          Map[String, ujson.Value](
            "nodeId" -> ujson.Str("c1"),
            "labels" -> ujson.Arr(ujson.Str("TextChunk"))
          )
        ),
      templates
    )
    assertEquals(chunk.node("c1"), None)
    val nolabel = new CypherGraphReader(
      _ => List(Map[String, ujson.Value]("nodeId" -> ujson.Str("c1"))),
      templates
    )
    assertEquals(nolabel.node("c1"), None)
  }

  // ------------------------------------------------------------------------- neighbours

  test("neighbours: COAUTHORED_WITH of one window, ordered by edge ID, with the full edge") {
    each { (n, r) =>
      val p = r.neighborsPage("R1", NeighborEdgeType.Coauthored, "all", None, 10)
      assertEquals(
        ids(p),
        List("e1-r1r2-all" -> "R2", "e2-r3r1-all" -> "R3", "e3-r1r4-all" -> "R4"),
        n
      )
      assertEquals(p.hasMore, false, n)
      assertEquals(p.nextAfter, None, n)
      assertEquals(p.nodeId, "R1", n)
      assertEquals(p.window, "all", n)
      assertEquals(p.edgeType, NeighborEdgeType.Coauthored, n)
      assertEquals(p.edges.map(_.neighborLabel).distinct, List("Researcher"), n)
      assertEquals(p.edges.flatMap(_.authored), Nil, n)
      val e1 = p.edges.head.coauthor.getOrElse(fail(n + ": no edge"))
      assertEquals(e1.jointPublicationCount, 3L, n)
      assertEquals(e1.supportingWorkIds, List("W1", "W2", "W3"), n)
      assertEquals(e1.window, "all", n)
      // the other direction: R3 -> R1 is stored, R1 is the target
      assertEquals(p.edges(1).coauthor.map(_.researcherA), Some("R3"), n)
    }
  }

  test("neighbours: paging with a cursor, edges strictly after it, hasMore from the probe") {
    each { (n, r) =>
      val p1 = r.neighborsPage("R1", NeighborEdgeType.Coauthored, "all", None, 2)
      assertEquals(ids(p1), List("e1-r1r2-all" -> "R2", "e2-r3r1-all" -> "R3"), n)
      assertEquals(p1.hasMore, true, n)
      assertEquals(p1.nextAfter, Some("e2-r3r1-all"), n)
      val p2 = r.neighborsPage("R1", NeighborEdgeType.Coauthored, "all", p1.nextAfter, 2)
      assertEquals(ids(p2), List("e3-r1r4-all" -> "R4"), n)
      assertEquals(p2.hasMore, false, n)
      assertEquals(p2.afterEdgeId, Some("e2-r3r1-all"), n)
      // an exact fit has no next page
      val exact = r.neighborsPage("R1", NeighborEdgeType.Coauthored, "all", None, 3)
      assertEquals(exact.edges.size, 3, n)
      assertEquals(exact.hasMore, false, n)
      // a cursor that is not an edge ID of the node still means "strictly after"
      val mid = r.neighborsPage("R1", NeighborEdgeType.Coauthored, "all", Some("e1-r1r2-all~"), 10)
      assertEquals(ids(mid), List("e2-r3r1-all" -> "R3", "e3-r1r4-all" -> "R4"), n)
      // past the end: an empty page, not an error
      val end = r.neighborsPage("R1", NeighborEdgeType.Coauthored, "all", Some("zzz"), 10)
      assertEquals(end.edges, Nil, n)
      assertEquals(end.hasMore, false, n)
    }
  }

  test("neighbours: the window selects the edges that carry it") {
    each { (n, r) =>
      assertEquals(
        ids(r.neighborsPage("R1", NeighborEdgeType.Coauthored, "2023", None, 10)),
        List("e6-r1r2-2023" -> "R2"),
        n
      )
      assertEquals(
        r.neighborsPage("R1", NeighborEdgeType.Coauthored, "2024", None, 10).edges,
        Nil,
        n
      )
      assertEquals(
        ids(r.neighborsPage("R2", NeighborEdgeType.Coauthored, "all", None, 10)),
        List("e1-r1r2-all" -> "R1", "e4-r2r3-all" -> "R3"),
        n
      )
    }
  }

  test("neighbours: AUTHORED from a researcher lists works whose year is in the window") {
    each { (n, r) =>
      val all = r.neighborsPage("R1", NeighborEdgeType.Authored, "all", None, 10)
      // W4 has no year: it is in no window, `all` included
      assertEquals(ids(all), List("au0" -> "W1", "au1" -> "W2", "au2" -> "W3"), n)
      assertEquals(all.edges.map(_.neighborLabel).distinct, List("Work"), n)
      assertEquals(all.edges.flatMap(_.coauthor), Nil, n)
      assertEquals(
        all.edges.head.authored,
        Some(AuthoredEdge(Some(0), Some(2023), Some(1L), Some(true))),
        n
      )
      assertEquals(
        all.edges(2).authored,
        Some(AuthoredEdge(Some(2), Some(2023), Some(2L), Some(false))),
        n
      )
      assertEquals(
        ids(r.neighborsPage("R1", NeighborEdgeType.Authored, "2023", None, 10)),
        List("au0" -> "W1", "au2" -> "W3"),
        n
      )
      assertEquals(
        ids(r.neighborsPage("R1", NeighborEdgeType.Authored, "2024", None, 10)),
        List("au1" -> "W2"),
        n
      )
    }
  }

  test("neighbours: AUTHORED into a work lists its researchers, paged") {
    each { (n, r) =>
      val p1 = r.neighborsPage("W1", NeighborEdgeType.Authored, "all", None, 1)
      assertEquals(ids(p1), List("au0" -> "R1"), n)
      assertEquals(p1.edges.head.neighborLabel, "Researcher", n)
      assertEquals(p1.hasMore, true, n)
      val p2 = r.neighborsPage("W1", NeighborEdgeType.Authored, "all", p1.nextAfter, 1)
      assertEquals(ids(p2), List("au4" -> "R2"), n)
      assertEquals(p2.hasMore, false, n)
      assertEquals(
        ids(r.neighborsPage("W2", NeighborEdgeType.Authored, "2023", None, 10)),
        Nil,
        n
      )
    }
  }

  test("neighbours: an unknown node, or a node without such edges, is an empty page") {
    each { (n, r) =>
      assertEquals(
        r.neighborsPage("nope", NeighborEdgeType.Coauthored, "all", None, 5).edges,
        Nil,
        n
      )
      assertEquals(r.neighborsPage("nope", NeighborEdgeType.Authored, "all", None, 5).edges, Nil, n)
      assertEquals(r.neighborsPage("T1", NeighborEdgeType.Coauthored, "all", None, 5).edges, Nil, n)
      assertEquals(r.neighborsPage("R5", NeighborEdgeType.Authored, "all", None, 5).edges, Nil, n)
    }
  }

  test("neighbours: bad window, limit and parameters are refused before any query") {
    val ex = new GraphStubExecutor(mem, templates)
    val c = new CypherGraphReader(ex, templates)
    (readers.map(_._2) :+ c).foreach { r =>
      intercept[MalformedItem](r.neighborsPage("R1", NeighborEdgeType.Coauthored, "1999", None, 5))
      intercept[MalformedItem](r.neighborsPage("R1", NeighborEdgeType.Authored, "all) //", None, 5))
      intercept[MalformedItem](r.neighborsPage("R1", NeighborEdgeType.Coauthored, "all", None, 0))
      intercept[MalformedItem](r.neighborsPage("R1", NeighborEdgeType.Coauthored, "all", None, -1))
      intercept[MalformedItem](
        r.neighborsPage("R1", NeighborEdgeType.Coauthored, "all", None, CypherTemplates.MaxLimit)
      )
      intercept[MalformedItem](r.neighborsPage("", NeighborEdgeType.Coauthored, "all", None, 5))
      intercept[MalformedItem](
        r.neighborsPage("R1", NeighborEdgeType.Coauthored, "all", Some(""), 5)
      )
      intercept[MalformedItem](
        r.neighborsPage("R1", NeighborEdgeType.Coauthored, "all", Some("a" * 2000), 5)
      )
    }
    assertEquals(ex.sent.toList, Nil)
  }

  test("the edge type is a closed set: only COAUTHORED_WITH and AUTHORED parse") {
    assertEquals(NeighborEdgeType.parse("COAUTHORED_WITH"), Some(NeighborEdgeType.Coauthored))
    assertEquals(NeighborEdgeType.parse("AUTHORED"), Some(NeighborEdgeType.Authored))
    List("authored", "HAS_TOPIC", "AUTHORED ", "", "AFFILIATED_WITH", "*").foreach(s =>
      assertEquals(NeighborEdgeType.parse(s), None, s)
    )
    assertEquals(NeighborEdgeType.all.map(_.wire), List("COAUTHORED_WITH", "AUTHORED"))
  }

  test("the in-memory graph, the file graph and the Cypher reader agree on every page") {
    val windows = List("all", "2023", "2024")
    val nodes = List("R1", "R2", "R3", "R4", "R5", "W1", "W2", "W3", "W4", "W5", "T1", "nope")
    val afters = List(None, Some("au1"), Some("e2-r3r1-all"), Some("zzz"))
    for {
      node <- nodes
      et <- NeighborEdgeType.all
      w <- windows
      a <- afters
      limit <- List(1, 2, 50)
    } {
      val expected = mem.neighborsPage(node, et, w, a, limit)
      assertEquals(
        fileGraph.reader.neighborsPage(node, et, w, a, limit),
        expected,
        "file " + List(node, et.wire, w, a, limit)
      )
      assertEquals(
        cypher.neighborsPage(node, et, w, a, limit),
        expected,
        "cypher " + List(node, et.wire, w, a, limit)
      )
    }
    List("R1", "R2", "W1", "T1", "m-a", "I1", Run, "nope", UnresolvedId).foreach { id =>
      assertEquals(fileGraph.reader.node(id), mem.node(id), id)
      assertEquals(cypher.node(id), mem.node(id), id)
    }
  }

  // ------------------------------------------------------------------------- templates

  test("exact template texts and parameters of the node read and the neighbour pages") {
    def p(kv: (String, ParamValue)*) = kv.toMap
    def t(s: String) = ParamValue.Text(s)
    def w(n: Long) = ParamValue.Whole(n)
    val coCols =
      "id(e) AS edgeId, id(x) AS fromId, id(y) AS toId, e.window AS window, " +
        "e.jointPublicationCount AS jointPublicationCount, " +
        "e.firstCollaborationYear AS firstCollaborationYear, " +
        "e.lastCollaborationYear AS lastCollaborationYear, " +
        "e.supportingWorkIds AS supportingWorkIds, e.supportingWorkCount AS supportingWorkCount, " +
        "e.evidencePointer AS evidencePointer"
    val auCols =
      "id(e) AS edgeId, id(x) AS fromId, id(y) AS toId, e.position AS position, " +
        "e.year AS year, e.mentionCount AS mentionCount, e.resolved AS resolved"

    val out = templates.neighborsPageCoauthorOut("R1", "all", None, 6)
    assertEquals(
      out.text,
      "MATCH (x:Researcher)-[e:COAUTHORED_WITH]->(y:Researcher) " +
        "WHERE id(x) = $nodeId AND e.window = $window AND id(e) > $afterEdgeId " +
        "RETURN " + coCols + " ORDER BY edgeId LIMIT $limit"
    )
    assertEquals(
      out.parameters,
      p("nodeId" -> t("R1"), "window" -> t("all"), "afterEdgeId" -> t(""), "limit" -> w(6))
    )
    val in = templates.neighborsPageCoauthorIn("R1", "2023", Some("e1"), 6)
    assertEquals(
      in.text,
      "MATCH (x:Researcher)-[e:COAUTHORED_WITH]->(y:Researcher) " +
        "WHERE id(y) = $nodeId AND e.window = $window AND id(e) > $afterEdgeId " +
        "RETURN " + coCols + " ORDER BY edgeId LIMIT $limit"
    )
    assertEquals(
      in.parameters,
      p("nodeId" -> t("R1"), "window" -> t("2023"), "afterEdgeId" -> t("e1"), "limit" -> w(6))
    )
    val aOut = templates.neighborsPageAuthoredOut("R1", "2023", None, 3)
    assertEquals(
      aOut.text,
      "MATCH (x:Researcher)-[e:AUTHORED]->(y:Work) " +
        "WHERE id(x) = $nodeId AND e.year >= $startYear AND e.year <= $endYear " +
        "AND id(e) > $afterEdgeId RETURN " + auCols + " ORDER BY edgeId LIMIT $limit"
    )
    assertEquals(
      aOut.parameters,
      p(
        "nodeId" -> t("R1"),
        "startYear" -> w(2023),
        "endYear" -> w(2023),
        "afterEdgeId" -> t(""),
        "limit" -> w(3)
      )
    )
    val aIn = templates.neighborsPageAuthoredIn("W1", "all", Some("au0"), 3)
    assertEquals(
      aIn.text,
      "MATCH (x:Researcher)-[e:AUTHORED]->(y:Work) " +
        "WHERE id(y) = $nodeId AND e.year >= $startYear AND e.year <= $endYear " +
        "AND id(e) > $afterEdgeId RETURN " + auCols + " ORDER BY edgeId LIMIT $limit"
    )
    assertEquals(aIn.parameters("startYear"), w(1))
    assertEquals(aIn.parameters("endYear"), w(9999))
    assertEquals(aIn.parameters("afterEdgeId"), t("au0"))

    val nodeQ = templates.node("R1")
    assert(
      nodeQ.text.startsWith(
        "MATCH (n) WHERE id(n) = $nodeId RETURN id(n) AS nodeId, labels(n) AS labels, "
      )
    )
    assert(nodeQ.text.endsWith(" LIMIT 1"))
    assertEquals(nodeQ.parameters, p("nodeId" -> t("R1")))
    List(
      "n.displayName AS displayName",
      "n.title AS title",
      "n.name AS name",
      "n.matchPath AS matchPath",
      "n.publicationCount_2023 AS publicationCount_2023",
      "n.componentId_all AS componentId_all",
      "n.runId AS runId"
    ).foreach(c => assert(nodeQ.text.contains(c), c))
    // internal fields are not columns at all (graphVersion and runId are the snapshot's own)
    List("nameKey", "baseNameKey", "externalIds", "sourceWorkIds", "sourceDatasets")
      .foreach(c => assert(!nodeQ.text.contains("n." + c + " "), c))
    // one text for every ID: the ID only ever travels as a parameter
    assertEquals(templates.node("R2").text, nodeQ.text)
  }

  test(
    "the new templates are in allTexts, are constant reads, and take caller values as parameters only"
  ) {
    val texts = templates.phase10Texts
    assertEquals(texts.size, 5)
    assert(texts.subsetOf(templates.allTexts))
    assert(templates.phase9Texts.intersect(texts).isEmpty)
    texts.foreach { t =>
      assert(t.startsWith("MATCH "), t)
      assert(t.contains("LIMIT"), t)
      assert(!t.contains("'") && !t.contains("\""), "a literal in " + t)
      assert(!t.contains("*"), "a variable-length pattern in " + t)
      assert("-\\[".r.findAllIn(t).size <= 1, "more than one relationship in " + t)
      CypherTemplates.WriteWords.foreach { w =>
        assert(!("(?i)\\b" + w + "\\b").r.findFirstIn(t).isDefined, w + " in " + t)
      }
    }
  }

  private val hostile: List[String] = List(
    "R1' OR 1=1 //",
    "R1}) DETACH DELETE n //",
    "x) MATCH (z) SET z.a = 1 //",
    "\\\\ ' \" ` { } ( ) $ ; \u0000 \r\n",
    "$nodeId $limit"
  )

  test("hostile caller values reach only the parameters of the new reads") {
    val sent = ListBuffer.empty[OpenCypherQuery]
    val reader = new CypherGraphReader(q => { sent += q; Nil }, templates)
    def tryRead(f: => Any): Unit =
      try { f; () }
      catch { case _: MalformedItem => () }
    hostile.foreach { v =>
      tryRead(reader.node(v))
      NeighborEdgeType.all.foreach { et =>
        tryRead(reader.neighborsPage(v, et, "all", None, 5))
        tryRead(reader.neighborsPage("R1", et, v, None, 5))
        tryRead(reader.neighborsPage("R1", et, "all", Some(v), 5))
        tryRead(reader.neighborsPage(v, et, "2023", Some(v), 5))
      }
    }
    assert(sent.size >= 25, "too few queries were sent: " + sent.size)
    sent.foreach { q =>
      assert(templates.allTexts.contains(q.text), "text is not a template: " + q.text)
      hostile.foreach(h => assert(!q.text.contains(h), h))
    }
    sent.foreach { q =>
      val json = ujson.read(ParamsJson.write(q.parameters)).obj
      q.parameters.foreach {
        case (k, ParamValue.Text(s))      => assertEquals(json(k).str, s)
        case (k, ParamValue.Whole(n))     => assertEquals(json(k).num.toLong, n)
        case (k, ParamValue.TextList(vs)) => assertEquals(json(k).arr.map(_.str).toList, vs)
      }
    }
    // a hostile value really did arrive as a parameter
    assert(sent.exists(_.parameters.get("nodeId").contains(ParamValue.Text(hostile.head))))
  }

  test("the Cypher reader asks each direction for limit + 1 and merges by edge ID") {
    val ex = new GraphStubExecutor(mem, templates)
    val r = new CypherGraphReader(ex, templates)
    r.neighborsPage("R1", NeighborEdgeType.Coauthored, "all", Some("e0"), 2)
    assertEquals(ex.sent.size, 2)
    assertEquals(
      ex.sent.map(_.text).toList,
      List(
        templates.neighborsPageCoauthorOut("R1", "all", Some("e0"), 3).text,
        templates.neighborsPageCoauthorIn("R1", "all", Some("e0"), 3).text
      )
    )
    ex.sent.foreach { q =>
      assertEquals(q.parameters("limit"), ParamValue.Whole(3L))
      assertEquals(q.parameters("afterEdgeId"), ParamValue.Text("e0"))
    }
    ex.sent.clear()
    r.neighborsPage("W1", NeighborEdgeType.Authored, "2023", None, 4)
    assertEquals(
      ex.sent.map(_.text).toList,
      List(
        templates.neighborsPageAuthoredOut("W1", "2023", None, 5).text,
        templates.neighborsPageAuthoredIn("W1", "2023", None, 5).text
      )
    )
  }

  // ------------------------------------------------------------------------- timeout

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

  test("the new reads carry the graph timeout; a timeout is a typed GraphTimeout, never retried") {
    var calls = 0
    val client = new StubNeptune(_ => { calls += 1; throw ApiCallTimeoutException.create(10000L) })
    val sleeper = new RecordingSleeper
    val exec = new NeptuneCypherExecutor(client, TestRetry.policy(sleeper), 10000L)
    val reader = new CypherGraphReader(exec, templates)
    intercept[GraphTimeout](reader.node("R1"))
    assertEquals(calls, 1)
    val t = intercept[GraphTimeout](
      reader.neighborsPage("R1", NeighborEdgeType.Coauthored, "all", None, 5)
    )
    assertEquals(t.timeoutMs, 10000L)
    assertEquals(calls, 2) // one attempt, then the page read stops at the first timeout
    assertEquals(sleeper.waits.toList, Nil)
    val cfg = client.requests.head.overrideConfiguration().get()
    assertEquals(cfg.apiCallTimeout().get(), java.time.Duration.ofMillis(10000))
    assertEquals(client.requests.head.openCypherQuery(), templates.node("R1").text)
  }

  test("the file-backed graph times out the new reads as a typed error, then has a fresh budget") {
    var now = 0L
    var step = 0L
    val g = openFile(Some(3L), () => { now += step; now })
    step = 1000000L // 1 ms per CSV row; the budget is 3 ms
    intercept[GraphTimeout](g.reader.node("R5")) // the 5th Researcher row
    intercept[GraphTimeout](
      g.reader.neighborsPage("R1", NeighborEdgeType.Coauthored, "all", None, 5)
    )
    step = 0L
    assertEquals(g.reader.node("R5").map(_.label), Some("Researcher"))
    assertEquals(
      g.reader.neighborsPage("R1", NeighborEdgeType.Coauthored, "all", None, 5).edges.size,
      3
    )
  }

  test("the file-backed graph writes nothing when it answers the new reads") {
    val g = openFile()
    def listing(dir: Path): List[(String, Long)] = {
      val s = Files.walk(dir)
      try
        s.iterator()
          .asScala
          .toList
          .map(p =>
            dir.relativize(p).toString -> (if (Files.isRegularFile(p)) Files.size(p) else -1L)
          )
          .sorted
      finally s.close()
    }
    // the state directory is the graph's own; compare it around the reads
    val state = Files.createTempDirectory("p10ro-")
    val ro = FileGraph.open(state, 4, new UriFileSource(new InMemoryObjectStore), Windows)
    ro.loader.startLoad(
      GraphLoadRequest(
        GraphLoadKind.Vertices,
        root.resolve("export/neptune/vertices/").toUri.toString
      )
    )
    ro.loader.startLoad(
      GraphLoadRequest(GraphLoadKind.Edges, root.resolve("export/neptune/edges/").toUri.toString)
    )
    val before = listing(state)
    ro.reader.node("R1")
    ro.reader.neighborsPage("R1", NeighborEdgeType.Authored, "all", None, 5)
    ro.reader.neighborsPage("R1", NeighborEdgeType.Coauthored, "all", None, 5)
    assertEquals(listing(state), before)
    assertEquals(g.reader.node("W1").map(_.id), Some("W1"))
  }
}
