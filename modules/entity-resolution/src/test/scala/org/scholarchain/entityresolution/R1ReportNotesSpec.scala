package org.scholarchain.entityresolution

import java.nio.file.{Files, Path}

import org.scholarchain.core._
import org.scholarchain.entityresolution.adjudication.{AdjudicationCache, CacheEntry}
import org.scholarchain.entityresolution.evaluation.Evaluation

/** Part B repair-01, P5-21 findings 6 and 8: the LLM-path report says "answers applied >= calls"
  * and shows `applied_by_shared_key` beside the calls; the evaluation report says in one line that
  * blocking recall on silver pairs is not informative by construction.
  */
class R1ReportNotesSpec extends munit.FunSuite {

  private def decision(
      l: String,
      r: String,
      outcome: MatchOutcome,
      reasons: List[String]
  ): MatchDecision =
    MatchDecision(
      1,
      StableIds.matchDecisionId(l, r, "er-policy-v1"),
      l,
      r,
      outcome,
      0.8,
      List(
        "path:llm_adjudicated",
        "candidate:sc-candidate:v1:" + l,
        "policy:er-policy-v1"
      ) ++ reasons,
      true,
      if (outcome == MatchOutcome.Accepted) Some(l) else None,
      TestData.prov(SourceType.ScholarChain, "s", l, "er-policy-v1")
    )

  private def entry(id: String, kind: String): CacheEntry =
    CacheEntry(
      "k-" + id,
      "sc-candidate:v1:" + id,
      id,
      id + "b",
      kind,
      "prompt-v1",
      "claude-haiku-5-5",
      "er-policy-v1",
      "{}",
      CacheEntry.Ok,
      "",
      "accept",
      Nil,
      0.8,
      List("NAME_COMPATIBLE"),
      "end_turn",
      10,
      5
    )

  private lazy val root: Path = TestData.tempDir("er-r1-notes")

  private def json: ujson.Obj = result._1
  private def llm: ujson.Value = result._2
  private def md: String = result._3

  private lazy val result: (ujson.Obj, ujson.Value, String) = {
    val resolveOut = root.resolve("resolve")
    // three answers applied: researcher 2 (one by a shared key), work 1 (by a shared key);
    // the cache holds the 2 entries (one call each) that the 3 answers came from
    val rOwn = decision(
      "dblp:homepages/x/ar1",
      "dblp:homepages/x/br1",
      MatchOutcome.Accepted,
      List("llm:accept", "llm_reasons:NAME_COMPATIBLE")
    )
    val rShared = decision(
      "dblp:homepages/x/ar2",
      "dblp:homepages/x/br2",
      MatchOutcome.Unresolved,
      List("llm:abstain", "llm_reasons:", "llm_shared_key_from:sc-candidate:v1:ar1")
    )
    val wShared = decision(
      "doi:10.1000/aw1",
      "doi:10.1000/bw1",
      MatchOutcome.Rejected,
      List("llm:reject", "llm_reasons:", "llm_shared_key_from:sc-candidate:v1:cw0")
    )
    TestData.writeGz(resolveOut.resolve("accepted"), List(Wire.write(rOwn)))
    TestData.writeGz(resolveOut.resolve("unresolved"), List(Wire.write(rShared)))
    TestData.writeGz(resolveOut.resolve("rejected"), List(Wire.write(wShared)))
    val cachePath = root.resolve("cache.jsonl")
    val cache = new AdjudicationCache(cachePath)
    cache.append(entry("r1", "researcher"))
    cache.append(entry("cw0", "work"))
    val labels = root.resolve("labels.csv")
    Files.writeString(labels, "candidateId,label,notes\n")
    val queue = root.resolve("queue.csv")
    Files.writeString(queue, "candidateId,kind,left_id,right_id\n")
    val out = root.resolve("out")
    val j = Evaluation
      .run(resolveOut, labels, queue, out, None, _ => "", None, None, Some(cachePath))
      .fold(e => fail(e.mkString), identity)
    (
      j,
      ujson.read(Files.readString(out.resolve("llm-path.json"))),
      Files.readString(out.resolve("evaluation.md"))
    )
  }

  test("llm-path.json counts the answers applied by a shared key beside the cache entries") {
    val r = llm("appliedInResolveRun")("researcher")
    assertEquals(r("answers").num.toInt, 2)
    assertEquals(r("appliedBySharedKey").num.toInt, 1)
    val w = llm("appliedInResolveRun")("work")
    assertEquals((w("answers").num.toInt, w("appliedBySharedKey").num.toInt), (1, 1))
    assertEquals(llm("cacheEntries")("byKind")("researcher")("answers").num.toInt, 1)
    assertEquals(llm("cacheEntries")("byKind")("work")("answers").num.toInt, 1)
  }

  test("llm-path.json says answers applied >= calls") {
    assert(llm("definition").str.contains("answers applied ≥ calls"), llm("definition").str)
    assert(llm("definition").str.contains("applied_by_shared_key"), llm("definition").str)
  }

  test("evaluation.md shows the shared-key answers next to the cache entries and the rule") {
    assert(md.contains("1 by shared key"), md)
    assert(md.contains("answers applied ≥ calls"), md)
  }

  test("evaluation.md and evaluation.json say blocking recall on silver pairs is not informative") {
    val line = "blocking recall on silver pairs is not informative by construction"
    assert(md.contains(line), md)
    assert(md.contains("J05 collapses complete groups before J06"), md)
    assert(json("blockingRecallNote").str.contains(line), json("blockingRecallNote").str)
  }
}
