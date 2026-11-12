package org.scholarchain.hadoop.dblp

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.security.MessageDigest
import org.scholarchain.hadoop.TestSupport

/** The DTD resource, entity resolution and the record parser (H2). */
class DblpParserSpec extends munit.FunSuite {

  private val entities = DblpEntities.bundled()
  private val parser = DblpParser(entities)

  private def parse(xml: String): DblpRecord =
    parser.parse(xml).fold(f => fail("parse failed: " + f), identity)

  // ---- DTD resource ------------------------------------------------------------------------

  private def sha256(bytes: Array[Byte]): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).map("%02x".format(_)).mkString

  /** P4-14: the bundled resource is byte-identical to the pinned DTD, sha256 03ec35cb... (13,134
    * bytes), and its checksum is the one that the dataset manifest records for the DTD.
    */
  private val PinnedDtdSha256 = "03ec35cb34a4227572a0e89da407b06b6e44a6cc23e19cabc3b49b702a5f897d"

  private def resourceBytes: Array[Byte] = {
    val in = getClass.getResourceAsStream(DblpEntities.DtdResource)
    try in.readAllBytes()
    finally in.close()
  }

  /** The sha256 that `datasets/dataset-manifest.yaml` gives for `dblp-2023-06-28.dtd` (read as
    * text, no YAML library).
    */
  private def manifestDtdSha256: String = {
    val text = new String(
      Files.readAllBytes(TestSupport.repoRoot.resolve("datasets/dataset-manifest.yaml")),
      StandardCharsets.UTF_8
    )
    "dblp-2023-06-28\\.dtd:\\s*\\n\\s*sha256:\\s*\"([0-9a-f]{64})\"".r
      .findFirstMatchIn(text)
      .map(_.group(1))
      .getOrElse(fail("the manifest has no sha256 for dblp-2023-06-28.dtd"))
  }

  test("the bundled DTD resource's sha256 equals the manifest's value for the DTD (P4-14)") {
    assertEquals(manifestDtdSha256, PinnedDtdSha256)
    assertEquals(sha256(resourceBytes), manifestDtdSha256)
    assertEquals(resourceBytes.length, 13134)
  }

  test("the bundled DTD is byte-identical to the pinned DTD, when the pinned file is present") {
    val raw = TestSupport.repoRoot.resolve("datasets/raw/dblp/2026-11-01/dblp-2023-06-28.dtd")
    if (!Files.isRegularFile(raw))
      println(
        "note: the pinned DTD is not present; the byte comparison is skipped (clean checkout)"
      )
    else {
      val pinned = Files.readAllBytes(raw)
      assertEquals(sha256(pinned), PinnedDtdSha256)
      assertEquals(resourceBytes.toList, pinned.toList)
    }
  }

  // ---- entities ----------------------------------------------------------------------------

  test("the DTD declares 65 general entities, parsed without any network access") {
    assertEquals(entities.size, 65)
    assertEquals(entities.table("uuml"), "&#252;")
    assertEquals(entities.table("reg"), "&#174;")
    assertEquals(entities.table("szlig"), "&#223;")
    assert(!entities.table.contains("field"), "parameter entities are not general entities")
  }

  test("entities in comments of the DTD are ignored") {
    val e = DblpEntities.fromDtd("<!-- <!ENTITY hidden \"&#1;\"> --><!ENTITY shown \"&#2;\">")
    assertEquals(e.table.keySet, Set("shown"))
  }

  test("substitution leaves predefined entities and numeric references to the parser") {
    assertEquals(
      entities.substitute("a &amp; b &lt; &#x5F20; &uuml;"),
      "a &amp; b &lt; &#x5F20; &#252;"
    )
    assertEquals(entities.substitute("&undefinedname; stays"), "&undefinedname; stays")
    assertEquals(entities.substitute("no entity"), "no entity")
    assertEquals(entities.substitute("lone & ampersand"), "lone & ampersand")
  }

  // ---- parser ------------------------------------------------------------------------------

  test("entities from the DTD are resolved in text and attributes") {
    val r = parse(
      "<article mdate=\"2020-01-01\" key=\"journals/x/A\"><author>Gerhard M&uuml;ller</author>" +
        "<title>Caf&eacute; &amp; na&iuml;ve &#x5F20;</title></article>"
    )
    assertEquals(r.authors.map(_.text), List("Gerhard Müller"))
    assertEquals(r.title, Some("Café & naïve 张"))
  }

  test("an undefined entity is a malformed record, not a silent change") {
    val f = parser.parse("<article key=\"journals/x/A\"><title>a &nosuch; b</title></article>")
    assertEquals(f.left.map(_.reason), Left("malformed_xml"))
  }

  test("a multiline title is collapsed to one line, inline markup is removed") {
    val r = parse(
      "<inproceedings mdate=\"2020-01-01\" key=\"conf/x/A\"><title>XGBoost: A Scalable Tree\n   Boosting <i>System</i>\n and <sub>x</sub>.</title></inproceedings>"
    )
    assertEquals(r.title, Some("XGBoost: A Scalable Tree Boosting System and x."))
  }

  test("mdate may come before or after key; optional fields may be missing") {
    val a = parse("<article mdate=\"2020-01-01\" key=\"journals/x/A\"><title>t</title></article>")
    val b = parse("<article key=\"journals/x/A\" mdate=\"2020-01-01\"><title>t</title></article>")
    assertEquals(a, b)
    assertEquals(a.mdate, Some("2020-01-01"))
    val bare = parse("<book key=\"books/x/A\"><title>t</title></book>")
    assertEquals(bare.mdate, None)
    assertEquals(bare.first("year"), None)
    assertEquals(bare.authors, Nil)
  }

  test("repeated authors keep their order and are not merged") {
    val r = parse(
      "<article key=\"journals/x/A\"><author>Yoshua Bengio</author><author>Geoffrey E. Hinton</author><author>Yoshua Bengio</author><title>t</title></article>"
    )
    assertEquals(
      r.authors.map(_.text),
      List("Yoshua Bengio", "Geoffrey E. Hinton", "Yoshua Bengio")
    )
  }

  test("the orcid attribute and other attributes are kept on the field") {
    val r = parse(
      "<data key=\"data/x/1\"><author orcid=\"0000-0002-1825-0097\" aux=\"a\">Josiah Carberry</author><ee type=\"oa\">https://doi.org/10.1/x</ee><title>t</title></data>"
    )
    assertEquals(r.authors.head.attrs.get("orcid"), Some("0000-0002-1825-0097"))
    assertEquals(r.fields.find(_.name == "ee").get.attrs, Map("type" -> "oa"))
  }

  test("all ten DTD record types parse") {
    DblpRecordTypes.All.foreach { t =>
      val r = parse(s"<$t mdate=\"2020-01-01\" key=\"k/x/1\"><title>t</title></$t>")
      assertEquals(r.recordType, t)
    }
  }

  test("a record with no key, an unknown element or broken markup is rejected with a reason") {
    assertEquals(
      parser.parse("<article><title>t</title></article>").left.map(_.reason),
      Left("missing_key")
    )
    assertEquals(
      parser.parse("<foo key=\"a/b\"></foo>").left.map(_.reason),
      Left("unsupported_record_type")
    )
    assertEquals(
      parser.parse("<article key=\"a/b\"><title>t</article>").left.map(_.reason),
      Left("malformed_xml")
    )
    assertEquals(parser.parse("not xml at all").left.map(_.reason), Left("malformed_xml"))
  }

  test("every record of the real (25) and the synthetic (11) sample parses (P4-14, P4-24)") {
    // The synthetic sample's GarciaB20 uses &times;, which the pinned DTD declares (P4-14 replaced
    // the undeclared &mdash;), so no record of either sample fails.
    List(TestSupport.DblpRealSample -> 25, TestSupport.DblpSyntheticSample -> 11).foreach {
      case (name, expected) =>
        val text = TestSupport.read(TestSupport.sample(name))
        val records =
          "(?s)<(article|inproceedings|proceedings|book|incollection|phdthesis|mastersthesis|www|person|data)[ >].*?</\\1>".r
            .findAllIn(text)
            .toList
        assertEquals(records.size, expected, name)
        assertEquals(records.filter(x => parser.parse(x).isLeft), Nil, name)
    }
    val garcia = TestSupport
      .read(TestSupport.sample(TestSupport.DblpSyntheticSample))
      .split("(?<=</article>)")
      .find(_.contains("journals/synthetic/GarciaB20"))
      .get
    assert(garcia.contains("&times;"))
    assertEquals(
      parser.parse(garcia).toOption.get.title,
      Some("Unicode & entity handling in bibliographic records: café × naïve test.")
    )
  }

  test(
    "a labelled fixture (not a sample) with an entity the DTD does not declare is malformed_xml"
  ) {
    val fixture = TestSupport.read(
      TestSupport.repoRoot.resolve(
        "modules/hadoop/src/test/resources/dblp/fixture_undeclared_entity.xml"
      )
    )
    val record = "(?s)<article .*?</article>".r.findFirstIn(fixture).get
    assert(record.contains("&mdash;"))
    assert(!entities.table.contains("mdash"))
    assertEquals(parser.parse(record).left.map(_.reason), Left("malformed_xml"))
  }

  test("record types, real sample: every type present in the dump is covered") {
    val text = TestSupport.read(TestSupport.sample(TestSupport.DblpRealSample))
    val types =
      "<(article|inproceedings|proceedings|book|incollection|phdthesis|mastersthesis|www|data)[ >]".r
        .findAllMatchIn(text)
        .map(_.group(1))
        .toSet
    assertEquals(types, DblpRecordTypes.AllSet - "person")
  }
}
