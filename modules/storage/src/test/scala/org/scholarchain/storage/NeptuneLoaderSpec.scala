package org.scholarchain.storage

import org.scholarchain.storage.aws.{DocumentJson, NeptuneBulkLoader, NeptuneLoadSettings}
import org.scholarchain.storage.fake.{
  FileGraph,
  InMemoryItemTable,
  InMemoryObjectStore,
  UriFileSource
}
import software.amazon.awssdk.core.document.Document
import software.amazon.awssdk.core.exception.SdkClientException
import software.amazon.awssdk.services.neptunedata.NeptunedataClient
import software.amazon.awssdk.services.neptunedata.model.{
  BulkLoadIdNotFoundException,
  GetLoaderJobStatusRequest,
  GetLoaderJobStatusResponse,
  StartLoaderJobRequest,
  StartLoaderJobResponse
}

import java.io.IOException
import java.nio.file.Files
import java.time.Instant
import scala.collection.mutable.ListBuffer
import scala.jdk.CollectionConverters._
import scala.util.chaining._

class NeptuneLoaderSpec extends munit.FunSuite {

  private val cfg = TestConfig.cfg
  private val Role = cfg.storage.neptuneLoadRoleArn
  private val settings =
    NeptuneLoadSettings(cfg.storage.region, Role, cfg.storage.neptune.loaderParallelism)

  private final class StubNeptune(
      onStart: StartLoaderJobRequest => StartLoaderJobResponse = _ => started("L-1"),
      onStatus: GetLoaderJobStatusRequest => GetLoaderJobStatusResponse = _ =>
        statusDoc("LOAD_COMPLETED")
  ) extends NeptunedataClient {
    val starts: ListBuffer[StartLoaderJobRequest] = ListBuffer.empty
    val statuses: ListBuffer[GetLoaderJobStatusRequest] = ListBuffer.empty
    override def serviceName(): String = "neptune-db"
    override def close(): Unit = ()
    override def startLoaderJob(r: StartLoaderJobRequest): StartLoaderJobResponse = {
      starts += r; onStart(r)
    }
    override def getLoaderJobStatus(r: GetLoaderJobStatusRequest): GetLoaderJobStatusResponse = {
      statuses += r; onStatus(r)
    }
  }

  private def started(id: String): StartLoaderJobResponse =
    StartLoaderJobResponse.builder().status("200 OK").payload(Map("loadId" -> id).asJava).build()

  private def statusDoc(
      status: String,
      total: Int = 10,
      errors: Int = 0
  ): GetLoaderJobStatusResponse = {
    val overall = Document
      .mapBuilder()
      .putString("status", status)
      .putNumber("totalRecords", total)
      .putNumber("parsingErrors", errors)
      .putNumber("insertErrors", 0)
      .build()
    GetLoaderJobStatusResponse
      .builder()
      .status("200 OK")
      .payload(Document.mapBuilder().putDocument("overallStatus", overall).build())
      .build()
  }

  private def policy(s: Sleeper = new RecordingSleeper) = TestRetry.policy(s)

  // ------------------------------------------------------------------ StartLoaderJob request

  test(
    "StartLoaderJob: csv, single-cardinality updates, fail on error, queued, parallelism, role"
  ) {
    val client = new StubNeptune()
    val loader = new NeptuneBulkLoader(client, settings, policy())
    val src = "s3://test-graph-bucket/graph/run=sc-run-v1-abc/export/neptune/vertices/"
    assertEquals(loader.startLoad(GraphLoadRequest(GraphLoadKind.Vertices, src)), "L-1")
    val r = client.starts.head
    assertEquals(r.source(), src)
    assertEquals(r.formatAsString(), "csv")
    assertEquals(r.iamRoleArn(), Role)
    assertEquals(r.modeAsString(), "AUTO")
    assertEquals(r.failOnError().booleanValue, true)
    assertEquals(r.updateSingleCardinalityProperties().booleanValue, true)
    assertEquals(r.queueRequest().booleanValue, true)
    assertEquals(r.parallelismAsString(), "MEDIUM") // the configured default
    assertEquals(r.s3BucketRegionAsString(), cfg.storage.region)
    assert(r.dependencies().isEmpty && r.parserConfiguration().isEmpty)
    // the configured parallelism is passed through
    val high = new NeptuneBulkLoader(client, settings.copy(parallelism = "HIGH"), policy())
    assertEquals(
      high.startRequest(GraphLoadRequest(GraphLoadKind.Edges, src)).parallelismAsString(),
      "HIGH"
    )
  }

  test("the loader refuses a source that is not s3, and a response without a load ID") {
    val loader = new NeptuneBulkLoader(new StubNeptune(), settings, policy())
    intercept[MalformedItem](loader.startLoad(GraphLoadRequest(GraphLoadKind.Vertices, "/tmp/x/")))
    intercept[MalformedItem](
      loader.startLoad(GraphLoadRequest(GraphLoadKind.Vertices, "file:///tmp/x/"))
    )
    val none = new NeptuneBulkLoader(
      new StubNeptune(_ => StartLoaderJobResponse.builder().status("200 OK").build()),
      settings,
      policy()
    )
    intercept[MalformedItem](none.startLoad(GraphLoadRequest(GraphLoadKind.Vertices, "s3://b/k/")))
  }

  test("StartLoaderJob is not idempotent: throttling is retried, a timeout or IO error is not") {
    var calls = 0
    val throttled = new StubNeptune(_ => {
      calls += 1
      if (calls < 3) throw AwsTestErrors.service(429, "ThrottlingException") else started("L-9")
    })
    val sleeper = new RecordingSleeper
    val l1 = new NeptuneBulkLoader(throttled, settings, policy(sleeper))
    assertEquals(l1.startLoad(GraphLoadRequest(GraphLoadKind.Edges, "s3://b/k/")), "L-9")
    assertEquals((calls, sleeper.waits.toList), (3, List(100L, 200L)))
    var tries = 0
    val timeout = new StubNeptune(_ => {
      tries += 1
      throw SdkClientException.create("io", new IOException("reset"))
    })
    val l2 = new NeptuneBulkLoader(timeout, settings, policy())
    intercept[SdkClientException](l2.startLoad(GraphLoadRequest(GraphLoadKind.Edges, "s3://b/k/")))
    assertEquals(tries, 1) // the job may have started: the caller decides
    var denied = 0
    val l3 = new NeptuneBulkLoader(
      new StubNeptune(_ => {
        denied += 1; throw AwsTestErrors.service(403, "AccessDeniedException")
      }),
      settings,
      policy()
    )
    intercept[software.amazon.awssdk.awscore.exception.AwsServiceException](
      l3.startLoad(GraphLoadRequest(GraphLoadKind.Edges, "s3://b/k/"))
    )
    assertEquals(denied, 1)
  }

  test("GetLoaderJobStatus asks for details and errors, and is retried when transient") {
    var calls = 0
    val client = new StubNeptune(onStatus = _ => {
      calls += 1
      if (calls == 1) throw AwsTestErrors.service(503, "ServiceUnavailable")
      else statusDoc("LOAD_COMPLETED", 42)
    })
    val st = new NeptuneBulkLoader(client, settings, policy()).status("L-1")
    assertEquals(st, GraphLoadStatus("L-1", GraphLoadState.Succeeded, 42, 0, 0, Nil))
    val q = client.statuses.head
    assertEquals(q.loadId(), "L-1")
    assert(q.details().booleanValue && q.errors().booleanValue)
    assertEquals(calls, 2)
  }

  test("K32: BulkLoadIdNotFoundException becomes GraphLoadNotFound, by type, and is not retried") {
    var calls = 0
    val client = new StubNeptune(onStatus = _ => {
      calls += 1
      throw BulkLoadIdNotFoundException.builder().message("unknown").statusCode(404).build()
    })
    val e = intercept[GraphLoadNotFound](
      new NeptuneBulkLoader(client, settings, policy()).status("L-GONE")
    )
    assertEquals(e.loadId, "L-GONE")
    assertEquals(calls, 1)
    // a different service error whose message says "not found" stays a plain service error
    val other =
      new StubNeptune(onStatus = _ => throw AwsTestErrors.service(404, "ResourceNotFoundException"))
    intercept[software.amazon.awssdk.awscore.exception.AwsServiceException](
      new NeptuneBulkLoader(other, settings, policy()).status("L-X")
    )
  }

  // ------------------------------------------------------------------ status decoding

  private def decode(
      status: String,
      extra: ujson.Obj = ujson.Obj(),
      errors: Int = 0
  ): GraphLoadStatus =
    LoaderStatusDecoder.decode(
      "L",
      ujson
        .Obj(
          "overallStatus" -> ujson.Obj(
            "status" -> status,
            "totalRecords" -> 7,
            "parsingErrors" -> errors,
            "datatypeMismatchErrors" -> 0,
            "insertErrors" -> 0
          )
        )
        .tap(o => extra.value.foreach { case (k, v) => o(k) = v })
    )

  test(
    "loader statuses: completed, waiting and running map to states; anything else fails closed"
  ) {
    assertEquals(decode("LOAD_COMPLETED").state, GraphLoadState.Succeeded)
    assertEquals(decode("LOAD_NOT_STARTED").state, GraphLoadState.Queued)
    assertEquals(decode("LOAD_IN_QUEUE").state, GraphLoadState.Queued)
    assertEquals(decode("LOAD_IN_PROGRESS").state, GraphLoadState.InProgress)
    assertEquals(decode("LOAD_FAILED").state, GraphLoadState.Failed("LOAD_FAILED"))
    assertEquals(
      decode("LOAD_CANCELLED_DUE_TO_ERRORS").state,
      GraphLoadState.Failed("LOAD_CANCELLED_DUE_TO_ERRORS")
    )
    assertEquals(decode("SOMETHING_NEW").state, GraphLoadState.Failed("SOMETHING_NEW"))
    assertEquals(
      decode("LOAD_COMPLETED", errors = 3).state,
      GraphLoadState.Failed("completed with 3 errors")
    )
    assertEquals(
      LoaderStatusDecoder.decode("L", ujson.Obj()).state,
      GraphLoadState.Failed("UNKNOWN")
    )
    val withErrors = decode(
      "LOAD_FAILED",
      ujson.Obj(
        "errors" -> ujson.Obj(
          "errorLogs" -> ujson.Arr(
            ujson.Obj("errorCode" -> "PARSING_ERROR", "errorMessage" -> "bad row 7")
          )
        ),
        "failedFeeds" -> ujson.Arr(
          ujson.Obj("fullUri" -> "s3://b/k/a.csv", "status" -> "LOAD_FAILED")
        )
      )
    )
    assertEquals(
      withErrors.errors,
      List("PARSING_ERROR: bad row 7", "feed s3://b/k/a.csv: LOAD_FAILED")
    )
    assertEquals(withErrors.totalRecords, 7L)
  }

  // ------------------------------------------------------------------ the runner

  private final class Scripted(
      start: => String,
      script: List[Either[Throwable, GraphLoadState]],
      total: Long = 5
  ) extends GraphLoader {
    private var i = 0
    var polls = 0
    def startLoad(request: GraphLoadRequest): String = start
    def status(loadId: String): GraphLoadStatus = {
      polls += 1
      val step = script(math.min(i, script.size - 1))
      i += 1
      step match {
        case Left(e)  => throw e
        case Right(s) =>
          GraphLoadStatus(
            loadId,
            s,
            total,
            0,
            if (s.isInstanceOf[GraphLoadState.Failed]) 1 else 0,
            if (s.isInstanceOf[GraphLoadState.Failed]) List("row 3 is bad") else Nil
          )
      }
    }
  }

  private def ledger() = new TableRunLedger(
    new InMemoryItemTable(TableSchemas.RunLedger, 25),
    () => Instant.parse("2026-11-20T12:00:00Z")
  )

  private def runner(
      loader: GraphLoader,
      led: RunLedger,
      sleeper: Sleeper,
      reader: GraphReader = emptyReader
  ) =
    new NeptuneLoadRunner(loader, reader, led, sleeper, pollSeconds = 10, timeoutSeconds = 30)

  private lazy val emptyReader: GraphReader = new org.scholarchain.storage.fake.InMemoryGraph(4)

  test("a job that is queued, then running, then done: polled with sleeps, recorded SUCCEEDED") {
    val led = ledger()
    val sl = new RecordingSleeper
    val loader = new Scripted(
      "L-7",
      List(
        Right(GraphLoadState.Queued),
        Right(GraphLoadState.InProgress),
        Right(GraphLoadState.Succeeded)
      )
    )
    val o = runner(loader, led, sl).runJob(
      "run-1",
      "load#neptune#vertices",
      GraphLoadKind.Vertices,
      "s3://b/k/"
    )
    assertEquals(o, NeptuneJobOutcome("load#neptune#vertices", Some("L-7"), ok = true, 5, None))
    assertEquals(sl.waits.toList, List(10000L, 10000L))
    val rec = led.get("run-1", "load#neptune#vertices").get
    assertEquals(rec.status, RunStatus.Succeeded)
    assertEquals(
      rec.attributes,
      Map("kind" -> "vertices", "source" -> "s3://b/k/", "loadId" -> "L-7")
    )
    assertEquals(rec.counts("totalRecords"), 5L)
    assertEquals(rec.counts("waitedSeconds"), 20L)
  }

  test(
    "the wait is bounded: a job still running at the limit is FAILED with its load ID, not cancelled"
  ) {
    val led = ledger()
    val sl = new RecordingSleeper
    val loader = new Scripted("L-8", List(Right(GraphLoadState.InProgress)))
    val o = runner(loader, led, sl).runJob("run-1", "s", GraphLoadKind.Edges, "s3://b/k/")
    assert(!o.ok)
    assert(
      o.message.get.contains("timed out") && o.message.get.contains("L-8") && o.message.get
        .contains("nothing was cancelled"),
      o.message.toString
    )
    assertEquals(sl.waits.size, 3) // 10 s steps up to the 30 s limit
    assertEquals(loader.polls, 4)
    assertEquals(led.get("run-1", "s").get.status, RunStatus.Failed)
    assert(led.get("run-1", "s").get.error.get.contains("L-8"))
  }

  test("a failed job records its errors; a failure to start or to poll is a FAILED stage too") {
    val led = ledger()
    val failed = new Scripted("L-1", List(Right(GraphLoadState.Failed("LOAD_FAILED"))))
    val o =
      runner(failed, led, new RecordingSleeper).runJob("r", "a", GraphLoadKind.Edges, "s3://b/k/")
    assert(!o.ok)
    assertEquals(o.message, Some("LOAD_FAILED; row 3 is bad"))
    val rec = led.get("r", "a").get
    assertEquals((rec.status, rec.counts("insertErrors")), (RunStatus.Failed, 1L))
    val noStart = new Scripted(throw new IllegalStateException("endpoint down"), Nil)
    val o2 =
      runner(noStart, led, new RecordingSleeper).runJob("r", "b", GraphLoadKind.Edges, "s3://b/k/")
    assert(!o2.ok && o2.loadId.isEmpty)
    assertEquals(led.get("r", "b").get.status, RunStatus.Failed)
    assert(led.get("r", "b").get.error.get.contains("endpoint down"))
    val noPoll = new Scripted("L-2", List(Left(new IllegalStateException("poll down"))))
    val o3 =
      runner(noPoll, led, new RecordingSleeper).runJob("r", "c", GraphLoadKind.Edges, "s3://b/k/")
    assert(!o3.ok && o3.loadId.contains("L-2"))
    assertEquals(led.get("r", "c").get.status, RunStatus.Failed)
  }

  test("a ledger stage that exists is never overwritten by a second job") {
    val led = ledger()
    val run = () =>
      runner(new Scripted("L-1", List(Right(GraphLoadState.Succeeded))), led, new RecordingSleeper)
    assert(run().runJob("r", "s", GraphLoadKind.Vertices, "s3://b/k/").ok)
    val again = run().runJob("r", "s", GraphLoadKind.Vertices, "s3://b/k/")
    assert(!again.ok && again.message.get.contains("already exists"))
    assertEquals(led.get("r", "s").get.status, RunStatus.Succeeded)
  }

  // ------------------------------------------------------------------ the run guard

  private def tmpGraph(): (FixtureExport, FileGraph) = {
    val fx = FixtureExport.write(Files.createTempDirectory("nl-"))
    val g = FileGraph.open(
      Files.createTempDirectory("nl-state-"),
      4,
      new UriFileSource(new InMemoryObjectStore)
    )
    g.loader.startLoad(
      GraphLoadRequest(GraphLoadKind.Vertices, fx.path("export/neptune/vertices/").toUri.toString)
    )
    g.loader.startLoad(
      GraphLoadRequest(GraphLoadKind.Edges, fx.path("export/neptune/edges/").toUri.toString)
    )
    (fx, g)
  }

  test("run guard: an empty graph and the same run pass, a different run is refused") {
    val sl = new RecordingSleeper
    val loader = new Scripted("L", List(Right(GraphLoadState.Succeeded)))
    assertEquals(runner(loader, ledger(), sl).guard("any"), None)
    val (fx, g) = tmpGraph()
    val rn = runner(loader, ledger(), sl, g.reader)
    assertEquals(rn.guard(fx.runId), None)
    val refusal = rn.guard("sc-run:v1:another")
    assert(
      refusal.exists(m =>
        m.contains(fx.runId) && m.contains("sc-run:v1:another") && m.contains("human action")
      ),
      refusal.toString
    )
  }

  // ------------------------------------------------------------------ verification

  private def sampleOf(fx: FixtureExport): List[EvidenceRecord] =
    (0 to 1).toList.flatMap { s =>
      val rel = f"export/evidence/coauthor/shard=$s%04d.jsonl"
      fx.text(rel).split("\n").filter(_.nonEmpty).toList.map(EvidenceRecord.parse(_, rel))
    }

  private val expected = Map(
    "Researcher" -> 5L,
    "Work" -> 4L,
    "AUTHORED" -> 10L,
    "COAUTHORED_WITH" -> 5L,
    "DatasetSnapshot" -> 1L
  )

  test(
    "verification passes on the export: counts equal the manifest and every sampled edge traces to works"
  ) {
    val (fx, g) = tmpGraph()
    val rep = GraphVerifier.verify(g.reader, expected, sampleOf(fx), inlineK = 2)
    assertEquals(rep.failures, Nil)
    assert(rep.ok, rep.summary)
    assertEquals((rep.edgesSampled, rep.edgesChecked), (5, 5))
  }

  test("verification fails when a researcher has no AUTHORED edge to a supporting work") {
    val fx = FixtureExport.write(Files.createTempDirectory("nl-"))
    val authored = fx
      .text("export/neptune/edges/AUTHORED-00000.csv")
      .split("\n")
      .filterNot(_.contains(",R2,W2,"))
      .mkString("", "\n", "\n")
    fx.overwrite("export/neptune/edges/AUTHORED-00000.csv", authored)
    val g = FileGraph.open(
      Files.createTempDirectory("nl-state-"),
      4,
      new UriFileSource(new InMemoryObjectStore)
    )
    g.loader.startLoad(
      GraphLoadRequest(GraphLoadKind.Vertices, fx.path("export/neptune/vertices/").toUri.toString)
    )
    g.loader.startLoad(
      GraphLoadRequest(GraphLoadKind.Edges, fx.path("export/neptune/edges/").toUri.toString)
    )
    val rep = GraphVerifier.verify(g.reader, expected - "AUTHORED", sampleOf(fx), 2)
    assert(!rep.ok)
    assert(
      rep.failures.exists(f => f.contains("researcher R2 has no AUTHORED edge to W2")),
      rep.failures.toString
    )
    // edges that do not depend on R2-W2 still pass
    assert(rep.failureCount < 5 * 3)
  }

  test("verification fails on a count mismatch, a missing edge, a wrong inline prefix or pointer") {
    val (fx, g) = tmpGraph()
    val sample = sampleOf(fx)
    val r1 = GraphVerifier.verify(g.reader, Map("Researcher" -> 6L), Nil, 2)
    assertEquals(r1.failures, List("label Researcher: graph has 5, manifest 6"))
    val ghost = sample.head.copy(edgeId = "sc-edge:v1:ghost")
    assert(
      GraphVerifier
        .verify(g.reader, Map.empty, List(ghost), 2)
        .failures
        .head
        .contains("is not in the graph")
    )
    val badCount = sample
      .find(_.edgeId == FixtureExport.edgeAllR1R2)
      .get
      .copy(supportingWorkIds = List("W1", "W2"))
    assert(
      GraphVerifier
        .verify(g.reader, Map.empty, List(badCount), 2)
        .failures
        .exists(_.contains("supportingWorkCount"))
    )
    assert(
      GraphVerifier
        .verify(g.reader, Map.empty, List(badCount), 1)
        .failures
        .exists(_.contains("sorted prefix"))
    )
    val badPtr = sample.head.copy(shardPath = "export/evidence/coauthor/shard=9999.jsonl")
    assert(
      GraphVerifier
        .verify(g.reader, Map.empty, List(badPtr), 2)
        .failures
        .exists(_.contains("evidencePointer"))
    )
    val swapped = sample.head.copy(src = sample.head.dst, dst = sample.head.src)
    assert(
      GraphVerifier
        .verify(g.reader, Map.empty, List(swapped), 2)
        .failures
        .exists(_.contains("endpoints"))
    )
    assertEquals(
      GraphVerifier.verify(g.reader, Map.empty, List(ghost, ghost, ghost), 2).failureCount,
      3
    )
  }

  test(
    "the sample is a seeded reservoir: same seed same sample, size bounded, all items when few"
  ) {
    val items = (1 to 1000).toList
    val a = GraphVerifier.reservoir(items.iterator, 20, 7L)
    assertEquals(a, GraphVerifier.reservoir(items.iterator, 20, 7L))
    assertEquals(a.size, 20)
    assertEquals(a.distinct.size, 20)
    assertNotEquals(a, GraphVerifier.reservoir(items.iterator, 20, 8L))
    assertEquals(GraphVerifier.reservoir(items.take(5).iterator, 20, 7L), items.take(5))
  }

  test("evidence lines and pointers: malformed ones are refused") {
    val ok =
      "{\"edgeId\":\"e\",\"window\":\"all\",\"src\":\"a\",\"dst\":\"b\",\"supportingWorkIds\":[\"W1\"]}"
    assertEquals(EvidenceRecord.parse(ok, "export/s.jsonl").pointer, "export/s.jsonl#e")
    List(
      "not json",
      "[]",
      "{\"edgeId\":\"e\"}",
      ok.replace("[\"W1\"]", "[1]"),
      ok.replace("[\"W1\"]", "\"W1\"")
    ).foreach(l => intercept[MalformedItem](EvidenceRecord.parse(l, "p")))
    assertEquals(
      EvidenceRecord.splitPointer("export/a.jsonl#sc-edge:v1:x"),
      ("export/a.jsonl", "sc-edge:v1:x")
    )
    List("nohash", "#e", "a#").foreach(p =>
      intercept[MalformedItem](EvidenceRecord.splitPointer(p))
    )
  }

  test("documents round trip through DocumentJson (the payload of a status response)") {
    val d = statusDoc("LOAD_IN_PROGRESS", 3).payload()
    assertEquals(DocumentJson.toJson(d)("overallStatus")("totalRecords").num, 3.0)
  }
}
