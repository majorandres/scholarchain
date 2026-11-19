package org.scholarchain.entityresolution

import java.nio.file.{Files, Path}

import org.scholarchain.entityresolution.config.ErSettings
import org.scholarchain.entityresolution.policy.Policy
import org.scholarchain.entityresolution.queue.{Csv, ReviewQueue}

import TestData.World

class QueueSpec extends munit.FunSuite {

  private val base = Policy.loadResource()
  private val small =
    base.copy(reviewQueue = base.reviewQueue.copy(quotas = base.reviewQueue.quotas.map {
      case (k, _) => k -> 2
    }))
  private val settings = ErSettings
    .fromEnv(Map("SCHOLARCHAIN_ER_POLICY_VERSION" -> "er-policy-v1"))
    .fold(e => fail(e.mkString), identity)
  private val chain = World.build(TestData.tempDir("er-queue-chain"))

  private def gen(dir: Path, name: String = "q.csv") =
    ReviewQueue.generate(chain, settings, small, dir.resolve(name))

  private lazy val dir1 = TestData.tempDir("er-queue-1")
  private lazy val res1 = gen(dir1).fold(e => fail(e.mkString), identity)

  test("the frozen strata sizes follow E12: 160 researcher, 100 work, 30 negatives, 20 exact") {
    val q = base.reviewQueue.quotas
    assertEquals(q.filter(_._1.startsWith("researcher.")).values.sum, 160)
    assertEquals(q.filter(_._1.startsWith("work.")).values.sum, 100)
    assertEquals(q.filter(_._1.startsWith("negatives.")).values.sum, 30)
    assertEquals(q.filter(_._1.startsWith("exact.")).values.sum, 20)
    assertEquals(q.values.sum, 310)
    assert(q.values.sum >= 260)
    // path 3 is split into accept, reject and unresolved; the unresolved band is oversampled
    assert(q("researcher.path3_unresolved") > q("researcher.path3_accept"))
    assert(q("work.path3_unresolved") > q("work.path3_accept"))
    assert(base.reviewQueue.seed.nonEmpty)
  }

  test("rows carry no score, path or outcome") {
    val text = Files.readString(res1.csv)
    val header = Csv.parse(text).head
    assertEquals(header, ReviewQueue.Columns)
    header.foreach { c =>
      assert(
        !List("score", "path", "outcome", "decision", "label", "band", "stratum").exists(w =>
          c.toLowerCase.contains(w)
        ),
        c
      )
    }
    List(
      "ACCEPTED",
      "REJECTED",
      "UNRESOLVED",
      "CONFLICT",
      "probabilistic",
      "deterministic_bibliographic",
      "exact_id",
      "llm_adjudicated",
      "score:"
    ).foreach { w =>
      assert(!text.contains(w), w)
      assert(!Files.readString(res1.md).contains(w), w)
    }
  }

  test("rows hold both source record IDs, links, names, coauthors, years and the feature values") {
    val rows = Csv.parse(Files.readString(res1.csv))
    val h = rows.head
    assert(rows.tail.nonEmpty)
    rows.tail.foreach { r =>
      val m = h.zip(r).toMap
      assert(m("candidateId").startsWith("sc-candidate:v1:"))
      assert(m("left_source_record_id").nonEmpty && m("right_source_record_id").nonEmpty)
      assert(m("left_links").contains("https://") && m("right_links").contains("https://"))
      assert(m("left_name").nonEmpty && m("right_name").nonEmpty)
      assert(m("left_year").forall(_.isDigit) && m("right_year").forall(_.isDigit))
      val feats = ujson.read(m("features")).obj
      assert(feats.nonEmpty && feats.keys.forall(_.startsWith("f1.")))
      if (m("kind") == "researcher") assert(m("left_coauthors").contains("Coauthor"))
    }
    assert(rows.tail.map(_.head).distinct.size == rows.tail.size, "no pair twice")
  }

  test("links point at dblp.org, openalex.org and doi.org") {
    val rows = Csv.parse(Files.readString(res1.csv))
    val all = rows.tail
      .map(r => rows.head.zip(r).toMap)
      .flatMap(m => List(m("left_links"), m("right_links")))
      .mkString(" ")
    assert(
      all.contains("https://dblp.org/rec/") || all.contains("https://openalex.org/W") || all
        .contains("https://doi.org/")
    )
  }

  test("sampling is deterministic: the same inputs give the same files") {
    val dir2 = TestData.tempDir("er-queue-2")
    val res2 = gen(dir2).fold(e => fail(e.mkString), identity)
    assertEquals(Files.readString(res2.csv), Files.readString(res1.csv))
    assertEquals(Files.readString(res2.md), Files.readString(res1.md))
    assertEquals(Files.readString(res2.strata), Files.readString(res1.strata))
  }

  test("the strata file lists counts only, never a pair") {
    val s = ujson.read(Files.readString(res1.strata))
    assertEquals(s("rows").num.toInt, res1.rows)
    assert(s("strata").obj.nonEmpty)
    assert(!Files.readString(res1.strata).contains("sc-candidate"))
    val picked = res1.stratumCounts.map(_._3).sum
    assert(picked >= res1.rows)
  }

  test("the paths 2 and 3 strata are filled from the policy's own bands") {
    res1
    val byName = res1.stratumCounts.map(x => x._1 -> x).toMap
    assertEquals(byName("researcher.path2")._3, 2)
    assert(byName("researcher.path3_unresolved")._3 >= 1)
    assert(byName("work.path3_accept")._3 >= 1)
    assert(byName("exact.work")._3 >= 1)
  }

  test("an existing queue is never overwritten, and a file named like labels is refused") {
    res1
    assert(gen(dir1).isLeft)
    val r = gen(TestData.tempDir("er-queue-3"), "labels-v1.csv")
    assert(r.isLeft)
  }

  test("the queue lists candidate IDs that adjudicate can put first") {
    val ids = ReviewQueue.readCandidateIds(res1.csv)
    assertEquals(ids.size, res1.rows)
    assertEquals(ReviewQueue.readCandidateIds(dir1.resolve("missing.csv")), Set.empty[String])
  }

  test("the queue run refuses a policy that differs from the configuration") {
    val r = ReviewQueue.generate(
      chain,
      settings.copy(rejectThreshold = 0.3),
      small,
      TestData.tempDir("er-queue-4").resolve("q.csv")
    )
    assert(r.isLeft)
  }

  test("the csv writer quotes commas and quotes and the reader returns them") {
    val rows = Csv.parse("a,b\n\"x, y\",\"he said \"\"hi\"\"\"\n")
    assertEquals(rows, List(List("a", "b"), List("x, y", "he said \"hi\"")))
    assertEquals(Csv.quote("a,b"), "\"a,b\"")
    assertEquals(Csv.quote("plain"), "plain")
    assertEquals(Csv.quote("line\nbreak"), "line break")
  }
}
