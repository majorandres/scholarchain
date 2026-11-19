package org.scholarchain.entityresolution

import java.nio.file.{Files, Path}

import org.scholarchain.core._
import org.scholarchain.entityresolution.cli.Main
import org.scholarchain.entityresolution.evaluation.Evaluation
import org.scholarchain.entityresolution.policy.Policy
import org.scholarchain.entityresolution.queue.Csv

/** Part B: `evaluate` under policy v2 reads `labels-v2.csv`, `review-queue-v2.csv` and
  * `review-queue-v2-features.csv` (P5-8), reports exact-path REJECTED apart from scored REJECTED
  * (P5-4) and counts the `unsure` labels left out, for each entity kind. The adjudication cache is
  * named for the policy version (E10). Small synthetic fixtures only.
  */
class EvaluateV2Spec extends munit.FunSuite {

  private def cid(id: String): String = "sc-candidate:v1:" + id

  private def resource(name: String): Array[Byte] = {
    val in = getClass.getClassLoader.getResourceAsStream("evalv2/" + name)
    try in.readAllBytes()
    finally in.close()
  }

  // id, outcome, path, extra reasons, score
  private val decisions
      : List[(String, String, MatchOutcome, String, List[String], Option[Double])] =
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
      ("w1", "doi:10.1000/w1", MatchOutcome.Accepted, "exact_id", Nil, None),
      ("w2", "doi:10.1000/w2", MatchOutcome.Rejected, "exact_id", List("id_differs:doi"), None),
      ("w4", "doi:10.1000/w4", MatchOutcome.Rejected, "probabilistic", Nil, Some(0.1))
    )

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
      false,
      if (o == MatchOutcome.Accepted) Some(pre + "l") else None,
      TestData.prov(SourceType.ScholarChain, "s", cid(id), "er-policy-v2")
    )

  /** A fake entity-resolution directory with `gold/` copies of the three fixtures, and a resolve
    * output.
    */
  private lazy val fixture: (Path, Path) = {
    val root = TestData.tempDir("er-evalv2")
    val gold = Files.createDirectories(root.resolve("er").resolve("gold"))
    List("labels-v2.csv", "review-queue-v2.csv", "review-queue-v2-features.csv").foreach(n =>
      Files.write(gold.resolve(n), resource(n))
    )
    val out = root.resolve("resolve")
    List("Accepted", "Rejected", "Unresolved", "Conflict").foreach { n =>
      val ds = decisions
        .filter(_._3.wire.equalsIgnoreCase(n))
        .map(d => Wire.write(decision(d._1, d._2, d._3, d._4, d._5, d._6)))
      TestData.writeGz(out.resolve(n.toLowerCase), ds)
    }
    TestData.writeGz(out.resolve("assignments"), Nil)
    (root.resolve("er"), out)
  }

  private def erDir: Path = fixture._1
  private def resolveOut: Path = fixture._2

  private lazy val v2 = Policy.loadResource(Policy.resourceFor("er-policy-v2"))
  private lazy val v1 = Policy.loadResource(Policy.resourceFor("er-policy-v1"))

  test("evaluate defaults under v2 name labels-v2, review-queue-v2 and its features file") {
    val (labels, queue, features) = Main.evaluatePaths(Main.parse(Nil), v2, erDir)
    assertEquals(labels, erDir.resolve("gold").resolve("labels-v2.csv"))
    assertEquals(queue, erDir.resolve("gold").resolve("review-queue-v2.csv"))
    assertEquals(features, Some(erDir.resolve("gold").resolve("review-queue-v2-features.csv")))
    assert(List(labels, queue, features.get).forall(Files.exists(_)))
    // v1 keeps its own names; an explicit option wins
    val (l1, q1, _) = Main.evaluatePaths(Main.parse(Nil), v1, erDir)
    assertEquals(
      (l1.getFileName.toString, q1.getFileName.toString),
      ("labels-v1.csv", "review-queue-v1.csv")
    )
    val over = Main.parse(List("--labels", "x.csv", "--features", "f.csv"))
    val (l2, _, f2) = Main.evaluatePaths(over, v2, erDir)
    assertEquals((l2.toString, f2.map(_.toString)), ("x.csv", Some("f.csv")))
  }

  private lazy val json: ujson.Obj = {
    val (labels, queue, features) = Main.evaluatePaths(Main.parse(Nil), v2, erDir)
    Evaluation
      .run(resolveOut, labels, queue, TestData.tempDir("er-evalv2-out"), None, _ => "", features)
      .fold(e => fail(e.mkString), identity)
  }

  test("the features file feeds the features column of the error lists, and only there") {
    json
    val fp = Csv.parse(Files.readString(lastOut("false-positives.csv")))
    val fn = Csv.parse(Files.readString(lastOut("false-negatives.csv")))
    def feat(rows: List[List[String]], id: String): String =
      rows.head.zip(rows.tail.find(_.head == cid(id)).get).toMap.apply("features")
    assert(feat(fp, "a5").contains("\"f1.title_exact\":1"), feat(fp, "a5"))
    assert(feat(fn, "a1").contains("\"f1.id_orcid_conflict\":1"), feat(fn, "a1"))
  }

  private var outDir: Path = _
  private def lastOut(name: String): Path = {
    // evaluate again into a known directory
    if (outDir == null) {
      outDir = TestData.tempDir("er-evalv2-known")
      val (labels, queue, features) = Main.evaluatePaths(Main.parse(Nil), v2, erDir)
      Evaluation
        .run(resolveOut, labels, queue, outDir, None, _ => "", features)
        .fold(e => fail(e.mkString), identity)
    }
    outDir.resolve(name)
  }

  test("exact-path REJECTED (id_differs) is reported apart from scored REJECTED, per kind") {
    val r = json("resolution")("researcher")("rejected")
    assertEquals(r("exactPath")("pairs").num.toInt, 2)
    assertEquals(r("exactPath")("labeledMatch").num.toInt, 1)
    assertEquals(r("exactPath")("labeledNonMatch").num.toInt, 1)
    assertEquals(r("scored")("pairs").num.toInt, 1)
    assertEquals(r("scored")("labeledNonMatch").num.toInt, 1)
    val w = json("resolution")("work")("rejected")
    assertEquals(
      (w("exactPath")("pairs").num.toInt, w("exactPath")("labeledNonMatch").num.toInt),
      (1, 1)
    )
    assertEquals((w("scored")("pairs").num.toInt, w("scored")("labeledMatch").num.toInt), (1, 0))
    val md = Files.readString(lastOut("evaluation.md"))
    assert(md.contains("REJECTED on the exact-ID path"))
  }

  test("unsure labels are left out of the metrics and counted for each entity kind") {
    assertEquals(json("unsureLeftOut").num.toInt, 3)
    assertEquals(json("resolution")("researcher")("unsureLeftOut").num.toInt, 2)
    assertEquals(json("resolution")("work")("unsureLeftOut").num.toInt, 1)
    assertEquals(json("resolution")("researcher")("all")("labeledPairs").num.toInt, 5)
    assertEquals(json("resolution")("work")("all")("labeledPairs").num.toInt, 3)
    assertEquals(json("labeledPairsUsed").num.toInt, 8)
    assert(Files.readString(lastOut("evaluation.md")).contains("Unsure labels left out"))
  }

  test("the adjudication cache is named for the policy version") {
    assertEquals(Main.defaultCacheName("er-policy-v1"), "adjudications-v1.jsonl")
    assertEquals(Main.defaultCacheName("er-policy-v2"), "adjudications-v2.jsonl")
    assertEquals(Main.defaultCacheName(v2.policyVersion), "adjudications-v2.jsonl")
    assertEquals(Main.defaultCacheName(v1.policyVersion), "adjudications-v1.jsonl")
  }
}
