package org.scholarchain.tests

import java.nio.charset.StandardCharsets
import org.scholarchain.core.{AuthorMention, Hashing, StableIds, Venue, WorkRecord}
import org.scholarchain.hadoop.{DblpExtractJob, JobResult}
import org.scholarchain.tests.AdvSupport.*

/** Requirement ADV-2 (phase-04 spec gate, wave 2): Unicode, character and entity handling in J01.
  *
  * The DBLP dump is ISO-8859-1 with DTD named entities. Raw bytes, named entities, numeric
  * references, decomposed and precomposed forms and confusable characters must decode to the right
  * strings. IDs built from strings follow core's NFC rule (`Hashing.nfc`, `Hashing.normalizeKey`).
  */
class UnicodeEntitySpec extends SerialSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(600, "s")

  private val Mueller = "Müller" // precomposed u with diaeresis
  private val MuellerDecomposed = "Müller" // u + combining diaeresis
  private val Jose = "José"
  private val Angstroem = "Ångström"

  private def art(
      key: String,
      authors: Seq[String],
      title: String,
      journal: String = "ADV"
  ): String =
    "<article mdate=\"2024-01-01\" key=\"" + key + "\">" +
      authors.map(a => "<author>" + a + "</author>").mkString + "<title>" + title + "</title>" +
      "<journal>" + journal + "</journal><year>2022</year></article>"

  // The text is written as ISO-8859-1, so the raw cases hold characters up to U+00FF only.
  private val records: List[String] = List(
    // raw Latin-1 bytes
    art("journals/uni/Raw", List(Mueller, Jose, Angstroem), "Raw " + Mueller + " title"),
    // the same strings as DTD named entities
    art(
      "journals/uni/Named",
      List("M&uuml;ller", "Jos&eacute;", "&Aring;ngstr&ouml;m", "Stra&szlig;e"),
      "Named M&uuml;ller title"
    ),
    // numeric references: decimal, hex, astral plane, CJK
    art(
      "journals/uni/Numeric",
      List("M&#252;ller", "M&#xFC;ller", "&#x5F20;&#x4F1F;"),
      "Emoji &#x1F600; and CJK &#x5F20;&#x4F1F;"
    ),
    // decomposed form through numeric references
    art("journals/uni/Decomposed", List("Mu&#x308;ller"), "Decomposed Mu&#x308;ller"),
    // confusables: Cyrillic a (U+0430), fullwidth W (U+FF37)
    art(
      "journals/uni/Confusable",
      List("Wei Wang", "Wei W&#x430;ng", "&#xFF37;ei Wang", "Wei  Wang"),
      "Confusables"
    ),
    // venue spelled three ways
    art("journals/uni/V1", List("V One"), "Venue one", "Universit&eacute; de Paris"),
    art("journals/uni/V2", List("V Two"), "Venue two", "Universite&#x301; de Paris"),
    art("journals/uni/V3", List("V Three"), "Venue three", "UNIVERSIT&Eacute; DE PARIS"),
    // an escaped ampersand is not decoded twice
    art("journals/uni/Amp", List("A &amp; B"), "A &amp;uuml; B &lt;b&gt; &amp;#252; &quot;q&quot;"),
    // white space: CRLF, tab, runs of spaces collapse to one space
    art("journals/uni/Ws", List("Line\r\n  Break"), "Multi\r\nline\ttitle   with   gaps"),
    // invalid references and entities
    art("journals/uni/Nul", List("N"), "ref &#0; here"),
    art("journals/uni/Surrogate", List("N"), "ref &#xD800; here"),
    art("journals/uni/TooBig", List("N"), "ref &#x110000; here"),
    art("journals/uni/NonChar", List("N"), "ref &#xFFFE; here"),
    art("journals/uni/NoSemi", List("N"), "entity &uuml without semicolon"),
    art("journals/uni/EmptyEnt", List("N"), "empty &; entity"),
    art("journals/uni/EmptyNum", List("N"), "empty &#; entity"),
    art("journals/uni/Unknown", List("N"), "unknown &notanentity; here"),
    art("journals/uni/Tail", List("T Author"), "Tail record survives")
  )

  private lazy val run: JobResult = {
    val dir = tempDir("unicode")
    val f = writeLatin1(dir.resolve("in").resolve("u.xml"), dblpDocument(records*))
    ok(DblpExtractJob.run(localConf(dir), params(dir, "unicode"), List(f.toString)))
  }

  private lazy val works: Map[String, WorkRecord] =
    read[WorkRecord](run, "works").map(w => w.workId -> w).toMap

  private lazy val mentions: Map[String, List[AuthorMention]] =
    read[AuthorMention](run, "author-mentions")
      .groupBy(_.workId)
      .view
      .mapValues(_.sortBy(_.position))
      .toMap

  private lazy val venues: Map[String, Venue] =
    read[Venue](run, "venues").map(v => v.venueId -> v).toMap

  private def names(key: String): List[String] = mentions("dblp:" + key).map(_.rawName)

  test("ADV-2.01 raw ISO-8859-1 bytes (0xFC, 0xE9, 0xC5, 0xF6) decode to the right characters") {
    assertEquals(names("journals/uni/Raw"), List(Mueller, Jose, Angstroem))
    assertEquals(works("dblp:journals/uni/Raw").title, "Raw " + Mueller + " title")
  }

  test("ADV-2.02 DTD named entities decode to the same strings as the raw bytes") {
    assertEquals(
      names("journals/uni/Named"),
      List(Mueller, Jose, Angstroem, "Straße")
    )
    assertEquals(works("dblp:journals/uni/Named").title, "Named " + Mueller + " title")
  }

  test("ADV-2.03 numeric references: decimal, hex, astral plane and CJK") {
    assertEquals(names("journals/uni/Numeric"), List(Mueller, Mueller, "张伟"))
    assertEquals(
      works("dblp:journals/uni/Numeric").title,
      "Emoji 😀 and CJK 张伟"
    )
  }

  test("ADV-2.04 a decomposed name keeps its raw form but its normalized name is the NFC form") {
    val m = mentions("dblp:journals/uni/Decomposed").head
    assertEquals(m.rawName, MuellerDecomposed, "raw form is kept verbatim")
    assertNotEquals(m.rawName, Mueller)
    assertEquals(m.normalizedName, Hashing.normalizeKey(Mueller))
    assertEquals(m.normalizedName, Hashing.normalizeKey(MuellerDecomposed))
    assertEquals(m.normalizedName, Hashing.nfc(MuellerDecomposed).toLowerCase)
    // precomposed and decomposed authors of different papers get the same normalized name
    val precomposed = mentions("dblp:journals/uni/Raw").head
    assertEquals(precomposed.normalizedName, m.normalizedName)
    // ... but they are different mentions with different IDs (identity is entity resolution's job)
    assertNotEquals(precomposed.mentionId, m.mentionId)
  }

  test(
    "ADV-2.05 confusable characters are not folded: distinct normalized names, distinct mentions"
  ) {
    val ms = mentions("dblp:journals/uni/Confusable")
    assertEquals(ms.size, 4)
    assertEquals(ms(0).normalizedName, "wei wang")
    assertEquals(ms(1).rawName, "Wei Wаng")
    assertEquals(ms(1).normalizedName, "wei wаng")
    assertNotEquals(ms(0).normalizedName, ms(1).normalizedName)
    assertEquals(ms(2).rawName, "Ｗei Wang")
    assertNotEquals(ms(0).normalizedName, ms(2).normalizedName)
    // an inner double space is collapsed by the XML text rule, so it is the same name as ms(0)
    assertEquals(ms(3).rawName, "Wei Wang")
    assertEquals(ms(3).normalizedName, ms(0).normalizedName)
    // four mentions: four IDs, nothing merged by name
    assertEquals(ms.map(_.mentionId).distinct.size, 4)
  }

  test("ADV-2.06 venue IDs follow the NFC rule: three spellings of one venue give one venue") {
    val ids = List("journals/uni/V1", "journals/uni/V2", "journals/uni/V3").map(k =>
      works("dblp:" + k).venueId.get
    )
    assertEquals(ids.distinct.size, 1, ids.toString)
    assertEquals(ids.head, StableIds.venueId("Université de Paris"))
    assertEquals(ids.head, StableIds.venueId("Université de Paris"))
    assert(venues.contains(ids.head), "the venue record exists once")
    assertEquals(venues.values.count(_.venueId == ids.head), 1)
  }

  test("ADV-2.07 &amp; is decoded once: no double decoding of &amp;uuml; or &amp;#252;") {
    val w = works("dblp:journals/uni/Amp")
    assertEquals(w.title, "A &uuml; B <b> &#252; \"q\"")
    assertEquals(names("journals/uni/Amp"), List("A & B"))
  }

  test("ADV-2.08 CRLF, tab and runs of spaces collapse to single spaces") {
    assertEquals(works("dblp:journals/uni/Ws").title, "Multi line title with gaps")
    assertEquals(names("journals/uni/Ws"), List("Line Break"))
  }

  test(
    "ADV-2.09 invalid character references and malformed entities are rejected as malformed_xml"
  ) {
    val bad =
      List("Nul", "Surrogate", "TooBig", "NonChar", "NoSemi", "EmptyEnt", "EmptyNum", "Unknown")
    bad.foreach { k =>
      val key = "journals/uni/" + k
      assert(!works.contains("dblp:" + key), "accepted although invalid: " + k)
      val hits = rejectReasons(run).filter(r => rejects(run, r).exists(v => srcId(v).contains(key)))
      assertEquals(hits, List("malformed_xml"), k)
    }
  }

  test("ADV-2.10 the record after every invalid one is still read") {
    assertEquals(works("dblp:journals/uni/Tail").title, "Tail record survives")
  }

  test("ADV-2.11 mention IDs do not depend on how a name is spelled (same key and position)") {
    // Raw, Named and Numeric are different records, but the formula only uses source, snapshot,
    // record key and position: the ID is stable under re-spelling of the name.
    val a = mentions("dblp:journals/uni/Raw").head
    assertEquals(
      a.mentionId,
      StableIds.mentionId(
        org.scholarchain.core.SourceType.Dblp,
        AdvSupport.DblpFixtureLabel,
        "journals/uni/Raw",
        0
      )
    )
  }

  test("ADV-2.12 output is valid UTF-8 JSON; an astral character survives the round trip") {
    val line = lines(run, "works").find(_.contains("journals/uni/Numeric")).get
    val bytes = line.getBytes(StandardCharsets.UTF_8)
    assertEquals(new String(bytes, StandardCharsets.UTF_8), line)
    assertEquals(ujson.read(line)("title").str, "Emoji 😀 and CJK 张伟")
  }

  test("ADV-2.13 a UTF-8 file is decoded correctly when the input charset is configured") {
    val dir = tempDir("utf8")
    val doc = dblpDocument(art("journals/uni/Utf8", List(Mueller, "张伟"), "UTF-8 😀"))
    val f = writeUtf8(dir.resolve("in").resolve("u.xml"), doc)
    val conf = localConf(dir)
    conf.set("scholarchain.dblp.input.charset", "UTF-8")
    val r = ok(DblpExtractJob.run(conf, params(dir, "utf8"), List(f.toString)))
    assertEquals(read[WorkRecord](r, "works").map(_.title), List("UTF-8 😀"))
    assertEquals(
      read[AuthorMention](r, "author-mentions").sortBy(_.position).map(_.rawName),
      List(Mueller, "张伟")
    )
  }

  test(
    "ADV-2.14 the default input charset is ISO-8859-1 (documented): UTF-8 bytes are not guessed"
  ) {
    val dir = tempDir("utf8-default")
    val doc = dblpDocument(art("journals/uni/Moji", List("x"), Mueller))
    val f = writeUtf8(dir.resolve("in").resolve("u.xml"), doc)
    val r = ok(DblpExtractJob.run(localConf(dir), params(dir, "utf8d"), List(f.toString)))
    val title = read[WorkRecord](r, "works").map(_.title).head
    assertEquals(
      title,
      new String(Mueller.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1)
    )
  }
}
