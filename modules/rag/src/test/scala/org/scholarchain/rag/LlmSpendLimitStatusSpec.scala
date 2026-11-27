package org.scholarchain.rag

import com.sun.net.httpserver.{HttpExchange, HttpServer}
import org.scholarchain.core.AbstentionReason

import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets

/** Phase 15 W2-R1. The load client stops a run when the abstention message holds "model call failed
  * (status N)" for N in 400, 401, 402, 403 or 429. This drives the real SdkLlm (through
  * `AnthropicLlm.forBaseUrl`, maxRetries(0)) against a stub on 127.0.0.1 that answers like the
  * Anthropic API does when the prepaid balance, a Console spend limit or the tier spend cap is
  * reached, and checks that the SDK exception reaches the abstention with the HTTP status. No
  * network beyond loopback.
  */
class LlmSpendLimitStatusSpec extends munit.FunSuite {

  private val request = LlmRequest(
    "synthesis",
    "answer-synthesis@1",
    "answer@1",
    "0" * 64,
    "system",
    "user",
    """{"type":"object"}""",
    "claude-haiku-5-5",
    "low",
    256
  )

  private val creditBody =
    """{"type":"error","error":{"type":"invalid_request_error","message":"Your credit balance is too low to access the Anthropic API."},"request_id":"req_test"}"""
  private val capBody =
    """{"type":"error","error":{"type":"rate_limit_error","message":"PROVIDER-SECRET-TEXT spend cap","details":{"error_code":"enforced_spend_limit_reached"}},"request_id":"req_test"}"""
  private val limitBody =
    """{"type":"error","error":{"type":"invalid_request_error","message":"You have reached your specified API usage limits. You will regain access on 2026-12-01 at 00:00 UTC."},"request_id":"req_test"}"""

  private def withStub[A](status: Int, body: String)(f: (LlmPort, () => Int) => A): A = {
    val server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0)
    @volatile var hits = 0
    server.createContext(
      "/",
      (ex: HttpExchange) => {
        hits += 1
        ex.getRequestBody.readAllBytes()
        val bytes = body.getBytes(StandardCharsets.UTF_8)
        ex.getResponseHeaders.add("Content-Type", "application/json")
        ex.sendResponseHeaders(status, bytes.length.toLong)
        ex.getResponseBody.write(bytes)
        ex.close()
      }
    )
    server.start()
    try {
      val port =
        AnthropicLlm.forBaseUrl("http://127.0.0.1:" + server.getAddress.getPort, "dummy-key")
      f(port, () => hits)
    } finally server.stop(0)
  }

  private def check(name: String, status: Int, body: String, secretFragment: String): Unit =
    test(name) {
      withStub(status, body) { (port, hits) =>
        // The adapter alone.
        port.complete(request) match {
          case Left(f: LlmFailure.Api) =>
            assertEquals(f.statusCode, Some(status))
            assertEquals(f.describe, "model call failed (status " + status + ")")
            assert(!f.describe.contains(secretFragment), f.describe)
            assert(!f.kind.contains(secretFragment), f.kind)
          case other => fail("expected an Api failure, got " + other)
        }
        // The wrapper the services use: the abstention is MODEL_FAILURE with the status only.
        val caller = new LlmCaller(port, 1000000L, () => 0L)
        caller.call(request, 1) match {
          case Left(a) =>
            assertEquals(a.reason, AbstentionReason.ModelFailure)
            assert(a.message.contains("model call failed (status " + status + ")"), a.message)
            assert(!a.message.contains(secretFragment), a.message)
            assert(!a.message.contains("req_test"), a.message)
          case Right(r) => fail("expected an abstention, got " + r)
        }
        assertEquals(hits(), 2) // maxRetries(0): one request per call, no hidden retry
      }
    }

  check(
    "HTTP 400 credit balance too low describes as status 400 and abstains with it",
    400,
    creditBody,
    "credit balance"
  )
  check(
    "HTTP 429 enforced_spend_limit_reached (no retry-after) describes as status 429",
    429,
    capBody,
    "PROVIDER-SECRET-TEXT"
  )
  check(
    "HTTP 400 specified API usage limits describes as status 400 and abstains with it",
    400,
    limitBody,
    "usage limits"
  )
}
