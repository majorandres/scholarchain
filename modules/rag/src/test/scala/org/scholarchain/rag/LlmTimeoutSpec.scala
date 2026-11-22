package org.scholarchain.rag

import com.sun.net.httpserver.{HttpExchange, HttpServer}
import software.amazon.awssdk.auth.credentials.{AwsBasicCredentials, StaticCredentialsProvider}

import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.time.Duration

/** Phase 10 (S12, D-2): the per-request timeout of the model client. The service sets it from
  * `services.downstream.llmTimeoutMs`; `AskMain` passes none and keeps the SDK default. No network:
  * the only server is a stub on 127.0.0.1.
  */
class LlmTimeoutSpec extends munit.FunSuite {

  private val request = LlmRequest(
    "planner",
    "query-planner@1",
    "query-plan@1",
    "0" * 64,
    "system",
    "user",
    """{"type":"object"}""",
    "claude-haiku-5-5",
    "low",
    256
  )

  private val sdkDefault = com.anthropic.core.Timeout.default()

  test("no timeout given: the SDK default stays (AskMain's behaviour is unchanged)") {
    val c = AnthropicLlm.clientForBaseUrl("http://127.0.0.1:1", "dummy-key", None)
    assertEquals(c.options().timeout(), sdkDefault)
    c.close()
  }

  test(
    "a timeout given reaches the Anthropic client builder: the request timeout is that duration"
  ) {
    val d = Duration.ofMillis(120000)
    val c = AnthropicLlm.clientForBaseUrl("http://127.0.0.1:1", "dummy-key", Some(d))
    val t = c.options().timeout()
    assertEquals(t.request(), d)
    assertEquals(t.read(), d)
    assertNotEquals(t, sdkDefault)
    c.close()
  }

  test("a timeout given reaches the Bedrock client builder too") {
    val creds = StaticCredentialsProvider.create(
      AwsBasicCredentials.create("AKIATESTDUMMY", "dummy-secret-for-a-unit-test")
    )
    val d = Duration.ofMillis(45000)
    val c = BedrockLlm.client("us-east-1", creds, Some(d))
    assertEquals(c.options().timeout().request(), d)
    c.close()
    val plain = BedrockLlm.client("us-east-1", creds)
    assertEquals(plain.options().timeout(), sdkDefault)
    plain.close()
  }

  test("the timeout is enforced: a slow server gives a failure without text, not a hang") {
    // The server holds the request for up to 15 s (or until the test ends); a client with a 300 ms
    // timeout must come back long before that, even on a loaded machine.
    @volatile var release = false
    val server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext(
      "/",
      (ex: HttpExchange) => {
        ex.getRequestBody.readAllBytes()
        val until = System.nanoTime() + 15000L * 1000000L
        while (!release && System.nanoTime() < until) Thread.sleep(25)
        val bytes = "{}".getBytes(StandardCharsets.UTF_8)
        try {
          ex.sendResponseHeaders(200, bytes.length.toLong)
          ex.getResponseBody.write(bytes)
        } catch { case _: java.io.IOException => () }
        ex.close()
      }
    )
    server.start()
    try {
      val url = "http://127.0.0.1:" + server.getAddress.getPort
      val llm = AnthropicLlm.forBaseUrl(url, "dummy-key", Some(Duration.ofMillis(300)))
      val t0 = System.nanoTime()
      val r = llm.complete(request)
      val ms = (System.nanoTime() - t0) / 1000000L
      assert(r.isLeft, r.toString)
      assert(ms < 8000L, "took " + ms + " ms")
      r match {
        case Left(LlmFailure.Api(status, kind)) =>
          assertEquals(status, None)
          assert(kind.nonEmpty)
        case other => fail("expected an Api failure, got " + other)
      }
    } finally {
      release = true
      server.stop(0)
    }
  }

  test("forBaseUrl without a timeout keeps the old two-argument call working") {
    assert(AnthropicLlm.forBaseUrl("http://127.0.0.1:1", "dummy").complete(request).isLeft)
  }
}
