package org.scholarchain.storage

import org.scholarchain.core.{ConfigLoader, ScholarChainConfig}
import org.scholarchain.storage.aws.{AwsErrors, NeptuneBulkLoader, NeptuneLoadSettings}
import org.scholarchain.storage.fake.{InMemoryGraph, InMemoryItemTable}
import software.amazon.awssdk.awscore.exception.AwsErrorDetails
import software.amazon.awssdk.services.neptunedata.NeptunedataClient
import software.amazon.awssdk.services.neptunedata.model.{
  BadRequestException,
  GetLoaderJobStatusRequest,
  GetLoaderJobStatusResponse,
  InvalidParameterException,
  NeptunedataException
}

import java.nio.file.{Files, Path}
import java.time.Instant

/** Decision K33: a fresh Neptune cluster answers `GetLoaderJobStatus` for an unknown load ID with
  * HTTP 400 ("The load with id = X does not exist"), not the 404 `BulkLoadIdNotFoundException`.
  * Only that exact shape (400, error code InvalidParameterException or BadRequestException, message
  * naming THIS load ID) is load-not-found. Everything else still refuses, with the flag too.
  */
class K33ReloadUnknownLoad400Spec extends munit.FunSuite {

  private val cfg: ScholarChainConfig = ConfigLoader.load(LoadMain.FakeEnv).toOption.get
  private val settings =
    NeptuneLoadSettings(cfg.storage.region, cfg.storage.neptuneLoadRoleArn, "MEDIUM")
  private def tmp(): Path = Files.createTempDirectory("k33-loader-")

  private val Id = "8ce78e1c-05c0-4ba5-968e-9e299cba59be"
  private def msgFor(id: String) = "The load with id = " + id + " does not exist"

  private def details(code: String, msg: String): AwsErrorDetails =
    AwsErrorDetails.builder().errorCode(code).errorMessage(msg).serviceName("Neptunedata").build()

  /** A 400-style SDK exception of the given kind: "base", "invalid" or "badrequest". */
  private def ex(kind: String, status: Int, code: String, msg: String): Throwable = {
    val d = details(code, msg)
    kind match {
      case "invalid" =>
        InvalidParameterException
          .builder()
          .message(msg)
          .statusCode(status)
          .awsErrorDetails(d)
          .build()
      case "badrequest" =>
        BadRequestException.builder().message(msg).statusCode(status).awsErrorDetails(d).build()
      case _ =>
        NeptunedataException.builder().message(msg).statusCode(status).awsErrorDetails(d).build()
    }
  }

  private final class Stub(onStatus: GetLoaderJobStatusRequest => GetLoaderJobStatusResponse)
      extends NeptunedataClient {
    var calls = 0
    override def serviceName(): String = "neptune-db"
    override def close(): Unit = ()
    override def getLoaderJobStatus(r: GetLoaderJobStatusRequest): GetLoaderJobStatusResponse = {
      calls += 1; onStatus(r)
    }
  }

  private def loaderThrowing(t: Throwable): (Stub, NeptuneBulkLoader) = {
    val stub = new Stub(_ => throw t)
    (stub, new NeptuneBulkLoader(stub, settings, TestRetry.policy(new RecordingSleeper)))
  }

  private def ledger() = new TableRunLedger(
    new InMemoryItemTable(TableSchemas.RunLedger, 25),
    () => Instant.parse("2026-11-25T12:00:00Z")
  )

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

  // ------------------------------------------------------------------ adapter mapping

  for (kind <- List("invalid", "badrequest", "base")) {
    val code = if (kind == "badrequest") "BadRequestException" else "InvalidParameterException"
    test(
      "K33: 400 " + code + " naming this load ID maps to GraphLoadNotFound, once (" + kind + ")"
    ) {
      val (stub, loader) = loaderThrowing(ex(kind, 400, code, msgFor(Id)))
      val e = intercept[GraphLoadNotFound](loader.status(Id))
      assertEquals(e.loadId, Id)
      assert(e.getCause.isInstanceOf[NeptunedataException])
      assertEquals(stub.calls, 1, "a 400 is not retried")
    }
  }

  test("K33: the live message shape (error message inside the SDK text) maps") {
    val live = msgFor(Id) + " (Service: Neptunedata, Status Code: 400, Request ID: r-1)"
    val (_, loader) = loaderThrowing(ex("invalid", 400, "InvalidParameterException", live))
    intercept[GraphLoadNotFound](loader.status(Id))
  }

  test("K33: a 400 is not transient") {
    assert(!AwsErrors.isTransient(ex("invalid", 400, "InvalidParameterException", msgFor(Id))))
  }

  private def notMapped(label: String, t: Throwable, id: String = Id): Unit =
    test("K33: not mapped, stays a service error: " + label) {
      val (_, loader) = loaderThrowing(t)
      // a 5xx is retried, then RetriesExhausted; the rest stay the SDK error. Never load-not-found.
      val e = intercept[Throwable](loader.status(id))
      assert(!e.isInstanceOf[GraphLoadNotFound], e.toString)
    }

  notMapped(
    "another load ID in the message",
    ex("invalid", 400, "InvalidParameterException", msgFor("OTHER"))
  )
  notMapped(
    "a prefix-sharing load ID",
    ex("invalid", 400, "InvalidParameterException", msgFor(Id + "9"))
  )
  notMapped(
    "other 400 text",
    ex("invalid", 400, "InvalidParameterException", "Invalid loadId format")
  )
  notMapped("status 500", ex("base", 500, "InvalidParameterException", msgFor(Id)))
  notMapped(
    "status 404 with this text but a wrong class",
    ex("base", 404, "InvalidParameterException", msgFor(Id))
  )
  notMapped(
    "error code AccessDeniedException",
    ex("base", 400, "AccessDeniedException", msgFor(Id))
  )
  notMapped("null error code", ex("base", 400, null, msgFor(Id)))
  notMapped(
    "null error details",
    NeptunedataException.builder().message(msgFor(Id)).statusCode(400).build()
  )
  notMapped(
    "null message",
    NeptunedataException
      .builder()
      .statusCode(400)
      .awsErrorDetails(AwsErrorDetails.builder().errorCode("InvalidParameterException").build())
      .build()
  )

  // ------------------------------------------------------------------ runner level

  private val mapped400 = ex("invalid", 400, "InvalidParameterException", msgFor(Id))

  test("K33: the matching 400 refuses without the flag, naming the flag and the error") {
    val (_, loader) = loaderThrowing(mapped400)
    val block = runner(loader).reloadBlock(failedWithLoadId(Id)).get
    assert(block.contains("--confirm-no-neptune-job"), block)
    assert(block.contains("GetLoaderJobStatus failed"), block)
    assert(block.contains("InvalidParameterException"), block)
    assert(block.contains("HTTP 400"), block)
  }

  test("K33: the matching 400 lifts the block with the flag") {
    val (_, loader) = loaderThrowing(mapped400)
    assertEquals(runner(loader).reloadBlock(failedWithLoadId(Id), confirmNoNeptuneJob = true), None)
    val bad = ex("badrequest", 400, "BadRequestException", msgFor(Id))
    val (_, l2) = loaderThrowing(bad)
    assertEquals(runner(l2).reloadBlock(failedWithLoadId(Id), confirmNoNeptuneJob = true), None)
  }

  test("K33: another load ID, other text, 500, AccessDenied still refuse with the flag") {
    val cases = List(
      ex("invalid", 400, "InvalidParameterException", msgFor("OTHER")),
      ex("invalid", 400, "InvalidParameterException", "Invalid loadId format"),
      ex("base", 500, "InvalidParameterException", msgFor(Id)),
      ex("base", 400, "AccessDeniedException", msgFor(Id))
    )
    for (t <- cases) {
      val (_, loader) = loaderThrowing(t)
      val block = runner(loader).reloadBlock(failedWithLoadId(Id), confirmNoNeptuneJob = true)
      assert(block.exists(_.contains("GetLoaderJobStatus failed")), t.toString + " " + block)
    }
  }

  test("K33: the refusal text of a non-mapped AWS error has class, status code and error code") {
    val (_, loader) = loaderThrowing(ex("base", 400, "AccessDeniedException", "denied"))
    val block = runner(loader).reloadBlock(failedWithLoadId(Id), confirmNoNeptuneJob = true).get
    assert(block.contains("NeptunedataException"), block)
    assert(block.contains("HTTP 400"), block)
    assert(block.contains("AccessDeniedException"), block)
  }

  test("K33: the refusal text of a non-AWS error has the class name") {
    val r = runner(new GraphLoader {
      def startLoad(request: GraphLoadRequest): String = "never"
      def status(loadId: String): GraphLoadStatus = throw new java.io.IOException("boom")
    })
    val block = r.reloadBlock(failedWithLoadId(Id), confirmNoNeptuneJob = true).get
    assert(block.contains("java.io.IOException"), block)
    assert(block.contains("boom"), block)
  }

  // ------------------------------------------------------------------ LoadService level

  /** Status of `L-GONE` goes through the real `NeptuneBulkLoader` and a stub client that answers
    * the K33 400. Starts and other statuses go to the in-memory delegate.
    */
  private final class Fresh400(delegate: GraphLoader) extends GraphLoader {
    var vertexStarts = 0
    private val (_, real) = loaderThrowing(
      ex("invalid", 400, "InvalidParameterException", msgFor("L-GONE"))
    )
    def startLoad(request: GraphLoadRequest): String = {
      if (request.kind == GraphLoadKind.Vertices) vertexStarts += 1
      delegate.startLoad(request)
    }
    def status(loadId: String): GraphLoadStatus =
      if (loadId == "L-GONE") real.status(loadId) else delegate.status(loadId)
  }

  private def options(fx: FixtureExport, confirm: Boolean) =
    LoadOptions(fx.manifestPath.toString, Set("neptune"), true, None, 200, None)
      .copy(confirmNoNeptuneJob = confirm)

  private def afterAttempt3() = {
    val fx = FixtureExport.write(tmp(), FixtureExport.DefaultRun, FixtureExport.DefaultEr)
    val dir = tmp()
    val env0 = LoadMain.fakeEnv(cfg, dir)
    val first =
      new LoadService(env0, _ => ()).load(options(fx, confirm = false).copy(reload = false))
    assert(first.ok, first.toString)
    val led = env0.ports.runLedger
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

  test("K33: --reload --confirm-no-neptune-job over the 400 answer runs attempt4") {
    val (fx, dir, env0) = afterAttempt3()
    val cluster = new Fresh400(env0.graphLoader)
    val env = LoadMain.fakeEnv(cfg, dir).copy(graphLoader = cluster)
    val res = new LoadService(env, _ => ()).load(options(fx, confirm = true))
    assert(res.ok, res.toString)
    val v = res.stages.find(_.stage.startsWith("load#neptune#vertices")).get
    assertEquals(v.stage, "load#neptune#vertices#attempt4")
    assertEquals(v.status, StageStatus.Loaded, v.toString)
    assertEquals(cluster.vertexStarts, 1)
  }

  test("K33: the same reload without the flag is refused and starts no job") {
    val (fx, dir, env0) = afterAttempt3()
    val cluster = new Fresh400(env0.graphLoader)
    val env = LoadMain.fakeEnv(cfg, dir).copy(graphLoader = cluster)
    val res = new LoadService(env, _ => ()).load(options(fx, confirm = false))
    assertEquals(
      res.stages.find(_.stage.startsWith("load#neptune#vertices")).get.status,
      StageStatus.Refused
    )
    assertEquals(cluster.vertexStarts, 0)
  }
}
