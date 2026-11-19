package org.scholarchain.entityresolution

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import org.scholarchain.core._
import org.scholarchain.entityresolution.evaluation.{Evaluation, LabelRow}
import org.scholarchain.entityresolution.queue.{Csv, ReviewQueue}

import TestData.World

class EvaluationSpec extends munit.FunSuite {

  private final case class Row(
      id: String,
      kind: String,
      outcome: MatchOutcome,
      path: String,
      score: Option[Double]
  )

  private val rows = List(
    Row("r01", "researcher", MatchOutcome.Accepted, "exact_id", None),
    Row("r02", "researcher", MatchOutcome.Accepted, "probabilistic", Some(0.95)),
    Row("r03", "researcher", MatchOutcome.Accepted, "probabilistic", Some(0.92)),
    Row("r04", "researcher", MatchOutcome.Rejected, "probabilistic", Some(0.30)),
    Row("r05", "researcher", MatchOutcome.Rejected, "probabilistic", Some(0.10)),
    Row("r06", "researcher", MatchOutcome.Unresolved, "probabilistic", Some(0.60)),
    Row("r07", "researcher", MatchOutcome.Conflict, "exact_id", None),
    Row("r08", "researcher", MatchOutcome.Accepted, "probabilistic", Some(0.99)),
    Row("r09", "researcher", MatchOutcome.Accepted, "llm_adjudicated", Some(0.70)),
    Row("r10", "researcher", MatchOutcome.Rejected, "llm_adjudicated", Some(0.65)),
    Row("r11", "researcher", MatchOutcome.Accepted, "deterministic_bibliographic", None),
    Row("r12", "researcher", MatchOutcome.Accepted, "deterministic_bibliographic", None),
    Row("w01", "work", MatchOutcome.Accepted, "exact_id", None),
    Row("w02", "work", MatchOutcome.Accepted, "probabilistic", Some(0.91)),
    Row("w03", "work", MatchOutcome.Accepted, "probabilistic", Some(0.97)),
    Row("w04", "work", MatchOutcome.Rejected, "probabilistic", Some(0.20)),
    Row("w05", "work", MatchOutcome.Unresolved, "probabilistic", Some(0.70))
  )

  private def cid(id: String): String = "sc-candidate:v1:" + id
  private def left(r: Row): String =
    if (r.kind == "work") "doi:10.1000/a" + r.id else "dblp:homepages/x/a" + r.id
  private def right(r: Row): String =
    if (r.kind == "work") "doi:10.1000/b" + r.id else "dblp:homepages/x/b" + r.id

  private def decision(r: Row): MatchDecision = {
    val l = left(r)
    val rr = right(r)
    MatchDecision(
      1,
      StableIds.matchDecisionId(l, rr, "er-policy-v1"),
      l,
      rr,
      r.outcome,
      0.9,
      List("path:" + r.path, "candidate:" + cid(r.id), "policy:er-policy-v1") ++ r.score
        .map("score:" + _)
        .toList,
      r.path == "llm_adjudicated",
      if (r.outcome == MatchOutcome.Accepted) Some(l) else None,
      TestData.prov(SourceType.ScholarChain, "s", cid(r.id), "er-policy-v1")
    )
  }

  private def queueCsv(ids: List[(String, String, String, String)]): String = {
    val sb = new StringBuilder(ReviewQueue.Columns.mkString(",") + "\n")
    ids.foreach { case (id, kind, l, r) =>
      val m = Map(
        "candidateId" -> cid(id),
        "kind" -> kind,
        "left_id" -> l,
        "right_id" -> r,
        "left_source_record_id" -> ("L" + id),
        "right_source_record_id" -> ("R" + id),
        "left_name" -> "A Name",
        "right_name" -> "B Name",
        "left_links" -> "https://dblp.org/rec/L",
        "right_links" -> "https://openalex.org/R"
      )
      sb.append(ReviewQueue.Columns.map(c => Csv.quote(m.getOrElse(c, ""))).mkString(","))
        .append('\n')
    }
    sb.toString
  }

  private lazy val setup: (Path, Path, Path) = {
    val root = TestData.tempDir("er-eval")
    val resolveOut = root.resolve("resolve")
    def dir(name: String, ds: List[MatchDecision]): Unit =
      TestData.writeGz(resolveOut.resolve(name), ds.map(Wire.write(_)))
    val withDecision = rows.filter(_.id != "x01")
    dir("accepted", withDecision.filter(_.outcome == MatchOutcome.Accepted).map(decision))
    dir("rejected", withDecision.filter(_.outcome == MatchOutcome.Rejected).map(decision))
    dir("unresolved", withDecision.filter(_.outcome == MatchOutcome.Unresolved).map(decision))
    dir("conflict", withDecision.filter(_.outcome == MatchOutcome.Conflict).map(decision))
    // x01 is an exact-group pair with no decision record: the assignments put both ends in one cluster
    val l = "dblp:homepages/x/ax01"
    val r = "dblp:homepages/x/bx01"
    def assign(id: String) =
      ujson.write(ujson.Obj("entityId" -> id, "canonicalId" -> "dblp:homepages/x/ax01"))
    TestData.writeGz(resolveOut.resolve("assignments"), List(assign(l), assign(r)))
    val q = root.resolve("queue.csv")
    Files.write(
      q,
      queueCsv(
        rows.map(x => (x.id, x.kind, left(x), right(x))) :+ ("x01", "researcher", l, r)
      ).getBytes(StandardCharsets.UTF_8)
    )
    val labels = root.resolve("labels.csv")
    val in = getClass.getClassLoader.getResourceAsStream("eval/labels-synthetic.csv")
    Files.write(
      labels,
      try in.readAllBytes()
      finally in.close()
    )
    (resolveOut, q, labels)
  }

  private lazy val out = TestData.tempDir("er-eval-out")
  private lazy val json: ujson.Obj = {
    val (resolveOut, q, labels) = setup
    Evaluation.run(resolveOut, labels, q, out, None, _ => "").fold(e => fail(e.mkString), identity)
  }

  private def m(kind: String, path: Option[String] = None): ujson.Value =
    path.fold(json("resolution")(kind)("all"))(p => json("resolution")(kind)("byPath")(p))

  test("labels are read from csv, quotes included, and unsure is counted apart") {
    val ls = Evaluation.readLabels(setup._3).fold(e => fail(e.mkString), identity)
    assertEquals(ls.size, 18)
    assertEquals(ls.count(_.label == "unsure"), 1)
    assertEquals(ls.find(_.candidateId.endsWith("r11")).get.notes, "synthetic, comma in notes")
    assertEquals(json("unsureLeftOut").num.toInt, 1)
    assertEquals(json("labeledPairsUsed").num.toInt, 17)
  }

  test("researcher resolution: precision, recall, F1, coverage and the confusion matrix") {
    val all = m("researcher")
    // P5-20: x01 has no decision record, so it is in exact_group_check only, not in "all"
    assertEquals(all("labeledPairs").num.toInt, 11)
    assertEquals(all("precision").num, 4.0 / 6)
    assertEquals(all("recallAmongCandidatePairs").num, 4.0 / 6)
    assert(math.abs(all("f1").num - 4.0 / 6) < 1e-12)
    assertEquals(all("coverage").num, 10.0 / 11)
    val grp = json("resolution")("researcher")("exact_group_check")
    assertEquals(grp("labeledPairs").num.toInt, 1)
    assertEquals(grp("confusionMatrix")("match")("ACCEPTED").num.toInt, 1)
    val cm = all("confusionMatrix")
    assertEquals(cm("match")("ACCEPTED").num.toInt, 4)
    assertEquals(cm("match")("REJECTED").num.toInt, 1)
    assertEquals(cm("match")("UNRESOLVED").num.toInt, 1)
    assertEquals(cm("non-match")("ACCEPTED").num.toInt, 2)
    assertEquals(cm("non-match")("REJECTED").num.toInt, 2)
    assertEquals(cm("non-match")("CONFLICT").num.toInt, 1)
  }

  test("work resolution is reported apart from researcher resolution") {
    val all = m("work")
    assertEquals(all("labeledPairs").num.toInt, 5)
    assertEquals(all("precision").num, 2.0 / 3)
    assertEquals(all("recallAmongCandidatePairs").num, 2.0 / 3)
    assertNotEquals(all("coverage").num, m("researcher")("coverage").num)
    assertEquals(
      json("resolution")("work")("exact_group_check")("labeledPairs").num.toInt,
      0
    )
  }

  test("metrics by match path: exact, deterministic, probabilistic and LLM-adjudicated") {
    val ex = m("researcher", Some("exact_id"))
    assertEquals(
      (ex("labeledPairs").num.toInt, ex("precision").num, ex("recallAmongCandidatePairs").num),
      (2, 1.0, 1.0) // r01 and r07; x01 has no decision record (exact_group_check)
    )
    val det = m("researcher", Some("deterministic_bibliographic"))
    assertEquals((det("precision").num, det("recallAmongCandidatePairs").num), (0.5, 1.0))
    val prob = m("researcher", Some("probabilistic"))
    assertEquals(prob("labeledPairs").num.toInt, 5)
    assertEquals(prob("precision").num, 0.5)
    assertEquals(prob("recallAmongCandidatePairs").num, 1.0 / 3)
    val llm = m("researcher", Some("llm_adjudicated"))
    assertEquals(
      (llm("precision").num, llm("recallAmongCandidatePairs").num, llm("coverage").num),
      (1.0, 1.0, 1.0)
    )
    assertEquals(m("work", Some("probabilistic"))("labeledPairs").num.toInt, 4)
  }

  test("an empty denominator is null, never zero") {
    val e = Evaluation.metrics(Nil)
    assertEquals(
      (e.precision, e.recallAmongCandidatePairs, e.f1, e.coverage),
      (None, None, None, None)
    )
    assertEquals(m("work", Some("deterministic_bibliographic"))("precision"), ujson.Null)
  }

  test("false positives and false negatives are listed with their source record IDs") {
    json
    val fp = Csv.parse(Files.readString(out.resolve("false-positives.csv")))
    val fn = Csv.parse(Files.readString(out.resolve("false-negatives.csv")))
    assertEquals(fp.tail.map(_.head).toSet, Set(cid("r03"), cid("r11"), cid("w02")))
    assertEquals(fn.tail.map(_.head).toSet, Set(cid("r04"), cid("r06"), cid("w05")))
    val h = fp.head
    val r03 = h.zip(fp.tail.find(_.head == cid("r03")).get).toMap
    assertEquals((r03("left_source_record_id"), r03("right_source_record_id")), ("Lr03", "Rr03"))
    assertEquals(json("falsePositives").num.toInt, 3)
    assertEquals(json("falseNegatives").num.toInt, 3)
  }

  test(
    "the threshold sensitivity table covers accept and reject from 0.05 to 0.95 in steps of 0.05"
  ) {
    json
    assertEquals(Evaluation.Grid.size, 19)
    assertEquals(Evaluation.Grid.head, 0.05)
    assertEquals(Evaluation.Grid.last, 0.95)
    val t = Csv.parse(Files.readString(out.resolve("threshold-sensitivity-researcher.csv")))
    assertEquals(t.tail.size, 171) // every pair of a reject threshold below an accept threshold
    assert(t.tail.forall(r => r(1).toDouble < r(0).toDouble))
    val at = t.tail.find(r => r(0) == "0.90" && r(1) == "0.40").get
    // scored researcher pairs: r02 .95 r03 .92 r04 .30 r05 .10 r06 .60 r09 .70 r10 .65
    assertEquals(at(3).toInt, 1) // tp
    assertEquals(at(4).toInt, 1) // fp
    assertEquals(at(5).toDouble, 0.5)
    assertEquals(at(8).toDouble, 4.0 / 7)
    // a lower accept threshold accepts more
    val low = t.tail.find(r => r(0) == "0.65" && r(1) == "0.40").get
    assert(low(3).toInt >= at(3).toInt && low(4).toInt >= at(4).toInt)
  }

  test("an exact-group pair without a decision record is read from the assignments") {
    val (resolveOut, q, labels) = setup
    val ls = Evaluation.readLabels(labels).fold(e => fail(e.mkString), identity)
    val queue = Evaluation.readQueue(q).fold(e => fail(e.mkString), identity)
    val (judged, _) = Evaluation.judge(resolveOut, ls, queue)
    val x = judged.find(_.candidateId == cid("x01")).get
    assertEquals((x.outcome, x.path, x.decisionFound), ("ACCEPTED", "exact_id", false))
  }

  test("bad labels, duplicates and labels for unknown pairs are refused") {
    val dir = TestData.tempDir("er-eval-bad")
    def labels(body: String): Path = {
      val p = Files.createTempFile(dir, "l", ".csv")
      Files.write(p, ("candidateId,label,notes\n" + body).getBytes(StandardCharsets.UTF_8))
      p
    }
    assert(Evaluation.readLabels(labels("a,maybe,\n")).isLeft)
    assert(Evaluation.readLabels(labels("a,match,\na,match,\n")).isLeft)
    val noHeader = Files.createTempFile(dir, "n", ".csv")
    Files.write(noHeader, "a,match\n".getBytes(StandardCharsets.UTF_8))
    assert(Evaluation.readLabels(noHeader).isLeft)
    val (resolveOut, q, _) = setup
    val unknown = labels("sc-candidate:v1:nope,match,\n")
    assert(
      Evaluation.run(resolveOut, unknown, q, TestData.tempDir("er-eval-o2"), None, _ => "").isLeft
    )
  }

  test(
    "blocking recall on silver pairs: the share of ORCID or DOI pairs that blocking put together"
  ) {
    val src: String => String =
      id => World.allWorks.find(_.workId == id).map(_.provenance.sourceDataset.wire).getOrElse("")
    val none = Evaluation.blockingRecall(World.build(TestData.tempDir("er-silver1")), src)
    assertEquals(none("doi")("silverPairs").num.toInt, 3)
    assertEquals(none("doi")("inCandidateSet").num.toInt, 0)
    assertEquals(none("doi")("share").num, 0.0)
    assertEquals(none("orcid")("share"), ujson.Null)
    val one = TestData.writeChain(
      TestData.tempDir("er-silver2"),
      World.allMentions.map(_.record),
      World.allWorks,
      matches = World.groups,
      candidates = List(TestData.candidate(World.wD1.workId, World.wC1.workId, "wk", Map.empty))
    )
    val got = Evaluation.blockingRecall(one, src)
    assertEquals(got("doi")("inCandidateSet").num.toInt, 1)
    assertEquals(got("doi")("share").num, 1.0 / 3)
  }

  test("the label rows type is plain data") {
    assertEquals(LabelRow("a", "match", "n").label, "match")
  }
}
