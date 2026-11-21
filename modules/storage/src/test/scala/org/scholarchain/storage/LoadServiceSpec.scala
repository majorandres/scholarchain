package org.scholarchain.storage

import org.scholarchain.core.{ConfigLoader, ScholarChainConfig}
import org.scholarchain.storage.fake.{FileObjectStore, UriFileSource}

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}
import scala.collection.mutable.ListBuffer
import scala.jdk.CollectionConverters._

class LoadServiceSpec extends munit.FunSuite {

  private val cfg: ScholarChainConfig = ConfigLoader.load(LoadMain.FakeEnv).toOption.get
  private def tmp(): Path = Files.createTempDirectory("loadservice-")

  private final class Run(val dir: Path = tmp()) {
    val lines: ListBuffer[String] = ListBuffer.empty
    def args(cmd: String, fx: FixtureExport, rest: String*): List[String] =
      cmd :: "--manifest" :: fx.manifestPath.toString :: rest.toList
    def load(fx: FixtureExport, stores: String, rest: String*): Int = {
      lines.clear()
      LoadMain.run(
        args("load", fx, ("--stores" :: stores :: "--fake" :: dir.toString :: rest.toList): _*),
        Map.empty,
        lines += _
      )
    }
    def text: String = lines.mkString("\n")

    /** A fresh view of the fake state, as a new process would open it. */
    def env: LoadEnv = LoadMain.fakeEnv(cfg, dir)
    def stages(runId: String): Map[String, RunStatus] =
      env.ports.runLedger.stages(runId, 200).map(r => r.stage -> r.status).toMap
    def jobLines: Int = Files.readAllLines(dir.resolve("graph").resolve("jobs.jsonl")).size
  }

  private val All = "s3,dynamodb,neptune"
  private def fixture(
      run: String = FixtureExport.DefaultRun,
      er: String = FixtureExport.DefaultEr
  ) =
    FixtureExport.write(tmp(), run, er)

  private def fileSizes(root: Path): Map[String, Long] = {
    val s = Files.walk(root)
    try
      s.iterator()
        .asScala
        .filter(Files.isRegularFile(_))
        .map(p => root.relativize(p).toString -> Files.size(p))
        .toMap
    finally s.close()
  }

  // ------------------------------------------------------------------ plan

  test("plan validates every file and prints per-store counts; it writes nothing") {
    val fx = fixture()
    val before = fileSizes(fx.root) ++ fileSizes(fx.erDir.getParent)
    val lines = ListBuffer.empty[String]
    val code =
      LoadMain.run(List("plan", "--manifest", fx.manifestPath.toString), TestConfig.env, lines += _)
    val out = lines.mkString("\n")
    assertEquals(code, 0, out)
    assert(out.contains("manifest ok: run " + fx.runId), out)
    assert(out.contains("files checked: 12 of 12, problems 0"), out)
    assert(out.contains("store s3: 2 evidence objects"), out)
    assert(out.contains("ArtifactRegistry: 13 items"), out)
    assert(
      out.contains("EntityLinkCache: 3 items") && out.contains("equals DatasetSnapshot.erRunId"),
      out
    )
    assert(
      out.contains("vertex Researcher: 5 rows in 1 file(s)") && out.contains(
        "edge COAUTHORED_WITH: 5 rows"
      ),
      out
    )
    assert(
      out.contains("updateSingleCardinalityProperties=TRUE") && out.contains(
        "failOnError=TRUE"
      ) && out.contains("parallelism=MEDIUM"),
      out
    )
    assert(out.contains("not exported (Phase 8): SUPPORTED_BY"), out)
    assert(out.contains("researcher-profile=1"), out)
    assertEquals(fileSizes(fx.root) ++ fileSizes(fx.erDir.getParent), before)
  }

  test("plan refuses an unknown schemaVersion, a legacy path, a Parquet file and bad arguments") {
    def planWith(edit: ujson.Value => Unit): (Int, String) = {
      val fx = fixture()
      val j = ujson.read(Files.readString(fx.manifestPath))
      edit(j)
      Files.writeString(fx.manifestPath, ujson.write(j))
      val lines = ListBuffer.empty[String]
      (
        LoadMain.run(
          List("plan", "--manifest", fx.manifestPath.toString),
          TestConfig.env,
          lines += _
        ),
        lines.mkString("\n")
      )
    }
    val (c1, o1) = planWith(j => j("schemaVersion") = 1)
    assertEquals(c1, 2); assert(o1.contains("schemaVersion"), o1)
    val (c2, o2) = planWith(j => j("schemaVersion") = 3)
    assertEquals(c2, 2); assert(o2.contains("not supported"), o2)
    val (c3, o3) =
      planWith(j => j("stores")("neptune")("files")(0)("path") = "neptune/vertices/Researcher.csv")
    assertEquals(c3, 2); assert(o3.contains("outside export/") || o3.contains("legacy"), o3)
    val (c4, o4) = planWith(j => j("stores")("neptune")("files")(0)("format") = "PARQUET")
    assertEquals(c4, 2); assert(o4.contains("only CSV and JSONL"), o4)
    val (c5, o5) =
      planWith(j => j("stores")("neptune")("loadOrder") = ujson.Arr("edges", "vertices"))
    assertEquals(c5, 2); assert(o5.contains("loadOrder"), o5)
    val (c6, o6) = planWith(j =>
      j("stores")("neptune")("files")(0)("path") = "export/neptune/vertices/../../../etc/passwd"
    )
    assertEquals(c6, 2); assert(o6.contains("clean relative path"), o6)
    val (c7, _) = planWith(j => j("stores")("neptune")("files")(0)("sha256") = "XYZ")
    assertEquals(c7, 2)
    val lines = ListBuffer.empty[String]
    assertEquals(LoadMain.run(Nil, Map.empty, lines += _), 2)
    assertEquals(LoadMain.run(List("plan"), Map.empty, lines += _), 2)
    assertEquals(
      LoadMain.run(List("plan", "--manifest", "/x", "--stores", "s3"), TestConfig.env, lines += _),
      2
    )
    assertEquals(LoadMain.run(List("explode"), Map.empty, lines += _), 2)
    assertEquals(LoadMain.run(List("load", "--manifest", "/x"), Map.empty, lines += _), 2)
  }

  test("plan reports files that differ from the manifest: sha256, rows, bytes and missing files") {
    val fx = fixture()
    // same size, different content: only the sha256 differs
    fx.overwrite(
      "export/neptune/vertices/Work-00000.csv",
      fx.text("export/neptune/vertices/Work-00000.csv").replace("Title W2", "Title WX")
    )
    // one more row: rows, bytes and sha256 differ
    fx.overwrite(
      "export/evidence/coauthor/shard=0000.jsonl",
      fx.text("export/evidence/coauthor/shard=0000.jsonl") + "{}\n"
    )
    Files.delete(fx.path("export/semantic-units/paper-abstract.jsonl"))
    val lines = ListBuffer.empty[String]
    val code =
      LoadMain.run(List("plan", "--manifest", fx.manifestPath.toString), TestConfig.env, lines += _)
    val out = lines.mkString("\n")
    assertEquals(code, 2)
    assert(out.contains("Work-00000.csv: sha256 differs"), out)
    assert(!out.contains("Work-00000.csv: 4 rows"), out) // the row count did not change
    assert(out.contains("shard=0000.jsonl: 3 rows, manifest says 2"), out)
    assert(out.contains("paper-abstract.jsonl: file is missing"), out)
  }

  // ------------------------------------------------------------------ load

  test(
    "load on the fakes: evidence objects, artifacts, entity links, graph, verification, ledger"
  ) {
    val fx = fixture()
    val r = new Run
    assertEquals(r.load(fx, All), 0, r.text)
    val env = r.env
    val seg = ObjectKeys.runSegment(fx.runId)
    // (1) S3 evidence objects and the run manifest
    val shard = env.objects
      .get("fake-graph", "graph/" + seg + "/export/evidence/coauthor/shard=0000.jsonl")
      .get
    assertEquals(
      shard.meta.sha256.get,
      org.scholarchain.core.Hashing
        .sha256Hex(Files.readAllBytes(fx.path("export/evidence/coauthor/shard=0000.jsonl")))
    )
    assertEquals(
      shard.meta.sourceRef,
      Some("load-manifest.json#export/evidence/coauthor/shard=0000.jsonl")
    )
    val rm = ObjectRunManifest.fromJson(
      new String(
        env.objects.get("fake-graph", "graph/" + seg + "/loader-run-manifest.json").get.bytes,
        "UTF-8"
      )
    )
    assertEquals(
      rm.files.map(_.path),
      List("export/evidence/coauthor/shard=0000.jsonl", "export/evidence/coauthor/shard=0001.jsonl")
    )
    // (2) ArtifactRegistry and EntityLinkCache
    val arts = env.ports.artifactRegistry.byRun(fx.runId, 100)
    assertEquals(arts.size, 13)
    assert(arts.exists(a => a.artifactId == "load-manifest.json" && a.version == fx.runId))
    assert(arts.forall(a => a.sha256.length == 64 && a.runId == fx.runId))
    val link = env.ports.entityLinkCache.get("sc-mention:v1:m1").get
    assertEquals((link.canonicalId, link.erRunId, link.matchPath), ("R3", fx.erRunId, "exact_id"))
    assert(link.recordJson.contains("\"policyVersion\":\"er-policy-v2\""))
    // (3) the graph, and (4) verification
    assertEquals(env.graphReader.countByLabel("Researcher"), 5L)
    assertEquals(env.graphReader.countByLabel("COAUTHORED_WITH"), 5L)
    assertEquals(env.graphReader.snapshotRunIds(), List(fx.runId))
    assert(
      r.text.contains("verification: counts 5/5 equal, edges sampled 5, checked 5, failures 0"),
      r.text
    )
    // (5) the ledger
    val st = r.stages(fx.runId)
    assertEquals(
      st.keySet,
      Set(
        "load#s3#evidence",
        "load#dynamodb#artifacts",
        "load#dynamodb#entity-links",
        "load#neptune#vertices",
        "load#neptune#edges",
        "load#neptune#verify",
        "load#run"
      )
    )
    assert(st.values.forall(_ == RunStatus.Succeeded), st.toString)
    val vrec = env.ports.runLedger.get(fx.runId, "load#neptune#vertices").get
    assertEquals(vrec.attributes("loadId"), "fake-load-1")
    assert(vrec.attributes("source").endsWith("/export/neptune/vertices/"))
    assertEquals(vrec.counts("totalRecords"), 10L)
    assertEquals(
      env.ports.runLedger.get(fx.runId, "load#neptune#edges").get.counts("totalRecords"),
      15L
    )
    val guard = env.ports.runLedger.get("table#EntityLinkCache", "er-run").get
    assertEquals(
      (guard.status, guard.attributes("er_run_id"), guard.counts("written")),
      (RunStatus.Succeeded, fx.erRunId, 3L)
    )
  }

  test("a second load of the same run is a no-op: nothing written, no new ledger stage") {
    val fx = fixture()
    val r = new Run
    assertEquals(r.load(fx, All), 0, r.text)
    val jobs = r.jobLines
    val tables = fileSizes(r.dir.resolve("tables"))
    val objects = fileSizes(r.dir.resolve("objects"))
    val stagesBefore = r.stages(fx.runId)
    assertEquals(r.load(fx, All), 0, r.text)
    val skipped = r.lines.filter(_.contains("SKIPPED"))
    assertEquals(skipped.size, 6, r.text)
    assert(!r.text.contains("LOADED"), r.text)
    assertEquals(r.jobLines, jobs)
    assertEquals(fileSizes(r.dir.resolve("tables")), tables)
    assertEquals(fileSizes(r.dir.resolve("objects")), objects)
    assertEquals(r.stages(fx.runId), stagesBefore)
  }

  test("--reload redoes every stage under a new attempt, and every write is idempotent") {
    val fx = fixture()
    val r = new Run
    r.load(fx, All)
    val artsBefore = fileSizes(r.dir.resolve("tables")).get("ArtifactRegistry.jsonl")
    assertEquals(r.load(fx, All, "--reload"), 0, r.text)
    val st = r.stages(fx.runId)
    assert(
      st.contains("load#neptune#edges#attempt2") && st.contains("load#s3#evidence#attempt2") && st
        .contains("load#run#attempt2"),
      st.keySet.toString
    )
    assert(st.values.forall(_ == RunStatus.Succeeded))
    val env = r.env
    val s3 = env.ports.runLedger.get(fx.runId, "load#s3#evidence#attempt2").get
    assertEquals((s3.counts("written"), s3.counts("skipped")), (0L, 2L))
    val art = env.ports.runLedger.get(fx.runId, "load#dynamodb#artifacts#attempt2").get
    assertEquals((art.counts("written"), art.counts("unchanged")), (0L, 13L))
    // the graph jobs of the reload added no element
    val history =
      org.scholarchain.storage.fake.FileGraph.open(r.dir, 4, new UriFileSource(env.objects)).history
    assertEquals(history.size, 4)
    assert(history.drop(2).forall(_.added.isEmpty))
    assertEquals(env.graphReader.countByLabel("AUTHORED"), 10L)
    assertEquals(env.ports.artifactRegistry.byRun(fx.runId, 100).size, 13)
    assert(artsBefore.isDefined)
  }

  test(
    "run guard: a graph that holds another run is never loaded over (clearing it is a human action)"
  ) {
    val a = fixture()
    val r = new Run
    assertEquals(r.load(a, All), 0, r.text)
    val b = fixture(run = "sc-run:v1:fixture-run-2")
    val jobs = r.jobLines
    assertEquals(r.load(b, "neptune"), 1, r.text)
    assert(
      r.text.contains("REFUSED") && r.text.contains(a.runId) && r.text.contains("human action"),
      r.text
    )
    assertEquals(r.jobLines, jobs) // no load job was started
    assertEquals(r.env.graphReader.snapshotRunIds(), List(a.runId))
    val st = r.env.ports.runLedger.get(b.runId, "load#neptune#vertices").get
    assertEquals(st.status, RunStatus.Failed)
    assert(st.error.get.contains("human action"))
  }

  test(
    "EntityLinkCache guard: a table that holds a different ER run is refused, nothing is written"
  ) {
    val a = fixture()
    val r = new Run
    assertEquals(r.load(a, "dynamodb"), 0, r.text)
    val b = fixture(run = "sc-run:v1:fixture-run-2", er = "sc-run:v1:fixture-er-2")
    val before = fileSizes(r.dir.resolve("tables")).get("EntityLinkCache.jsonl")
    assertEquals(r.load(b, "dynamodb"), 1, r.text)
    assert(r.text.contains("holds ER run " + a.erRunId) && r.text.contains("Refused"), r.text)
    assertEquals(fileSizes(r.dir.resolve("tables")).get("EntityLinkCache.jsonl"), before)
    assertEquals(r.env.ports.entityLinkCache.get("sc-mention:v1:m1").get.erRunId, a.erRunId)
  }

  test("assignments of another ER run than the DatasetSnapshot names are refused") {
    val fx = fixture()
    fx.overwrite(
      "export/neptune/vertices/DatasetSnapshot-00000.csv",
      fx.text("export/neptune/vertices/DatasetSnapshot-00000.csv")
        .replace(fx.erRunId, "sc-run:v1:some-other-er")
    )
    FixtureExport.writeManifest(fx)
    val r = new Run
    assertEquals(r.load(fx, "dynamodb"), 1, r.text)
    assert(r.text.contains("but the DatasetSnapshot says sc-run:v1:some-other-er"), r.text)
    assertEquals(r.env.ports.entityLinkCache.get("sc-mention:v1:m1"), None)
  }

  test(
    "L8 hash conflict: an evidence object with different content is refused, counted, never replaced"
  ) {
    val fx = fixture()
    val r = new Run
    val store = new FileObjectStore(r.dir.resolve("objects"))
    val key =
      "graph/" + ObjectKeys.runSegment(fx.runId) + "/export/evidence/coauthor/shard=0001.jsonl"
    store.putIfAbsent(
      "fake-graph",
      key,
      "someone else wrote this\n".getBytes(StandardCharsets.UTF_8),
      "other"
    )
    assertEquals(r.load(fx, "s3"), 1, r.text)
    assert(
      r.text.contains("already hold different content") && r.text.contains("shard=0001"),
      r.text
    )
    assertEquals(
      new String(store.get("fake-graph", key).get.bytes, "UTF-8"),
      "someone else wrote this\n"
    )
    assertEquals(
      store.head(
        "fake-graph",
        "graph/" + ObjectKeys.runSegment(fx.runId) + "/loader-run-manifest.json"
      ),
      None
    )
    assertEquals(r.stages(fx.runId)("load#s3#evidence"), RunStatus.Failed)
  }

  test("verification fails the load when a supporting work is not AUTHORED by both researchers") {
    val fx = fixture()
    fx.overwrite(
      "export/neptune/edges/AUTHORED-00000.csv",
      fx.text("export/neptune/edges/AUTHORED-00000.csv")
        .split("\n")
        .filterNot(_.contains(",R2,W2,"))
        .mkString("", "\n", "\n")
    )
    FixtureExport.writeManifest(fx)
    val r = new Run
    assertEquals(r.load(fx, "neptune", "--sample", "50"), 1, r.text)
    assert(
      r.text.contains("FAIL ") && r.text.contains("researcher R2 has no AUTHORED edge to W2"),
      r.text
    )
    assertEquals(r.stages(fx.runId)("load#neptune#verify"), RunStatus.Failed)
    assert(
      r.env.ports.runLedger
        .get(fx.runId, "load#neptune#verify")
        .get
        .error
        .get
        .contains("verification failure")
    )
    assertEquals(r.stages(fx.runId)("load#run"), RunStatus.Failed)
  }

  test("a failed Neptune job leaves a FAILED stage; a plain rerun refuses; --reload repairs") {
    val fx = fixture()
    val good = fx.text("export/neptune/edges/COAUTHORED_WITH-00000.csv")
    fx.overwrite(
      "export/neptune/edges/COAUTHORED_WITH-00000.csv",
      good.replace(",R3,R4,", ",R3,GHOST,")
    )
    FixtureExport.writeManifest(fx)
    val r = new Run
    assertEquals(r.load(fx, All), 1, r.text)
    assert(r.text.contains("FROM_OR_TO_VERTEX_ARE_MISSING"), r.text)
    // (the repaired file has another sha256 than the artifact registered above, so the repair
    // reloads Neptune only: a changed file under the same run is refused by the registry)
    val st = r.stages(fx.runId)
    assertEquals(st("load#neptune#vertices"), RunStatus.Succeeded)
    assertEquals(st("load#neptune#edges"), RunStatus.Failed)
    assert(!st.contains("load#neptune#verify"))
    assertEquals(
      r.env.graphReader.countByLabel("COAUTHORED_WITH"),
      0L
    ) // all-or-nothing in the fake
    // repair the file and the manifest
    fx.overwrite("export/neptune/edges/COAUTHORED_WITH-00000.csv", good)
    FixtureExport.writeManifest(fx)
    assertEquals(r.load(fx, "neptune"), 1, r.text)
    assert(r.text.contains("REFUSED") && r.text.contains("--reload"), r.text)
    assertEquals(r.load(fx, "neptune", "--reload"), 0, r.text)
    assertEquals(r.env.graphReader.countByLabel("COAUTHORED_WITH"), 5L)
    assertEquals(r.stages(fx.runId)("load#neptune#edges#attempt2"), RunStatus.Succeeded)
    assertEquals(r.stages(fx.runId)("load#neptune#edges"), RunStatus.Failed) // history is kept
  }

  test("a changed file is refused before any store is touched") {
    val fx = fixture()
    fx.overwrite(
      "export/neptune/vertices/Researcher-00000.csv",
      fx.text("export/neptune/vertices/Researcher-00000.csv").replace("Name of R1", "Name of RX")
    )
    val r = new Run
    assertEquals(r.load(fx, All), 1, r.text)
    assert(r.text.contains("PROBLEM") && r.text.contains("sha256 differs"), r.text)
    // no store holds anything: the ledger and every table file are empty, no graph job was recorded
    assertEquals(r.stages(fx.runId), Map.empty[String, RunStatus])
    assert(
      fileSizes(r.dir.resolve("tables")).values.forall(_ == 0L),
      fileSizes(r.dir.resolve("tables")).toString
    )
    assert(!Files.exists(r.dir.resolve("objects")) || fileSizes(r.dir.resolve("objects")).isEmpty)
    assert(!Files.exists(r.dir.resolve("graph").resolve("jobs.jsonl")))
  }

  test("an unknown store, including vectors (Phase 8), is refused") {
    val fx = fixture()
    val r = new Run
    assertEquals(r.load(fx, "vectors"), 2, r.text)
    assert(r.text.contains("vectors load in Phase 8"), r.text)
    assertEquals(r.load(fx, "s3,nope"), 2)
    assertEquals(
      LoadMain.run(
        List(
          "load",
          "--manifest",
          fx.manifestPath.toString,
          "--stores",
          "s3",
          "--fake",
          r.dir.toString,
          "--sample",
          "0"
        ),
        Map.empty,
        _ => ()
      ),
      2
    )
    assertEquals(
      LoadMain.run(
        List(
          "load",
          "--manifest",
          fx.manifestPath.toString,
          "--stores",
          "s3",
          "--fake",
          r.dir.toString,
          "--stores",
          "s3"
        ),
        Map.empty,
        _ => ()
      ),
      2
    )
  }

  // ------------------------------------------------------------------ the export, as exported

  test(
    "no edge file of the fixture export has an array or set property; vertices are all (single)"
  ) {
    val fx = fixture()
    val manifest = LoadManifest.parse(Files.readString(fx.manifestPath))
    manifest.edgeFiles.foreach { e =>
      val header = fx.text(e.path).takeWhile(_ != '\n')
      assert(
        !header.contains("[") && !header.contains("]") && !header.contains("(single)"),
        e.path + ": " + header
      )
    }
    manifest.vertexFiles.foreach { e =>
      val cols = fx.text(e.path).takeWhile(_ != '\n').split(",").filterNot(_.startsWith("~"))
      assert(cols.forall(_.endsWith("(single)")), e.path)
    }
  }

  private val realRun: Path = Paths.get(
    "modules/spark/target/w3-r4/out/run=sc-run-v1-08187dc437c8d6af50d513c6b44ed4368472efc7430096fbfdc45703cf718231"
  )

  test(
    "the real r4 manifest parses, its legacy v1 copy is refused, and no edge header has an array"
  ) {
    assume(Files.exists(realRun.resolve("load-manifest.json")), "r4 export not present")
    val m = LoadManifest.parse(Files.readString(realRun.resolve("load-manifest.json")))
    assertEquals(m.neptune.size, 22)
    assertEquals(m.s3.size, 1024)
    assertEquals(m.semanticUnits.size, 5)
    assertEquals(m.labelRows("COAUTHORED_WITH"), 2600504L)
    assertEquals(m.supportingWorkIdsInline, 10)
    assert(m.allFiles.forall(f => f.path.startsWith("export/")))
    if (Files.exists(realRun.resolve("load-manifest.phase6.json")))
      intercept[MalformedItem](
        LoadManifest.parse(Files.readString(realRun.resolve("load-manifest.phase6.json")))
      )
    m.edgeFiles.foreach { e =>
      val header = Files.lines(realRun.resolve(e.path)).findFirst().get()
      assert(!header.contains("[") && !header.contains("]") && !header.contains("(single)"), e.path)
    }
    m.vertexFiles.foreach { e =>
      val cols = Files
        .lines(realRun.resolve(e.path))
        .findFirst()
        .get()
        .split(",")
        .filterNot(_.startsWith("~"))
      assert(cols.forall(_.endsWith("(single)")), e.path)
    }
  }

  test(
    "the first lines of the real semantic units parse, with the array source mapped to a string"
  ) {
    assume(Files.exists(realRun.resolve("export/semantic-units")), "r4 export not present")
    SemanticUnit.DocumentTypes.foreach { t =>
      val lines = Files
        .lines(realRun.resolve("export/semantic-units/" + t + ".jsonl"))
        .limit(200)
        .iterator()
        .asScala
        .toList
      assert(lines.nonEmpty, t)
      lines.foreach { l =>
        val u = SemanticUnit.parse(l)
        assertEquals(u.documentType, t)
        assert(
          u.filterable.contains("runId") && u.filterable.contains("windowStartYear"),
          l.take(200)
        )
        assert(
          new VectorValidator(4)
            .problems(
              VectorRecord(
                u.vectorKey,
                Vector.fill(4)(0f),
                VectorMetadata(
                  u.filterable + ("embeddingModel" -> MetaValue.Text("m")),
                  "s3://b/k",
                  "h"
                )
              )
            )
            .forall(!_.contains("over 256")),
          u.vectorKey
        )
      }
    }
  }
}
