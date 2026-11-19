package org.scholarchain.entityresolution

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import org.scholarchain.core._
import org.scholarchain.entityresolution.config.ErSettings
import org.scholarchain.entityresolution.evaluation.Evaluation
import org.scholarchain.entityresolution.policy.Policy
import org.scholarchain.entityresolution.queue.{Csv, ReviewQueue}

import TestData.World

/** Queue v2 (P5-7, P5-8): the labeler files hold raw fields only, every feature is in a separate
  * file that only `evaluate` reads, each row has an `entity_kind`, and the strata follow policy v2.
  */
class QueueV2Spec extends munit.FunSuite {

  private val v2 = Policy.loadResource(Policy.ResourceV2)
  private val small =
    v2.copy(reviewQueue = v2.reviewQueue.copy(quotas = v2.reviewQueue.quotas.map { case (k, _) =>
      k -> 2
    }))
  private val settings = ErSettings
    .fromEnv(Map("SCHOLARCHAIN_ER_POLICY_VERSION" -> "er-policy-v2"))
    .fold(e => fail(e.mkString), identity)
  private val chain = World.build(TestData.tempDir("er-queue-v2-chain"))

  private def gen(dir: Path, name: String = "review-queue-v2.csv") =
    ReviewQueue.generate(chain, settings, small, dir.resolve(name))

  private lazy val dir1 = TestData.tempDir("er-queue-v2-1")
  private lazy val res1 = gen(dir1).fold(e => fail(e.mkString), identity)

  private def rowsOf(p: Path): List[Map[String, String]] = {
    val rows = Csv.parse(Files.readString(p))
    rows.tail.map(r => rows.head.zip(r).toMap)
  }

  test("the labeler csv has the raw columns and entity_kind, and no feature column") {
    val header = Csv.parse(Files.readString(res1.csv)).head
    assertEquals(header, ReviewQueue.LabelerColumns)
    assert(header.contains("entity_kind"))
    assert(!header.contains("kind") && !header.contains("features"))
    header.foreach(c => assert(!ReviewQueue.isFeatureColumn(c), c))
    // the raw fields stay
    List(
      "left_name",
      "right_name",
      "left_position",
      "left_coauthors",
      "left_affiliation",
      "left_title",
      "left_venue",
      "left_year",
      "left_identifiers",
      "right_identifiers",
      "left_links",
      "left_source_record_id"
    ).foreach(c => assert(header.contains(c), c))
    assert(rowsOf(res1.csv).forall(r => Set("researcher", "work")(r("entity_kind"))))
  }

  test("no f1.* value, no id_* flag and no feature text is in the csv or the readable md") {
    val csv = Files.readString(res1.csv)
    val md = Files.readString(res1.md)
    List("f1.", "id_orcid", "id_doi", "id_any", "Features:", "title_trigram_dice").foreach { w =>
      assert(!csv.contains(w), "csv: " + w)
      assert(!md.contains(w), "md: " + w)
    }
    assert(md.startsWith("# Review queue v2"))
    assert(md.contains("no feature value"))
  }

  test("raw identifiers stay visible to the labeler") {
    val ids = rowsOf(res1.csv).flatMap(r => List(r("left_identifiers"), r("right_identifiers")))
    assert(ids.exists(_.contains("openalex:A")), ids.toString)
    val links = rowsOf(res1.csv).flatMap(r => List(r("left_links"), r("right_links"))).mkString(" ")
    assert(links.contains("https://"))
  }

  test("the features file holds every f1.* feature, keyed by candidateId, with the entity kind") {
    val path = res1.features.getOrElse(fail("no features file"))
    assertEquals(path, ReviewQueue.featuresPathOf(res1.csv))
    assertEquals(path.getFileName.toString, "review-queue-v2-features.csv")
    assertEquals(Csv.parse(Files.readString(path)).head, ReviewQueue.FeatureColumns)
    val feats = rowsOf(path)
    val queue = rowsOf(res1.csv)
    assertEquals(feats.map(_("candidateId")).toSet, queue.map(_("candidateId")).toSet)
    assertEquals(feats.size, queue.size)
    feats.foreach { f =>
      val o = ujson.read(f("features")).obj
      assert(o.nonEmpty && o.keys.forall(_.startsWith("f1.")), f("candidateId"))
      // the id agree and conflict flags are in the features file, not in the labeler file
      assert(o.keys.exists(_.startsWith("f1.id_")), f("candidateId"))
    }
    assertEquals(
      feats.map(r => r("candidateId") -> r("entity_kind")).toMap,
      queue.map(r => r("candidateId") -> r("entity_kind")).toMap
    )
    val back = ReviewQueue.readFeatures(path)
    assertEquals(back.keySet, queue.map(_("candidateId")).toSet)
    assert(back.values.forall(_.keys.forall(_.startsWith("f1."))))
  }

  test(
    "the v2 strata: different ORCIDs, different DOIs, DOI-linked exact pairs, every scored work pair"
  ) {
    res1
    val by = res1.stratumCounts.map(x => x._1 -> x).toMap
    assertEquals(by.keySet, small.reviewQueue.quotas.keySet)
    assertEquals(by("id_differs.researcher")._3, 1) // candidate 5: id_differs:orcid
    assertEquals(by("id_differs.work")._3, 1) // candidate 9: id_differs:doi
    assertEquals(by("exact_doi.work")._3, 1) // the doi group of the DBLP work and its copies
    assert(by("work.scored")._3 >= 1)
    assert(by("researcher.path2")._3 >= 1)
    val queue = rowsOf(res1.csv)
    // an exact_doi pair is a DBLP work against its OpenAlex or Crossref copy
    val exactDoi = queue.filter(r =>
      r("entity_kind") == "work" && r("left_source") != r("right_source") &&
        Set(r("left_source"), r("right_source")).contains("dblp") &&
        (Set(r("left_source"), r("right_source")) - "dblp").subsetOf(Set("openalex", "crossref"))
    )
    assert(exactDoi.nonEmpty)
  }

  test("a pair that is rejected for different identifiers is in the queue, once") {
    res1
    val queue = rowsOf(res1.csv).map(_("candidateId"))
    assert(queue.contains(World.candidates(5).candidateId))
    assert(queue.contains(World.candidates(9).candidateId))
    assertEquals(queue.distinct.size, queue.size)
  }

  test("the sampling is deterministic, uses the v2 seed, and writes the strata counts only") {
    val dir2 = TestData.tempDir("er-queue-v2-2")
    val res2 = gen(dir2).fold(e => fail(e.mkString), identity)
    assertEquals(Files.readString(res2.csv), Files.readString(res1.csv))
    assertEquals(Files.readString(res2.md), Files.readString(res1.md))
    assertEquals(Files.readString(res2.strata), Files.readString(res1.strata))
    assertEquals(Files.readString(res2.features.get), Files.readString(res1.features.get))
    val s = ujson.read(Files.readString(res1.strata))
    assertEquals(s("seed").str, "er-queue-v2/seed-1")
    assertEquals(s("queue").str, "review-queue-v2")
    assert(!Files.readString(res1.strata).contains("sc-candidate"))
    // a different seed samples differently (the seed is part of the hash)
    val other = small.copy(reviewQueue = small.reviewQueue.copy(seed = "er-queue-v2/seed-2"))
    val three = TestData.tempDir("er-queue-v2-3")
    val r3 = ReviewQueue
      .generate(chain, settings, other, three.resolve("review-queue-v2.csv"))
      .fold(e => fail(e.mkString), identity)
    assertEquals(
      rowsOf(r3.csv).map(_("candidateId")).toSet,
      rowsOf(res1.csv).map(_("candidateId")).toSet
    ) // the tiny world has fewer pairs than quotas, so every pair is taken
  }

  test("no score, path or outcome column, and no stratum column") {
    ReviewQueue.LabelerColumns.foreach { c =>
      assert(
        !List("score", "path", "outcome", "decision", "label", "band", "stratum").exists(w =>
          c.toLowerCase.contains(w)
        ),
        c
      )
    }
    val text = Files.readString(res1.csv)
    List("ACCEPTED", "REJECTED", "UNRESOLVED", "CONFLICT", "exact_id", "id_differs").foreach(w =>
      assert(!text.contains(w), w)
    )
  }

  test("an existing features file stops the run, and nothing is overwritten") {
    res1
    assert(gen(dir1).isLeft)
    val dir = TestData.tempDir("er-queue-v2-4")
    Files.write(
      ReviewQueue.featuresPathOf(dir.resolve("review-queue-v2.csv")),
      "x".getBytes(StandardCharsets.UTF_8)
    )
    assert(gen(dir).isLeft)
    assert(!Files.exists(dir.resolve("review-queue-v2.csv")))
  }

  test("policy v1 still writes the v1 layout: a features column, a kind column, no features file") {
    val v1 = Policy.loadResource()
    val v1Settings = ErSettings
      .fromEnv(Map("SCHOLARCHAIN_ER_POLICY_VERSION" -> "er-policy-v1"))
      .fold(e => fail(e.mkString), identity)
    val r = ReviewQueue
      .generate(chain, v1Settings, v1, TestData.tempDir("er-queue-v1-compat").resolve("q.csv"))
      .fold(e => fail(e.mkString), identity)
    assertEquals(Csv.parse(Files.readString(r.csv)).head, ReviewQueue.Columns)
    assertEquals(r.features, None)
    assert(Files.readString(r.md).contains("Features:"))
  }

  // ----- evaluate reads the features file ----------------------------------------------------------

  private def cid(id: String): String = "sc-candidate:v1:" + id

  private def decision(
      id: String,
      kind: String,
      outcome: MatchOutcome,
      path: String,
      score: Option[Double]
  ): MatchDecision = {
    val l = if (kind == "work") "doi:10.1000/a" + id else "dblp:homepages/x/a" + id
    val r = if (kind == "work") "doi:10.1000/b" + id else "dblp:homepages/x/b" + id
    MatchDecision(
      1,
      StableIds.matchDecisionId(l, r, "er-policy-v2"),
      l,
      r,
      outcome,
      0.9,
      List("path:" + path, "candidate:" + cid(id), "policy:er-policy-v2") ++ score
        .map("score:" + _)
        .toList,
      false,
      if (outcome == MatchOutcome.Accepted) Some(l) else None,
      TestData.prov(SourceType.ScholarChain, "s", cid(id), "er-policy-v2")
    )
  }

  test("evaluate splits exact-path REJECTED from scored REJECTED and reads the features file") {
    val rows = List(
      ("e1", "researcher", MatchOutcome.Rejected, "exact_id", None, "non-match"),
      ("e2", "researcher", MatchOutcome.Rejected, "exact_id", None, "match"),
      ("e3", "researcher", MatchOutcome.Rejected, "probabilistic", Some(0.2), "non-match"),
      ("e4", "researcher", MatchOutcome.Accepted, "probabilistic", Some(0.95), "match"),
      ("e5", "work", MatchOutcome.Rejected, "exact_id", None, "non-match")
    )
    val root = TestData.tempDir("er-eval-v2")
    val resolveOut = root.resolve("resolve")
    def dir(name: String, o: MatchOutcome): Unit =
      TestData.writeGz(
        resolveOut.resolve(name),
        rows
          .filter(_._3 == o)
          .map(x => Wire.write(decision(x._1, x._2, x._3, x._4, x._5)))
      )
    dir("accepted", MatchOutcome.Accepted)
    dir("rejected", MatchOutcome.Rejected)
    dir("unresolved", MatchOutcome.Unresolved)
    dir("conflict", MatchOutcome.Conflict)
    TestData.writeGz(resolveOut.resolve("assignments"), Nil)
    // the labeler-facing queue (no features) and its features file
    val q = root.resolve("review-queue-v2.csv")
    val sb = new StringBuilder(ReviewQueue.LabelerColumns.mkString(",") + "\n")
    rows.foreach { x =>
      val m = Map(
        "candidateId" -> cid(x._1),
        "entity_kind" -> x._2,
        "left_id" -> (if (x._2 == "work") "doi:10.1000/a" + x._1 else "dblp:homepages/x/a" + x._1),
        "right_id" -> (if (x._2 == "work") "doi:10.1000/b" + x._1 else "dblp:homepages/x/b" + x._1),
        "left_source_record_id" -> ("L" + x._1),
        "right_source_record_id" -> ("R" + x._1)
      )
      sb.append(ReviewQueue.LabelerColumns.map(c => Csv.quote(m.getOrElse(c, ""))).mkString(","))
        .append('\n')
    }
    Files.write(q, sb.toString.getBytes(StandardCharsets.UTF_8))
    val fsb = new StringBuilder(ReviewQueue.FeatureColumns.mkString(",") + "\n")
    rows.foreach { x =>
      fsb
        .append(
          List(cid(x._1), x._2, """{"f1.id_orcid_conflict":1,"f1.name_exact":1}""")
            .map(Csv.quote)
            .mkString(",")
        )
        .append('\n')
    }
    val features = ReviewQueue.featuresPathOf(q)
    Files.write(features, fsb.toString.getBytes(StandardCharsets.UTF_8))
    val labels = root.resolve("labels-v2.csv")
    Files.write(
      labels,
      ("candidateId,label,notes\n" + rows
        .map(x => cid(x._1) + "," + x._6 + ",")
        .mkString("\n") + "\n")
        .getBytes(StandardCharsets.UTF_8)
    )
    val out = root.resolve("out")
    val json = Evaluation
      .run(resolveOut, labels, q, out, None, _ => "", Some(features))
      .fold(e => fail(e.mkString), identity)
    val rej = json("resolution")("researcher")("rejected")
    assertEquals(rej("exactPath")("pairs").num.toInt, 2)
    assertEquals(rej("exactPath")("labeledNonMatch").num.toInt, 1)
    assertEquals(rej("exactPath")("labeledMatch").num.toInt, 1)
    assertEquals(rej("scored")("pairs").num.toInt, 1)
    assertEquals(rej("scored")("labeledNonMatch").num.toInt, 1)
    assertEquals(json("resolution")("work")("rejected")("exactPath")("pairs").num.toInt, 1)
    assertEquals(json("resolution")("work")("rejected")("scored")("pairs").num.toInt, 0)
    // the kind comes from entity_kind, and the two kinds stay apart
    assertEquals(json("resolution")("researcher")("all")("labeledPairs").num.toInt, 4)
    assertEquals(json("resolution")("work")("all")("labeledPairs").num.toInt, 1)
    assert(Files.readString(out.resolve("evaluation.md")).contains("REJECTED on the exact-ID path"))
    // the error lists carry the features of the pair, read from the features file
    val fn = Csv.parse(Files.readString(out.resolve("false-negatives.csv")))
    val e2 = fn.head.zip(fn.tail.find(_.head == cid("e2")).get).toMap
    assertEquals(ujson.read(e2("features"))("f1.id_orcid_conflict").num.toInt, 1)
  }
}
