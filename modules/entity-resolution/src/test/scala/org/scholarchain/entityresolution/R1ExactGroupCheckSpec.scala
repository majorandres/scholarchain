package org.scholarchain.entityresolution

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import org.scholarchain.core._
import org.scholarchain.entityresolution.evaluation.Evaluation
import org.scholarchain.entityresolution.queue.{Csv, ReviewQueue}

/** Part B repair-01, P5-20 finding 1: labeled pairs with no decision record (cluster-level checks
  * on complete exact groups) are reported as their own `exact_group_check` row. The per-path rows,
  * the "all" row and "recall among candidate pairs" count only pairs that have a decision record.
  */
class R1ExactGroupCheckSpec extends munit.FunSuite {

  // (id, kind, outcome, path, score); every row here has a decision record
  private val recorded: List[(String, String, MatchOutcome, String)] = List(
    ("rp1", "researcher", MatchOutcome.Accepted, "probabilistic"),
    ("rp2", "researcher", MatchOutcome.Rejected, "probabilistic"),
    ("rp3", "researcher", MatchOutcome.Unresolved, "probabilistic"),
    ("re1", "researcher", MatchOutcome.Accepted, "exact_id"),
    ("wp1", "work", MatchOutcome.Unresolved, "probabilistic")
  )

  // no decision record: the assignments say whether both ends share a canonical ID
  // (id, kind, same cluster)
  private val unrecorded: List[(String, String, Boolean)] = List(
    ("rx1", "researcher", true), // label match: accepted TP
    ("rx2", "researcher", true), // label non-match: accepted FP
    ("rx3", "researcher", false), // label match: unresolved
    ("wx1", "work", true), // label match
    ("wx2", "work", true) // label match
  )

  private val labels = Map(
    "rp1" -> "match",
    "rp2" -> "non-match",
    "rp3" -> "match",
    "re1" -> "match",
    "wp1" -> "match",
    "rx1" -> "match",
    "rx2" -> "non-match",
    "rx3" -> "match",
    "wx1" -> "match",
    "wx2" -> "match"
  )

  private def cid(id: String): String = "sc-candidate:v1:" + id
  private def left(id: String, kind: String): String =
    if (kind == "work") "doi:10.1000/a" + id else "dblp:homepages/x/a" + id
  private def right(id: String, kind: String): String =
    if (kind == "work") "doi:10.1000/b" + id else "dblp:homepages/x/b" + id

  private def decision(id: String, kind: String, o: MatchOutcome, path: String): MatchDecision = {
    val l = left(id, kind)
    val r = right(id, kind)
    MatchDecision(
      1,
      StableIds.matchDecisionId(l, r, "er-policy-v1"),
      l,
      r,
      o,
      0.9,
      List("path:" + path, "candidate:" + cid(id), "policy:er-policy-v1"),
      false,
      if (o == MatchOutcome.Accepted) Some(l) else None,
      TestData.prov(SourceType.ScholarChain, "s", cid(id), "er-policy-v1")
    )
  }

  private def queueCsv(rows: List[(String, String, String, String)]): String = {
    val sb = new StringBuilder(ReviewQueue.Columns.mkString(",") + "\n")
    rows.foreach { case (id, kind, l, r) =>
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

  private lazy val root: Path = TestData.tempDir("er-r1-exact")

  private lazy val json: ujson.Obj = {
    val resolveOut = root.resolve("resolve")
    def dir(name: String, o: MatchOutcome): Unit =
      TestData.writeGz(
        resolveOut.resolve(name),
        recorded.filter(_._3 == o).map(x => Wire.write(decision(x._1, x._2, x._3, x._4)))
      )
    dir("accepted", MatchOutcome.Accepted)
    dir("rejected", MatchOutcome.Rejected)
    dir("unresolved", MatchOutcome.Unresolved)
    dir("conflict", MatchOutcome.Conflict)
    def assign(id: String, canonical: String) =
      ujson.write(ujson.Obj("entityId" -> id, "canonicalId" -> canonical))
    TestData.writeGz(
      resolveOut.resolve("assignments"),
      unrecorded.flatMap { case (id, kind, same) =>
        List(
          assign(left(id, kind), "c:" + id),
          assign(right(id, kind), if (same) "c:" + id else "d:" + id)
        )
      }
    )
    val q: Path = root.resolve("queue.csv")
    Files.write(
      q,
      queueCsv(
        recorded.map(x => (x._1, x._2, left(x._1, x._2), right(x._1, x._2))) ++
          unrecorded.map(x => (x._1, x._2, left(x._1, x._2), right(x._1, x._2)))
      ).getBytes(StandardCharsets.UTF_8)
    )
    val lab = root.resolve("labels.csv")
    Files.write(
      lab,
      ("candidateId,label,notes\n" + labels
        .map { case (id, l) => cid(id) + "," + l + ",n" }
        .mkString("\n") + "\n").getBytes(StandardCharsets.UTF_8)
    )
    Evaluation
      .run(resolveOut, lab, q, root.resolve("out"), None, _ => "")
      .fold(e => fail(e.mkString), identity)
  }

  private def num(v: ujson.Value): Int = v.num.toInt

  private def checks(section: String, kind: String): ujson.Value = {
    val k = json(section)(kind)
    assert(k.obj.contains("exact_group_check"), "no exact_group_check row for " + kind)
    k("exact_group_check")
  }

  test("each kind has an exact_group_check row with its own confusion matrix and n") {
    val r = checks("resolutionBefore", "researcher")
    assertEquals(num(r("labeledPairs")), 3)
    assertEquals(num(r("confusionMatrix")("match")("ACCEPTED")), 1)
    assertEquals(num(r("confusionMatrix")("match")("UNRESOLVED")), 1)
    assertEquals(num(r("confusionMatrix")("non-match")("ACCEPTED")), 1)
    assertEquals(num(r("precisionInterval")("n")), 2)
    assertEquals(num(r("precisionInterval")("successes")), 1)
    assertEquals(num(r("recallAmongCandidatePairsInterval")("n")), 2)
    val w = checks("resolutionBefore", "work")
    assertEquals(num(w("labeledPairs")), 2)
    assertEquals(num(w("precisionInterval")("n")), 2)
    assertEquals(num(w("precisionInterval")("successes")), 2)
  }

  test("all, per-path and recall rows count only pairs with a decision record") {
    val all = json("resolutionBefore")("researcher")("all")
    assertEquals(num(all("labeledPairs")), 4) // rp1, rp2, rp3, re1
    assertEquals(num(all("confusionMatrix")("match")("ACCEPTED")), 2) // rp1, re1
    assertEquals(num(all("confusionMatrix")("non-match")("ACCEPTED")), 0)
    assertEquals(num(all("recallAmongCandidatePairsInterval")("n")), 3) // rp1, rp3, re1
    val exact = json("resolutionBefore")("researcher")("byPath")("exact_id")
    assertEquals(num(exact("labeledPairs")), 1) // re1 only
    // a work pair set with no accepted recorded candidate: precision is undefined, not tuned
    val w = json("resolutionBefore")("work")("all")
    assertEquals(num(w("labeledPairs")), 1)
    assertEquals(num(w("precisionInterval")("n")), 0)
    assertEquals(w("precision"), ujson.Null)
    assertEquals(json("resolutionBefore")("work")("byPath")("exact_id")("precision"), ujson.Null)
  }

  test("the after rows (P5-17) are split the same way") {
    val r = checks("resolutionAfter", "researcher")
    assertEquals(num(r("labeledPairs")), 3)
    assertEquals(num(json("resolutionAfter")("researcher")("all")("labeledPairs")), 4)
  }

  test("evaluation.md has the exact_group_check row, and the recall statement says recorded only") {
    json // run first
    val md = Files.readString(root.resolve("out").resolve("evaluation.md"))
    assert(md.contains("exact_group_check"), md)
    assert(json("recallStatement").str.contains("decision record"), json("recallStatement").str)
    assert(json("recallStatement").str.contains("exact_group_check"))
  }
}
