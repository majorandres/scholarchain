package org.scholarchain.entityresolution

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import org.scholarchain.core._
import org.scholarchain.entityresolution.cli.Main
import org.scholarchain.entityresolution.evaluation.{Corrections, Evaluation, Wilson}
import org.scholarchain.entityresolution.policy.Policy
import org.scholarchain.entityresolution.queue.Csv

/** P5-17 and P5-19: label corrections validated fail-closed, the corrected labels in a separate
  * file, before and after side by side, Wilson intervals, and the LLM-path report. Synthetic
  * fixtures only; the real `gold/` is never read or written.
  */
class EvaluateCorrectionsSpec extends munit.FunSuite {

  private def cid(id: String): String = "sc-candidate:v1:" + id
  private val Pre = "sc-candidate:v1:"

  private def resource(name: String): Array[Byte] = {
    val in = getClass.getClassLoader.getResourceAsStream("evalv2/" + name)
    try in.readAllBytes()
    finally in.close()
  }

  private def decision(
      id: String,
      pre: String,
      o: MatchOutcome,
      path: String,
      extra: List[String],
      score: Option[Double]
  ): MatchDecision =
    MatchDecision(
      1,
      StableIds.matchDecisionId(pre + "l", pre + "r", "er-policy-v2"),
      pre + "l",
      pre + "r",
      o,
      0.9,
      List("path:" + path, "candidate:" + cid(id), "policy:er-policy-v2") ++ extra ++
        score.map("score:" + _).toList,
      path == "llm_adjudicated",
      if (o == MatchOutcome.Accepted) Some(pre + "l") else None,
      TestData.prov(SourceType.ScholarChain, "s", cid(id), "er-policy-v2")
    )

  private val decisions =
    List(
      (
        "a1",
        "dblp:homepages/x/a1",
        MatchOutcome.Rejected,
        "exact_id",
        List("id_differs:orcid"),
        None
      ),
      (
        "a2",
        "dblp:homepages/x/a2",
        MatchOutcome.Rejected,
        "exact_id",
        List("id_differs:orcid"),
        None
      ),
      ("a3", "dblp:homepages/x/a3", MatchOutcome.Rejected, "probabilistic", Nil, Some(0.2)),
      ("a4", "dblp:homepages/x/a4", MatchOutcome.Accepted, "probabilistic", Nil, Some(0.95)),
      ("a5", "dblp:homepages/x/a5", MatchOutcome.Accepted, "probabilistic", Nil, Some(0.93)),
      (
        "a6",
        "dblp:homepages/x/a6",
        MatchOutcome.Unresolved,
        "llm_adjudicated",
        List("llm:abstain", "llm_reasons:INSUFFICIENT_EVIDENCE"),
        Some(0.6)
      ),
      (
        "a7",
        "dblp:homepages/x/a7",
        MatchOutcome.Unresolved,
        "llm_adjudicated",
        List("llm:invalid_response", "llm_detail:cited_field_not_in_input: left.x"),
        Some(0.6)
      ),
      ("w1", "doi:10.1000/w1", MatchOutcome.Accepted, "exact_id", Nil, None),
      ("w2", "doi:10.1000/w2", MatchOutcome.Rejected, "exact_id", List("id_differs:doi"), None),
      ("w4", "doi:10.1000/w4", MatchOutcome.Rejected, "probabilistic", Nil, Some(0.1))
    )

  /** (a directory with `gold/` copies, the resolve output) */
  private lazy val fixture: (Path, Path) = {
    val root = TestData.tempDir("er-corr")
    val gold = Files.createDirectories(root.resolve("er").resolve("gold"))
    List("labels-v2.csv", "review-queue-v2.csv", "review-queue-v2-features.csv").foreach(n =>
      Files.write(gold.resolve(n), resource(n))
    )
    val out = root.resolve("resolve")
    List("Accepted", "Rejected", "Unresolved", "Conflict").foreach { n =>
      TestData.writeGz(
        out.resolve(n.toLowerCase),
        decisions
          .filter(_._3.wire.equalsIgnoreCase(n))
          .map(d => Wire.write(decision(d._1, d._2, d._3, d._4, d._5, d._6)))
      )
    }
    TestData.writeGz(out.resolve("assignments"), Nil)
    (root.resolve("er"), out)
  }

  private def gold: Path = fixture._1.resolve("gold")
  private def labels: Path = gold.resolve("labels-v2.csv")
  private def queue: Path = gold.resolve("review-queue-v2.csv")

  private def corrections(body: String): Path = {
    val p = Files.createTempFile(TestData.tempDir("er-corr-file"), "c", ".csv")
    Files.write(
      p,
      ("candidateId,old_label,new_label,date,justification\n" + body).getBytes(
        StandardCharsets.UTF_8
      )
    )
    p
  }

  private def frozen = Evaluation.readLabels(labels).fold(e => fail(e.mkString), identity)

  private def run(out: Path, corr: Option[Path], cache: Option[Path] = None): ujson.Obj =
    Evaluation
      .run(fixture._2, labels, queue, out, None, _ => "", None, corr, cache)
      .fold(e => fail(e.mkString), identity)

  // ----- Wilson -----

  test("Wilson intervals match known values") {
    val z2 = Wilson.Z * Wilson.Z
    val (l5, u5) = Wilson.interval(5, 10).get
    assertEqualsDouble(l5, 0.2366, 1e-3)
    assertEqualsDouble(u5, 0.7634, 1e-3)
    // closed forms at the edges: 0 of n gives [0, z2/(n+z2)], n of n gives [n/(n+z2), 1]
    val (l0, u0) = Wilson.interval(0, 10).get
    assertEqualsDouble(l0, 0.0, 1e-12)
    assertEqualsDouble(u0, z2 / (10 + z2), 1e-9)
    assertEqualsDouble(u0, 0.2775, 1e-3)
    val (l10, u10) = Wilson.interval(10, 10).get
    assertEqualsDouble(l10, 10 / (10 + z2), 1e-9)
    assertEqualsDouble(u10, 1.0, 1e-12)
    // 80 of 100: the interval holds the point value and is narrower than at n = 10
    val (l8, u8) = Wilson.interval(80, 100).get
    assertEqualsDouble(l8, 0.7112, 2e-3)
    assertEqualsDouble(u8, 0.8666, 2e-3)
  }

  test("an empty denominator is undefined, never NaN") {
    assertEquals(Wilson.interval(0, 0), None)
    val j = Wilson.json(0, 0)
    assertEquals(j("defined").bool, false)
    assertEquals(j("lower"), ujson.Null)
    assertEquals(j("upper"), ujson.Null)
    assertEquals(j("n").num.toInt, 0)
    assert(!ujson.write(j).contains("NaN"))
    assertEquals(Wilson.text(0, 0), "undefined (n=0)")
    // small-sample flag at the cutoff
    assertEquals(Wilson.json(5, Wilson.SmallN - 1)("smallSample").bool, true)
    assertEquals(Wilson.json(5, Wilson.SmallN)("smallSample").bool, false)
  }

  test("metrics JSON carries n and the interval for each precision and recall") {
    val j = run(TestData.tempDir("er-corr-o1"), None)
    val all = j("resolution")("researcher")("all")
    // a4 and a5 accepted: n = 2 for precision; labeled researcher matches a1 and a4: n = 2
    assertEquals(all("precisionInterval")("n").num.toInt, 2)
    assertEquals(all("recallAmongCandidatePairsInterval")("n").num.toInt, 2)
    assertEquals(all("precisionInterval")("smallSample").bool, true)
    // a path with no accepted pair has an undefined precision interval
    val llm = j("resolution")("researcher")("byPath")("llm_adjudicated")
    assertEquals(llm("precisionInterval")("defined").bool, false)
    assert(!ujson.write(j).contains("NaN"))
  }

  // ----- corrections -----

  test("zero corrections: a missing file is reported, and after equals before") {
    val out = TestData.tempDir("er-corr-o2")
    val missing = Some(gold.resolve("label-corrections-v2.csv"))
    assert(!Files.exists(missing.get))
    val j = run(out, missing)
    assertEquals(j("correctionsApplied").num.toInt, 0)
    assertEquals(j("afterEqualsBefore").bool, true)
    assertEquals(ujson.write(j("resolutionAfter")), ujson.write(j("resolutionBefore")))
    val md = Files.readString(out.resolve("evaluation.md"))
    assert(md.contains("Corrections applied: 0"), md)
    assert(md.contains("every `after` value below equals its `before` value"))
    val rows = Csv.parse(Files.readString(out.resolve("labels-v2-corrected.csv")))
    assertEquals(rows.head, List("candidateId", "label", "notes", "corrected"))
    assert(rows.tail.forall(_.last == "false"))
    assertEquals(rows.tail.size, 11)
  }

  test("a valid correction changes the after results only, and goes to the corrected file") {
    val before = Files.readAllBytes(labels)
    val c = corrections(
      cid(
        "a5"
      ) + ",non-match,match,2026-11-18,\"the two records share the same ORCID in the source record, see DBLP page\"\n" +
        cid("a6") + ",unsure,non-match,2026-11-18,affiliation differs in the source records\n"
    )
    val out = TestData.tempDir("er-corr-o3")
    val j = run(out, Some(c))
    assertEquals(j("correctionsApplied").num.toInt, 2)
    assertEquals(j("afterEqualsBefore").bool, false)
    val b = j("resolutionBefore")("researcher")("all")
    val a = j("resolutionAfter")("researcher")("all")
    // before: a4 tp, a5 fp -> precision 0.5. after: a5 is a match -> precision 1.0
    assertEquals(b("precision").num, 0.5)
    assertEquals(a("precision").num, 1.0)
    // a6 was unsure (left out) and is now a labeled non-match left UNRESOLVED
    assertEquals(b("labeledPairs").num.toInt, 5)
    assertEquals(a("labeledPairs").num.toInt, 6)
    assertEquals(j("resolution")("researcher")("all")("precision").num, 0.5)
    // the corrected file flags exactly the two rows; the frozen file is byte-identical
    val rows = Csv.parse(Files.readString(out.resolve("labels-v2-corrected.csv")))
    val flagged = rows.tail.filter(_.last == "true").map(_.head).toSet
    assertEquals(flagged, Set(cid("a5"), cid("a6")))
    assertEquals(rows.tail.find(_.head == cid("a5")).get(1), "match")
    assert(java.util.Arrays.equals(before, Files.readAllBytes(labels)))
    assert(!Files.exists(gold.resolve("labels-v2-corrected.csv")))
    assert(Files.exists(out.resolve("false-positives-corrected.csv")))
    val md = Files.readString(out.resolve("evaluation.md"))
    assert(md.contains("Corrections applied: 2"))
    assert(md.contains("| precision |"))
  }

  private def refused(body: String, needle: String): Unit = {
    val c = corrections(body)
    val out = TestData.tempDir("er-corr-bad").resolve("out")
    val r = Corrections.read(c, frozen)
    assert(r.isLeft, body)
    assert(r.left.toOption.get.exists(_.contains(needle)), r.toString)
    // the evaluation refuses too, and writes nothing
    val e = Evaluation.run(fixture._2, labels, queue, out, None, _ => "", None, Some(c), None)
    assert(e.isLeft)
    assert(!Files.exists(out), "nothing is written for " + needle)
  }

  test("every bad corrections file is refused and nothing is written") {
    refused("sc-candidate:v1:nope,match,non-match,2026-11-18,why\n", "unknown candidateId")
    refused(cid("a5") + ",match,match,2026-11-18,why\n", "differs from the frozen label")
    refused(cid("a5") + ",non-match,maybe,2026-11-18,why\n", "is not match, non-match or unsure")
    refused(cid("a5") + ",non-match,match,18/11/2026,why\n", "is not YYYY-MM-DD")
    refused(cid("a5") + ",non-match,match,2026-13-45,why\n", "is not YYYY-MM-DD")
    refused(cid("a5") + ",non-match,match,2026-11-18,\n", "empty justification")
    refused(cid("a5") + ",non-match,match,2026-11-18,   \n", "empty justification")
    refused(cid("a5") + ",non-match,non-match,2026-11-18,why\n", "no-op")
    refused(
      cid("a5") + ",non-match,match,2026-11-18,why\n" + cid(
        "a5"
      ) + ",non-match,unsure,2026-11-18,why\n",
      "duplicate correction"
    )
  }

  test("a corrections file with a wrong header is refused") {
    val p = Files.createTempFile(TestData.tempDir("er-corr-hdr"), "c", ".csv")
    Files.write(p, "candidateId,label\n".getBytes(StandardCharsets.UTF_8))
    assert(Corrections.read(p, frozen).isLeft)
  }

  test("the corrections default follows the policy version; --corrections overrides") {
    val v2 = Policy.loadResource(Policy.resourceFor("er-policy-v2"))
    val v1 = Policy.loadResource(Policy.resourceFor("er-policy-v1"))
    val er = fixture._1
    assertEquals(
      Main.correctionsPath(Main.parse(Nil), v2, er),
      (er.resolve("gold").resolve("label-corrections-v2.csv"), false)
    )
    assertEquals(
      Main.correctionsPath(Main.parse(Nil), v1, er)._1.getFileName.toString,
      "label-corrections-v1.csv"
    )
    assertEquals(
      Main.correctionsPath(Main.parse(List("--corrections", "x.csv")), v2, er),
      (java.nio.file.Paths.get("x.csv"), true)
    )
  }

  test("the command line exits with a refusal (code 2 path) on a bad corrections file") {
    val bad = corrections("sc-candidate:v1:nope,match,non-match,2026-11-18,why\n")
    val out = TestData.tempDir("er-corr-cli").resolve("out")
    val args = List(
      "evaluate",
      "--resolve-out",
      fixture._2.toString,
      "--labels",
      labels.toString,
      "--queue",
      queue.toString,
      "--corrections",
      bad.toString,
      "--out",
      out.toString
    )
    val e = intercept[Main.Refused](Main.run(args, Map.empty))
    assert(e.reasons.exists(_.contains("unknown candidateId")), e.reasons.toString)
    assert(!Files.exists(out))
    val missing = intercept[Main.Refused](
      Main.run(args.dropRight(4) ++ List("--corrections", "/nonexistent/c.csv"), Map.empty)
    )
    assert(missing.reasons.exists(_.contains("no corrections file")))
  }

  // ----- the LLM path -----

  test("the LLM-path report gives the abstention rate and the reasons for each kind") {
    val out = TestData.tempDir("er-corr-llm")
    val j = run(out, None)
    val r = j("llmPath")("appliedInResolveRun")("researcher")
    assertEquals(r("answers").num.toInt, 2)
    assertEquals(r("abstainOrInvalid").num.toInt, 2)
    assertEquals(r("abstentionRate").num, 1.0)
    assertEquals(r("abstainReasonCodes")("INSUFFICIENT_EVIDENCE").num.toInt, 1)
    assertEquals(r("invalidReasons")("cited_field_not_in_input").num.toInt, 1)
    // no LLM answer for works; the rate is null, not NaN
    assertEquals(j("llmPath")("appliedInResolveRun")("work")("abstentionRate"), ujson.Null)
    assertEquals(j("llmPath")("cacheEntries")("present").bool, false)
    assert(Files.exists(out.resolve("llm-path.json")))
    assert(Files.readString(out.resolve("evaluation.md")).contains("LLM path"))
  }
}
