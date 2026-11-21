package org.scholarchain.storage

import org.scholarchain.storage.fake.{
  Csv,
  FakeGraphLoader,
  FileItemTable,
  FileObjectStore,
  InMemoryGraph,
  InMemoryObjectStore
}

import java.nio.file.Files

class GraphAndFileFakeSpec extends munit.FunSuite {

  private val Bucket = "test-graph-bucket"
  private val Run = "sc-run:v1:r4"

  private val vertices =
    """~id,~label,displayName:String(single),runId:String(single)
      |R1,Researcher,"Ada, A.",sc-run:v1:r4
      |R2,Researcher,Bo,sc-run:v1:r4
      |R3,Researcher,Cy,sc-run:v1:r4
      |R4,Researcher,Di,sc-run:v1:r4
      |W1,Work,w1,sc-run:v1:r4
      |W2,Work,w2,sc-run:v1:r4
      |""".stripMargin

  private val snapshot =
    """~id,~label,runId:String(single),erRunId:String(single)
      |sc-run:v1:r4,DatasetSnapshot,sc-run:v1:r4,er1
      |""".stripMargin

  private val header =
    "~id,~from,~to,~label,window:String,windowStart:Int,windowEnd:Int,jointPublicationCount:Long," +
      "firstCollaborationYear:Int,lastCollaborationYear:Int,supportingWorkIds:String," +
      "supportingWorkCount:Int,evidencePointer:String"

  private def co(id: String, a: String, b: String, window: String, works: String): String =
    s"$id,$a,$b,COAUTHORED_WITH,$window,2023,2023,${works.split(";").length},2023,2023,$works," +
      s"${works.split(";").length},export/evidence/coauthor/shard=0001.jsonl#$id"

  private val coauthorEdges = header + "\n" +
    co("E12", "R1", "R2", "all", "W1;W2") + "\n" +
    co("E23", "R2", "R3", "all", "W2") + "\n" +
    co("E34", "R3", "R4", "all", "W2") + "\n" +
    co("E12y", "R1", "R2", "2023", "W1") + "\n"

  private val authored =
    "~id,~from,~to,~label,position:Int\nA1,R1,W1,AUTHORED,0\nA2,R1,W2,AUTHORED,1\nA3,R2,W1,AUTHORED,0\n"

  private final class Env {
    val objects = new InMemoryObjectStore
    val graph = new InMemoryGraph(maxPathLength = 3)
    val loader = new FakeGraphLoader(graph, objects)
    def put(rel: String, text: String): Unit =
      objects.putIfAbsent(
        Bucket,
        "graph/run=sc-run-v1-r4/export/neptune/" + rel,
        text.getBytes("UTF-8"),
        "test"
      )
    def load(kind: GraphLoadKind, dir: String): GraphLoadStatus = {
      val id = loader.startLoad(
        GraphLoadRequest(
          kind,
          "s3://" + Bucket + "/graph/run=sc-run-v1-r4/export/neptune/" + dir + "/"
        )
      )
      loader.status(id)
    }
    def loadAll(): Unit = {
      put("vertices/Researcher-00000.csv", vertices)
      put("vertices/DatasetSnapshot-00000.csv", snapshot)
      put("edges/COAUTHORED_WITH-00000.csv", coauthorEdges)
      put("edges/AUTHORED-00000.csv", authored)
      assertEquals(load(GraphLoadKind.Vertices, "vertices").state, GraphLoadState.Succeeded)
      assertEquals(load(GraphLoadKind.Edges, "edges").state, GraphLoadState.Succeeded)
    }
  }

  test("CSV reader handles quotes, doubled quotes and line breaks inside quotes") {
    val rows = Csv.rows("a,\"b,c\",\"d\"\"e\"\n1,\"x\ny\",\n")
    assertEquals(rows.map(_.toList), List(List("a", "b,c", "d\"e"), List("1", "x\ny", "")))
    intercept[MalformedItem](Csv.rows("a,\"unterminated"))
  }

  test("vertices then edges load; counts by label and the run guard read back") {
    val e = new Env
    e.loadAll()
    assertEquals(e.graph.countByLabel("Researcher"), 4L)
    assertEquals(e.graph.countByLabel("Work"), 2L)
    assertEquals(e.graph.countByLabel("COAUTHORED_WITH"), 4L)
    assertEquals(e.graph.countByLabel("AUTHORED"), 3L)
    assertEquals(e.graph.countByLabel("Topic"), 0L)
    assertEquals(e.graph.snapshotRunIds(), List(Run))
    intercept[MalformedItem](e.graph.countByLabel("Researcher) DETACH DELETE (n"))
  }

  test("a reload is idempotent: same counts, same properties") {
    val e = new Env
    e.loadAll()
    val before = (e.graph.vertexCount, e.graph.edgeCount, e.graph.neighbors("R2", "all", 10))
    e.loadAll()
    assertEquals(
      (e.graph.vertexCount, e.graph.edgeCount, e.graph.neighbors("R2", "all", 10)),
      before
    )
  }

  test("single cardinality properties are overwritten, set properties accumulate") {
    val e = new Env
    e.put("vertices/V1.csv", "~id,~label,name:String(single),tag:String\nR1,Researcher,Old,a\n")
    e.load(GraphLoadKind.Vertices, "vertices")
    e.put("vertices/V2.csv", "~id,~label,name:String(single),tag:String\nR1,Researcher,New,b\n")
    e.load(GraphLoadKind.Vertices, "vertices")
    val v = e.graph.vertex("R1").get
    assertEquals(v.props("name"), List("New"))
    assertEquals(v.props("tag"), List("a", "b"))
  }

  test("the coauthor edge reads back with its evidence pointer and inline supporting works") {
    val e = new Env
    e.loadAll()
    val edge = e.graph.coauthorEdge("E12").get
    assertEquals(edge.supportingWorkIds, List("W1", "W2"))
    assertEquals(edge.supportingWorkCount, 2L)
    assertEquals(edge.window, "all")
    assertEquals(edge.evidencePointer, "export/evidence/coauthor/shard=0001.jsonl#E12")
    assertEquals(e.graph.coauthorEdge("nope"), None)
    // traceability: both researchers are authors of the listed works
    assert(edge.supportingWorkIds.forall(w => e.graph.authoredWorks("R1").contains(w)))
    assert(
      !edge.supportingWorkIds.forall(w => e.graph.authoredWorks("R2").contains(w))
    ) // R2 lacks W2
  }

  test("neighbors are per window, and paths are bounded by maxHops") {
    val e = new Env
    e.loadAll()
    assertEquals(e.graph.neighbors("R2", "all", 10).map(_.researcherId), List("R1", "R3"))
    assertEquals(e.graph.neighbors("R2", "2023", 10).map(_.researcherId), List("R1"))
    assertEquals(e.graph.neighbors("R2", "all", 1).size, 1)
    val p = e.graph.boundedPath("R1", "R4", "all", 3).get
    assertEquals(p.researchers, List("R1", "R2", "R3", "R4"))
    assertEquals(p.edges.map(_.edgeId), List("E12", "E23", "E34"))
    assertEquals(e.graph.boundedPath("R1", "R4", "all", 2), None) // 3 hops needed
    assertEquals(e.graph.boundedPath("R1", "R4", "2023", 3), None) // not connected in 2023
    intercept[MalformedItem](e.graph.boundedPath("R1", "R4", "all", 4)) // over maxPathLength
    intercept[MalformedItem](e.graph.boundedPath("R1", "R4", "all", 0))
  }

  test("an edge file with an array property is refused (L6: edges hold no arrays)") {
    val e = new Env
    e.put("vertices/Researcher-00000.csv", vertices)
    e.load(GraphLoadKind.Vertices, "vertices")
    e.put(
      "edges/bad.csv",
      "~id,~from,~to,~label,supportingWorkIds:String[]\nE1,R1,R2,COAUTHORED_WITH,W1;W2\n"
    )
    val s = e.load(GraphLoadKind.Edges, "edges")
    assert(s.state.isInstanceOf[GraphLoadState.Failed], s.toString)
    assert(s.errors.head.contains("array"))
    assertEquals(e.graph.edgeCount, 0)
  }

  test("an edge whose endpoint vertex is missing fails the load, rows before it stay") {
    val e = new Env
    e.put("vertices/Researcher-00000.csv", vertices)
    e.load(GraphLoadKind.Vertices, "vertices")
    e.put(
      "edges/x.csv",
      "~id,~from,~to,~label\nE1,R1,R2,COAUTHORED_WITH\nE2,R1,GHOST,COAUTHORED_WITH\nE3,R2,R3,COAUTHORED_WITH\n"
    )
    val s = e.load(GraphLoadKind.Edges, "edges")
    assert(s.state.isInstanceOf[GraphLoadState.Failed])
    assert(s.errors.head.contains("FROM_OR_TO_VERTEX_ARE_MISSING"))
    assertEquals(e.graph.edgeCount, 1)
  }

  test("malformed CSV values and ragged rows fail the load with a message") {
    val e = new Env
    e.put("vertices/a.csv", "~id,~label,n:Long(single)\nR1,Researcher,abc\n")
    val s1 = e.load(GraphLoadKind.Vertices, "vertices")
    assert(s1.errors.head.contains("is not a Long"), s1.toString)
    val e2 = new Env
    e2.put("vertices/a.csv", "~id,~label,n:Long(single)\nR1,Researcher\n")
    assert(e2.load(GraphLoadKind.Vertices, "vertices").errors.head.contains("cells"))
    val e3 = new Env
    assert(e3.load(GraphLoadKind.Vertices, "vertices").errors.head.contains("no CSV file"))
    e3.put("edges/e.csv", "~id,~from,~to,~label\nE1,R1,R2,X\n")
    assert(e3.load(GraphLoadKind.Vertices, "edges").errors.head.contains("not a vertex file"))
  }

  test("the reader has no write method (runtime holds read-only credentials)") {
    val names = classOf[GraphReader].getMethods.map(_.getName).toSet
    val writeish = names.filter(n =>
      n.matches("(?i)(start|load|put|write|delete|create|update|insert|merge|set|add|remove).*")
    )
    assertEquals(writeish, Set.empty[String])
    assert(classOf[GraphLoader].getMethods.exists(_.getName == "startLoad"))
    assert(!classOf[GraphLoader].isAssignableFrom(classOf[InMemoryGraph]))
  }

  // ---------------------------------------------------------------- file-backed fakes

  test("file-backed tables keep their items across reopen, and a reload changes nothing") {
    val dir = Files.createTempDirectory("storage-file-fake-")
    val t1 = FileItemTable.open(TableSchemas.EntityLinkCache, 25, dir)
    val items = (1 to 3).map(i =>
      Map[String, Attr]("mention_key" -> Attr.S("m" + i), "er_run_id" -> Attr.S("er"))
    )
    t1.batchPut(items)
    val t2 = FileItemTable.open(TableSchemas.EntityLinkCache, 25, dir)
    assertEquals(t2.size, 3)
    assertEquals(t2.get(Key("m2")), Some(items(1)))
    assertEquals(t2.putIfAbsent(items.head), PutOutcome.Exists(Some(items.head)))
    t2.batchPut(items)
    assertEquals(FileItemTable.open(TableSchemas.EntityLinkCache, 25, dir).size, 3)
  }

  test("file-backed ledger: a RUNNING stage and its later finish survive a reopen") {
    val dir = Files.createTempDirectory("storage-file-fake-")
    val clock = () => java.time.Instant.parse("2026-11-20T12:00:00Z")
    val l1 = new TableRunLedger(FileItemTable.open(TableSchemas.RunLedger, 25, dir), clock)
    l1.start("r", "s", Map("k" -> "v"))
    val l2 = new TableRunLedger(FileItemTable.open(TableSchemas.RunLedger, 25, dir), clock)
    assertEquals(l2.get("r", "s").get.status, RunStatus.Running)
    l2.finish("r", "s", RunStatus.Succeeded, Map("n" -> 1L), None)
    val l3 = new TableRunLedger(FileItemTable.open(TableSchemas.RunLedger, 25, dir), clock)
    assertEquals(l3.get("r", "s").get.status, RunStatus.Succeeded)
    assert(l3.start("r", "s", Map.empty).isInstanceOf[StartResult.AlreadyExists])
  }

  test("file-backed object store: a foreign object without metadata is hashed on conflict") {
    val dir = Files.createTempDirectory("storage-file-fake-")
    val s = new FileObjectStore(dir)
    val key = "graph/run=r/a.csv"
    s.putIfAbsent("b", key, "x".getBytes, "ref")
    assertEquals(
      new FileObjectStore(dir).putIfAbsent("b", key, "x".getBytes, "ref2").getClass.getSimpleName,
      "Skipped"
    )
    // delete the sidecar to mimic an object another writer created
    Files.delete(dir.resolve(".meta").resolve("b").resolve(key + ".json"))
    assert(s.putIfAbsent("b", key, "x".getBytes, "r").isInstanceOf[ObjectPutResult.Skipped])
    assert(s.putIfAbsent("b", key, "y".getBytes, "r").isInstanceOf[ObjectPutResult.Conflict])
    assertEquals(s.head("b", key).get.sha256, None)
  }

  test("the in-memory store treats a foreign object the same way") {
    val s = new InMemoryObjectStore
    s.seedForeign("b", "p/run=r/a", "x".getBytes)
    assert(s.putIfAbsent("b", "p/run=r/a", "x".getBytes, "r").isInstanceOf[ObjectPutResult.Skipped])
    assert(
      s.putIfAbsent("b", "p/run=r/a", "z".getBytes, "r").isInstanceOf[ObjectPutResult.Conflict]
    )
  }
}
