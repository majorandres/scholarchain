package org.scholarchain.rag

import org.scholarchain.core.{ClaimType, RagAuditRecord}

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.time.Instant

/** Phase 10 (P2, R-6): the audit record moved to core without changing a stored byte.
  *
  *   - The golden files in `src/test/resources/audit-golden/` hold the text that the Phase 9 code
  *     (rag's own JSON builder) produced for a fixed input: a fresh clock, the faithful scripted
  *     model, the benchmark world. They were captured BEFORE the builder was switched to
  *     `RagAuditRecord.write`. The record built now must equal them byte for byte.
  *   - The three records in `src/test/resources/audit/` are items of a real Phase 9 `ask` run
  *     (`modules/rag/target/ask-audit/tables/EvidenceBundle.jsonl`, copied unchanged). They must
  *     parse with the core reader and write back byte for byte.
  */
class AuditGoldenSpec extends munit.FunSuite {

  private val resources: Path = RT.root.resolve("modules/rag/src/test/resources")
  private val faithful = new FaithfulModel(RT.questions)

  /** A clock of its own: the latencies in the record must not depend on other tests. */
  private def freshRuntime(llm: LlmPort): Runtime = {
    var n = 0L
    val clock = RuntimeClock(
      () => { n += 3000000L; n },
      () => Instant.parse("2026-11-21T12:00:00Z")
    )
    new Runtime(
      RuntimeDeps(RT.cfg, RT.assets, llm, RT.world.graph, RT.semantic(), None, clock)
    )
  }

  private def ask(id: String, llm: LlmPort = faithful): RuntimeResult =
    freshRuntime(llm).answer(RT.question(id).question)

  private val inventedEvidence = "sc-evidence:v1:" + "ef" * 32

  private val tamperedModel = new ScriptedLlm(r =>
    if (r.stage == "planner") faithful.complete(r)
    else {
      val cs = faithful.synthesisClaims(r.user)
      Scripted.reply(
        faithful.claimsJson(
          cs :+ cs.head.copy(
            text = "She chairs a committee.",
            claimType = ClaimType.DescriptiveClaim,
            evidenceIds = List(inventedEvidence)
          ),
          Nil
        ),
        2500,
        400
      )
    }
  )

  private def golden(name: String, actual: String): Unit = {
    val p = resources.resolve("audit-golden").resolve(name + ".json")
    if (!Files.isRegularFile(p)) {
      println("GOLDEN-BEGIN " + name + "\n" + actual + "\nGOLDEN-END " + name)
      fail("missing golden file " + name + ".json")
    }
    val expected = new String(Files.readAllBytes(p), StandardCharsets.UTF_8).stripSuffix("\n")
    assertEquals(actual, expected, name)
  }

  test("golden: an answered question (MAX_TEAM_SIZE) is the same bytes as the Phase 9 code wrote") {
    golden("b06-answered", ask("b06").audit.text)
  }

  test("golden: an answer with a removed UNSUPPORTED claim is the same bytes") {
    golden("b06-unsupported", ask("b06", tamperedModel).audit.text)
  }

  test("golden: an AMBIGUOUS_RESEARCHER abstention is the same bytes") {
    golden("b40-ambiguous", ask("b40").audit.text)
  }

  test("golden: a NO_VALID_PLAN abstention is the same bytes") {
    golden("b49-no-plan", ask("b49").audit.text)
  }

  test("build returns the core record, and the text, the JSON and the hash are exactly its write") {
    val r = ask("b06")
    assertEquals(RagAuditRecord.write(r.audit.record), r.audit.text)
    assertEquals(RagAuditRecord.toJson(r.audit.record), r.audit.json)
    assertEquals(
      r.audit.sha256,
      org.scholarchain.core.Hashing.sha256Hex(r.audit.text.getBytes("UTF-8"))
    )
    assertEquals(r.audit.record.auditVersion, AuditRecords.Version)
    assertEquals(RagAuditRecord.validate(r.audit.record), Nil)
    // always written, as Phase 9 did: the optional keys are Some, never absent
    assert(r.audit.record.nameResolution.isDefined && r.audit.record.limitations.isDefined)
    assert(r.audit.record.verification.forall(_.statedClaimType.isDefined))
    assertEquals(r.audit.record.scoreComponents, None)
  }

  test("droppedByType of a truncated bundle is written sorted by key") {
    val tight = RT.cfgWith(Map("SCHOLARCHAIN_RAG_LIMITS_MAX_EVIDENCE_ITEMS" -> "2"))
    val rt = new Runtime(
      RuntimeDeps(tight, RT.assets, faithful, RT.world.graph, RT.semantic(tight), None, RT.Clock)
    )
    val r = rt.answer(RT.question("b06").question)
    val t = r.audit.json("truncation")
    val keys = t("droppedByType").obj.keys.toList
    assert(keys.nonEmpty, t.toString)
    assertEquals(keys, keys.sorted)
  }

  // ---------------------------------------------------------------- real Phase 9 records

  private def bundleJsonOf(file: String): (String, String) = {
    val line = new String(
      Files.readAllBytes(resources.resolve("audit").resolve(file)),
      StandardCharsets.UTF_8
    ).linesIterator.next()
    val item = ujson.read(line)
    (item("bundle_json")("S").str, item("sha256")("S").str)
  }

  for (
    file <- List(
      "phase9-abstain-old.jsonl",
      "phase9-ambiguous-new.jsonl",
      "phase9-answered-new.jsonl"
    )
  )
    test(
      "a Phase 9 record (" + file + ") parses with the core reader and writes back byte for byte"
    ) {
      val (text, stored) = bundleJsonOf(file)
      val rec = RagAuditRecord.parse(text) match {
        case Right(r) => r
        case Left(es) => fail("does not parse: " + es.mkString("; "))
      }
      assertEquals(RagAuditRecord.validate(rec), Nil)
      assertEquals(RagAuditRecord.write(rec), text)
      assertEquals(org.scholarchain.core.Hashing.sha256Hex(text.getBytes("UTF-8")), stored)
    }
}
