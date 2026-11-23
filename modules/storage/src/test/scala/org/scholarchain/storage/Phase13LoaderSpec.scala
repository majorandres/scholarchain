package org.scholarchain.storage

import org.scholarchain.core.{ConfigLoader, ScholarChainConfig}
import org.scholarchain.storage.fake.InMemoryItemTable

import java.nio.file.{Files, Path}
import java.time.Instant
import scala.collection.mutable.ListBuffer

/** Phase 13, wave 1: the Phase 7 re-review minors (decision G15). Each test fails without the
  * change: the load ID is recorded when the job starts, `--reload` refuses while a Neptune job
  * runs, and the EntityLinkCache guard record follows the latest reload.
  */
class Phase13LoaderSpec extends munit.FunSuite {

  private val cfg: ScholarChainConfig = ConfigLoader.load(LoadMain.FakeEnv).toOption.get
  private def tmp(): Path = Files.createTempDirectory("phase13-loader-")
  private def fixture() =
    FixtureExport.write(tmp(), FixtureExport.DefaultRun, FixtureExport.DefaultEr)

  private def ledger() = new TableRunLedger(
    new InMemoryItemTable(TableSchemas.RunLedger, 25),
    () => Instant.parse("2026-11-22T12:00:00Z")
  )

  private def options(fx: FixtureExport, stores: String, reload: Boolean = false) =
    LoadOptions(fx.manifestPath.toString, stores.split(",").toSet, reload, None, 200, None)

  private def guardRecord(env: LoadEnv): LedgerRecord =
    env.ports.runLedger.get(EntityLinkCacheGuard.LedgerRunId, EntityLinkCacheGuard.Stage).get

  // ------------------------------------------------------------------ the load ID at start

  test("G15: the load ID is in the ledger while the job runs, before the first poll") {
    val led = ledger()
    var seenAtPoll: Option[String] = None
    var statusAtPoll: Option[RunStatus] = None
    val loader = new GraphLoader {
      def startLoad(request: GraphLoadRequest): String = "L-77"
      def status(loadId: String): GraphLoadStatus = {
        val rec = led.get("run-1", "load#neptune#vertices")
        seenAtPoll = rec.flatMap(_.attributes.get("loadId"))
        statusAtPoll = rec.map(_.status)
        GraphLoadStatus(loadId, GraphLoadState.Succeeded, 3, 0, 0, Nil)
      }
    }
    val runner = new NeptuneLoadRunner(
      loader,
      new org.scholarchain.storage.fake.InMemoryGraph(4),
      led,
      Sleeper.Real,
      1,
      1
    )
    assert(runner.runJob("run-1", "load#neptune#vertices", GraphLoadKind.Vertices, "s3://b/k/").ok)
    assertEquals(statusAtPoll, Some(RunStatus.Running))
    assertEquals(seenAtPoll, Some("L-77"))
  }

  /** An error that `NonFatal` lets through, as a stopped process would. */
  private final class Stopped extends scala.util.control.ControlThrowable

  test("G15: a job that is cut off half way still has its load ID in the record") {
    val led = ledger()
    val loader = new GraphLoader {
      def startLoad(request: GraphLoadRequest): String = "L-78"
      // the loader process is gone: a fatal error that the runner does not catch
      def status(loadId: String): GraphLoadStatus = throw new Stopped
    }
    val runner = new NeptuneLoadRunner(
      loader,
      new org.scholarchain.storage.fake.InMemoryGraph(4),
      led,
      Sleeper.Real,
      1,
      1
    )
    var cut = false
    try runner.runJob("run-1", "load#neptune#vertices", GraphLoadKind.Vertices, "s3://b/k/")
    catch { case _: Stopped => cut = true }
    assert(cut, "the runner was cut off")
    val rec = led.get("run-1", "load#neptune#vertices").get
    assertEquals(rec.status, RunStatus.Running)
    assertEquals(rec.attributes.get("loadId"), Some("L-78"))
  }

  test(
    "G15: a load ID that cannot be recorded is reported with the ID and the job is not awaited"
  ) {
    val led = ledger()
    var polls = 0
    val loader = new GraphLoader {
      def startLoad(request: GraphLoadRequest): String = {
        // another process finishes the stage between the start request and the annotation
        led.finish("run-1", "s", RunStatus.Failed, Map.empty, Some("taken over"))
        "L-79"
      }
      def status(loadId: String): GraphLoadStatus = {
        polls += 1
        GraphLoadStatus(loadId, GraphLoadState.Succeeded, 1, 0, 0, Nil)
      }
    }
    val runner = new NeptuneLoadRunner(
      loader,
      new org.scholarchain.storage.fake.InMemoryGraph(4),
      led,
      Sleeper.Real,
      1,
      1
    )
    val o = runner.runJob("run-1", "s", GraphLoadKind.Vertices, "s3://b/k/")
    assert(!o.ok)
    assertEquals(o.loadId, Some("L-79"))
    assert(o.message.exists(m => m.contains("L-79") && m.contains("could not be recorded")), o)
    assertEquals(polls, 0)
  }

  // ------------------------------------------------------------------ reload while a job runs

  /** A loader whose jobs report `states(loadId)`, and that counts the jobs it is asked to start. */
  private final class Watching(states: Map[String, GraphLoadState], delegate: GraphLoader)
      extends GraphLoader {
    var starts = 0
    var asked: List[String] = Nil
    def startLoad(request: GraphLoadRequest): String = { starts += 1; delegate.startLoad(request) }
    def status(loadId: String): GraphLoadStatus = {
      asked = asked :+ loadId
      states.get(loadId) match {
        case Some(s) => GraphLoadStatus(loadId, s, 1, 0, 0, Nil)
        case None    => delegate.status(loadId)
      }
    }
  }

  /** The graph run guard needs the DatasetSnapshot of the run, so first a real load of the run. */
  private def loadedOnce(): (FixtureExport, Path, LoadEnv) = {
    val fx = fixture()
    val dir = tmp()
    val env = LoadMain.fakeEnv(cfg, dir)
    val first = new LoadService(env, _ => ()).load(options(fx, "neptune"))
    assert(first.ok, first.toString)
    (fx, dir, env)
  }

  test("G15: --reload is refused while the earlier Neptune job is still running") {
    val (fx, dir, env0) = loadedOnce()
    // an earlier attempt that is still RUNNING, with its load ID, started by another loader run
    val led = env0.ports.runLedger
    led.start(fx.runId, "load#neptune#vertices#attempt2", Map(LedgerStart.OwnerAttr -> "gone"))
    led.annotate(fx.runId, "load#neptune#vertices#attempt2", Map("loadId" -> "L-RUN"))
    val watching = new Watching(Map("L-RUN" -> GraphLoadState.InProgress), env0.graphLoader)
    val env = LoadMain.fakeEnv(cfg, dir).copy(graphLoader = watching)
    val out = ListBuffer.empty[String]
    val res = new LoadService(env, out += _).load(options(fx, "neptune", reload = true))
    val v = res.stages.find(_.stage == "load#neptune#vertices").get
    assertEquals(v.status, StageStatus.Refused)
    assert(
      v.message.exists(m =>
        m.contains("L-RUN") && m.contains("still running") && m.contains("--reload is refused")
      ),
      v.toString
    )
    assertEquals(watching.starts, 0, "no second job was started")
    assertEquals(res.exitCode, 1)
    // nothing was added to the ledger for the refused stage
    assertEquals(led.get(fx.runId, "load#neptune#vertices#attempt3"), None)
  }

  test("G15: --reload is refused when Neptune cannot say whether the earlier job runs") {
    val (fx, dir, env0) = loadedOnce()
    val led = env0.ports.runLedger
    led.start(fx.runId, "load#neptune#vertices#attempt2", Map(LedgerStart.OwnerAttr -> "gone"))
    led.annotate(fx.runId, "load#neptune#vertices#attempt2", Map("loadId" -> "L-X"))
    final class Broken extends GraphLoader {
      var starts = 0
      def startLoad(request: GraphLoadRequest): String = { starts += 1; "never" }
      def status(loadId: String): GraphLoadStatus = throw new java.io.IOException("endpoint down")
    }
    val broken = new Broken
    val env = LoadMain.fakeEnv(cfg, dir).copy(graphLoader = broken)
    val res = new LoadService(env, _ => ()).load(options(fx, "neptune", reload = true))
    assertEquals(
      res.stages.find(_.stage == "load#neptune#vertices").get.status,
      StageStatus.Refused
    )
    assertEquals(broken.starts, 0)
  }

  private def reloadRefused(
      stateOf: Map[String, GraphLoadState],
      status: RunStatus,
      loadId: Option[String],
      confirm: Boolean = false
  ): (StageResult, Watching, FixtureExport) = {
    val (fx, dir, env0) = loadedOnce()
    val led = env0.ports.runLedger
    val stage = "load#neptune#vertices#attempt2"
    led.start(fx.runId, stage, Map(LedgerStart.OwnerAttr -> "gone"))
    loadId.foreach(id => led.annotate(fx.runId, stage, Map("loadId" -> id)))
    if (status != RunStatus.Running)
      led.finish(fx.runId, stage, status, Map.empty, Some("closed"), Map.empty)
    val watching = new Watching(stateOf, env0.graphLoader)
    val env = LoadMain.fakeEnv(cfg, dir).copy(graphLoader = watching)
    val res = new LoadService(env, _ => ()).load(options(fx, "neptune", reload = true))
    (res.stages.find(_.stage.startsWith("load#neptune#vertices")).get, watching, fx)
  }

  test("G15 case 1/2: a FAILED attempt whose Neptune job still runs refuses --reload") {
    for (state <- List(GraphLoadState.InProgress, GraphLoadState.Queued)) {
      val (v, w, _) =
        reloadRefused(Map("L-SLOW" -> state), RunStatus.Failed, Some("L-SLOW"))
      assertEquals(v.status, StageStatus.Refused, v.toString)
      assert(v.message.exists(_.contains("L-SLOW")), v.toString)
      assertEquals(w.starts, 0)
    }
  }

  test("G15 case 2: a FAILED attempt whose job status cannot be asked refuses --reload") {
    val (fx, dir, env0) = loadedOnce()
    val led = env0.ports.runLedger
    led.start(fx.runId, "load#neptune#vertices#attempt2", Map(LedgerStart.OwnerAttr -> "gone"))
    led.finish(
      fx.runId,
      "load#neptune#vertices#attempt2",
      RunStatus.Failed,
      Map.empty,
      Some("GetLoaderJobStatus failed"),
      Map("loadId" -> "L-Q")
    )
    final class Broken extends GraphLoader {
      var starts = 0
      def startLoad(request: GraphLoadRequest): String = { starts += 1; "never" }
      def status(loadId: String): GraphLoadStatus = throw new java.io.IOException("down")
    }
    val broken = new Broken
    val env = LoadMain.fakeEnv(cfg, dir).copy(graphLoader = broken)
    val res = new LoadService(env, _ => ()).load(options(fx, "neptune", reload = true))
    assertEquals(
      res.stages.find(_.stage.startsWith("load#neptune#vertices")).get.status,
      StageStatus.Refused
    )
    assertEquals(broken.starts, 0)
  }

  test("G15 case 1/2: a FAILED attempt whose job Neptune reports finished does not block") {
    val (v, w, _) = reloadRefused(
      Map("L-F" -> GraphLoadState.Failed("bad")),
      RunStatus.Failed,
      Some("L-F")
    )
    assertEquals(v.status, StageStatus.Loaded, v.toString)
    assert(w.asked.contains("L-F"))
  }

  test("G15 case 3: a RUNNING attempt with no load ID refuses --reload, and names the way out") {
    val (v, w, _) = reloadRefused(Map.empty, RunStatus.Running, None)
    assertEquals(v.status, StageStatus.Refused, v.toString)
    assert(
      v.message.exists(m => m.contains("no load ID") && m.contains("--confirm-no-neptune-job")),
      v.toString
    )
    assertEquals(w.starts, 0)
  }

  test("G15: --reload goes on when the earlier job has finished") {
    val (fx, dir, env0) = loadedOnce()
    val led = env0.ports.runLedger
    // attempt 2: RUNNING, Neptune says the job finished (the loader died after it)
    led.start(fx.runId, "load#neptune#vertices#attempt2", Map(LedgerStart.OwnerAttr -> "gone"))
    led.annotate(fx.runId, "load#neptune#vertices#attempt2", Map("loadId" -> "L-DONE"))
    val watching = new Watching(Map("L-DONE" -> GraphLoadState.Succeeded), env0.graphLoader)
    val env = LoadMain.fakeEnv(cfg, dir).copy(graphLoader = watching)
    val res = new LoadService(env, _ => ()).load(options(fx, "neptune", reload = true))
    assert(res.ok, res.toString)
    assert(watching.asked.contains("L-DONE"))
    assert(watching.starts >= 1)

    // a RUNNING attempt with no load ID cannot be checked: only the human's confirmation goes on
    val (fx2, dir2, env2) = loadedOnce()
    env2.ports.runLedger
      .start(fx2.runId, "load#neptune#vertices#attempt2", Map(LedgerStart.OwnerAttr -> "gone"))
    val res2 = new LoadService(LoadMain.fakeEnv(cfg, dir2), _ => ())
      .load(options(fx2, "neptune", reload = true).copy(confirmNoNeptuneJob = true))
    assert(res2.ok, res2.toString)
  }

  test("G15 case 3: the confirmation does not override a recorded load ID that still runs") {
    val (fx, dir, env0) = loadedOnce()
    val led = env0.ports.runLedger
    led.start(fx.runId, "load#neptune#vertices#attempt2", Map(LedgerStart.OwnerAttr -> "gone"))
    led.annotate(fx.runId, "load#neptune#vertices#attempt2", Map("loadId" -> "L-LIVE"))
    val watching = new Watching(Map("L-LIVE" -> GraphLoadState.InProgress), env0.graphLoader)
    val env = LoadMain.fakeEnv(cfg, dir).copy(graphLoader = watching)
    val res = new LoadService(env, _ => ())
      .load(options(fx, "neptune", reload = true).copy(confirmNoNeptuneJob = true))
    assertEquals(
      res.stages.find(_.stage == "load#neptune#vertices").get.status,
      StageStatus.Refused
    )
    assertEquals(watching.starts, 0)
  }

  test("G15 case 3: LoadMain parses --confirm-no-neptune-job") {
    val out = ListBuffer.empty[String]
    LoadMain.run(List("load", "--confirm-no-neptune-job"), Map.empty, out += _)
    assert(!out.exists(_.contains("unknown or incomplete option")), out.toString)
  }

  // ------------------------------------------------------------------ the guard follows the reload

  private def addBadAssignments(fx: FixtureExport): Path = {
    val bad = fx.erDir.resolve("assignments").resolve("zz-bad.jsonl")
    Files.writeString(bad, "bad line 1\n")
    bad
  }

  test(
    "G15: a first load with a reject leaves the guard FAILED; a clean reload makes it SUCCEEDED"
  ) {
    val fx = fixture()
    val bad = addBadAssignments(fx)
    val dir = tmp()
    val first = new LoadService(LoadMain.fakeEnv(cfg, dir), _ => ()).load(options(fx, "dynamodb"))
    assert(!first.ok)
    assertEquals(guardRecord(LoadMain.fakeEnv(cfg, dir)).status, RunStatus.Failed)

    Files.delete(bad) // the input is fixed
    val out = ListBuffer.empty[String]
    val again = new LoadService(LoadMain.fakeEnv(cfg, dir), out += _)
      .load(options(fx, "dynamodb", reload = true))
    assert(again.ok, again.toString + out)
    val g = guardRecord(LoadMain.fakeEnv(cfg, dir))
    assertEquals(g.status, RunStatus.Succeeded)
    assertEquals(g.error, None, "the old error is cleared")
    assert(!out.exists(_.contains("WARNING")), out.toString)
  }

  test("G15: a clean first load, then a reload with a reject: the guard is FAILED") {
    val fx = fixture()
    val dir = tmp()
    val first = new LoadService(LoadMain.fakeEnv(cfg, dir), _ => ()).load(options(fx, "dynamodb"))
    assert(first.ok, first.toString)
    assertEquals(guardRecord(LoadMain.fakeEnv(cfg, dir)).status, RunStatus.Succeeded)

    addBadAssignments(fx)
    val again = new LoadService(LoadMain.fakeEnv(cfg, dir), _ => ())
      .load(options(fx, "dynamodb", reload = true))
    assert(!again.ok)
    val g = guardRecord(LoadMain.fakeEnv(cfg, dir))
    assertEquals(g.status, RunStatus.Failed)
    assert(g.error.exists(_.contains("rejected")), g.toString)
    // the ER run of the guard is untouched
    assertEquals(g.attributes("er_run_id"), FixtureExport.DefaultEr)
  }

  // ------------------------------------------------------------------ G11: plan needs no environment

  test("G11: plan on a local manifest needs no SCHOLARCHAIN_* variable") {
    val fx = fixture()
    val lines = ListBuffer.empty[String]
    val code = LoadMain.run(
      List("plan", "--manifest", fx.manifestPath.toString),
      Map.empty,
      lines += _
    )
    assertEquals(code, 0, lines.mkString("\n"))
    assert(lines.exists(_.startsWith("manifest ok")), lines.toString)
  }

  test("G11: a variable that is set still wins over the placeholder, and a bad one is refused") {
    val fx = fixture()
    val lines = ListBuffer.empty[String]
    val code = LoadMain.run(
      List("plan", "--manifest", fx.manifestPath.toString),
      Map("SCHOLARCHAIN_EMBEDDING_DIMENSION" -> "not-a-number"),
      lines += _
    )
    assertEquals(code, 2, lines.mkString("\n"))
    assert(lines.exists(_.contains("configuration:")), lines.toString)
  }

  test("G11: plan on an s3:// manifest still needs the real environment, and opens no client") {
    val lines = ListBuffer.empty[String]
    val code = LoadMain.run(
      List("plan", "--manifest", "s3://some-bucket/run/load-manifest.json"),
      Map.empty,
      lines += _
    )
    assertEquals(code, 2, lines.mkString("\n"))
    assert(lines.exists(_.contains("configuration:")), lines.toString)
  }

  test("G15: restate and annotate move only the records they are allowed to") {
    val led = ledger()
    led.start("r", "s", Map("a" -> "1"))
    // restate needs a terminal record in the expected status
    assert(
      led.restate("r", "s", RunStatus.Succeeded, RunStatus.Failed, Map.empty, Some("e")) match {
        case FinishResult.IllegalTransition(Some(c)) => c.status == RunStatus.Running
        case _                                       => false
      }
    )
    led.finish("r", "s", RunStatus.Failed, Map("n" -> 1L), Some("first"))
    // annotate needs a RUNNING record
    assert(
      led.annotate("r", "s", Map("loadId" -> "L")).isInstanceOf[FinishResult.IllegalTransition]
    )
    assertEquals(led.get("r", "s").get.attributes, Map("a" -> "1"))
    // the wrong expected status changes nothing
    assert(
      led
        .restate("r", "s", RunStatus.Succeeded, RunStatus.Failed, Map.empty, None)
        .isInstanceOf[FinishResult.IllegalTransition]
    )
    assertEquals(led.get("r", "s").get.error, Some("first"))
    // the right one moves it and clears the error
    led.restate("r", "s", RunStatus.Failed, RunStatus.Succeeded, Map("n" -> 2L), None)
    val rec = led.get("r", "s").get
    assertEquals((rec.status, rec.error, rec.counts("n")), (RunStatus.Succeeded, None, 2L))
    intercept[MalformedItem](
      led.restate("r", "s", RunStatus.Running, RunStatus.Failed, Map.empty, None)
    )
  }
}
