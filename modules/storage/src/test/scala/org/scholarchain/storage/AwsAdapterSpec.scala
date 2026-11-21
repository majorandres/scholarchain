package org.scholarchain.storage

import org.scholarchain.core.Hashing
import org.scholarchain.storage.aws.{AwsErrors, DynamoItemTable, S3ObjectStore}
import software.amazon.awssdk.awscore.exception.{AwsErrorDetails, AwsServiceException}
import software.amazon.awssdk.core.exception.SdkClientException
import software.amazon.awssdk.core.sync.RequestBody
import software.amazon.awssdk.services.dynamodb.DynamoDbClient
import software.amazon.awssdk.services.dynamodb.model.{
  AttributeValue,
  BatchWriteItemRequest,
  BatchWriteItemResponse,
  ConditionalCheckFailedException,
  GetItemRequest,
  GetItemResponse,
  PutItemRequest,
  PutItemResponse,
  QueryRequest,
  QueryResponse,
  UpdateItemRequest,
  UpdateItemResponse,
  WriteRequest
}
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.{
  HeadObjectRequest,
  HeadObjectResponse,
  PutObjectRequest,
  PutObjectResponse,
  S3Exception
}

import java.io.IOException
import scala.collection.mutable.ListBuffer
import scala.jdk.CollectionConverters._

/** The AWS adapters against scripted SDK clients. No network: the clients are in-process stubs, and
  * the requests the adapters build are inspected. The contract suite proves the same behaviour
  * against the real services under the integration profile.
  */
class AwsAdapterSpec extends munit.FunSuite {

  private def serviceError(status: Int, code: String): AwsServiceException =
    AwsServiceException
      .builder()
      .statusCode(status)
      .awsErrorDetails(AwsErrorDetails.builder().errorCode(code).errorMessage(code).build())
      .build()

  private def s3Error(status: Int): S3Exception =
    S3Exception
      .builder()
      .statusCode(status)
      .message("status " + status)
      .build()
      .asInstanceOf[S3Exception]

  // ------------------------------------------------------------------ error classification

  test("transient classification: throttling, 5xx, timeouts and IO errors only") {
    assert(AwsErrors.isTransient(serviceError(503, "SlowDown")))
    assert(AwsErrors.isTransient(serviceError(500, "InternalServerError")))
    assert(AwsErrors.isTransient(serviceError(400, "ProvisionedThroughputExceededException")))
    assert(AwsErrors.isTransient(serviceError(400, "RequestTimeout")))
    assert(AwsErrors.isTransient(SdkClientException.create("io", new IOException("reset"))))
    assert(!AwsErrors.isTransient(serviceError(403, "AccessDenied")))
    assert(!AwsErrors.isTransient(serviceError(400, "ValidationException")))
    assert(!AwsErrors.isTransient(serviceError(412, "PreconditionFailed")))
    assert(!AwsErrors.isTransient(SdkClientException.create("bad config")))
    assert(!AwsErrors.isTransient(new IllegalStateException("x")))
  }

  // ------------------------------------------------------------------ S3

  private final class S3Stub(
      var onPut: (PutObjectRequest, Int) => Unit = (_, _) => (),
      var head: Option[HeadObjectResponse] = None
  ) extends S3Client {
    val puts = ListBuffer.empty[PutObjectRequest]
    override def serviceName(): String = "s3"
    override def close(): Unit = ()
    override def putObject(r: PutObjectRequest, b: RequestBody): PutObjectResponse = {
      puts += r
      onPut(r, puts.size)
      PutObjectResponse.builder().build()
    }
    override def headObject(r: HeadObjectRequest): HeadObjectResponse =
      head.getOrElse(throw s3Error(404))
  }

  test("S3 put request: If-None-Match *, sha256 and source-ref metadata, content length") {
    val sleeper = new RecordingSleeper
    val stub = new S3Stub()
    val store = new S3ObjectStore(stub, TestRetry.policy(sleeper))
    val bucket = TestConfig.cfg.storage.buckets.graph
    val key =
      ObjectKeys.runKey("graph", "sc-run:v1:abc", "export/evidence/coauthor/shard=0001.jsonl")
    val body = "line\n".getBytes("UTF-8")
    val r = store.putIfAbsent(bucket, key, body, "load-manifest.json#row7")
    assertEquals(r, ObjectPutResult.Written(bucket, key, 5L, Hashing.sha256Hex(body)))
    val req = stub.puts.head
    assertEquals(req.bucket(), "test-graph-bucket")
    assertEquals(req.key(), "graph/run=sc-run-v1-abc/export/evidence/coauthor/shard=0001.jsonl")
    assertEquals(req.ifNoneMatch(), "*")
    assertEquals(req.contentLength().longValue, 5L)
    assertEquals(
      req.metadata().asScala.toMap,
      Map("sha256" -> Hashing.sha256Hex(body), "source-ref" -> "load-manifest.json#row7")
    )
    assertEquals(sleeper.waits.toList, Nil)
  }

  test("S3 412 with the same sha256 is skipped, with a different sha256 it is a conflict") {
    val body = "content".getBytes("UTF-8")
    val sha = Hashing.sha256Hex(body)
    def headFor(s: String): HeadObjectResponse =
      HeadObjectResponse.builder().contentLength(7L).metadata(Map("sha256" -> s).asJava).build()
    val same = new S3Stub((_, _) => throw s3Error(412), Some(headFor(sha)))
    val r1 = new S3ObjectStore(same, TestRetry.policy(new RecordingSleeper))
      .putIfAbsent("b", "p/run=r/a", body, "ref")
    assertEquals(r1, ObjectPutResult.Skipped("b", "p/run=r/a", 7L, sha))
    val other = new S3Stub((_, _) => throw s3Error(412), Some(headFor("ff" * 32)))
    val r2 = new S3ObjectStore(other, TestRetry.policy(new RecordingSleeper))
      .putIfAbsent("b", "p/run=r/a", body, "ref")
    assertEquals(r2, ObjectPutResult.Conflict("b", "p/run=r/a", "ff" * 32, sha))
    assertEquals(same.puts.size, 1) // a 412 is not retried
  }

  test("S3: a 503 is retried with backoff, a 403 is not retried") {
    val sleeper = new RecordingSleeper
    val flaky = new S3Stub((_, n) => if (n < 3) throw serviceError(503, "SlowDown"))
    val r = new S3ObjectStore(flaky, TestRetry.policy(sleeper))
      .putIfAbsent("b", "p/run=r/a", Array[Byte](1), "ref")
    assert(r.isInstanceOf[ObjectPutResult.Written])
    assertEquals(flaky.puts.size, 3)
    assertEquals(sleeper.waits.toList, List(100L, 200L)) // exponential, jitter fixed at the ceiling

    val denied = new S3Stub((_, _) => throw serviceError(403, "AccessDenied"))
    intercept[AwsServiceException](
      new S3ObjectStore(denied, TestRetry.policy(new RecordingSleeper))
        .putIfAbsent("b", "p/run=r/a", Array[Byte](1), "ref")
    )
    assertEquals(denied.puts.size, 1)
  }

  test("S3: transient errors that never clear end in RetriesExhausted after maxAttempts") {
    val sleeper = new RecordingSleeper
    val down = new S3Stub((_, _) => throw serviceError(503, "SlowDown"))
    val e = intercept[RetriesExhausted](
      new S3ObjectStore(down, TestRetry.policy(sleeper, maxAttempts = 3))
        .putIfAbsent("b", "p/run=r/a", Array[Byte](1), "ref")
    )
    assertEquals(e.attempts, 3)
    assertEquals(down.puts.size, 3)
    assertEquals(sleeper.waits.size, 2)
  }

  test("S3: source-ref must be printable ASCII (it travels in an HTTP header)") {
    val store = new S3ObjectStore(new S3Stub(), TestRetry.policy(new RecordingSleeper))
    intercept[MalformedItem](store.putIfAbsent("b", "p/run=r/a", Array[Byte](1), "café"))
    intercept[MalformedItem](store.putIfAbsent("b", "p/run=r/a", Array[Byte](1), ""))
  }

  // ------------------------------------------------------------------ DynamoDB

  private final class DdbStub extends DynamoDbClient {
    val puts = ListBuffer.empty[PutItemRequest]
    val updates = ListBuffer.empty[UpdateItemRequest]
    val batches = ListBuffer.empty[BatchWriteItemRequest]
    val queries = ListBuffer.empty[QueryRequest]
    var onPut: PutItemRequest => Unit = _ => ()
    var onUpdate: UpdateItemRequest => Unit = _ => ()
    var onBatch: (BatchWriteItemRequest, Int) => BatchWriteItemResponse = (_, _) =>
      BatchWriteItemResponse.builder().build()
    var stored: Map[String, AttributeValue] = Map.empty
    override def serviceName(): String = "dynamodb"
    override def close(): Unit = ()
    override def putItem(r: PutItemRequest): PutItemResponse = {
      puts += r; onPut(r); PutItemResponse.builder().build()
    }
    override def updateItem(r: UpdateItemRequest): UpdateItemResponse = {
      updates += r; onUpdate(r); UpdateItemResponse.builder().build()
    }
    override def getItem(r: GetItemRequest): GetItemResponse =
      GetItemResponse.builder().item(stored.asJava).build()
    override def batchWriteItem(r: BatchWriteItemRequest): BatchWriteItemResponse = {
      batches += r
      onBatch(r, batches.size)
    }
    override def query(r: QueryRequest): QueryResponse = {
      queries += r; QueryResponse.builder().build()
    }
  }

  private def table(stub: DdbStub, schema: TableSchema, sleeper: Sleeper, attempts: Int = 5) =
    new DynamoItemTable(
      stub,
      "test-prefix-" + schema.logicalName,
      schema,
      25,
      TestRetry.policy(sleeper, attempts)
    )

  private def linkItem(i: Int): Items.Item =
    Map("mention_key" -> Attr.S("m-" + i), "er_run_id" -> Attr.S("er"))

  test("DynamoDB put-if-absent: the condition is attribute_not_exists on the hash key") {
    val stub = new DdbStub
    val t = table(stub, TableSchemas.RunLedger, new RecordingSleeper)
    t.putIfAbsent(
      Map("run_id" -> Attr.S("r"), "stage" -> Attr.S("s"), "status" -> Attr.S("RUNNING"))
    )
    val req = stub.puts.head
    assertEquals(req.tableName(), "test-prefix-RunLedger")
    assertEquals(req.conditionExpression(), "attribute_not_exists(#h)")
    assertEquals(req.expressionAttributeNames().asScala.toMap, Map("#h" -> "run_id"))
    assertEquals(req.item().get("status").s(), "RUNNING")
  }

  test("DynamoDB: a failed condition is an outcome (Exists), read back with a consistent read") {
    val stub = new DdbStub
    stub.stored = Map(
      "run_id" -> AttributeValue.builder().s("r").build(),
      "stage" -> AttributeValue.builder().s("s").build()
    )
    stub.onPut = _ => throw ConditionalCheckFailedException.builder().message("c").build()
    val t = table(stub, TableSchemas.RunLedger, new RecordingSleeper)
    val out = t.putIfAbsent(Map("run_id" -> Attr.S("r"), "stage" -> Attr.S("s")))
    assertEquals(out, PutOutcome.Exists(Some(Map("run_id" -> Attr.S("r"), "stage" -> Attr.S("s")))))
    assertEquals(stub.puts.size, 1)
  }

  test("DynamoDB RunLedger finish: UpdateItem conditioned on status = RUNNING") {
    val stub = new DdbStub
    val sleeper = new RecordingSleeper
    val ledger = new TableRunLedger(
      table(stub, TableSchemas.RunLedger, sleeper),
      () => java.time.Instant.parse("2026-11-20T12:00:00Z")
    )
    stub.stored = RunLedgerItems
      .toItem(
        LedgerRecord("r", "s", RunStatus.Succeeded, "t", Some("t"), Map.empty, Map.empty, None)
      )
      .map { case (k, v) => k -> DynamoItemTable.toAv(v) }
    ledger.finish("r", "s", RunStatus.Succeeded, Map("rows" -> 3L), None)
    val u = stub.updates.head
    assertEquals(u.conditionExpression(), "attribute_exists(#h) AND #e0 = :e0")
    assertEquals(u.expressionAttributeNames().get("#e0"), "status")
    assertEquals(u.expressionAttributeValues().get(":e0").s(), "RUNNING")
    assert(u.updateExpression().startsWith("SET "))
    assertEquals(u.key().asScala.toMap.keySet, Set("run_id", "stage"))
    // a failed condition is IllegalTransition
    stub.onUpdate = _ => throw ConditionalCheckFailedException.builder().message("c").build()
    ledger.finish("r", "s", RunStatus.Failed, Map.empty, Some("x")) match {
      case FinishResult.IllegalTransition(Some(cur)) =>
        assertEquals(cur.status, RunStatus.Succeeded)
      case other => fail("expected IllegalTransition, got " + other)
    }
  }

  test("DynamoDB update cannot change a key attribute and needs something to set") {
    val t = table(new DdbStub, TableSchemas.RunLedger, new RecordingSleeper)
    intercept[MalformedItem](t.updateRequest(Key("r", "s"), Map("stage" -> Attr.S("x")), Map.empty))
    intercept[MalformedItem](t.updateRequest(Key("r", "s"), Map.empty, Map.empty))
    intercept[MalformedItem](t.updateRequest(Key("r"), Map("a" -> Attr.S("x")), Map.empty))
  }

  test("DynamoDB batch: 60 items go out in requests of 25, 25 and 10") {
    val stub = new DdbStub
    val t = table(stub, TableSchemas.EntityLinkCache, new RecordingSleeper)
    val r = t.batchPut((1 to 60).map(linkItem))
    assertEquals((r.written, r.rejected, r.unprocessedRetries), (60, Nil, 0))
    assertEquals(
      stub.batches.map(_.requestItems().get("test-prefix-EntityLinkCache").size()).toList,
      List(25, 25, 10)
    )
  }

  test("DynamoDB batch: unprocessed items are resent with exponential backoff until written") {
    val stub = new DdbStub
    val sleeper = new RecordingSleeper
    // the first two calls leave 2 items unprocessed, the third accepts everything
    stub.onBatch = (req, n) => {
      val sent = req.requestItems().get("test-prefix-EntityLinkCache")
      if (n <= 2) {
        val left: java.util.List[WriteRequest] = sent.subList(0, 2)
        BatchWriteItemResponse
          .builder()
          .unprocessedItems(Map("test-prefix-EntityLinkCache" -> left).asJava)
          .build()
      } else BatchWriteItemResponse.builder().build()
    }
    val r = table(stub, TableSchemas.EntityLinkCache, sleeper).batchPut((1 to 5).map(linkItem))
    assertEquals((r.written, r.rejected, r.unprocessedRetries), (5, Nil, 2))
    assertEquals(stub.batches.size, 3)
    // the resends carry only the unprocessed items
    assertEquals(stub.batches(1).requestItems().get("test-prefix-EntityLinkCache").size(), 2)
    assertEquals(sleeper.waits.toList, List(100L, 200L))
  }

  test("DynamoDB batch: items still unprocessed after maxAttempts are rejected with a reason") {
    val stub = new DdbStub
    val sleeper = new RecordingSleeper
    stub.onBatch = (req, _) =>
      BatchWriteItemResponse
        .builder()
        .unprocessedItems(
          Map(
            "test-prefix-EntityLinkCache" -> req
              .requestItems()
              .get("test-prefix-EntityLinkCache")
              .subList(0, 1)
          ).asJava
        )
        .build()
    val r = table(stub, TableSchemas.EntityLinkCache, sleeper, attempts = 3).batchPut(
      (1 to 4).map(linkItem)
    )
    assertEquals(r.written, 3)
    assertEquals(r.rejected.size, 1)
    assert(r.rejected.head.reason.contains("unprocessed after 3 attempts"), r.rejected.head.reason)
    assertEquals(stub.batches.size, 3)
  }

  test(
    "DynamoDB batch: a throttled call is retried, a validation error is recorded and not retried"
  ) {
    val throttled = new DdbStub
    throttled.onBatch = (_, n) =>
      if (n == 1) throw serviceError(400, "ProvisionedThroughputExceededException")
      else BatchWriteItemResponse.builder().build()
    val r1 = table(throttled, TableSchemas.EntityLinkCache, new RecordingSleeper)
      .batchPut((1 to 3).map(linkItem))
    assertEquals((r1.written, r1.rejected.size), (3, 0))
    assertEquals(throttled.batches.size, 2)

    val invalid = new DdbStub
    invalid.onBatch = (_, _) => throw serviceError(400, "ValidationException")
    val sleeper = new RecordingSleeper
    val r2 = table(invalid, TableSchemas.EntityLinkCache, sleeper).batchPut((1 to 3).map(linkItem))
    assertEquals((r2.written, r2.rejected.size), (0, 3))
    assert(r2.rejected.head.reason.startsWith("not retried"), r2.rejected.head.reason)
    assertEquals(invalid.batches.size, 1)
    assertEquals(sleeper.waits.toList, Nil)
  }

  test("DynamoDB batch: a repeated key in one chunk is rejected before any call") {
    val stub = new DdbStub
    val r = table(stub, TableSchemas.EntityLinkCache, new RecordingSleeper)
      .batchPut(Seq(linkItem(1), linkItem(1)))
    assertEquals((r.written, r.rejected.size), (0, 2))
    assertEquals(stub.batches.size, 0)
  }

  test("DynamoDB: a malformed item (missing or empty key attribute) fails before any call") {
    val stub = new DdbStub
    val t = table(stub, TableSchemas.EntityLinkCache, new RecordingSleeper)
    intercept[MalformedItem](t.putIfAbsent(Map("er_run_id" -> Attr.S("x"))))
    intercept[MalformedItem](t.batchPut(Seq(linkItem(1), Map("mention_key" -> Attr.S("")))))
    assertEquals((stub.puts.size, stub.batches.size), (0, 0))
  }

  test("DynamoDB queries: the table is read consistently, a GSI cannot be") {
    val stub = new DdbStub
    val t = table(stub, TableSchemas.ArtifactRegistry, new RecordingSleeper)
    t.queryPartition("a", 5)
    t.queryIndex(TableSchemas.ByRun, "run-1", 5)
    assertEquals(stub.queries(0).consistentRead(), java.lang.Boolean.TRUE)
    assertEquals(stub.queries(0).indexName(), null)
    assertEquals(stub.queries(1).indexName(), "by-run")
    assertEquals(stub.queries(1).expressionAttributeNames().get("#h"), "run_id")
    assertNotEquals(stub.queries(1).consistentRead(), java.lang.Boolean.TRUE)
  }

  test("table names come from configuration: <tablePrefix>-<logical name>") {
    val s = TestConfig.cfg.storage
    assertEquals(
      List(
        s.runLedgerTable,
        s.entityLinkCacheTable,
        s.querySessionTable,
        s.evidenceBundleTable,
        s.artifactRegistryTable
      ),
      TableSchemas.all.map(t => "test-prefix-" + t.logicalName)
    )
    assertEquals(ObjectPurpose.SemanticContext.bucket(s.buckets), "test-rag-bucket")
    assertEquals(s.batch.dynamoWrite, 25)
  }
}
