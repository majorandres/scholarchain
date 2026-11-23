package org.scholarchain.storage

import org.scholarchain.core.{ConfigLoader, ScholarChainConfig}
import org.scholarchain.storage.fake.{FileObjectStore, InMemoryObjectStore, UriFileSource}

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import scala.collection.mutable.ListBuffer

/** Phase 7 repair 01, wave R1: the loader findings of the wave-4 review. Every test here fails
  * against the loader as it was before the repair (the red logs are named in the agent report).
  */
class RepairR1Spec extends munit.FunSuite {

  private val cfg: ScholarChainConfig = ConfigLoader.load(LoadMain.FakeEnv).toOption.get
  private def tmp(): Path = Files.createTempDirectory("repair-r1-")
  private val All = "s3,dynamodb,neptune"
  private def fixture() =
    FixtureExport.write(tmp(), FixtureExport.DefaultRun, FixtureExport.DefaultEr)

  private def withLoad(f: org.scholarchain.core.LoadConfig => org.scholarchain.core.LoadConfig)(
      c: ScholarChainConfig
  ): ScholarChainConfig = c.copy(storage = c.storage.copy(load = f(c.storage.load)))

  private def withPrefixes(graph: String, reports: String)(
      c: ScholarChainConfig
  ): ScholarChainConfig =
    c.copy(storage =
      c.storage.copy(prefixes = c.storage.prefixes.copy(graph = graph, reports = reports))
    )

  private final class Run(
      val dir: Path = tmp(),
      adjust: ScholarChainConfig => ScholarChainConfig = identity
  ) {
    val lines: ListBuffer[String] = ListBuffer.empty
    def load(fx: FixtureExport, stores: String, rest: String*): Int = {
      lines.clear()
      LoadMain.run(
        List(
          "load",
          "--manifest",
          fx.manifestPath.toString,
          "--stores",
          stores,
          "--fake",
          dir.toString
        ) ++ rest,
        Map.empty,
        lines += _,
        adjust
      )
    }
    def text: String = lines.mkString("\n")
    def config: ScholarChainConfig = adjust(cfg)
    def env: LoadEnv = LoadMain.fakeEnv(config, dir)
    def objects: FileObjectStore = new FileObjectStore(dir.resolve("objects"))
    def stages(runId: String): Map[String, RunStatus] =
      env.ports.runLedger.stages(runId, 200).map(r => r.stage -> r.status).toMap
    def jobLines: Int = {
      val p = dir.resolve("graph").resolve("jobs.jsonl")
      if (Files.exists(p)) Files.readAllLines(p).size else 0
    }
  }

  private def bytes(s: String): Array[Byte] = s.getBytes(StandardCharsets.UTF_8)

  /** A ledger that lets a test act at the moment of a start or a finish. */
  private final class WrapLedger(
      inner: RunLedger,
      onStart: (RunLedger, String, String, Map[String, String]) => Option[StartResult] =
        (_, _, _, _) => None,
      onFinish: (RunLedger, String, String) => Unit = (_, _, _) => ()
  ) extends RunLedger {
    def start(runId: String, stage: String, attributes: Map[String, String]): StartResult =
      onStart(inner, runId, stage, attributes).getOrElse(inner.start(runId, stage, attributes))
    def finish(
        runId: String,
        stage: String,
        status: RunStatus,
        counts: Map[String, Long],
        error: Option[String],
        attributes: Map[String, String]
    ): FinishResult = {
      onFinish(inner, runId, stage)
      inner.finish(runId, stage, status, counts, error, attributes)
    }
    def annotate(runId: String, stage: String, attributes: Map[String, String]): FinishResult =
      inner.annotate(runId, stage, attributes)
    def restate(
        runId: String,
        stage: String,
        expected: RunStatus,
        status: RunStatus,
        counts: Map[String, Long],
        error: Option[String]
    ): FinishResult = inner.restate(runId, stage, expected, status, counts, error)
    def get(runId: String, stage: String): Option[LedgerRecord] = inner.get(runId, stage)
    def stages(runId: String, limit: Int): List[LedgerRecord] = inner.stages(runId, limit)
  }

  private def withLedger(env: LoadEnv, ledger: RunLedger): LoadEnv =
    env.copy(ports = env.ports.copy(runLedger = ledger))

  private def options(fx: FixtureExport, stores: String = All, reload: Boolean = false) =
    LoadOptions(fx.manifestPath.toString, stores.split(",").toSet, reload, None, 200, None)

  private def stageOf(o: LoadOutcome, name: String): StageResult =
    o.stages.find(_.stage == name).getOrElse(fail("no stage " + name + " in " + o.stages))

  // ------------------------------------------------------------------ 1. the loader manifest

  test(
    "finding 1: Spark's run-manifest.json at the same root is left alone, the loader writes its own"
  ) {
    val fx = fixture()
    val r = new Run
    val seg = ObjectKeys.runSegment(fx.runId)
    r.objects.putIfAbsent(
      "fake-graph",
      "graph/" + seg + "/run-manifest.json",
      bytes("Spark's own manifest\n"),
      "spark"
    )
    assertEquals(r.load(fx, "s3"), 0, r.text)
    val mine = r.objects.get("fake-graph", "graph/" + seg + "/loader-run-manifest.json")
    assert(mine.isDefined, "the loader manifest was not written")
    assertEquals(
      ObjectRunManifest.fromJson(new String(mine.get.bytes, "UTF-8")).files.size,
      2
    )
    assertEquals(
      new String(r.objects.get("fake-graph", "graph/" + seg + "/run-manifest.json").get.bytes),
      "Spark's own manifest\n"
    )
  }

  test("finding 1: a conflicting loader-run-manifest.json makes the stage FAILED") {
    val fx = fixture()
    val r = new Run
    val seg = ObjectKeys.runSegment(fx.runId)
    r.objects.putIfAbsent(
      "fake-graph",
      "graph/" + seg + "/loader-run-manifest.json",
      bytes("someone else\n"),
      "other"
    )
    assertEquals(r.load(fx, "s3"), 1, r.text)
    assert(r.text.contains("loader run manifest") && r.text.contains("different content"), r.text)
    assertEquals(r.stages(fx.runId)("load#s3#evidence"), RunStatus.Failed)
    assertEquals(
      new String(
        r.objects.get("fake-graph", "graph/" + seg + "/loader-run-manifest.json").get.bytes
      ),
      "someone else\n"
    )
  }

  // ------------------------------------------------------------------ 2. latest attempt, paging

  private def seedAttempts(r: Run, runId: String, base: String, outcomes: List[RunStatus]): Unit = {
    val led = r.env.ports.runLedger
    outcomes.zipWithIndex.foreach { case (st, i) =>
      val stage = LedgerStages.attempt(base, i + 1)
      led.start(runId, stage, Map.empty)
      if (st != RunStatus.Running) led.finish(runId, stage, st, Map.empty, Some("seed"))
    }
  }

  test(
    "finding 2: attempt 1 SUCCEEDED and attempt 2 FAILED, a plain load is REFUSED (exit not 0)"
  ) {
    val fx = fixture()
    val r = new Run
    seedAttempts(r, fx.runId, "load#s3#evidence", List(RunStatus.Succeeded, RunStatus.Failed))
    assertEquals(r.load(fx, "s3"), 1, r.text)
    assert(
      r.text.contains("REFUSED") && r.text.contains("load#s3#evidence#attempt2 FAILED") &&
        r.text.contains("--reload"),
      r.text
    )
    assert(!r.text.contains("SKIPPED"), r.text)
    assertEquals(r.objects.list("fake-graph", "graph/", 10), Nil)
  }

  test(
    "finding 2: a latest attempt that is still RUNNING is refused too, and the latest SUCCEEDED skips"
  ) {
    val fx = fixture()
    val r = new Run
    seedAttempts(r, fx.runId, "load#s3#evidence", List(RunStatus.Failed, RunStatus.Running))
    assertEquals(r.load(fx, "s3"), 1, r.text)
    assert(r.text.contains("REFUSED") && r.text.contains("RUNNING"), r.text)
    val ok = new Run
    seedAttempts(ok, fx.runId, "load#s3#evidence", List(RunStatus.Failed, RunStatus.Succeeded))
    assertEquals(ok.load(fx, "s3"), 0, ok.text)
    assert(ok.text.contains("SKIPPED"), ok.text)
  }

  test(
    "finding 2 and 11: more ledger records than storage.load.ledgerPageSize are refused, never reused"
  ) {
    val fx = fixture()
    val r = new Run(adjust = withLoad(_.copy(ledgerPageSize = 2)))
    val led = r.env.ports.runLedger
    List("a#1", "a#2", "a#3").foreach(s => led.start(fx.runId, s, Map.empty))
    assertEquals(r.load(fx, "s3"), 1, r.text)
    assert(r.text.contains("REFUSED") && r.text.contains("ledgerPageSize"), r.text)
    assertEquals(r.objects.list("fake-graph", "graph/", 10), Nil)
    // a page that holds the records is fine (the load adds two more of its own)
    val ok = new Run(adjust = withLoad(_.copy(ledgerPageSize = 6)))
    val led2 = ok.env.ports.runLedger
    List("a#1", "a#2", "a#3").foreach(s => led2.start(fx.runId, s, Map.empty))
    assertEquals(ok.load(fx, "s3"), 0, ok.text)
  }

  // ------------------------------------------------------------------ 3. prefixes

  test(
    "finding 3: the graph and reports prefixes come from configuration, with / handled in one place"
  ) {
    assertEquals(ObjectKeys.purposeSegment("graph/"), "graph")
    assertEquals(ObjectKeys.purposeSegment("graph"), "graph")
    assertEquals(ObjectKeys.purposeSegment("graph//"), "graph")
    List("", "/", "a/b/").foreach(p => intercept[MalformedItem](ObjectKeys.purposeSegment(p)))
    val fx = fixture()
    val r = new Run(adjust = withPrefixes("evidence-root/", "rep"))
    assertEquals(r.load(fx, "s3"), 0, r.text)
    val seg = ObjectKeys.runSegment(fx.runId)
    val keys = r.objects.list("fake-graph", "", 100).map(_.key)
    assertEquals(
      keys,
      List(
        "evidence-root/" + seg + "/export/evidence/coauthor/shard=0000.jsonl",
        "evidence-root/" + seg + "/export/evidence/coauthor/shard=0001.jsonl",
        "evidence-root/" + seg + "/loader-run-manifest.json"
      )
    )
    val plan = new ListBuffer[String]
    assertEquals(
      LoadMain.run(
        List("plan", "--manifest", fx.manifestPath.toString),
        LoadMain.FakeEnv,
        plan += _,
        withPrefixes("evidence-root/", "rep")
      ),
      0,
      plan.mkString("\n")
    )
    assert(plan.mkString("\n").contains("evidence-root/" + seg + "/loader-run-manifest.json"))
  }

  // ------------------------------------------------------------------ 4. invariants

  private def manifestWith(edit: ujson.Value => Unit): FixtureExport = {
    val fx = fixture()
    val j = ujson.read(Files.readString(fx.manifestPath))
    edit(j)
    Files.writeString(fx.manifestPath, ujson.write(j))
    fx
  }

  test(
    "finding 5: plan and load refuse a manifest whose invariants did not all hold, naming the keys"
  ) {
    val cases: List[(String, ujson.Value => Unit, String)] = List(
      ("false", j => j("allInvariantsHold") = false, "allInvariantsHold is false"),
      ("missing", j => { j.obj.remove("allInvariantsHold"); () }, "allInvariantsHold is missing"),
      (
        "not a boolean",
        j => j("allInvariantsHold") = "true",
        "allInvariantsHold is \"true\""
      ),
      (
        "non-zero",
        j => j("invariantFailures")("export.coauthor.inlineIdsNotFirstKOfSupportingWorks") = 4,
        "export.coauthor.inlineIdsNotFirstKOfSupportingWorks=4"
      )
    )
    cases.foreach { case (name, edit, expected) =>
      val fx = manifestWith(edit)
      val plan = ListBuffer.empty[String]
      assertEquals(
        LoadMain.run(
          List("plan", "--manifest", fx.manifestPath.toString),
          TestConfig.env,
          plan += _
        ),
        2,
        name + ": " + plan.mkString("\n")
      )
      assert(plan.mkString("\n").contains(expected), name + ": " + plan.mkString("\n"))
      val r = new Run
      assertEquals(r.load(fx, All), 2, name + ": " + r.text)
      assert(r.text.contains(expected), name + ": " + r.text)
      assertEquals(r.stages(fx.runId), Map.empty[String, RunStatus], name)
      assertEquals(r.objects.list("fake-graph", "", 10), Nil, name)
    }
    // all zero and true loads
    val good = manifestWith(j => j("invariantFailures")("export.x") = 0)
    assertEquals(new Run().load(good, All), 0)
  }

  // ------------------------------------------------------------------ 5. stray files

  test("finding 6: a stray CSV under a Neptune prefix is REFUSED before StartLoaderJob") {
    val fx = fixture()
    Files.writeString(
      fx.path("export/neptune/edges/stray.csv"),
      "~id,~from,~to,~label\nx,R1,R2,X\n"
    )
    val r = new Run
    assertEquals(r.load(fx, All), 1, r.text)
    assert(
      r.text.contains("load#neptune#edges: REFUSED") && r.text.contains("extra: stray.csv") &&
        r.text.contains("no load job was started"),
      r.text
    )
    // the vertices job ran, the edges job never started
    assertEquals(r.jobLines, 1)
    assertEquals(r.env.graphReader.countByLabel("COAUTHORED_WITH"), 0L)
    assert(!r.stages(fx.runId).contains("load#neptune#edges"))
    assertEquals(r.stages(fx.runId)("load#neptune#vertices"), RunStatus.Succeeded)
    // a stray under the vertices prefix stops before the first job
    val fx2 = fixture()
    Files.writeString(fx2.path("export/neptune/vertices/Researcher-99999.csv"), "~id,~label\n")
    val r2 = new Run
    assertEquals(r2.load(fx2, "neptune"), 1, r2.text)
    assert(r2.text.contains("extra: Researcher-99999.csv"), r2.text)
    assertEquals(r2.jobLines, 0)
  }

  test("finding 6: the listing by name and size, over files and over S3 keys") {
    val fx = fixture()
    val local = new UriFileSource(new InMemoryObjectStore)
      .listSized(fx.path("export/neptune/edges/").toUri.toString)
    assertEquals(
      local.map(_._1.split("/").last),
      List("AUTHORED-00000.csv", "COAUTHORED_WITH-00000.csv")
    )
    assertEquals(
      local.map(_._2),
      local.map(e => Files.size(java.nio.file.Paths.get(java.net.URI.create(e._1))))
    )
    val store = new InMemoryObjectStore
    store.putIfAbsent("b", "p/e/a.csv", bytes("abc"), "t")
    store.putIfAbsent("b", "p/e/sub/b.csv", bytes("12345"), "t")
    store.putIfAbsent("b", "p/other.csv", bytes("x"), "t")
    assertEquals(
      new UriFileSource(store).listSized("s3://b/p/e/"),
      List(("s3://b/p/e/a.csv", 3L), ("s3://b/p/e/sub/b.csv", 5L))
    )
  }

  // ------------------------------------------------------------------ 6. ledger results

  test(
    "finding 7: the ledger stage exists before StartLoaderJob, and the load ID is recorded at the end"
  ) {
    val fx = fixture()
    val r = new Run
    val base = r.env
    val seen = ListBuffer.empty[(GraphLoadKind, Option[RunStatus])]
    val loader = new GraphLoader {
      def startLoad(request: GraphLoadRequest): String = {
        val stage =
          if (request.kind == GraphLoadKind.Vertices) "load#neptune#vertices"
          else "load#neptune#edges"
        seen += ((request.kind, base.ports.runLedger.get(fx.runId, stage).map(_.status)))
        base.graphLoader.startLoad(request)
      }
      def status(loadId: String): GraphLoadStatus = base.graphLoader.status(loadId)
    }
    val out = new LoadService(base.copy(graphLoader = loader), _ => ()).load(options(fx, "neptune"))
    assert(out.ok, out.toString)
    assertEquals(
      seen.toList,
      List(
        (GraphLoadKind.Vertices, Some(RunStatus.Running)),
        (GraphLoadKind.Edges, Some(RunStatus.Running))
      )
    )
    val rec = base.ports.runLedger.get(fx.runId, "load#neptune#vertices").get
    assertEquals(rec.attributes("loadId"), "fake-load-1")
    assert(rec.attributes.contains(LedgerStart.OwnerAttr))
  }

  test(
    "finding 7: a lost response (start retried, finds its own RUNNING record) counts as started"
  ) {
    val fx = fixture()
    val r = new Run
    val base = r.env
    var lost = 0
    val ledger = new WrapLedger(
      base.ports.runLedger,
      onStart = (inner, run, stage, attrs) =>
        if (stage == "load#neptune#vertices" && lost == 0) {
          lost += 1
          inner.start(run, stage, attrs) // committed, the response was lost
          Some(inner.start(run, stage, attrs)) // the retry finds its own record
        } else None
    )
    val out = new LoadService(withLedger(base, ledger), _ => (), "loader-A")
      .load(options(fx, "neptune"))
    assert(out.ok, out.toString)
    assertEquals(stageOf(out, "load#neptune#vertices").status, StageStatus.Loaded)
    assertEquals(r.jobLines, 2) // one StartLoaderJob per kind, none repeated
    assertEquals(r.stages(fx.runId)("load#neptune#vertices"), RunStatus.Succeeded)
  }

  test("finding 7: two loaders on one run: the second is refused, its stage body never runs") {
    val fx = fixture()
    val r = new Run
    val base = r.env
    val ledger = new WrapLedger(
      base.ports.runLedger,
      onStart = (inner, run, stage, attrs) =>
        if (stage == "load#s3#evidence") {
          // loader B creates the stage between loader A's check and loader A's start
          inner.start(run, stage, attrs + (LedgerStart.OwnerAttr -> "loader-B"))
          Some(inner.start(run, stage, attrs))
        } else None
    )
    val lines = ListBuffer.empty[String]
    val out = new LoadService(withLedger(base, ledger), lines += _, "loader-A")
      .load(options(fx, "s3"))
    assert(!out.ok)
    assertEquals(out.exitCode, 1)
    val s = stageOf(out, "load#s3#evidence")
    assertEquals(s.status, StageStatus.Refused)
    assert(
      s.message.get.contains("already exists") && s.message.get.contains("loader-B"),
      s.toString
    )
    assertEquals(r.objects.list("fake-graph", "", 10), Nil)
    // loader B's record is untouched
    assertEquals(
      base.ports.runLedger.get(fx.runId, "load#s3#evidence").get.attributes(LedgerStart.OwnerAttr),
      "loader-B"
    )
  }

  test(
    "finding 7: a stage left RUNNING by another loader is refused, and the Neptune runner refuses a foreign start"
  ) {
    val fx = fixture()
    val r = new Run
    val led = r.env.ports.runLedger
    led.start(fx.runId, "load#s3#evidence", Map(LedgerStart.OwnerAttr -> "loader-B"))
    assertEquals(r.load(fx, "s3"), 1, r.text)
    assert(r.text.contains("REFUSED"), r.text)
    assertEquals(r.objects.list("fake-graph", "", 10), Nil)
    // the runner: the stage exists with another owner, so no job is started
    var starts = 0
    val loader = new GraphLoader {
      def startLoad(request: GraphLoadRequest): String = { starts += 1; "L-1" }
      def status(loadId: String): GraphLoadStatus =
        GraphLoadStatus(loadId, GraphLoadState.Succeeded, 1, 0, 0, Nil)
    }
    val ledger = new TableRunLedger(
      new org.scholarchain.storage.fake.InMemoryItemTable(TableSchemas.RunLedger, 25),
      () => java.time.Instant.parse("2026-11-20T12:00:00Z")
    )
    ledger.start("run", "s", Map(LedgerStart.OwnerAttr -> "loader-B"))
    val runner = new NeptuneLoadRunner(
      loader,
      new org.scholarchain.storage.fake.InMemoryGraph(4),
      ledger,
      Sleeper.Real,
      1,
      1
    )
    val foreign = runner.runJob("run", "s", GraphLoadKind.Vertices, "s3://b/k/", Some("loader-A"))
    assert(!foreign.ok && foreign.message.get.contains("already exists"), foreign.toString)
    assertEquals(starts, 0)
    val own = runner.runJob("run", "s", GraphLoadKind.Vertices, "s3://b/k/", Some("loader-B"))
    assert(own.ok, own.toString) // its own RUNNING record: a retried start
    assertEquals(starts, 1)
  }

  test("finding 7: a FinishResult that is not a success makes the stage FAILED, never LOADED") {
    val fx = fixture()
    val r = new Run
    val base = r.env
    val ledger = new WrapLedger(
      base.ports.runLedger,
      onFinish = (inner, run, stage) =>
        // another process ends the stage first, so this finish finds it no longer RUNNING
        if (stage == "load#s3#evidence")
          inner.finish(run, stage, RunStatus.Failed, Map.empty, Some("ended elsewhere"), Map.empty)
    )
    val out = new LoadService(withLedger(base, ledger), _ => ()).load(options(fx, "s3"))
    assert(!out.ok)
    val s = stageOf(out, "load#s3#evidence")
    assertEquals(s.status, StageStatus.Failed)
    assert(s.message.get.contains("not RUNNING"), s.toString)
  }

  // ------------------------------------------------------------------ 7. rejects

  private def addBadAssignments(fx: FixtureExport, n: Int): Unit =
    Files.writeString(
      fx.erDir.resolve("assignments").resolve("zz-bad.jsonl"),
      (1 to n).map(i => "bad line " + i).mkString("", "\n", "\n")
    )

  private val RejectKey = (fx: FixtureExport, stage: String) =>
    "reports/" + ObjectKeys.runSegment(fx.runId) + "/rejected-entity-links-" + stage + ".jsonl"

  test(
    "finding 8: the reject list is capped from configuration, ends with a truncation line and counts both"
  ) {
    val fx = fixture()
    addBadAssignments(fx, 5)
    val r = new Run(adjust = withLoad(_.copy(rejectListCap = 2)))
    assertEquals(r.load(fx, "dynamodb"), 1, r.text)
    val key = RejectKey(fx, "load-dynamodb-entity-links")
    val file = new String(r.objects.get("fake-reports", key).get.bytes, "UTF-8").split("\n").toList
    assertEquals(file.size, 3)
    assertEquals(file.last, "{\"truncated\":true,\"omitted\":3}")
    file.take(2).foreach(l => assert(ujson.read(l)("reason").str.nonEmpty, l))
    val rec = r.env.ports.runLedger.get(fx.runId, "load#dynamodb#entity-links").get
    assertEquals(rec.status, RunStatus.Failed)
    assertEquals(
      (rec.counts("rejected"), rec.counts("rejectsListed"), rec.counts("rejectsOmitted")),
      (5L, 2L, 3L)
    )
    assert(r.text.contains("rejected-entity-links-load-dynamodb-entity-links.jsonl"), r.text)
  }

  test(
    "finding 8: any reject fails the stage, names the file and fails the EntityLinkCache guard"
  ) {
    val fx = fixture()
    addBadAssignments(fx, 1)
    val r = new Run
    assertEquals(r.load(fx, "dynamodb"), 1, r.text)
    assert(r.text.contains("load#dynamodb#entity-links: FAILED"), r.text)
    assert(r.text.contains("1 assignment(s) rejected"), r.text)
    val guard =
      r.env.ports.runLedger.get(EntityLinkCacheGuard.LedgerRunId, EntityLinkCacheGuard.Stage).get
    assertEquals(guard.status, RunStatus.Failed)
    assert(guard.error.get.contains("rejected-entity-links"), guard.toString)
    val file = new String(
      r.objects.get("fake-reports", RejectKey(fx, "load-dynamodb-entity-links")).get.bytes,
      "UTF-8"
    )
    assert(!file.contains("truncated"), file) // under the cap: no truncation line
    assertEquals(
      r.env.ports.runLedger
        .get(fx.runId, "load#dynamodb#entity-links")
        .get
        .counts("rejectsOmitted"),
      0L
    )
    // the good assignments were written all the same
    assertEquals(r.env.ports.entityLinkCache.get("sc-mention:v1:m1").get.canonicalId, "R3")
  }

  test(
    "finding 8: a reload writes its own reject file; a conflicting reject file is a FAILED stage"
  ) {
    val fx = fixture()
    addBadAssignments(fx, 2)
    val r = new Run
    assertEquals(r.load(fx, "dynamodb"), 1, r.text)
    val first = RejectKey(fx, "load-dynamodb-entity-links")
    val firstBytes = r.objects.get("fake-reports", first).get.bytes.toList
    assertEquals(r.load(fx, "dynamodb", "--reload"), 1, r.text)
    val second = RejectKey(fx, "load-dynamodb-entity-links-attempt2")
    assert(r.objects.head("fake-reports", second).isDefined, r.text)
    assertEquals(r.objects.get("fake-reports", first).get.bytes.toList, firstBytes)
    assert(r.text.contains(second), r.text)
    // a reject file that already holds other content
    val fx2 = fixture()
    addBadAssignments(fx2, 2)
    val c = new Run
    c.objects.putIfAbsent(
      "fake-reports",
      RejectKey(fx2, "load-dynamodb-entity-links"),
      bytes("not the rejects\n"),
      "other"
    )
    assertEquals(c.load(fx2, "dynamodb"), 1, c.text)
    assert(c.text.contains("already holds different content"), c.text)
    assertEquals(c.stages(fx2.runId)("load#dynamodb#entity-links"), RunStatus.Failed)
    assertEquals(
      new String(
        c.objects.get("fake-reports", RejectKey(fx2, "load-dynamodb-entity-links")).get.bytes
      ),
      "not the rejects\n"
    )
  }

  test("finding 8: no reject, no reject file, and the guard is SUCCEEDED") {
    val fx = fixture()
    val r = new Run
    assertEquals(r.load(fx, "dynamodb"), 0, r.text)
    assertEquals(r.objects.list("fake-reports", "", 10), Nil)
    assertEquals(
      r.env.ports.runLedger
        .get(EntityLinkCacheGuard.LedgerRunId, EntityLinkCacheGuard.Stage)
        .get
        .status,
      RunStatus.Succeeded
    )
  }

  // ------------------------------------------------------------------ 9. parameters

  test("finding 11: the verification sample comes from storage.load.verifySample") {
    val fx = fixture()
    val r = new Run(adjust = withLoad(_.copy(verifySample = 2)))
    assertEquals(r.load(fx, All), 0, r.text)
    assert(r.text.contains("edges sampled 2,"), r.text)
    // --sample still overrides
    val o = new Run(adjust = withLoad(_.copy(verifySample = 2)))
    assertEquals(o.load(fixture(), All, "--sample", "4"), 0, o.text)
    assert(o.text.contains("edges sampled 4,"), o.text)
  }

  test("finding 11: the entity-link chunk size comes from storage.load.entityLinkChunkSize") {
    val fx = fixture()
    val r = new Run(adjust = withLoad(_.copy(entityLinkChunkSize = 1)))
    val base = r.env
    val sizes = ListBuffer.empty[Int]
    val cache = new EntityLinkCache {
      def putAll(entries: Seq[EntityLinkEntry]): BatchPutResult = {
        sizes += entries.size
        base.ports.entityLinkCache.putAll(entries)
      }
      def get(mentionKey: String): Option[EntityLinkEntry] =
        base.ports.entityLinkCache.get(mentionKey)
    }
    val out = new LoadService(
      base.copy(ports = base.ports.copy(entityLinkCache = cache)),
      _ => ()
    ).load(options(fx, "dynamodb"))
    assert(out.ok, out.toString)
    assertEquals(sizes.toList, List(1, 1, 1)) // three assignments, one per chunk
  }

  test("finding 11: the GetVectors batch size is bounded by the core maximum") {
    def store(n: Int) =
      new BackedVectorStore(
        new org.scholarchain.storage.fake.InMemoryVectorBackend,
        Set("i"),
        new VectorValidator(4),
        10,
        n,
        TestRetry.policy(new RecordingSleeper),
        _ => false
      )
    store(org.scholarchain.core.StorageConfig.MaxGetVectors)
    intercept[IllegalArgumentException](
      store(org.scholarchain.core.StorageConfig.MaxGetVectors + 1)
    )
    intercept[IllegalArgumentException](store(0))
  }
}
