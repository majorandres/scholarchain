package org.scholarchain.core

/** Phase 11, wave 2 (repair round 1): D1 blank secret IDs are refused, D2 refusals never echo a raw
  * string from the environment, and the new `services.http.requestReadTimeoutMs` key.
  */
class Round1ConfigSpec extends munit.FunSuite {

  private val Sentinel = "sk-SENTINEL-config-FAKE"

  private val fullEnv: Map[String, String] = Map(
    "SCHOLARCHAIN_AWS_REGION" -> "test-region-1",
    "SCHOLARCHAIN_BUCKET_RAW" -> "test-raw-bucket",
    "SCHOLARCHAIN_BUCKET_CURATED" -> "test-data-bucket",
    "SCHOLARCHAIN_BUCKET_GRAPH" -> "test-graph-bucket",
    "SCHOLARCHAIN_BUCKET_RAG" -> "test-rag-bucket",
    "SCHOLARCHAIN_BUCKET_ARTIFACTS" -> "test-artifacts-bucket",
    "SCHOLARCHAIN_BUCKET_LOGS" -> "test-logs-bucket",
    "SCHOLARCHAIN_BUCKET_REPORTS" -> "test-reports-bucket",
    "SCHOLARCHAIN_VECTOR_BUCKET" -> "test-vector-bucket",
    "SCHOLARCHAIN_TABLE_PREFIX" -> "test-prefix",
    "SCHOLARCHAIN_NEPTUNE_ENDPOINT" -> "neptune.test.invalid",
    "SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN" -> "arn:aws:iam::000000000000:role/test-load-role",
    "SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID" -> "test-synthesis-model",
    "SCHOLARCHAIN_ANTHROPIC_SECRET_ID" -> "test/anthropic-secret-id",
    "SCHOLARCHAIN_VOYAGE_SECRET_ID" -> "test/voyage-secret-id"
  )

  private def load(env: Map[String, String]): Either[List[String], ScholarChainConfig] =
    ConfigLoader.load(fullEnv ++ env)

  private val blanks = List("", " ", "   ", "\t", " \t ")

  test("D1 a blank anthropic secret id is refused, naming the key") {
    blanks.foreach { b =>
      load(Map("SCHOLARCHAIN_ANTHROPIC_SECRET_ID" -> b)) match {
        case Left(es) => assert(es.exists(_.contains("llm.anthropicSecretId")), es.toString)
        case Right(_) => fail("blank anthropic secret id accepted: " + b.length)
      }
    }
  }

  test("D1 a blank voyage secret id is refused, naming the key") {
    blanks.foreach { b =>
      load(Map("SCHOLARCHAIN_VOYAGE_SECRET_ID" -> b)) match {
        case Left(es) => assert(es.exists(_.contains("embedding.voyageSecretId")), es.toString)
        case Right(_) => fail("blank voyage secret id accepted: " + b.length)
      }
    }
  }

  test("D1 control: a real secret id is accepted") {
    assert(load(Map.empty).isRight)
  }

  // Every environment variable the versioned file references, taken from the file itself.
  private val envNames: List[String] = {
    val src = scala.io.Source.fromResource("scholarchain.conf")
    try
      "\\$\\{\\?(SCHOLARCHAIN_[A-Z0-9_]+)\\}".r.findAllMatchIn(src.mkString).map(_.group(1)).toList
    finally src.close()
  }

  test("D2 the list of variables is not empty") {
    assert(envNames.size > 100, envNames.size.toString)
  }

  test("D2 no refusal message echoes a raw string from any environment variable") {
    val shapes = List(Sentinel, "  " + Sentinel + "  ")
    val leaks = envNames.sorted.flatMap { v =>
      shapes.flatMap { s =>
        load(Map(v -> s)) match {
          case Left(es) if es.exists(_.contains(Sentinel)) =>
            List(v + ": " + es.filter(_.contains(Sentinel)).mkString(" | "))
          case _ => Nil
        }
      }
    }
    assertEquals(leaks, Nil)
  }

  test("D2 a bad enumerated value still names the key and the allowed values") {
    load(Map("SCHOLARCHAIN_SERVICES_AUTH_MODE" -> Sentinel)) match {
      case Left(es) =>
        val m = es.mkString(" | ")
        assert(m.contains("services.auth.mode"), m)
        assert(m.contains("gateway") && m.contains("local"), m)
      case Right(_) => fail("loaded")
    }
  }

  // ----- services.http.requestReadTimeoutMs ----------------------------------------------------

  test("requestReadTimeoutMs defaults to 5000") {
    assertEquals(load(Map.empty).toOption.get.services.http.requestReadTimeoutMs, 5000)
  }

  test("requestReadTimeoutMs is read from its environment variable") {
    val c = load(Map("SCHOLARCHAIN_SERVICES_HTTP_REQUEST_READ_TIMEOUT_MS" -> "2500"))
    assertEquals(c.toOption.get.services.http.requestReadTimeoutMs, 2500)
  }

  test("requestReadTimeoutMs accepts the bounds 1000 and 60000") {
    List("1000", "60000").foreach { v =>
      assert(load(Map("SCHOLARCHAIN_SERVICES_HTTP_REQUEST_READ_TIMEOUT_MS" -> v)).isRight, v)
    }
  }

  test("requestReadTimeoutMs outside 1000..60000 or not an integer is refused with the key") {
    List("999", "0", "-5", "60001", "abc", "1.5", "").foreach { v =>
      load(Map("SCHOLARCHAIN_SERVICES_HTTP_REQUEST_READ_TIMEOUT_MS" -> v)) match {
        case Left(es) =>
          assert(es.exists(_.contains("services.http.requestReadTimeoutMs")), v + " -> " + es)
        case Right(_) => fail("accepted " + v)
      }
    }
  }
}
