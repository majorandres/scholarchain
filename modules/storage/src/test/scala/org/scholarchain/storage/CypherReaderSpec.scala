package org.scholarchain.storage

import org.scholarchain.storage.aws.{DocumentJson, NeptuneCypherExecutor}
import org.scholarchain.storage.fake.{FakeGraphLoader, InMemoryGraph, InMemoryObjectStore}
import software.amazon.awssdk.core.document.Document
import software.amazon.awssdk.services.neptunedata.NeptunedataClient
import software.amazon.awssdk.services.neptunedata.model.{
  ExecuteOpenCypherQueryRequest,
  ExecuteOpenCypherQueryResponse
}

import java.nio.file.Files
import scala.collection.mutable.ListBuffer
import scala.jdk.CollectionConverters._

/** Stands in for Neptune: it recognises a query by its exact constant text and answers from an
  * [[InMemoryGraph]] in the row shape the service returns. It records every query it receives. It
  * proves the reader's parameter hand-off and row decoding, not the correctness of the openCypher
  * text, which only the real service can show (the bounded integration suite).
  */
final class TemplateStubExecutor(graph: GraphReader, templates: CypherTemplates)
    extends CypherExecutor {
  val sent: ListBuffer[OpenCypherQuery] = ListBuffer.empty

  private def txt(q: OpenCypherQuery, n: String): String = q.parameters(n) match {
    case ParamValue.Text(s) => s
    case other              => throw new IllegalStateException(n + " is not text: " + other)
  }
  private def num(q: OpenCypherQuery, n: String): Int = q.parameters(n) match {
    case ParamValue.Whole(v) => v.toInt
    case other               => throw new IllegalStateException(n + " is not a number: " + other)
  }

  private def edgeRow(e: CoauthorEdge): Map[String, ujson.Value] = Map(
    "edgeId" -> ujson.Str(e.edgeId),
    "fromId" -> ujson.Str(e.researcherA),
    "toId" -> ujson.Str(e.researcherB),
    "window" -> ujson.Str(e.window),
    "jointPublicationCount" -> ujson.Num(e.jointPublicationCount.toDouble),
    "firstCollaborationYear" -> ujson.Num(e.firstCollaborationYear.toDouble),
    "lastCollaborationYear" -> ujson.Num(e.lastCollaborationYear.toDouble),
    "supportingWorkIds" -> ujson.Str(e.supportingWorkIds.mkString(";")),
    "supportingWorkCount" -> ujson.Num(e.supportingWorkCount.toDouble),
    "evidencePointer" -> ujson.Str(e.evidencePointer)
  )

  private val countLabels: Map[String, String] =
    (GraphLabels.nodeLabels ++ GraphLabels.edgeLabels).map(l => templates.count(l).text -> l).toMap

  def run(q: OpenCypherQuery): List[Map[String, ujson.Value]] = {
    sent += q
    q.text match {
      case CypherTemplates.SnapshotRunIds =>
        graph.snapshotRunIds().map(r => Map("runId" -> ujson.Str(r)))
      case CypherTemplates.NeighborsOut =>
        val r = txt(q, "researcherId")
        graph
          .neighbors(r, txt(q, "window"), Int.MaxValue)
          .filter(_.edge.researcherA == r)
          .take(num(q, "limit"))
          .map(n => edgeRow(n.edge))
      case CypherTemplates.NeighborsIn =>
        val r = txt(q, "researcherId")
        graph
          .neighbors(r, txt(q, "window"), Int.MaxValue)
          .filter(_.edge.researcherB == r)
          .take(num(q, "limit"))
          .map(n => edgeRow(n.edge))
      case CypherTemplates.CoauthorEdgeById =>
        graph.coauthorEdge(txt(q, "edgeId")).toList.map(edgeRow)
      case CypherTemplates.AuthoredWorks =>
        graph
          .authoredWorks(txt(q, "researcherId"))
          .toList
          .sorted
          .map(w => Map("workId" -> ujson.Str(w)))
      case text if countLabels.contains(text) =>
        List(Map("c" -> ujson.Num(graph.countByLabel(countLabels(text)).toDouble)))
      case text
          if (1 to templates.maxPathLength)
            .exists(h => templates.path("a", "b", "w", h).text == text) =>
        val hops = (1 to templates.maxPathLength)
          .find(h => templates.path("a", "b", "w", h).text == text)
          .get
        graph.boundedPath(txt(q, "fromId"), txt(q, "toId"), txt(q, "window"), hops).toList.map {
          p =>
            Map(
              "researcherIds" -> ujson.Arr.from(p.researchers.map(ujson.Str(_))),
              "edgeIds" -> ujson.Arr.from(p.edges.map(e => ujson.Str(e.edgeId)))
            )
        }
      case other => throw new IllegalStateException("a query text that is not a template: " + other)
    }
  }
}

class CypherReaderSpec extends munit.FunSuite {

  private val templates = new CypherTemplates(4)

  private lazy val graph: InMemoryGraph = {
    val fx = FixtureExport.write(Files.createTempDirectory("cypher-"))
    val objects = new InMemoryObjectStore
    val g = new InMemoryGraph(4)
    val loader = new FakeGraphLoader(g, objects, strictSingle = true)
    List(
      "vertices/DatasetSnapshot-00000.csv",
      "vertices/Researcher-00000.csv",
      "vertices/Work-00000.csv",
      "edges/AUTHORED-00000.csv",
      "edges/COAUTHORED_WITH-00000.csv"
    ).foreach { rel =>
      objects.putIfAbsent(
        "b",
        "p/export/neptune/" + rel,
        Files.readAllBytes(fx.path("export/neptune/" + rel)),
        "t"
      )
    }
    loader.startLoad(GraphLoadRequest(GraphLoadKind.Vertices, "s3://b/p/export/neptune/vertices/"))
    loader.startLoad(GraphLoadRequest(GraphLoadKind.Edges, "s3://b/p/export/neptune/edges/"))
    g
  }

  private def readerOver(g: GraphReader): (CypherGraphReader, TemplateStubExecutor) = {
    val ex = new TemplateStubExecutor(g, templates)
    (new CypherGraphReader(ex, templates), ex)
  }

  test("the reader answers like the graph it asks, through constant texts and parameters only") {
    val (r, ex) = readerOver(graph)
    assertEquals(r.snapshotRunIds(), graph.snapshotRunIds())
    List("Researcher", "Work", "AUTHORED", "COAUTHORED_WITH", "Topic").foreach(l =>
      assertEquals(r.countByLabel(l), graph.countByLabel(l), l)
    )
    List("R1", "R2", "R3", "sc-mention:v1:m1", "nobody").foreach { id =>
      List("all", "2023").foreach(w =>
        assertEquals(r.neighbors(id, w, 10), graph.neighbors(id, w, 10), id + " " + w)
      )
      assertEquals(r.authoredWorks(id), graph.authoredWorks(id), id)
    }
    assertEquals(r.neighbors("R2", "all", 1), graph.neighbors("R2", "all", 1))
    assertEquals(
      r.coauthorEdge(FixtureExport.edgeAllR1R2),
      graph.coauthorEdge(FixtureExport.edgeAllR1R2)
    )
    assertEquals(r.coauthorEdge("nope"), None)
    (1 to 4).foreach(h =>
      assertEquals(
        r.boundedPath("R1", "R4", "all", h),
        graph.boundedPath("R1", "R4", "all", h),
        "hops " + h
      )
    )
    assertEquals(
      r.boundedPath("R1", "R4", "all", 3).map(_.edges.map(_.edgeId)),
      Some(List(FixtureExport.edgeAllR1R2, FixtureExport.edgeAllR2R3, FixtureExport.edgeAllR3R4))
    )
    // the default batch methods work through the same queries
    assertEquals(r.authoredWorksOf(Set("R1", "R4")), graph.authoredWorksOf(Set("R1", "R4")))
    assertEquals(
      r.coauthorEdges(Set(FixtureExport.edgeAllR2R3)),
      graph.coauthorEdges(Set(FixtureExport.edgeAllR2R3))
    )
    assert(ex.sent.nonEmpty)
    ex.sent.foreach(q => assert(templates.allTexts.contains(q.text), q.text))
  }

  private val hostile: List[String] = List(
    "x' OR 1=1 //",
    "R1\" RETURN 1 //",
    "`n`) DETACH DELETE (n",
    "}) MATCH (m) DETACH DELETE m //",
    "$researcherId",
    "a\nMATCH (n) DELETE n",
    "R1 ; CALL db.labels()",
    "\\\\ ' \" ` { } ( ) $ ; \u0000 \r\n",
    "MERGE (x:Evil) SET x.a = 1",
    "R1' UNION MATCH (n) RETURN n.secret AS edgeId //"
  )

  private def randomHostile(n: Int, seed: Long): List[String] = {
    val rnd = new java.util.Random(seed)
    val alphabet = Array(
      "'",
      "\"",
      "`",
      "}",
      "{",
      "$",
      "\n",
      "\\",
      ")",
      "(",
      ";",
      " ",
      "MATCH ",
      "DELETE ",
      "CREATE ",
      "SET ",
      "RETURN ",
      "//",
      "a",
      "b",
      "0",
      ":",
      "-",
      "->",
      "*"
    )
    (1 to n).toList.map(_ =>
      (1 to (1 + rnd.nextInt(14))).map(_ => alphabet(rnd.nextInt(alphabet.length))).mkString
    )
  }

  test("no query text ever contains a caller value; hostile values only reach the parameters") {
    val inputs = hostile ++ randomHostile(300, 441L)
    val (r, ex) = readerOver(new InMemoryGraph(4))
    inputs.foreach { v =>
      r.neighbors(v, v, 5)
      r.coauthorEdge(v)
      r.authoredWorks(v)
      (1 to 4).foreach(h => r.boundedPath(v, v + "x", v, h))
    }
    assert(ex.sent.size > 2000)
    ex.sent.foreach { q =>
      assert(templates.allTexts.contains(q.text), "text is not a template: " + q.text)
    }
    // every hostile value is intact and escaped in the parameters JSON, and only there
    ex.sent.foreach { q =>
      val json = ujson.read(ParamsJson.write(q.parameters)).obj
      q.parameters.foreach {
        case (k, ParamValue.Text(s))      => assertEquals(json(k).str, s)
        case (k, ParamValue.Whole(n))     => assertEquals(json(k).num.toLong, n)
        case (k, ParamValue.TextList(vs)) => assertEquals(json(k).arr.map(_.str).toList, vs)
      }
    }
    // a text without any `$` or quote of a caller cannot be built from a caller value
    val texts = templates.allTexts
    // ("$researcherId" is a hostile value on purpose: it is also the name of a parameter)
    hostile.filter(_ != "$researcherId").foreach(h => assert(!texts.exists(_.contains(h)), h))
  }

  test("every template is a constant read: MATCH only, no write word, parameters by name") {
    val texts = templates.allTexts
    assert(texts.size >= 5 + GraphLabels.nodeLabels.size + GraphLabels.edgeLabels.size + 4)
    texts.foreach { t =>
      assert(t.startsWith("MATCH "), t)
      CypherTemplates.WriteWords.foreach { w =>
        assert(!("(?i)\\b" + w + "\\b").r.findFirstIn(t).isDefined, w + " in " + t)
      }
      assert(!t.contains("'") && !t.contains("\""), "a literal in " + t)
    }
    List(
      CypherTemplates.NeighborsOut,
      CypherTemplates.NeighborsIn,
      CypherTemplates.CoauthorEdgeById,
      CypherTemplates.AuthoredWorks
    ).foreach(t => assert(t.contains("$"), t))
    assert(
      CypherTemplates.NeighborsOut.contains("$researcherId") && CypherTemplates.NeighborsOut
        .contains("$limit")
    )
  }

  test("labels come from the core allowlist only; a label is never taken from the caller") {
    GraphLabels.nodeLabels.foreach(l =>
      assert(templates.count(l).text.contains("(n:" + l + ")"), l)
    )
    GraphLabels.edgeLabels.foreach(l =>
      assert(templates.count(l).text.contains("[r:" + l + "]"), l)
    )
    List(
      "researcher",
      "Researcher)",
      "Researcher) DETACH DELETE (n",
      "",
      "COAUTHORED_WITH]-()",
      "Nope"
    ).foreach(l => intercept[MalformedItem](templates.count(l)))
    val (r, ex) = readerOver(new InMemoryGraph(4))
    intercept[MalformedItem](r.countByLabel("Researcher) DETACH DELETE (n"))
    assertEquals(ex.sent.size, 0) // refused before any query was built
  }

  test("one constant template per hop count, bounded by the configured maximum") {
    val texts = (1 to 4).map(h => templates.path("a", "b", "w", h).text)
    assertEquals(texts.distinct.size, 4)
    // an explicit chain of exactly h relationships, each tested against the window
    (1 to 4).foreach { h =>
      assert(!texts(h - 1).contains("*"), texts(h - 1))
      assert(!texts(h - 1).contains("ORDER BY"), texts(h - 1))
      assertEquals("-\\[r\\d:COAUTHORED_WITH\\]-".r.findAllIn(texts(h - 1)).size, h)
      assertEquals("r\\d\\.window = \\$window".r.findAllIn(texts(h - 1)).size, h)
    }
    intercept[MalformedItem](templates.path("a", "b", "w", 0))
    intercept[MalformedItem](templates.path("a", "b", "w", 5))
    intercept[IllegalArgumentException](new CypherTemplates(0))
    intercept[IllegalArgumentException](new CypherTemplates(CypherTemplates.AbsoluteMaxHops + 1))
    assertEquals(new CypherTemplates(2).allTexts.count(_.contains("[r1:COAUTHORED_WITH]")), 2)
    assert(
      !new CypherTemplates(8).allTexts.exists(t => t.contains("*1..") || t.contains("length(p)"))
    )
    // empty and oversized parameters, and a bad limit, are refused
    intercept[MalformedItem](templates.coauthorEdge(""))
    intercept[MalformedItem](templates.coauthorEdge("x" * 2000))
    intercept[MalformedItem](templates.neighborsOut("R1", "all", 0))
    intercept[MalformedItem](templates.neighborsOut("R1", "all", 10001))
  }

  test(
    "finding 9: the path search goes by increasing depth and stops at the first hop count with a result"
  ) {
    val pathTexts = (1 to 4).map(h => templates.path("a", "b", "w", h).text).toSet
    def pathQueries(ex: TemplateStubExecutor): List[String] =
      ex.sent.toList.map(_.text).filter(pathTexts.contains)
    def expected(from: String, to: String, w: String, upTo: Int): List[String] =
      (1 to upTo).toList.map(h => templates.path(from, to, w, h).text)
    // R1 to R4 needs three hops (R1-R2-R3-R4): the templates for 1, 2 and 3 run, never 4
    val (r, ex) = readerOver(graph)
    assertEquals(
      r.boundedPath("R1", "R4", "all", 4).map(_.researchers),
      Some(List("R1", "R2", "R3", "R4"))
    )
    assertEquals(pathQueries(ex), expected("R1", "R4", "all", 3))
    // a neighbour: one query only
    val (r1, ex1) = readerOver(graph)
    assert(r1.boundedPath("R1", "R2", "all", 4).isDefined)
    assertEquals(pathQueries(ex1), expected("R1", "R2", "all", 1))
    // no path within the bound: every hop count up to the bound runs once
    val (r2, ex2) = readerOver(graph)
    assertEquals(r2.boundedPath("R1", "R4", "all", 2), None)
    assertEquals(pathQueries(ex2), expected("R1", "R4", "all", 2))
    // a window with no connection runs them all, and every text is still a constant
    val (r3, ex3) = readerOver(graph)
    assertEquals(r3.boundedPath("R1", "R4", "2023", 4), None)
    assertEquals(pathQueries(ex3), expected("R1", "R4", "2023", 4))
    ex3.sent.foreach(q => assert(templates.allTexts.contains(q.text), q.text))
    // out-of-range hop counts are still refused before any query
    val (r4, ex4) = readerOver(graph)
    intercept[MalformedItem](r4.boundedPath("R1", "R4", "all", 0))
    intercept[MalformedItem](r4.boundedPath("R1", "R4", "all", 5))
    assertEquals(ex4.sent.size, 0)
  }

  test("rows that do not have the expected columns are refused, not guessed") {
    def exec(rows: List[Map[String, ujson.Value]]): CypherGraphReader =
      new CypherGraphReader(_ => rows, templates)
    intercept[MalformedItem](exec(List(Map("edgeId" -> ujson.Str("e")))).coauthorEdge("e"))
    intercept[MalformedItem](exec(List(Map("runId" -> ujson.Num(1)))).snapshotRunIds())
    intercept[MalformedItem](exec(List(Map("c" -> ujson.Str("3")))).countByLabel("Work"))
    intercept[MalformedItem](
      exec(List(Map("researcherIds" -> ujson.Arr("a", "b"), "edgeIds" -> ujson.Arr("e1", "e2"))))
        .boundedPath("a", "b", "all", 2)
    )
    assertEquals(exec(Nil).countByLabel("Work"), 0L)
    assertEquals(exec(Nil).boundedPath("a", "b", "all", 2), None)
  }

  // ------------------------------------------------------------------ the SDK adapter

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

  private def stubClient(
      onQuery: ExecuteOpenCypherQueryRequest => ExecuteOpenCypherQueryResponse
  ): StubNeptune = new StubNeptune(onQuery)

  private def resultsDoc(rows: Map[String, Document]*): Document =
    Document.fromList(rows.map(m => Document.fromMap(m.asJava)).asJava)

  test("ExecuteOpenCypherQuery: constant text, caller values only in the parameters string") {
    val client = stubClient { r =>
      val rows =
        if (r.openCypherQuery().contains("count(")) resultsDoc(Map("c" -> Document.fromNumber(7)))
        else resultsDoc()
      ExecuteOpenCypherQueryResponse.builder().results(rows).build()
    }
    val sleeper = new RecordingSleeper
    val exec = new NeptuneCypherExecutor(client, TestRetry.policy(sleeper), 10000L)
    val reader = new CypherGraphReader(exec, templates)
    val evil = "R1' }) DETACH DELETE (n //"
    assertEquals(reader.countByLabel("Work"), 7L)
    assertEquals(reader.coauthorEdge(evil), None)
    val sent = client.requests
    assertEquals(sent.head.openCypherQuery(), templates.count("Work").text)
    assert(sent.head.parameters() == null) // no parameters: the field is not sent
    assertEquals(sent(1).openCypherQuery(), CypherTemplates.CoauthorEdgeById)
    assertEquals(ujson.read(sent(1).parameters()).obj("edgeId").str, evil)
    assert(!sent(1).openCypherQuery().contains("DETACH"))
    val lim = exec.request(templates.neighborsOut("R1", "all", 25))
    assertEquals(ujson.read(lim.parameters()).obj("limit").num, 25.0)
    assertEquals(ujson.read(lim.parameters()).obj.keySet, Set("researcherId", "window", "limit"))
  }

  test("a throttled query is retried with backoff, any other error is not retried") {
    var calls = 0
    val flaky = stubClient { _ =>
      calls += 1
      if (calls < 3) throw AwsTestErrors.service(400, "ThrottlingException")
      ExecuteOpenCypherQueryResponse
        .builder()
        .results(resultsDoc(Map("c" -> Document.fromNumber(2))))
        .build()
    }
    val sleeper = new RecordingSleeper
    val r1 =
      new CypherGraphReader(
        new NeptuneCypherExecutor(flaky, TestRetry.policy(sleeper), 10000L),
        templates
      )
    assertEquals(r1.countByLabel("Topic"), 2L)
    assertEquals(calls, 3)
    assertEquals(sleeper.waits.toList, List(100L, 200L))
    var denied = 0
    val forbidden = stubClient { _ =>
      denied += 1; throw AwsTestErrors.service(403, "AccessDeniedException")
    }
    val r2 = new CypherGraphReader(
      new NeptuneCypherExecutor(forbidden, TestRetry.policy(new RecordingSleeper), 10000L),
      templates
    )
    intercept[software.amazon.awssdk.awscore.exception.AwsServiceException](
      r2.countByLabel("Topic")
    )
    assertEquals(denied, 1)
  }

  test("documents become JSON, and results are a list of row objects") {
    val d = Document.fromMap(
      Map(
        "s" -> Document.fromString("x"),
        "n" -> Document.fromNumber(3),
        "b" -> Document.fromBoolean(true),
        "l" -> Document.fromList(List(Document.fromString("a")).asJava),
        "z" -> Document.fromNull()
      ).asJava
    )
    val j = DocumentJson.toJson(d)
    assertEquals(j("s").str, "x")
    assertEquals(j("n").num, 3.0)
    assertEquals(j("b").bool, true)
    assertEquals(j("l")(0).str, "a")
    assertEquals(j("z"), ujson.Null)
    assertEquals(NeptuneCypherExecutor.rows(ujson.Null), Nil)
    assertEquals(
      NeptuneCypherExecutor.rows(ujson.Obj("results" -> ujson.Arr(ujson.Obj("a" -> 1)))).size,
      1
    )
    intercept[MalformedItem](NeptuneCypherExecutor.rows(ujson.Str("x")))
    intercept[MalformedItem](NeptuneCypherExecutor.rows(ujson.Arr(ujson.Str("x"))))
  }
}
