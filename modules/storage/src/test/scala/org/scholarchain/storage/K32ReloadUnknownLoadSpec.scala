package org.scholarchain.storage

import org.scholarchain.core.{ConfigLoader, ScholarChainConfig}
import org.scholarchain.storage.fake.{InMemoryGraph, InMemoryItemTable}

import java.nio.file.{Files, Path}
import java.time.Instant

/** Decision K32: `--confirm-no-neptune-job` lifts the `--reload` block of a not-Succeeded attempt
  * WITH a load ID only when Neptune answers that the load ID is unknown ([[GraphLoadNotFound]],
  * from `BulkLoadIdNotFoundException`). Every other status failure, and a Queued or InProgress
  * answer, still refuses, with the flag too. Without the flag nothing changes.
  */
class K32ReloadUnknownLoadSpec extends munit.FunSuite {

  private val cfg: ScholarChainConfig = ConfigLoader.load(LoadMain.FakeEnv).toOption.get
  private def tmp(): Path = Files.createTempDirectory("k32-loader-")

  private def ledger() = new TableRunLedger(
    new InMemoryItemTable(TableSchemas.RunLedger, 25),
    () => Instant.parse("2026-11-24T12:00:00Z")
  )

  /** A loader whose status call does what `onStatus` says. */
  private final class Scripted(onStatus: String => GraphLoadStatus) extends GraphLoader {
    var starts = 0
    def startLoad(request: GraphLoadRequest): String = { starts += 1; "never" }
    def status(loadId: String): GraphLoadStatus = onStatus(loadId)
  }

  private def failedWithLoadId(loadId: String): LedgerRecord = {
    val led = ledger()
    led.start("run-1", "load#neptune#vertices#attempt3", Map(LedgerStart.OwnerAttr -> "gone"))
    led.finish(
      "run-1",
      "load#neptune#vertices#attempt3",
      RunStatus.Failed,
      Map.empty,
      Some("GetLoaderJobStatus failed"),
      Map("loadId" -> loadId)
    )
    led.get("run-1", "load#neptune#vertices#attempt3").get
  }

  private def runner(loader: GraphLoader) =
    new NeptuneLoadRunner(loader, new InMemoryGraph(4), ledger(), Sleeper.Real, 1, 1)

  private def notFound: String => GraphLoadStatus = id => throw new GraphLoadNotFound(id, null)

  test("K32 case 1: load-not-found refuses without the flag and lifts the block with it") {
    val r = runner(new Scripted(notFound))
    val rec = failedWithLoadId("L-OLD")
    assert(r.reloadBlock(rec).exists(_.contains("L-OLD")), "refused without the flag")
    assert(
      r.reloadBlock(rec).exists(_.contains("--confirm-no-neptune-job")),
      "the not-found refusal names the flag"
    )
    assert(r.reloadBlock(rec, confirmNoNeptuneJob = false).isDefined)
    assertEquals(r.reloadBlock(rec, confirmNoNeptuneJob = true), None)
  }

  test("K32 case 2: a timeout still refuses with the flag") {
    val timeout = software.amazon.awssdk.core.exception.ApiCallTimeoutException
      .create(1000L)
    val io = software.amazon.awssdk.core.exception.SdkClientException
      .builder()
      .message("Unable to execute HTTP request")
      .cause(new java.net.SocketTimeoutException("Read timed out"))
      .build()
    for (e <- List[Throwable](timeout, io, new java.io.IOException("endpoint down"))) {
      val r = runner(new Scripted(_ => throw e))
      val block = r.reloadBlock(failedWithLoadId("L-OLD"), confirmNoNeptuneJob = true)
      assert(block.exists(_.contains("GetLoaderJobStatus failed")), e.toString + " " + block)
      val noFlag = r.reloadBlock(failedWithLoadId("L-OLD"))
      assert(noFlag.isDefined, e.toString)
      assert(!noFlag.get.contains("--confirm-no-neptune-job"), "no flag hint: " + noFlag)
    }
  }

  test("K32 case 3: access denied and other service errors still refuse with the flag") {
    val denied = software.amazon.awssdk.services.neptunedata.model.AccessDeniedException
      .builder()
      .message("not allowed")
      .statusCode(403)
      .build()
    val throttled = software.amazon.awssdk.services.neptunedata.model.ThrottlingException
      .builder()
      .message("slow down")
      .statusCode(429)
      .build()
    for (e <- List[Throwable](denied, throttled, new IllegalStateException("anything"))) {
      val r = runner(new Scripted(_ => throw e))
      val block = r.reloadBlock(failedWithLoadId("L-OLD"), confirmNoNeptuneJob = true)
      assert(block.exists(_.contains("GetLoaderJobStatus failed")), e.toString + " " + block)
    }
  }

  test(
    "K32 case 3b: runner-level, a non-GraphLoadNotFound exception that mentions the name refuses"
  ) {
    // only the GraphLoadNotFound type lifts the block; a message that says "not found" does not
    val other = new RuntimeException("BulkLoadIdNotFoundException: load not found")
    val r = runner(new Scripted(_ => throw other))
    val block = r.reloadBlock(failedWithLoadId("L-OLD"), confirmNoNeptuneJob = true)
    assert(block.isDefined)
    assert(!r.reloadBlock(failedWithLoadId("L-OLD")).get.contains("--confirm-no-neptune-job"))
  }

  test("K32 case 4: Queued and InProgress still refuse with the flag") {
    for (state <- List(GraphLoadState.Queued, GraphLoadState.InProgress)) {
      val r = runner(new Scripted(id => GraphLoadStatus(id, state, 1, 0, 0, Nil)))
      val block = r.reloadBlock(failedWithLoadId("L-OLD"), confirmNoNeptuneJob = true)
      assert(block.exists(_.contains("still running")), state.toString + " " + block)
    }
  }

  test("K32: a finished job does not block, with or without the flag") {
    val r = runner(
      new Scripted(id => GraphLoadStatus(id, GraphLoadState.Failed("bad"), 1, 0, 0, Nil))
    )
    assertEquals(r.reloadBlock(failedWithLoadId("L-OLD")), None)
    assertEquals(r.reloadBlock(failedWithLoadId("L-OLD"), confirmNoNeptuneJob = true), None)
  }

  // ------------------------------------------------------------------ LoadService level

  /** Counts starts per kind; an unknown load ID (one the delegate never issued) is load-not-found.
    */
  private final class FreshCluster(delegate: GraphLoader, unknown: Set[String])
      extends GraphLoader {
    var vertexStarts = 0
    var edgeStarts = 0
    def startLoad(request: GraphLoadRequest): String = {
      request.kind match {
        case GraphLoadKind.Vertices => vertexStarts += 1
        case GraphLoadKind.Edges    => edgeStarts += 1
      }
      delegate.startLoad(request)
    }
    def status(loadId: String): GraphLoadStatus =
      if (unknown.contains(loadId)) throw new GraphLoadNotFound(loadId, null)
      else delegate.status(loadId)
  }

  private def options(fx: FixtureExport, confirm: Boolean) =
    LoadOptions(fx.manifestPath.toString, Set("neptune"), true, None, 200, None)
      .copy(confirmNoNeptuneJob = confirm)

  /** A first load, then attempts 2 (FAILED, no load ID) and 3 (FAILED, load ID `L-GONE`). */
  private def afterAttempt3() = {
    val fx = FixtureExport.write(tmp(), FixtureExport.DefaultRun, FixtureExport.DefaultEr)
    val dir = tmp()
    val env0 = LoadMain.fakeEnv(cfg, dir)
    val first =
      new LoadService(env0, _ => ()).load(options(fx, confirm = false).copy(reload = false))
    assert(first.ok, first.toString)
    val led = env0.ports.runLedger
    led.start(fx.runId, "load#neptune#vertices#attempt2", Map(LedgerStart.OwnerAttr -> "gone"))
    led.finish(fx.runId, "load#neptune#vertices#attempt2", RunStatus.Failed, Map.empty, Some("x"))
    led.start(fx.runId, "load#neptune#vertices#attempt3", Map(LedgerStart.OwnerAttr -> "gone"))
    led.finish(
      fx.runId,
      "load#neptune#vertices#attempt3",
      RunStatus.Failed,
      Map.empty,
      Some("GetLoaderJobStatus failed"),
      Map("loadId" -> "L-GONE")
    )
    (fx, dir, env0)
  }

  test("K32 case 5: --reload --confirm-no-neptune-job over an unknown load ID runs attempt4") {
    val (fx, dir, env0) = afterAttempt3()
    val cluster = new FreshCluster(env0.graphLoader, Set("L-GONE"))
    val env = LoadMain.fakeEnv(cfg, dir).copy(graphLoader = cluster)
    val res = new LoadService(env, _ => ()).load(options(fx, confirm = true))
    assert(res.ok, res.toString)
    val v = res.stages.find(_.stage.startsWith("load#neptune#vertices")).get
    assertEquals(v.stage, "load#neptune#vertices#attempt4")
    assertEquals(v.status, StageStatus.Loaded, v.toString)
    assertEquals(cluster.vertexStarts, 1)
    assertEquals(cluster.edgeStarts, 1, "edges ran after the vertices")
    assert(res.stages.exists(_.stage.startsWith("load#neptune#edges")), res.toString)
    assert(res.stages.exists(_.stage.contains("verify")), res.toString)
  }

  test("K32 case 6: the fake graph itself answers load-not-found; flag proceeds, no flag refuses") {
    val (fx, dir, _) = afterAttempt3()
    val noFlag = new LoadService(LoadMain.fakeEnv(cfg, dir), _ => ()).load(options(fx, false))
    assertEquals(
      noFlag.stages.find(_.stage.startsWith("load#neptune#vertices")).get.status,
      StageStatus.Refused
    )
    val flagged = new LoadService(LoadMain.fakeEnv(cfg, dir), _ => ()).load(options(fx, true))
    assert(flagged.ok, flagged.toString)
    val v = flagged.stages.find(_.stage.startsWith("load#neptune#vertices")).get
    assertEquals(v.stage, "load#neptune#vertices#attempt4")
    assertEquals(v.status, StageStatus.Loaded, v.toString)
  }

  test("K32 case 5b:the same reload without the flag is refused and starts no job") {
    val (fx, dir, env0) = afterAttempt3()
    val cluster = new FreshCluster(env0.graphLoader, Set("L-GONE"))
    val env = LoadMain.fakeEnv(cfg, dir).copy(graphLoader = cluster)
    val res = new LoadService(env, _ => ()).load(options(fx, confirm = false))
    assertEquals(
      res.stages.find(_.stage.startsWith("load#neptune#vertices")).get.status,
      StageStatus.Refused
    )
    assertEquals(cluster.vertexStarts, 0)
    assertEquals(cluster.edgeStarts, 0)
  }
}
