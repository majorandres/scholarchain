package org.scholarchain.storage

import org.scholarchain.storage.fake.{
  FakeGraphLoader,
  FileGraph,
  InMemoryGraph,
  InMemoryObjectStore,
  UriFileSource
}

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

class FileGraphSpec extends munit.FunSuite {

  private val files = new UriFileSource(new InMemoryObjectStore)

  private def tmp(): Path = Files.createTempDirectory("filegraph-")

  private def uri(root: Path, rel: String): String = root.resolve(rel).toUri.toString

  private def openGraph(dir: Path): FileGraph = FileGraph.open(dir, 4, files)

  private def loadFixture(g: FileGraph, fx: FixtureExport): Unit = {
    val v = g.loader.startLoad(
      GraphLoadRequest(GraphLoadKind.Vertices, uri(fx.root, "export/neptune/vertices/"))
    )
    assertEquals(g.loader.status(v).state, GraphLoadState.Succeeded)
    val e = g.loader.startLoad(
      GraphLoadRequest(GraphLoadKind.Edges, uri(fx.root, "export/neptune/edges/"))
    )
    assertEquals(g.loader.status(e).state, GraphLoadState.Succeeded)
  }

  private def writeCsv(dir: Path, rel: String, text: String): String = {
    val p = dir.resolve(rel)
    Files.createDirectories(p.getParent)
    Files.write(p, text.getBytes(StandardCharsets.UTF_8))
    p.getParent.toUri.toString
  }

  private val goodVertices =
    "~id,~label,name:String(single)\nR1,Researcher,a\nR2,Researcher,b\nW1,Work,w\n"

  test("the export fixture loads: counts by label, run guard source, load statuses") {
    val fx = FixtureExport.write(tmp())
    val g = openGraph(tmp())
    loadFixture(g, fx)
    val r = g.reader
    assertEquals(r.countByLabel("Researcher"), 5L)
    assertEquals(r.countByLabel("Work"), 4L)
    assertEquals(r.countByLabel("DatasetSnapshot"), 1L)
    assertEquals(r.countByLabel("AUTHORED"), 10L)
    assertEquals(r.countByLabel("COAUTHORED_WITH"), 5L)
    assertEquals(r.countByLabel("Topic"), 0L)
    assertEquals(r.snapshotRunIds(), List(fx.runId))
    intercept[MalformedItem](r.countByLabel("Researcher) DETACH DELETE (n"))
    // the quoted title with a comma, quotes and a line break loaded as one row
    assertEquals(g.history.head.total, 5L + 4L + 1L)
    assert(g.history.forall(_.succeeded))
  }

  test("the file-backed graph answers like the in-memory graph on the same files") {
    val fx = FixtureExport.write(tmp())
    val g = openGraph(tmp())
    loadFixture(g, fx)
    val objects = new InMemoryObjectStore
    val mem = new InMemoryGraph(4)
    val memLoader = new FakeGraphLoader(mem, objects, strictSingle = true)
    List(
      "vertices/DatasetSnapshot-00000.csv",
      "vertices/Researcher-00000.csv",
      "vertices/Work-00000.csv",
      "edges/AUTHORED-00000.csv",
      "edges/COAUTHORED_WITH-00000.csv"
    ).foreach { rel =>
      objects.putIfAbsent(
        "b",
        "graph/run=x/export/neptune/" + rel,
        Files.readAllBytes(fx.path("export/neptune/" + rel)),
        "t"
      )
    }
    assertEquals(
      memLoader
        .status(
          memLoader.startLoad(
            GraphLoadRequest(GraphLoadKind.Vertices, "s3://b/graph/run=x/export/neptune/vertices/")
          )
        )
        .state,
      GraphLoadState.Succeeded
    )
    assertEquals(
      memLoader
        .status(
          memLoader.startLoad(
            GraphLoadRequest(GraphLoadKind.Edges, "s3://b/graph/run=x/export/neptune/edges/")
          )
        )
        .state,
      GraphLoadState.Succeeded
    )
    val r = g.reader
    List("R1", "R2", "R3", "R4", "sc-mention:v1:m1", "nobody").foreach { id =>
      List("all", "2023", "2024").foreach { w =>
        assertEquals(r.neighbors(id, w, 10), mem.neighbors(id, w, 10), id + " " + w)
      }
      assertEquals(r.authoredWorks(id), mem.authoredWorks(id), id)
    }
    List(FixtureExport.edgeAllR1R2, FixtureExport.edgeAllR3M1, FixtureExport.edge2023R1R2, "nope")
      .foreach { id =>
        assertEquals(r.coauthorEdge(id), mem.coauthorEdge(id), id)
      }
    assertEquals(r.boundedPath("R1", "R4", "all", 3), mem.boundedPath("R1", "R4", "all", 3))
    assertEquals(r.boundedPath("R1", "R4", "all", 2), None)
    assertEquals(
      r.boundedPath("R1", "sc-mention:v1:m1", "all", 3).map(_.researchers),
      Some(List("R1", "R2", "R3", "sc-mention:v1:m1"))
    )
    assertEquals(r.boundedPath("R1", "R4", "2023", 4), None)
    intercept[MalformedItem](r.boundedPath("R1", "R4", "all", 5))
    // batch reads equal the single reads
    val ids = Set(FixtureExport.edgeAllR1R2, FixtureExport.edgeAllR2R3, "nope")
    assertEquals(
      r.coauthorEdges(ids).keySet,
      Set(FixtureExport.edgeAllR1R2, FixtureExport.edgeAllR2R3)
    )
    assertEquals(
      r.authoredWorksOf(Set("R1", "nobody")),
      Map("R1" -> Set("W1", "W2", "W4"), "nobody" -> Set.empty[String])
    )
    val e = r.coauthorEdge(FixtureExport.edgeAllR1R2).get
    assertEquals(e.supportingWorkIds, List("W1", "W2")) // inline prefix of 2
    assertEquals(e.supportingWorkCount, 3L)
  }

  test("a reload adds nothing, also after the graph is reopened and its index rebuilt") {
    val fx = FixtureExport.write(tmp())
    val state = tmp()
    val g = openGraph(state)
    loadFixture(g, fx)
    val before = g.reader.neighbors("R2", "all", 10)
    loadFixture(g, fx)
    assertEquals(g.history.size, 4)
    assert(g.history.drop(2).forall(_.added.isEmpty), g.history.drop(2).toString)
    assertEquals(g.reader.countByLabel("COAUTHORED_WITH"), 5L)
    // a new process: counts come from the state file, the index is rebuilt on the next load
    val g2 = openGraph(state)
    assertEquals(g2.reader.countByLabel("Researcher"), 5L)
    assertEquals(g2.reader.snapshotRunIds(), List(fx.runId))
    loadFixture(g2, fx)
    assert(g2.history.drop(4).forall(_.added.isEmpty), g2.history.drop(4).toString)
    assertEquals(g2.reader.countByLabel("Researcher"), 5L)
    assertEquals(g2.reader.neighbors("R2", "all", 10), before)
  }

  private def failedLoad(g: FileGraph, kind: GraphLoadKind, source: String): GraphLoadStatus = {
    val s = g.loader.status(g.loader.startLoad(GraphLoadRequest(kind, source)))
    assert(s.state.isInstanceOf[GraphLoadState.Failed], s.toString)
    s
  }

  test("a vertex property without (single) and a vertex array are refused, nothing is loaded") {
    val d = tmp()
    val g = openGraph(d)
    val src = writeCsv(d, "v/a.csv", "~id,~label,name:String\nR1,Researcher,a\n")
    val s = failedLoad(g, GraphLoadKind.Vertices, src)
    assert(s.errors.head.contains("(single)"), s.toString)
    assertEquals(g.reader.countByLabel("Researcher"), 0L)
    val src2 = writeCsv(d, "v2/a.csv", "~id,~label,tags:String[]\nR1,Researcher,a;b\n")
    failedLoad(g, GraphLoadKind.Vertices, src2)
  }

  test("an edge file with an array property is refused (L6: edges hold no arrays)") {
    val d = tmp()
    val g = openGraph(d)
    g.loader.startLoad(
      GraphLoadRequest(GraphLoadKind.Vertices, writeCsv(d, "v/a.csv", goodVertices))
    )
    val src = writeCsv(
      d,
      "e/a.csv",
      "~id,~from,~to,~label,supportingWorkIds:String[]\nE1,R1,R2,COAUTHORED_WITH,W1;W2\n"
    )
    val s = failedLoad(g, GraphLoadKind.Edges, src)
    assert(s.errors.head.contains("array"), s.toString)
    assertEquals(g.reader.countByLabel("COAUTHORED_WITH"), 0L)
  }

  test("an edge with a missing endpoint fails the whole job: all rows before it are dropped too") {
    val d = tmp()
    val g = openGraph(d)
    g.loader.startLoad(
      GraphLoadRequest(GraphLoadKind.Vertices, writeCsv(d, "v/a.csv", goodVertices))
    )
    val src = writeCsv(
      d,
      "e/a.csv",
      "~id,~from,~to,~label\nE1,R1,R2,COAUTHORED_WITH\nE2,R1,GHOST,COAUTHORED_WITH\n"
    )
    val s = failedLoad(g, GraphLoadKind.Edges, src)
    assert(s.errors.head.contains("FROM_OR_TO_VERTEX_ARE_MISSING"), s.toString)
    assertEquals(g.reader.countByLabel("COAUTHORED_WITH"), 0L)
    // the half-built index was dropped: a valid job after the failure works and counts correctly
    val ok = writeCsv(d, "e2/a.csv", "~id,~from,~to,~label\nE1,R1,R2,COAUTHORED_WITH\n")
    val st = g.loader.status(g.loader.startLoad(GraphLoadRequest(GraphLoadKind.Edges, ok)))
    assertEquals(st.state, GraphLoadState.Succeeded)
    assertEquals(g.reader.countByLabel("COAUTHORED_WITH"), 1L)
  }

  test("a ~id reused for another label (vertex) or other endpoints (edge) is refused") {
    val d = tmp()
    val g = openGraph(d)
    g.loader.startLoad(
      GraphLoadRequest(GraphLoadKind.Vertices, writeCsv(d, "v/a.csv", goodVertices))
    )
    val relabel = writeCsv(d, "v2/a.csv", "~id,~label,name:String(single)\nR1,Work,a\n")
    assert(failedLoad(g, GraphLoadKind.Vertices, relabel).errors.head.contains("reused as a Work"))
    g.loader.startLoad(
      GraphLoadRequest(
        GraphLoadKind.Edges,
        writeCsv(d, "e/a.csv", "~id,~from,~to,~label\nE1,R1,R2,COAUTHORED_WITH\n")
      )
    )
    val moved = writeCsv(d, "e2/a.csv", "~id,~from,~to,~label\nE1,R2,R1,COAUTHORED_WITH\n")
    assert(
      failedLoad(g, GraphLoadKind.Edges, moved).errors.head.contains("different label or endpoints")
    )
    // the identical edge again is a no-op
    val same = writeCsv(
      d,
      "e3/a.csv",
      "~id,~from,~to,~label\nE1,R1,R2,COAUTHORED_WITH\nE1,R1,R2,COAUTHORED_WITH\n"
    )
    assertEquals(
      g.loader.status(g.loader.startLoad(GraphLoadRequest(GraphLoadKind.Edges, same))).state,
      GraphLoadState.Succeeded
    )
    assertEquals(g.reader.countByLabel("COAUTHORED_WITH"), 1L)
  }

  test("malformed rows, types, empty and missing sources fail with a message") {
    val d = tmp()
    val g = openGraph(d)
    assert(
      failedLoad(
        g,
        GraphLoadKind.Vertices,
        writeCsv(d, "a/a.csv", "~id,~label,n:Long(single)\nR1,Researcher,abc\n")
      ).errors.head.contains("is not a Long")
    )
    assert(
      failedLoad(
        g,
        GraphLoadKind.Vertices,
        writeCsv(d, "b/a.csv", "~id,~label,n:Long(single)\nR1,Researcher\n")
      ).errors.head.contains("cells")
    )
    assert(
      failedLoad(g, GraphLoadKind.Vertices, writeCsv(d, "c/a.csv", "")).errors.head
        .contains("empty file")
    )
    assert(
      failedLoad(g, GraphLoadKind.Vertices, d.resolve("nothing").toUri.toString).errors.head
        .contains("no CSV file")
    )
    assert(
      failedLoad(
        g,
        GraphLoadKind.Vertices,
        writeCsv(d, "d/a.csv", "~id,~from,~to,~label\nE1,R1,R2,X\n")
      ).errors.head.contains("not a vertex file")
    )
    assert(
      failedLoad(
        g,
        GraphLoadKind.Vertices,
        writeCsv(d, "e/a.csv", "~id,~label,n:Long(single)\n,Researcher,1\n")
      ).errors.head.contains("empty ~id")
    )
    assert(
      failedLoad(
        g,
        GraphLoadKind.Vertices,
        writeCsv(d, "f/a.csv", "~id,~label,n:String(single)\nR1,Researcher,\"open\n")
      ).errors.nonEmpty
    )
    // failed jobs are in the history and applied nothing
    assertEquals(g.history.count(!_.succeeded), 7)
    assertEquals(g.reader.countByLabel("Researcher"), 0L)
  }

  test("unknown load IDs are refused, and the reader and loader are separate objects") {
    val g = openGraph(tmp())
    intercept[GraphLoadNotFound](g.loader.status("nope"))
    assert(!g.reader.isInstanceOf[GraphLoader])
  }
}
