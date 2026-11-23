package org.scholarchain.tests

import org.scholarchain.core.{ConfigLoader, ScholarChainConfig}
import org.scholarchain.services.ServiceMain

/** Phase 11, row 21 (configuration omissions). Spec category: "Configuration omissions".
  *
  * Requirements covered:
  *   - CFG-1 a required value set to blank or whitespace-only is refused, never accepted;
  *   - CFG-2 every variable of the full environment, removed in turn, is either refused with a
  *     message that names a configuration key, or leaves a configuration whose services, storage
  *     and llm strings are all non-blank (a versioned default, never a hard-coded or empty
  *     fallback). This iterates the whole map, so a new required variable cannot be forgotten;
  *   - CFG-3 a value that looks like a secret is never echoed in a refusal message;
  *   - CFG-4 the services entry point refuses an incomplete map (exit code 2) and prints no value.
  *
  * Every value below is fake and says so. The process environment is never read: the map is
  * injected.
  */
class ConfigOmissionSpec extends munit.FunSuite {

  private val Sentinel = "sk-SENTINEL-config-FAKE"

  // A copy of the ServiceFx environment (not shared, so this file does not depend on its edits).
  private val fullEnv: Map[String, String] = Map(
    "SCHOLARCHAIN_AWS_REGION" -> "it-region-1",
    "SCHOLARCHAIN_BUCKET_RAW" -> "it-raw-bucket",
    "SCHOLARCHAIN_BUCKET_CURATED" -> "it-curated-bucket",
    "SCHOLARCHAIN_BUCKET_GRAPH" -> "it-graph-bucket",
    "SCHOLARCHAIN_BUCKET_RAG" -> "it-rag-bucket",
    "SCHOLARCHAIN_BUCKET_ARTIFACTS" -> "it-artifacts-bucket",
    "SCHOLARCHAIN_BUCKET_LOGS" -> "it-logs-bucket",
    "SCHOLARCHAIN_BUCKET_REPORTS" -> "it-reports-bucket",
    "SCHOLARCHAIN_VECTOR_BUCKET" -> "it-vector-bucket",
    "SCHOLARCHAIN_TABLE_PREFIX" -> "it-prefix",
    "SCHOLARCHAIN_NEPTUNE_ENDPOINT" -> "neptune.it.invalid",
    "SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN" -> "arn:aws:iam::000000000000:role/it-load-role",
    "SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID" -> "it-synthesis-model",
    "SCHOLARCHAIN_ANTHROPIC_SECRET_ID" -> "it/anthropic-secret-id",
    "SCHOLARCHAIN_VOYAGE_SECRET_ID" -> "it/voyage-secret-id",
    "SCHOLARCHAIN_SERVICES_AUTH_MODE" -> "local",
    "SCHOLARCHAIN_SERVICES_HTTP_BIND_ADDRESS" -> "127.0.0.1"
  )

  /** Every String reachable in a configuration value, with its path (case classes, options,
    * collections and maps are walked).
    */
  private def strings(path: String, x: Any): List[(String, String)] = x match {
    case s: String       => List(path -> s)
    case Some(v)         => strings(path, v)
    case m: Map[?, ?]    => m.toList.flatMap { case (k, v) => strings(path + "." + k, v) }
    case it: Iterable[?] =>
      it.toList.zipWithIndex.flatMap { case (v, i) => strings(path + "[" + i + "]", v) }
    case p: Product if p.productArity > 0 =>
      p.productIterator.toList.zipWithIndex.flatMap { case (v, i) =>
        strings(path + "." + p.productElementName(i), v)
      }
    case _ => Nil
  }

  private def blanks(c: ScholarChainConfig): List[String] =
    List("storage" -> c.storage, "llm" -> c.llm, "services" -> c.services)
      .flatMap { case (n, v) => strings(n, v) }
      .collect { case (p, s) if s.trim.isEmpty => p }

  test("CFG-0 the control: the full environment loads") {
    assert(ConfigLoader.load(fullEnv).isRight, ConfigLoader.load(fullEnv).toString)
  }

  test("CFG-1 a blank or whitespace-only value is never accepted for a required variable") {
    // Required variables: the ones whose removal is refused (found from the full map, not listed).
    val required = fullEnv.keys.toList.sorted.filter(v => ConfigLoader.load(fullEnv - v).isLeft)
    assert(required.size >= 11, "expected at least the 11 required variables: " + required)
    val accepted = for {
      v <- required
      blank <- List("", " ", "   ", "\t", " \t ")
      if ConfigLoader.load(fullEnv + (v -> blank)).isRight
    } yield v + " = " + blank.map(c => "U+%04X".format(c.toInt)).mkString(",")
    assertEquals(accepted, Nil, "blank value accepted for a required variable")
  }

  test(
    "CFG-2 every variable of the full environment removed in turn: refused with a key, or a non-blank default"
  ) {
    val problems = fullEnv.keys.toList.sorted.flatMap { v =>
      ConfigLoader.load(fullEnv - v) match {
        case Left(es) =>
          val named = es.nonEmpty && es.forall(e =>
            e.trim.nonEmpty && "[a-z][A-Za-z]*\\.[a-z][A-Za-z.]*".r.findFirstIn(e).isDefined
          )
          if (named) Nil else List(v + ": refusal names no configuration key: " + es)
        case Right(c) =>
          val b = blanks(c)
          if (b.isEmpty) Nil else List(v + ": accepted with blank " + b.mkString(", "))
      }
    }
    assertEquals(problems, Nil)
  }

  test(
    "CFG-2b a variable that is omitted and refused is named in the message (not only an error)"
  ) {
    // The 11 required storage variables, by their configuration key fragment.
    val expected = Map(
      "SCHOLARCHAIN_AWS_REGION" -> "region",
      "SCHOLARCHAIN_VECTOR_BUCKET" -> "vectorBucket",
      "SCHOLARCHAIN_TABLE_PREFIX" -> "tablePrefix",
      "SCHOLARCHAIN_NEPTUNE_ENDPOINT" -> "neptuneEndpoint",
      "SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN" -> "neptuneLoadRoleArn"
    )
    expected.foreach { case (v, key) =>
      val r = ConfigLoader.load(fullEnv - v)
      assert(r.isLeft, v)
      assert(r.left.getOrElse(Nil).exists(_.contains(key)), v + " -> " + r)
    }
  }

  test("CFG-3 a secret-looking value is never echoed in a refusal message") {
    val leaks = fullEnv.keys.toList.sorted.flatMap { v =>
      val shapes = List(Sentinel, Sentinel + "   ", "  " + Sentinel, Sentinel + "\n" + Sentinel)
      shapes.flatMap { s =>
        ConfigLoader.load(fullEnv + (v -> s)) match {
          case Left(es) if es.exists(_.contains(Sentinel)) =>
            List(v + " echoed the value: " + es.filter(_.contains(Sentinel)).mkString(" | "))
          case _ => Nil
        }
      }
    }
    assertEquals(leaks, Nil)
  }

  test("CFG-3b a value that is a refusal of another variable's omission never leaks the others") {
    // Fill every variable with a distinct sentinel, then remove one: the message holds no value.
    // (the two enumerated or address-shaped variables keep a valid value; CFG-3 covers a bad one)
    val keep = Set("SCHOLARCHAIN_SERVICES_AUTH_MODE", "SCHOLARCHAIN_SERVICES_HTTP_BIND_ADDRESS")
    val filled = fullEnv.map {
      case (k, v) if keep(k) => k -> v
      case (k, v)            => k -> (Sentinel + "-" + v.length + k.takeRight(6))
    }
    val leaks = filled.keys.toList.sorted.filterNot(keep).flatMap { v =>
      ConfigLoader.load(filled - v) match {
        case Left(es) => es.filter(e => e.contains("SENTINEL")).map(v + ": " + _)
        case Right(_) => Nil
      }
    }
    assertEquals(leaks, Nil)
  }

  test("CFG-4 the services entry point refuses an incomplete map with exit code 2 and no value") {
    val required = fullEnv.keys.toList.sorted.filter(v => ConfigLoader.load(fullEnv - v).isLeft)
    assert(required.nonEmpty)
    required.foreach { v =>
      val lines = scala.collection.mutable.ListBuffer.empty[String]
      val env = (fullEnv - v).map { case (k, x) => k -> x } // valid values for the rest
      val r = ServiceMain.start(List("--store", "fixture"), env, l => { lines += l; () })
      r match {
        case Left(code) => assertEquals(code, 2, v)
        case Right(run) =>
          run.server.stop()
          fail(v + " omitted: the service started")
      }
      val text = lines.mkString("\n")
      assert(text.nonEmpty, v + ": no message")
      env.foreach { case (k, x) =>
        assert(!text.contains(x), v + " omitted: the message holds the value of " + k)
      }
    }
  }

  test("CFG-4b a blank required value stops the services entry point too") {
    val v = "SCHOLARCHAIN_BUCKET_GRAPH"
    val lines = scala.collection.mutable.ListBuffer.empty[String]
    val r = ServiceMain.start(
      List("--store", "fixture"),
      fullEnv + (v -> "   "),
      l => { lines += l; () }
    )
    r match {
      case Left(code) => assertEquals(code, 2)
      case Right(run) =>
        run.server.stop()
        fail("a blank bucket started the service")
    }
  }

  test("CFG-4c no store, or a bad store, is exit 2 and the usage line") {
    List(Nil, List("--store", "nope"), List("--store")).foreach { args =>
      val lines = scala.collection.mutable.ListBuffer.empty[String]
      ServiceMain.start(args, fullEnv, l => { lines += l; () }) match {
        case Left(code) => assertEquals(code, 2, args.toString)
        case Right(run) =>
          run.server.stop()
          fail("started with " + args)
      }
      assert(lines.exists(_.startsWith("usage:")), lines.toString)
    }
  }
}
