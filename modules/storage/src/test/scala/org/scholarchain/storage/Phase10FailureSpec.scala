package org.scholarchain.storage

import org.scholarchain.storage.aws.{AwsClients, AwsErrors}
import software.amazon.awssdk.core.exception.{
  ApiCallAttemptTimeoutException,
  ApiCallTimeoutException,
  SdkClientException
}
import software.amazon.awssdk.services.neptunedata.model.TimeLimitExceededException

import java.io.IOException
import java.time.Duration

/** Phase 10 wave 1 (S12, D-1, D-2): the failure classification the service uses, and the optional
  * per-call timeout of the AWS clients. No AWS call is made: the clients are only constructed and
  * their configuration read back.
  */
class Phase10FailureSpec extends munit.FunSuite {

  private def aws(status: Int, code: String): Throwable = AwsTestErrors.service(status, code)

  private val transient: List[(String, Throwable)] = List(
    "throttling" -> aws(400, "ThrottlingException"),
    "provisioned throughput" -> aws(400, "ProvisionedThroughputExceededException"),
    "service unavailable" -> aws(503, "ServiceUnavailable"),
    "internal error" -> aws(500, "InternalServerError"),
    "slow down" -> aws(503, "SlowDown"),
    "call timeout" -> ApiCallTimeoutException.create(3000L),
    "attempt timeout" -> ApiCallAttemptTimeoutException.create(3000L),
    "io" -> SdkClientException.builder().message("io").cause(new IOException("reset")).build()
  )

  private val permanent: List[(String, Throwable)] = List(
    "validation" -> aws(400, "ValidationException"),
    "access denied" -> aws(403, "AccessDeniedException"),
    "not found" -> aws(404, "ResourceNotFoundException"),
    "conditional check" -> aws(400, "ConditionalCheckFailedException"),
    "client error without io" -> SdkClientException.builder().message("bad config").build(),
    "malformed item" -> new MalformedItem("bad"),
    "corrupt record" -> new CorruptRecord("k", List("r")),
    "item too large" -> new ItemTooLarge("k", 500000L, 409600L),
    "unsupported" -> new UnsupportedOperationException("no"),
    "illegal state" -> new IllegalStateException("no"),
    "null pointer" -> new NullPointerException("no")
  )

  test("transient: throttling, 5xx, call timeouts and IO errors") {
    transient.foreach { case (n, t) => assert(StorageFailure.isTransient(t), n) }
  }

  test("not transient: validation, access, conditional, client-side and typed storage errors") {
    permanent.foreach { case (n, t) => assert(!StorageFailure.isTransient(t), n) }
  }

  test("it is the classification the AWS adapters already use, not a second one") {
    (transient ++ permanent).foreach { case (n, t) =>
      val awsSide = t match {
        case _: MalformedItem | _: CorruptRecord | _: ItemTooLarge => false
        case _                                                     => AwsErrors.isTransient(t)
      }
      assertEquals(StorageFailure.isTransient(t), awsSide, n)
    }
  }

  test("a GraphTimeout is never transient (P5), even though its cause is a call timeout") {
    assert(!StorageFailure.isTransient(new GraphTimeout(10000L)))
    assert(
      !StorageFailure.isTransient(new GraphTimeout(10000L, ApiCallTimeoutException.create(1L)))
    )
    assert(
      !StorageFailure.isTransient(
        new RuntimeException(
          "wrapped",
          new GraphTimeout(10000L, ApiCallTimeoutException.create(1L))
        )
      )
    )
    // while an ordinary call timeout of a table or vector call is
    assert(StorageFailure.isTransient(ApiCallTimeoutException.create(3000L)))
  }

  test("causes are followed; retries that ran out count as transient, with a transient cause") {
    assert(
      StorageFailure.isTransient(new RuntimeException("wrapped", aws(400, "ThrottlingException")))
    )
    assert(
      !StorageFailure.isTransient(
        new RuntimeException("wrapped", aws(403, "AccessDeniedException"))
      )
    )
    assert(StorageFailure.isTransient(new RetriesExhausted(3, aws(503, "ServiceUnavailable"))))
    assert(!StorageFailure.isTransient(new RetriesExhausted(3, new MalformedItem("x"))))
    // a cause loop does not hang the classifier
    val a = new RuntimeException("a")
    val b = new RuntimeException("b", a)
    a.initCause(b)
    assert(!StorageFailure.isTransient(a))
    assert(!StorageFailure.isTransient(null))
  }

  test("isTimeout: graph timeouts, SDK call timeouts and the service's own time limit") {
    List[Throwable](
      new GraphTimeout(10000L),
      ApiCallTimeoutException.create(1L),
      ApiCallAttemptTimeoutException.create(1L),
      TimeLimitExceededException.builder().message("slow").build(),
      new RuntimeException("w", ApiCallTimeoutException.create(1L))
    ).foreach(t => assert(StorageFailure.isTimeout(t), t.toString))
    List[Throwable](
      aws(400, "ThrottlingException"),
      aws(503, "ServiceUnavailable"),
      new MalformedItem("x"),
      new IOException("x")
    ).foreach(t => assert(!StorageFailure.isTimeout(t), t.toString))
  }

  test("used as the RetryPolicy predicate: a transient error is retried, a GraphTimeout is not") {
    val sleeper = new RecordingSleeper
    val policy = TestRetry.policy(sleeper, maxAttempts = 3)
    var calls = 0
    val v = policy.run(StorageFailure.isTransient) {
      calls += 1
      if (calls < 3) throw aws(503, "ServiceUnavailable") else "ok"
    }
    assertEquals((v, calls), ("ok", 3))
    calls = 0
    intercept[GraphTimeout](policy.run(StorageFailure.isTransient) {
      calls += 1
      throw new GraphTimeout(10000L)
    })
    assertEquals(calls, 1)
    calls = 0
    intercept[RetriesExhausted](policy.run(StorageFailure.isTransient) {
      calls += 1
      throw aws(503, "ServiceUnavailable")
    })
    assertEquals(calls, 3)
  }

  // ------------------------------------------------------------------------- client timeouts

  private val Region = "test-region-1"

  test("by default the clients keep their configuration: no call timeout, SDK retries off") {
    val d = AwsClients.dynamoDb(Region)
    val v = AwsClients.s3Vectors(Region)
    val s = AwsClients.s3(Region)
    try
      List(
        d.serviceClientConfiguration().overrideConfiguration(),
        v.serviceClientConfiguration().overrideConfiguration(),
        s.serviceClientConfiguration().overrideConfiguration()
      ).foreach { c =>
        assert(!c.apiCallTimeout().isPresent)
        assert(!c.apiCallAttemptTimeout().isPresent)
        assertEquals(c.retryStrategy().get().maxAttempts(), 1)
      }
    finally { d.close(); v.close(); s.close() }
  }

  test("the call timeout reaches the DynamoDB client, as the call and the attempt timeout") {
    val d = AwsClients.dynamoDb(Region, Some(3000L))
    try {
      val c = d.serviceClientConfiguration().overrideConfiguration()
      assertEquals(c.apiCallTimeout().get(), Duration.ofMillis(3000))
      assertEquals(c.apiCallAttemptTimeout().get(), Duration.ofMillis(3000))
      assertEquals(c.retryStrategy().get().maxAttempts(), 1) // still one retry policy only
    } finally d.close()
  }

  test("the call timeout reaches the S3 Vectors, S3 and Neptune data clients") {
    val v = AwsClients.s3Vectors(Region, Some(5000L))
    val s = AwsClients.s3(Region, Some(7000L))
    val n = AwsClients.neptuneData(Region, "neptune.test.invalid", 8182, Some(9000L))
    try {
      assertEquals(
        v.serviceClientConfiguration().overrideConfiguration().apiCallTimeout().get(),
        Duration.ofMillis(5000)
      )
      assertEquals(
        v.serviceClientConfiguration().overrideConfiguration().apiCallAttemptTimeout().get(),
        Duration.ofMillis(5000)
      )
      assertEquals(
        s.serviceClientConfiguration().overrideConfiguration().apiCallTimeout().get(),
        Duration.ofMillis(7000)
      )
      assertEquals(
        n.serviceClientConfiguration().overrideConfiguration().apiCallTimeout().get(),
        Duration.ofMillis(9000)
      )
    } finally { v.close(); s.close(); n.close() }
  }

  test("the service passes services.downstream.* through to the clients") {
    val cfg = TestConfig.cfg
    val d = AwsClients.dynamoDb(Region, Some(cfg.services.downstream.tablesTimeoutMs.toLong))
    val v = AwsClients.s3Vectors(Region, Some(cfg.services.downstream.vectorsTimeoutMs.toLong))
    try {
      assertEquals(
        d.serviceClientConfiguration().overrideConfiguration().apiCallTimeout().get(),
        Duration.ofMillis(cfg.services.downstream.tablesTimeoutMs.toLong)
      )
      assertEquals(
        v.serviceClientConfiguration().overrideConfiguration().apiCallTimeout().get(),
        Duration.ofMillis(cfg.services.downstream.vectorsTimeoutMs.toLong)
      )
    } finally { d.close(); v.close() }
  }

  test("a timeout of zero or less is refused at construction") {
    List(0L, -1L).foreach { ms =>
      intercept[IllegalArgumentException](AwsClients.dynamoDb(Region, Some(ms)))
      intercept[IllegalArgumentException](AwsClients.s3Vectors(Region, Some(ms)))
      intercept[IllegalArgumentException](AwsClients.s3(Region, Some(ms)))
      intercept[IllegalArgumentException](
        AwsClients.neptuneData(Region, "h.invalid", 8182, Some(ms))
      )
    }
  }
}
