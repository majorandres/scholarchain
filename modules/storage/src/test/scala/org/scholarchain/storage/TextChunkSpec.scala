package org.scholarchain.storage

import org.scholarchain.core.{ConfigLoader, ScholarChainConfig}
import org.scholarchain.storage.fake.{
  Csv,
  FakeEmbeddingPort,
  FileVectorBackend,
  GremlinCsv,
  InMemoryObjectStore,
  UriFileSource
}

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import scala.collection.mutable.ListBuffer
import scala.jdk.CollectionConverters._

class TextChunkSpec extends munit.FunSuite {
  import EmbedFixture.{tmp, unitLine, writeUnits}

  private val Model = "m@4:float:v1"

  private def row(key: String, support: List[String], doc: String = "researcher-profile") =
    ChunkRow(key, doc, "s3://b/" + key, "hash-" + key, Model, "researcher-profile@1", support)

  private def text(b: Array[Byte]): String = new String(b, StandardCharsets.UTF_8)

  // ------------------------------------------------------------------ the CSV

  test("TextChunk vertices are all (single); SUPPORTED_BY edges have no array and no cardinality") {
    val built = TextChunks.build(
      List(row("k1", List("R1", "W1")), row("k2", List("R2"))),
      "run-1",
      50
    )
    val vertices = Csv.rows(text(built.vertexCsv))
    val header = GremlinCsv.parseHeader(vertices.head)
    // the same checks the file-backed graph makes: strict (single) on vertices, none on edges
    GremlinCsv.validateHeader(header, GraphLoadKind.Vertices, "v", strictSingle = true)
    assertEquals(
      header.filterNot(_.system).map(c => c.name -> c.single),
      List(
        "textS3Uri" -> true,
        "textHash" -> true,
        "embeddingModel" -> true,
        "templateVersion" -> true,
        "documentType" -> true,
        "runId" -> true
      )
    )
    val edges = Csv.rows(text(built.edgeCsv))
    val eh = GremlinCsv.parseHeader(edges.head)
    GremlinCsv.validateHeader(eh, GraphLoadKind.Edges, "e", strictSingle = true)
    assert(eh.forall(c => !c.array && !c.single), eh.toString)
    assertEquals(vertices.size, 3)
    assertEquals(edges.size, 4)
    val first = vertices(1)
    assertEquals(first.toList.take(2), List("k1", "TextChunk"))
    assertEquals(first(4), Model)
    assertEquals(first(5), "researcher-profile@1")
    assertEquals(
      edges.tail.map(r => (r(1), r(2), r(3))),
      List(("k1", "R1", "SUPPORTED_BY"), ("k1", "W1", "SUPPORTED_BY"), ("k2", "R2", "SUPPORTED_BY"))
    )
    assertEquals(edges(1)(0), TextChunks.edgeId("k1", "R1"))
    assert(edges(1)(0).startsWith("sc-supported-by:v1:"))
    assertEquals(built.summary, ChunkSetSummary(2, 3, 0, 0))
  }

  test("the cap keeps the first maxSupportEdges distinct IDs and records how many were cut") {
    val ids = List("A", "B", "A", "C", "D", "E", "")
    assertEquals(TextChunks.capped(ids, 3), (List("A", "B", "C"), 2))
    assertEquals(TextChunks.capped(ids, 50), (List("A", "B", "C", "D", "E"), 0))
    val built = TextChunks.build(
      List(row("k1", ids), row("k2", List("X", "Y")), row("k3", List("P", "Q", "R", "S"))),
      "run-1",
      3
    )
    assertEquals(built.summary, ChunkSetSummary(3, 3 + 2 + 3, 3, 2))
    val perChunk = Csv.rows(text(built.edgeCsv)).tail.groupBy(_(1)).view.mapValues(_.size).toMap
    assertEquals(perChunk, Map("k1" -> 3, "k2" -> 2, "k3" -> 3))
    // a cap of 0 writes no edge
    assertEquals(TextChunks.build(List(row("k", List("A"))), "r", 0).summary.edges, 0)
  }

  test("the files do not depend on the order of the rows, and quote what needs quoting") {
    val a = row("k,1", List("a\"b", "c"))
    val b = row("k2", List("c"))
    val x = TextChunks.build(List(a, b), "run-1", 50)
    val y = TextChunks.build(List(b, a), "run-1", 50)
    assertEquals(x.vertexCsv.toList, y.vertexCsv.toList)
    assertEquals(x.edgeCsv.toList, y.edgeCsv.toList)
    assertEquals(TextChunks.setId(x, "run-1", Model), TextChunks.setId(y, "run-1", Model))
    assertNotEquals(TextChunks.setId(x, "run-2", Model), TextChunks.setId(x, "run-1", Model))
    val parsed = Csv.rows(text(x.vertexCsv))
    assertEquals(parsed(1)(0), "k,1")
    assertEquals(Csv.rows(text(x.edgeCsv)).tail.map(_(2)).sorted, List("a\"b", "c", "c"))
  }

  test("write is create-only and idempotent; the same rows give the same set, others a new one") {
    val store = new InMemoryObjectStore
    val rows = List(row("k1", List("R1")), row("k2", List("R2")))
    val w1 = TextChunks.write(store, "g", "graph", "sc-run:v1:x", Model, rows, 50)
    val ws = w1.toOption.get.get
    val before = store.list("g", "", 100)
    assertEquals(before.size, 3)
    assert(ws.manifestUri.startsWith("s3://g/graph/run=sc-run-v1-x/embedding/set="), ws.manifestUri)
    val w2 = TextChunks.write(store, "g", "graph", "sc-run:v1:x", Model, rows, 50).toOption.get.get
    assertEquals(w2.manifestUri, ws.manifestUri)
    assertEquals(store.list("g", "", 100), before, "nothing new on a second write")
    val w3 =
      TextChunks.write(store, "g", "graph", "sc-run:v1:x", Model, List(row("k3", Nil)), 50)
    assertNotEquals(w3.toOption.get.get.manifestUri, ws.manifestUri)
    assertEquals(store.list("g", "", 100).size, 5, "a set without edges has no edge file")
    assertEquals(TextChunks.write(store, "g", "graph", "r", Model, Nil, 50), Right(None))
    // the manifest holds rows, bytes and sha256, and parses back
    val m = EmbeddingLoadManifest.parse(
      text(store.get("g", ws.manifestUri.stripPrefix("s3://g/")).get.bytes)
    )
    assertEquals(m, ws.manifest)
    assertEquals(m.labelRows, Map("TextChunk" -> 2L, "SUPPORTED_BY" -> 2L))
    assertEquals(m.vertexFiles.map(_.path), List("neptune/vertices/TextChunk.csv"))
    assertEquals(m.chunksPerDocumentType, Map("researcher-profile" -> 2L))
    // a key that holds other content is a conflict, never overwritten
    val conflict = new InMemoryObjectStore
    val key = ws.manifestUri
      .stripPrefix("s3://g/")
      .replace(EmbeddingLoadManifest.FileName, "neptune/vertices/TextChunk.csv")
    conflict.putIfAbsent("g", key, "other".getBytes("UTF-8"), "x")
    assert(TextChunks.write(conflict, "g", "graph", "sc-run:v1:x", Model, rows, 50).isLeft)
    assertEquals(text(conflict.get("g", key).get.bytes), "other")
  }

  test("a malformed embedding manifest is refused") {
    val json = EmbeddingLoadManifest.toJson(
      TextChunks
        .write(new InMemoryObjectStore, "g", "graph", "r", Model, List(row("k", List("A"))), 5)
        .toOption
        .get
        .get
        .manifest
    )
    def good: ujson.Value = ujson.read(json)
    def refused(f: ujson.Value => Unit, expect: String): Unit = {
      val o = good
      f(o)
      val e = intercept[MalformedItem](EmbeddingLoadManifest.parse(ujson.write(o)))
      assert(e.getMessage.contains(expect), e.getMessage)
    }
    EmbeddingLoadManifest.parse(json)
    refused(_("schemaVersion") = ujson.Num(2), "schemaVersion 2 is not supported")
    refused(_("kind") = ujson.Str("other"), "kind is not")
    refused(_("set") = ujson.Str("XYZ"), "set is not 16 lowercase hex")
    refused(
      o => o("files")(0)("path") = ujson.Str("export/neptune/vertices/x.csv"),
      "must be a TextChunk file"
    )
    refused(
      o => o("files")(0)("path") = ujson.Str("neptune/vertices/../x.csv"),
      "not a clean relative path"
    )
    refused(o => o("files")(0)("label") = ujson.Str("Researcher"), "must be a TextChunk file")
    refused(o => o("files")(0)("sha256") = ujson.Str("abc"), "64 lowercase hex")
    refused(o => o("files")(0)("format") = ujson.Str("JSONL"), "is not CSV")
    refused(o => o("files") = ujson.Arr(), "no TextChunk vertex file")
    intercept[MalformedItem](EmbeddingLoadManifest.parse("not json"))
  }

  test("the graph allowlist knows TextChunk and SUPPORTED_BY, so the loader can count them") {
    assert(GraphLabels.isNodeLabel("TextChunk"))
    assert(GraphLabels.isEdgeLabel("SUPPORTED_BY"))
    assertEquals(GraphLabels.nodeLabels.distinct, GraphLabels.nodeLabels)
    assertEquals(
      new CypherTemplates(4).count("TextChunk").text,
      "MATCH (n:TextChunk) RETURN count(n) AS c"
    )
    assert(new CypherTemplates(4).count("SUPPORTED_BY").text.contains("SUPPORTED_BY"))
  }

  // ------------------------------------------------------------------ queue to graph

  private val Run = FixtureExport.DefaultRun
  private val fakeCfg: ScholarChainConfig = {
    val base = ConfigLoader.load(LoadMain.FakeEnv).toOption.get
    base.copy(embedding = base.embedding.copy(batchSize = 2, maxSupportEdges = 3))
  }

  /** The Spark fixture graph loaded into the file-backed fake under `dir`. */
  private final class World {
    val dir: Path = tmp()
    val fx: FixtureExport = FixtureExport.write(tmp(), Run)
    val lines: ListBuffer[String] = ListBuffer.empty
    def main(args: String*): Int = {
      lines.clear()
      LoadMain.run(args.toList, Map.empty, lines += _)
    }
    assertEquals(
      main(
        "load",
        "--manifest",
        fx.manifestPath.toString,
        "--stores",
        "neptune",
        "--fake",
        dir.toString
      ),
      0,
      lines.mkString("\n")
    )
    def env: LoadEnv = LoadMain.fakeEnv(fakeCfg, dir)
    def jobLines: Int = Files.readAllLines(dir.resolve("graph").resolve("jobs.jsonl")).size
    def text: String = lines.mkString("\n")

    /** Runs the embedding queue over the same fake stores. */
    def embed(
        units: Path,
        runId: String = Run,
        port: FakeEmbeddingPort = new FakeEmbeddingPort(1024, fakeCfg.embedding.modelVersion)
    ): EmbedOutcome = {
      val e = env
      val store = new BackedVectorStore(
        new FileVectorBackend(dir),
        VectorIndexNames.all(fakeCfg.storage.vectorIndexes),
        new VectorValidator(1024),
        500,
        100,
        TestRetry.policy(new RecordingSleeper),
        _ => false
      )
      new EmbeddingQueue(fakeCfg, e.objects, e.files, store, e.ports.runLedger, port, render)
        .run(EmbedOptions(runId, units.toString, maxConsecutiveFailures = 3))
    }
  }

  private val render: EmbeddingQueue.Renderer = rec =>
    Right(
      RenderedUnit(
        "text of " + rec.unit.vectorKey,
        "t@1",
        rec.fields("support").arr.toList.map(_.str)
      )
    )

  private def supportUnits(
      specs: (String, String, List[String])*
  ): Path = {
    val dir = tmp()
    specs.groupBy(_._1).foreach { case (doc, us) =>
      writeUnits(
        dir,
        doc,
        us.map { case (_, id, support) =>
          unitLine(
            doc,
            id,
            runId = Some(Run),
            fields = "{\"support\":" + support.map("\"" + _ + "\"").mkString("[", ",", "]") + "}",
            extra = if (doc == "collaboration-community") "\"communityId\":\"" + id + "\"," else ""
          )
        }
      )
    }
    dir
  }

  private def stageStatuses(w: World, set: String): Map[String, RunStatus] =
    w.env.ports.runLedger
      .stages(Run, 500)
      .filter(_.stage.startsWith("load#chunks#" + set))
      .map(r => r.stage -> r.status)
      .toMap

  test("TextChunk and SUPPORTED_BY load through the file-backed graph as separate ledger stages") {
    val w = new World
    val before = w.jobLines
    val o = w.embed(
      supportUnits(
        ("researcher-profile", "R1", List("R1", "W1")),
        ("researcher-profile", "R2", List("R2", "W2", "W2")),
        ("collaboration-community", "C1", List("R1", "R2", "R3", "R4"))
      )
    )
    assert(o.ok, o.toString)
    val set = o.chunkSet.get
    assertEquals(set.manifest.summary, ChunkSetSummary(3, 2 + 2 + 3, 1, 1))
    assertEquals(set.manifest.maxSupportEdges, 3)

    assertEquals(
      w.main("plan-chunks", "--manifest", set.manifestUri, "--fake", w.dir.toString),
      0,
      w.text
    )
    assert(
      w.text.contains("3 chunks, 7 SUPPORTED_BY edges (1 cut by maxSupportEdges 3 in 1 chunks)"),
      w.text
    )
    assertEquals(w.jobLines, before, "plan loads nothing")

    assertEquals(
      w.main("load-chunks", "--manifest", set.manifestUri, "--fake", w.dir.toString),
      0,
      w.text
    )
    val g = w.env.graphReader
    assertEquals(g.countByLabel("TextChunk"), 3L)
    assertEquals(g.countByLabel("SUPPORTED_BY"), 7L)
    assertEquals(g.countByLabel("Researcher"), 5L, "Spark's vertices are untouched")
    assertEquals(w.jobLines, before + 2, "one vertices job and one edges job")
    val s = set.manifest.set
    assertEquals(
      stageStatuses(w, s),
      Map(
        "load#chunks#" + s + "#vertices" -> RunStatus.Succeeded,
        "load#chunks#" + s + "#edges" -> RunStatus.Succeeded,
        "load#chunks#" + s + "#verify" -> RunStatus.Succeeded,
        "load#chunks#" + s + "#run" -> RunStatus.Succeeded
      )
    )
    val verify = w.env.ports.runLedger.get(Run, "load#chunks#" + s + "#verify").get
    assertEquals(verify.counts("TextChunkInGraph"), 3L)
    assertEquals(verify.counts("SUPPORTED_BYInGraph"), 7L)
    assertEquals(verify.counts("failures"), 0L)

    // a second load of the same set is a no-op
    assertEquals(
      w.main("load-chunks", "--manifest", set.manifestUri, "--fake", w.dir.toString),
      0,
      w.text
    )
    assert(w.text.contains("SKIPPED"), w.text)
    assertEquals(w.jobLines, before + 2)

    // Spark's own manifest and files were never touched
    assert(!w.text.contains("load-manifest.json"))
    assertEquals(
      Files.walk(w.fx.root).iterator().asScala.count(_.getFileName.toString.contains("TextChunk")),
      0
    )
  }

  test("an endpoint that is not in the loaded graph fails the edges job and changes nothing") {
    val w = new World
    val o = w.embed(supportUnits(("researcher-profile", "R1", List("R1", "NOPE"))))
    val set = o.chunkSet.get
    assertEquals(
      w.main("load-chunks", "--manifest", set.manifestUri, "--fake", w.dir.toString),
      1,
      w.text
    )
    assert(w.text.contains("FROM_OR_TO_VERTEX_ARE_MISSING"), w.text)
    val s = set.manifest.set
    val st = stageStatuses(w, s)
    assertEquals(st("load#chunks#" + s + "#vertices"), RunStatus.Succeeded)
    assertEquals(st("load#chunks#" + s + "#edges"), RunStatus.Failed)
    assertEquals(st("load#chunks#" + s + "#run"), RunStatus.Failed)
    assert(!st.contains("load#chunks#" + s + "#verify"))
    assertEquals(w.env.graphReader.countByLabel("SUPPORTED_BY"), 0L)
    // a reload is refused until --reload, then fails the same way: the endpoint is still missing
    assertEquals(w.main("load-chunks", "--manifest", set.manifestUri, "--fake", w.dir.toString), 1)
    assert(w.text.contains("--reload"), w.text)
  }

  test("the run guard refuses a run that the graph does not hold, and starts no job") {
    val w = new World
    val before = w.jobLines
    val other = "sc-run:v1:another-run"
    val dir = tmp()
    writeUnits(
      dir,
      "researcher-profile",
      List(
        unitLine(
          "researcher-profile",
          "R1",
          runId = Some(other),
          fields = """{"support":["R1"]}"""
        )
      )
    )
    val o = w.embed(dir, runId = other)
    assertEquals(
      w.main("load-chunks", "--manifest", o.chunkSet.get.manifestUri, "--fake", w.dir.toString),
      1
    )
    assert(w.text.contains("already holds run"), w.text)
    assertEquals(w.jobLines, before, "no StartLoaderJob")
    val rec = w.env.ports.runLedger.stages(other, 50).map(r => r.stage -> r.status).toMap
    assert(
      rec.exists { case (k, v) => k.endsWith("#vertices") && v == RunStatus.Failed },
      rec.toString
    )
  }

  test(
    "a file under the load prefix that the manifest does not list stops the load before any job"
  ) {
    val w = new World
    val before = w.jobLines
    val o = w.embed(supportUnits(("researcher-profile", "R1", List("R1"))))
    val m = o.chunkSet.get
    val vertexDir = UriFileSource.child(UriFileSource.parent(m.manifestUri), "neptune/vertices/")
    val rest = vertexDir.stripPrefix("s3://")
    val bucket = rest.takeWhile(_ != '/')
    val stray = w.dir
      .resolve("objects")
      .resolve(bucket)
      .resolve(rest.drop(bucket.length + 1))
      .resolve("stray.csv")
    Files.write(stray, "~id,~label\nx,Researcher\n".getBytes(StandardCharsets.UTF_8))
    // the manifest check reads the listed files only, so the stray file is caught by the prefix check
    assertEquals(
      w.main("load-chunks", "--manifest", m.manifestUri, "--fake", w.dir.toString),
      1,
      w.text
    )
    assert(w.text.contains("not the manifest's files"), w.text)
    assert(w.text.contains("stray.csv"), w.text)
    assertEquals(w.jobLines, before)
  }

  test("a changed CSV is refused before anything is loaded") {
    val w = new World
    val before = w.jobLines
    val o = w.embed(supportUnits(("researcher-profile", "R1", List("R1"))))
    val m = o.chunkSet.get
    val csv = UriFileSource.child(UriFileSource.parent(m.manifestUri), TextChunks.VertexPath)
    val rest = csv.stripPrefix("s3://")
    val bucket = rest.takeWhile(_ != '/')
    val path = w.dir.resolve("objects").resolve(bucket).resolve(rest.drop(bucket.length + 1))
    Files.write(
      path,
      (Files.readString(path) + "extra,TextChunk,a,b,c,d,e,f\n").getBytes(StandardCharsets.UTF_8)
    )
    assertEquals(
      w.main("load-chunks", "--manifest", m.manifestUri, "--fake", w.dir.toString),
      1,
      w.text
    )
    assert(w.text.contains("TextChunk.csv"), w.text)
    assertEquals(w.jobLines, before)
    assertEquals(w.main("plan-chunks", "--manifest", m.manifestUri, "--fake", w.dir.toString), 2)
  }

  test("a second embedding run over the same graph leaves the loaded TextChunks as they are") {
    val w = new World
    val o1 = w.embed(supportUnits(("researcher-profile", "R1", List("R1"))))
    assertEquals(
      w.main("load-chunks", "--manifest", o1.chunkSet.get.manifestUri, "--fake", w.dir.toString),
      0
    )
    val after = w.jobLines
    // a larger set (a resumed run): its own set ID, so its stages are not mistaken for the first
    val o2 = w.embed(
      supportUnits(
        ("researcher-profile", "R1", List("R1")),
        ("researcher-profile", "R2", List("R2"))
      )
    )
    assertNotEquals(o2.chunkSet.get.manifest.set, o1.chunkSet.get.manifest.set)
    assertEquals(o2.counts.skipped, 1L)
    assertEquals(
      w.main("load-chunks", "--manifest", o2.chunkSet.get.manifestUri, "--fake", w.dir.toString),
      0,
      w.text
    )
    assertEquals(w.jobLines, after + 2)
    assertEquals(w.env.graphReader.countByLabel("TextChunk"), 2L)
    assertEquals(w.env.graphReader.countByLabel("SUPPORTED_BY"), 2L)
  }

  test("load-chunks and plan-chunks reject options they do not take") {
    val lines = ListBuffer.empty[String]
    assertEquals(
      LoadMain
        .run(List("load-chunks", "--manifest", "x", "--stores", "neptune"), Map.empty, lines += _),
      2
    )
    assertEquals(
      LoadMain.run(List("plan-chunks", "--manifest", "x", "--reload"), Map.empty, lines += _),
      2
    )
    assert(lines.exists(_.contains("load-chunks --manifest")), lines.toString)
  }
}
