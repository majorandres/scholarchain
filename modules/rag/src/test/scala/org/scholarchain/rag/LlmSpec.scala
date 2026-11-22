package org.scholarchain.rag

import com.sun.net.httpserver.{HttpExchange, HttpServer}
import software.amazon.awssdk.auth.credentials.{AwsBasicCredentials, StaticCredentialsProvider}

import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets

/** The two model adapters. No test reaches Anthropic or Bedrock: the Anthropic adapter is checked
  * against a stub server on localhost with an explicit dummy key, and the Bedrock adapter only has
  * its request construction checked. The Bedrock adapter has never run, because this account's
  * Bedrock quotas are 0 (instructor approval A9).
  */
class LlmSpec extends munit.FunSuite {

  private val request = LlmRequest(
    "planner",
    "query-planner@1",
    "query-plan@1",
    "a" * 64,
    "SYSTEM PROMPT",
    "USER DATA",
    """{"type":"object","additionalProperties":false,"required":["plans"],"properties":{"plans":{"type":"array","items":{"type":"string"}}}}""",
    "claude-haiku-5-5",
    "low",
    2048
  )

  // ---------------------------------------------------------------- request construction

  test(
    "the Anthropic request: model, per-call output limit, system, one user message, schema and effort"
  ) {
    val p = LlmRequests.params(request, request.model)
    val j = ujson.read(com.anthropic.core.ObjectMappers.jsonMapper().writeValueAsString(p._body()))
    assertEquals(j("model").str, "claude-haiku-5-5")
    assertEquals(j("max_tokens").num.toInt, 2048)
    assertEquals(j("system").str, "SYSTEM PROMPT")
    // one user message and no assistant prefill (the model rejects it)
    assertEquals(j("messages").arr.size, 1)
    assertEquals(j("messages")(0)("role").str, "user")
    assertEquals(j("output_config")("effort").str, "low")
    assertEquals(j("output_config")("format")("type").str, "json_schema")
    assertEquals(j("output_config")("format")("schema")("required")(0).str, "plans")
    assert(
      !j.obj.contains("thinking"),
      "no thinking setting is sent: the display default (omitted) is kept"
    )
    assert(!j.obj.contains("temperature"))
  }

  test("the planner and the synthesis use their own effort") {
    assertEquals(
      LlmRequests.params(request.copy(effort = "medium"), "m")._body().toString.contains("medium"),
      true
    )
  }

  test("the Bedrock request: the same body, and the model id takes the anthropic. prefix") {
    assertEquals(BedrockLlm.modelId("claude-haiku-5-5"), "anthropic.claude-haiku-5-5")
    assertEquals(BedrockLlm.modelId("anthropic.claude-haiku-5-5"), "anthropic.claude-haiku-5-5")
    val j = ujson.read(
      com.anthropic.core.ObjectMappers
        .jsonMapper()
        .writeValueAsString(BedrockLlm.params(request)._body())
    )
    assertEquals(j("model").str, "anthropic.claude-haiku-5-5")
    assertEquals(j("output_config")("effort").str, "low")
  }

  test(
    "the Bedrock backend is the Mantle one, built for a region with explicit dummy credentials, and never sends here"
  ) {
    val creds = StaticCredentialsProvider.create(
      AwsBasicCredentials.create("AKIATESTDUMMY", "dummy-secret-for-a-unit-test")
    )
    val backend = BedrockLlm.backend("us-east-1", creds)
    assertEquals(backend.getClass.getName, "com.anthropic.bedrock.backends.BedrockMantleBackend")
    assert(backend.baseUrl().contains("us-east-1"), backend.baseUrl())
    assert(backend.baseUrl().startsWith("https://"), backend.baseUrl())
    backend.close()
  }

  test(
    "the provider switch selects an adapter by llm.provider, and the model id stays configuration"
  ) {
    assertEquals(RT.cfg.llm.provider.wire, "anthropic")
    assertEquals(RT.cfgWith(Map.empty).llm.synthesisModelId, "test-synthesis-model")
    val defaults = AskMain.configFor(Map.empty).toOption.get
    assertEquals(defaults.llm.synthesisModelId, "claude-haiku-5-5")
    assertEquals(defaults.llm.plannerEffort, "low")
    assertEquals(defaults.llm.synthesisEffort, "medium")
    assertEquals(defaults.llm.runtimeMaxOutputTokens, RT.cfg.llm.runtimeMaxOutputTokens)
    assertEquals(defaults.llm.maxOutputTokens, 1024) // entity resolution's, untouched
  }

  // ---------------------------------------------------------------- the adapter against a stub server

  private final class Stub(status: Int, body: String) {
    @volatile var received: String = ""
    @volatile var apiKeyHeader: String = ""
    private val server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext(
      "/",
      (ex: HttpExchange) => {
        received = new String(ex.getRequestBody.readAllBytes(), StandardCharsets.UTF_8)
        apiKeyHeader = ex.getRequestHeaders.entrySet.toArray.toList
          .map(_.asInstanceOf[java.util.Map.Entry[String, java.util.List[String]]])
          .filter(e =>
            e.getKey.toLowerCase == "x-api-key" || e.getKey.toLowerCase == "authorization"
          )
          .flatMap(e => e.getValue.toArray.toList.map(_.toString))
          .mkString(",")
        val bytes = body.getBytes(StandardCharsets.UTF_8)
        ex.getResponseHeaders.add("content-type", "application/json")
        ex.sendResponseHeaders(status, bytes.length.toLong)
        ex.getResponseBody.write(bytes)
        ex.close()
      }
    )
    server.start()
    def url: String = "http://127.0.0.1:" + server.getAddress.getPort
    def stop(): Unit = server.stop(0)
  }

  private def message(
      content: String,
      stop: String = "end_turn",
      in: Int = 111,
      out: Int = 77
  ): String =
    s"""{"id":"msg_1","type":"message","role":"assistant","model":"claude-haiku-5-5","content":$content,"stop_reason":"$stop","stop_sequence":null,"usage":{"input_tokens":$in,"output_tokens":$out}}"""

  test("the adapter reads the text block and the usage, and never returns thinking content") {
    val stub = new Stub(
      200,
      message(
        """[{"type":"thinking","thinking":"SECRET CHAIN OF THOUGHT","signature":"sig"},{"type":"text","text":"{\"plans\":[]}"}]"""
      )
    )
    try {
      val llm = AnthropicLlm.forBaseUrl(stub.url, "dummy-key-for-the-stub")
      val Right(r) = llm.complete(request): @unchecked
      assertEquals(r.text, """{"plans":[]}""")
      assertEquals(r.inputTokens, 111L)
      assertEquals(r.outputTokens, 77L)
      assertEquals(r.stopReason, "end_turn")
      assert(!r.toString.contains("SECRET CHAIN OF THOUGHT"))
      assert(
        stub.apiKeyHeader.contains("dummy-key-for-the-stub"),
        "the explicit dummy key is sent as a header"
      )
      assert(!stub.received.contains("dummy-key-for-the-stub"), "and never in the body")
      assert(stub.received.contains("SYSTEM PROMPT") && stub.received.contains("json_schema"))
    } finally stub.stop()
  }

  test("only the text blocks are joined, in order") {
    val stub = new Stub(
      200,
      message("""[{"type":"text","text":"{\"plans\""},{"type":"text","text":":[]}"}]""")
    )
    try {
      val Right(r) = AnthropicLlm.forBaseUrl(stub.url, "dummy").complete(request): @unchecked
      assertEquals(r.text, """{"plans":[]}""")
    } finally stub.stop()
  }

  test("an error status becomes a failure with the status code and no response text") {
    List(400, 401, 403, 404, 500).foreach { code =>
      val stub = new Stub(
        code,
        """{"type":"error","error":{"type":"api_error","message":"SECRET RESPONSE TEXT"}}"""
      )
      try {
        val r = AnthropicLlm.forBaseUrl(stub.url, "dummy").complete(request)
        r match {
          case Left(f: LlmFailure.Api) =>
            assertEquals(f.statusCode, Some(code))
            assert(!f.describe.contains("SECRET RESPONSE TEXT"))
            assert(!f.toString.contains("SECRET RESPONSE TEXT"), f.toString)
          case other => fail("expected a failure, got " + other)
        }
      } finally stub.stop()
    }
  }

  test("a refused connection is a failure without a status") {
    val llm = AnthropicLlm.forBaseUrl("http://127.0.0.1:1", "dummy")
    val Left(f) = llm.complete(request): @unchecked
    assertEquals(f.statusCode, None)
  }

  test(
    "the client is built from the environment only when the key variable is set, and its value is never read here"
  ) {
    val missing = AnthropicLlm.fromEnvironment(Map("SCHOLARCHAIN_X" -> "1"))
    assert(missing.isLeft)
    assert(missing.left.toOption.get.contains("ANTHROPIC_API_KEY is not set"))
    assert(AnthropicLlm.fromEnvironment(Map("ANTHROPIC_API_KEY" -> "")).isLeft)
  }

  // ---------------------------------------------------------------- recording and replay

  test(
    "the recorder writes the fingerprint, the reply and the tokens, never the prompt, and returns the reply unchanged"
  ) {
    val lines = scala.collection.mutable.ListBuffer.empty[String]
    val inner = new ScriptedLlm(_ => Scripted.reply("""{"plans":[]}""", 12, 3))
    val rec = new RecordingLlm(inner, lines += _, () => 42L)
    rec.questionId = "b99"
    assertEquals(rec.complete(request), Scripted.reply("""{"plans":[]}""", 12, 3))
    val j = ujson.read(lines.head)
    assertEquals(j("questionId").str, "b99")
    assertEquals(j("promptVersion").str, "query-planner@1")
    assertEquals(j("inputSha256").str, request.inputSha256)
    assertEquals(j("inputTokens").num.toInt, 12)
    assert(!lines.head.contains("SYSTEM PROMPT") && !lines.head.contains("USER DATA"))
  }

  test("a failed call is recorded and replayed as a failure with its status") {
    val lines = scala.collection.mutable.ListBuffer.empty[String]
    val rec = new RecordingLlm(
      new ScriptedLlm(_ => Left(LlmFailure.Api(Some(429), "RateLimit"))),
      lines += _,
      () => 1L
    )
    rec.complete(request)
    val calls = Recording
      .parse(
        Iterator(
          ujson.write(ujson.Obj("kind" -> "header", "format" -> Recording.Format))
        ) ++ lines.iterator
      )
      ._2
    val Left(f) = new ReplayLlm(calls).complete(request): @unchecked
    assertEquals(f.statusCode, Some(429))
  }

  test("a request that was recorded twice is replayed in order, then refused") {
    val replies = List("one", "two").iterator
    val lines = scala.collection.mutable.ListBuffer.empty[String]
    val rec =
      new RecordingLlm(new ScriptedLlm(_ => Scripted.reply(replies.next())), lines += _, () => 1L)
    rec.complete(request); rec.complete(request)
    val calls = Recording
      .parse(
        Iterator(
          ujson.write(ujson.Obj("kind" -> "header", "format" -> Recording.Format))
        ) ++ lines.iterator
      )
      ._2
    val replay = new ReplayLlm(calls)
    assertEquals(replay.complete(request).toOption.map(_.text), Some("one"))
    assertEquals(replay.complete(request).toOption.map(_.text), Some("two"))
    assert(replay.complete(request).isLeft)
    assertEquals(replay.served, 2)
  }
}
