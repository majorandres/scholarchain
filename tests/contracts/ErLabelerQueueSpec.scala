package org.scholarchain.tests

import java.nio.file.{Files, Path, Paths}

import org.scholarchain.core.*
import org.scholarchain.entityresolution.queue.{Csv, ReviewQueue}
import org.scholarchain.tests.ErFx.*

/** Requirement P5-8 (the labeler does not see features), phase 05 Part B1 item 6.
  *
  * The labeler-facing queue CSV holds raw fields only. It has no `f1.*` column, no score, path,
  * outcome, band or stratum column, and no feature value in any cell. The features are only in the
  * separate `-features.csv`. Checked on a queue generated from a fixture chain, and on the header
  * of the committed `modules/entity-resolution/gold/review-queue-v2.csv` (read only). The labels
  * file is never read.
  */
class ErLabelerQueueSpec extends munit.FunSuite {

  /** Column-name fragments that a labeler file must never contain. */
  private val Banned =
    List(
      "f1.",
      "feature",
      "score",
      "path",
      "outcome",
      "stratum",
      "band",
      "decision",
      "conflict",
      "label"
    )

  private def badColumns(header: List[String]): List[String] =
    header.filter(c => Banned.exists(b => c.toLowerCase.contains(b)))

  // ----- a generated queue ---------------------------------------------------------------------

  private val a1 = mention("q-a1", "Ann Lee", List("openalex:A1"))
  private val a2 = mention(
    "W7001",
    "Ann Lee",
    List("openalex:A2"),
    src = SourceType.OpenAlex,
    snap = OpenAlex,
    work = Some("openalex:W7001")
  )
  private val b1 = mention("q-b1", "Bob Cho", List(orcid("000600000000041")))
  private val b2 = mention(
    "W7002",
    "Bob Cho",
    List(orcid("000600000000042")),
    src = SourceType.OpenAlex,
    snap = OpenAlex,
    work = Some("openalex:W7002")
  )
  private val w1 = work(
    "dblp:conf/q/A",
    "Fast joins",
    2020,
    List("dblp:conf/q/A", "doi:10.1000/qa"),
    SourceType.Dblp,
    Dblp,
    "conf/q/A"
  )
  private val w2 = work(
    "openalex:W7",
    "Fast joins",
    2020,
    List("openalex:W7", "doi:10.1000/qb"),
    SourceType.OpenAlex,
    OpenAlex,
    "W7"
  )
  private val w3 = work(
    "dblp:conf/q/B",
    "Slow joins",
    2021,
    List("dblp:conf/q/B", "doi:10.1000/qc"),
    SourceType.Dblp,
    Dblp,
    "conf/q/B"
  )
  private val w4 = work(
    "openalex:W8",
    "Slow joins",
    2021,
    List("openalex:W8"),
    SourceType.OpenAlex,
    OpenAlex,
    "W8"
  )

  private val cScored = candidate(a1.id, a2.id, "rk1|0|lee", bandResearcher())
  private val cDiffers = candidate(
    b1.id,
    b2.id,
    "rk1|0|cho",
    strongResearcher("f1.id_orcid_conflict" -> 1.0, "f1.id_any_conflict" -> 1.0)
  )
  private val cWork = candidate(
    w1.workId,
    w2.workId,
    "wk1|0|fast",
    strongWork("f1.id_doi_conflict" -> 1.0, "f1.id_any_conflict" -> 1.0)
  )
  private val cWork2 = candidate(w3.workId, w4.workId, "wk1|0|slow", strongWork())

  private val chain = writeChain(
    tempDir("er-int-queue"),
    List(a1, a2, b1, b2),
    List(w1, w2, w3, w4),
    candidates = List(cScored, cDiffers, cWork, cWork2)
  )

  private lazy val dir: Path = tempDir("er-int-queue-out")
  private lazy val res = ReviewQueue
    .generate(chain, s2, v2, dir.resolve("review-queue-v2.csv"))
    .fold(e => throw new AssertionError(e.mkString("; ")), identity)

  private def rows(p: Path): List[List[String]] = Csv.parse(Files.readString(p))

  test(
    "P5-8: the generated labeler CSV has no f1.*, score, path, outcome, band or stratum column"
  ) {
    val header = rows(res.csv).head
    assertEquals(badColumns(header), Nil, "banned columns in " + header)
    assert(header.contains("entity_kind"))
    // the raw fields the labeler needs are there
    List(
      "candidateId",
      "left_name",
      "right_name",
      "left_identifiers",
      "right_identifiers",
      "left_links"
    ).foreach(c => assert(header.contains(c), c))
    assert(res.rows >= 4, "every fixture pair is in the queue: " + res.rows)
  }

  test(
    "P5-8: no cell of the labeler CSV or the readable file carries an f1.* value or an id_* flag"
  ) {
    val csv = Files.readString(res.csv)
    val md = Files.readString(res.md)
    List(
      "f1.",
      "id_orcid",
      "id_doi",
      "id_any",
      "id_openalex",
      "Features:",
      "title_trigram_dice",
      "name_exact"
    ).foreach { w =>
      assert(!csv.contains(w), "csv carries " + w)
      assert(!md.contains(w), "md carries " + w)
    }
    // the outcome of the pair is not given away by a word either
    List("id_differs", "exact_id", "ACCEPTED", "REJECTED", "UNRESOLVED", "CONFLICT").foreach(w =>
      assert(!csv.contains(w), "csv carries " + w)
    )
  }

  test("P5-8: the features are only in the separate features file, keyed by candidate ID") {
    val feats = res.features.getOrElse(fail("no features file"))
    assertNotEquals(feats, res.csv)
    assertEquals(feats.getFileName.toString, "review-queue-v2-features.csv")
    val fr = rows(feats)
    assertEquals(fr.head, ReviewQueue.FeatureColumns)
    val ids = rows(res.csv).tail.map(_.head).toSet
    assertEquals(fr.tail.map(_.head).toSet, ids)
    fr.tail.foreach { r =>
      val o = ujson.read(r(2)).obj
      assert(o.nonEmpty && o.keys.forall(_.startsWith("f1.")), r.head)
      assert(
        o.keys.exists(_.startsWith("f1.id_")),
        "the id_* flags are in the features file: " + r.head
      )
    }
    // the planted conflict flags are really in the features file and nowhere in the labeler file
    val byId = fr.tail.map(r => r.head -> ujson.read(r(2)).obj).toMap
    assertEquals(byId(cDiffers.candidateId)("f1.id_orcid_conflict").num.toInt, 1)
    assertEquals(byId(cWork.candidateId)("f1.id_doi_conflict").num.toInt, 1)
  }

  test("P5-8: the banned-column check can fail (it flags a feature, score or stratum column)") {
    assertEquals(badColumns(List("candidateId", "f1.id_orcid_agree")), List("f1.id_orcid_agree"))
    assertEquals(badColumns(List("candidateId", "score", "stratum", "path")).size, 3)
    assertEquals(badColumns(List("features")), List("features"))
    assertEquals(
      badColumns(ReviewQueue.Columns).nonEmpty,
      true,
      "the v1 layout has a features column"
    )
  }

  // ----- the committed queue, header only ------------------------------------------------------------

  private def goldFile(name: String): Path = {
    var cur = Paths.get("").toAbsolutePath
    while (cur != null) {
      val c = cur.resolve("modules").resolve("entity-resolution").resolve("gold").resolve(name)
      if (Files.exists(c)) return c
      cur = cur.getParent
    }
    throw new IllegalStateException(name + " not found from " + Paths.get("").toAbsolutePath)
  }

  test(
    "P5-8: the committed review-queue-v2.csv has no f1.*, score, path, outcome or stratum column"
  ) {
    val text = Files.readString(goldFile("review-queue-v2.csv"))
    val header = Csv.parse(text).head
    assertEquals(badColumns(header), Nil, "banned columns in " + header)
    assert(header.contains("entity_kind"))
    assert(!text.contains("f1."), "the committed labeler CSV carries an f1.* value")
    assert(!header.exists(_.toLowerCase.startsWith("id_")), "no id_* flag column")
  }

  test("P5-8: the committed readable queue carries no feature text either") {
    val md = Files.readString(goldFile("review-queue-v2.md"))
    assert(!md.contains("f1.") && !md.contains("Features:"), "feature text in review-queue-v2.md")
  }

  test("P5-8: the committed features file is separate and holds the f1.* features") {
    val header = Csv.parse(Files.readString(goldFile("review-queue-v2-features.csv"))).head
    assertEquals(header, List("candidateId", "entity_kind", "features"))
    assertEquals(header, ReviewQueue.FeatureColumns)
  }
}
