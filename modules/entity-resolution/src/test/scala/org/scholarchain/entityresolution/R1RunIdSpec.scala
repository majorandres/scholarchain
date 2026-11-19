package org.scholarchain.entityresolution

import java.nio.file.{Files, Path}

import org.scholarchain.entityresolution.adjudication._
import org.scholarchain.entityresolution.cli.Main
import org.scholarchain.entityresolution.load.{Details, Tables}
import org.scholarchain.entityresolution.model.{Counters, PairKind}

import TestData.World

/** Part B repair-01, P5-20 finding 2: a run with an adjudication cache does not share a run ID with
  * a run without it, two caches give two run IDs, and summary.json records the cache and the chain
  * inputs that were read. All through the command line.
  */
class R1RunIdSpec extends munit.FunSuite {

  private val chain = World.build(TestData.tempDir("er-r1-runid-chain"))
  private val chainRoot = chain.j04.get.getParent.getParent.getParent
  private val env = Map("SCHOLARCHAIN_ER_POLICY_VERSION" -> "er-policy-v1")

  private def resolveCli(extra: List[String]): ujson.Value = {
    val out = TestData.tempDir("er-r1-runid-out").resolve("run")
    val code = Main.run(
      List("resolve", "--chain-root", chainRoot.toString, "--out", out.toString) ++ extra,
      env
    )
    assertEquals(code, 0)
    ujson.read(Files.readString(out.resolve("summary.json")))
  }

  /** A cache with one entry, written by the adjudicator with a fake client. */
  private def cacheWithOneEntry(): Path = {
    val band = World.candidates(4)
    val mentions = Tables.loadMentions(chain.mentionDirs, new Counters)
    val details = Details.load(chain, Set(band.leftId, band.rightId), mentions)
    val input = AdjInput.build(
      PairKind.Researcher,
      details(band.leftId),
      details(band.rightId),
      band.features
    )
    val ok =
      """{"decision":"accept","citedFields":["left.name"],"confidence":0.8,"reasonCodes":["NAME_COMPATIBLE"]}"""
    val path = TestData.tempDir("er-r1-cache").resolve("c.jsonl")
    val cfg =
      AdjConfig("claude-haiku-5-5", "low", "prompt-v1", "er-policy-v1", 10, 100000L, 300, None)
    new Adjudicator(
      new FakeClient(List(Right(ClientReply(ok, "end_turn", 1, 1)))),
      new AdjudicationCache(path),
      cfg,
      "p"
    ).run(List(Prepared(band, PairKind.Researcher, input)))
    path
  }

  private def emptyCache(): Path = {
    val p = TestData.tempDir("er-r1-cache-empty").resolve("c.jsonl")
    Files.write(p, Array.emptyByteArray)
    p
  }

  test("the same chain with and without a cache gives different run IDs") {
    val without = resolveCli(Nil)("runId").str
    val withCache = resolveCli(List("--adjudications", cacheWithOneEntry().toString))("runId").str
    assertNotEquals(without, withCache)
  }

  test("without a cache the run ID is the same as before (reproducible)") {
    val a = resolveCli(Nil)("runId").str
    val b = resolveCli(Nil)("runId").str
    assertEquals(a, b)
    val expected = org.scholarchain.entityresolution.resolve.Resolver
      .deriveRunId(chain, "er-policy-v1", "prompt-v1")
    assertEquals(a, expected)
  }

  test("two different caches give different run IDs; the same cache gives the same one") {
    val one = cacheWithOneEntry()
    val a = resolveCli(List("--adjudications", one.toString))("runId").str
    val b = resolveCli(List("--adjudications", emptyCache().toString))("runId").str
    val a2 = resolveCli(List("--adjudications", one.toString))("runId").str
    assertNotEquals(a, b)
    assertEquals(a, a2)
  }

  test("summary.json records the cache path, sha256 and entry count, and the chain inputs") {
    val cache = cacheWithOneEntry()
    val s = resolveCli(List("--adjudications", cache.toString))
    val c = s("adjudicationCache")
    assertEquals(c("used").bool, true)
    assertEquals(c("path").str, cache.toString)
    assertEquals(c("entries").num.toInt, 1)
    val sha = java.security.MessageDigest
      .getInstance("SHA-256")
      .digest(Files.readAllBytes(cache))
      .map("%02x".format(_))
      .mkString
    assertEquals(c("sha256").str, sha)
    val inputs = s("chainInputs")
    assert(inputs("j04").arr.nonEmpty && inputs("j06").arr.nonEmpty && inputs("j01").arr.nonEmpty)
    assertEquals(inputs("j06").arr.head.str, chain.j06.get.toString)
  }

  test("summary.json says no cache when none was given") {
    val s = resolveCli(Nil)
    assertEquals(s("adjudicationCache")("used").bool, false)
    assert(!s("adjudicationCache").obj.contains("sha256"))
  }

  test("an explicit --run-id still works") {
    val id = "sc-run:v1:" + ("ab" * 32)
    assertEquals(resolveCli(List("--run-id", id))("runId").str, id)
  }
}
