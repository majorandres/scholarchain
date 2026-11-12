package org.scholarchain.hadoop

import org.scholarchain.core.{
  EntityKind,
  ExactIdentifierGroup,
  GroupMember,
  IdentifierIndexEntry,
  Provenance,
  SchemaVersions,
  SourceType
}

/** P4-2: J05 collapses the members of a complete exact group inside each block, and never drops a
  * member of a conflict or truncated group. The chain runs J04's real output into J05.
  *
  * Fixture (three scenarios, one J04 run, one J05 run). IDs are `sc-mention:v1:<64 x char>`.
  *
  *   - Ann Lee: group G1 (ORCID 1) = mentions 1, 2, 3, all named "Ann Lee"; mention 4 is "Ann Lee"
  *     too and in no group. They share one key, so 2 and 3 collapse into 1: block {1, 4}.
  *   - Bo Chen / Bo Chang: group G2 (ORCID 2) = mentions 5, 6, 7. Mention 6 is "Bo Chang" (another
  *     name variant), 5 and 7 are "Bo Chen"; 8 is "Bo Chen" and 9 is "Bo Chang", in no group. Block
  *     chen: {5, 8} (7 collapsed). Block chang: {6, 9}: 6 is blocked because no member of G2 was
  *     kept in that block.
  *   - Cy Park (review finding 2): mentions a, b, c named "Cy Park". OpenAlex author A1 is held by
  *     a and b (a complete group). ORCID 3 is held by b and c, whose OpenAlex author sets {A1} and
  *     {A9} are disjoint: an exact conflict. b is in a conflict, so it is blocked: {a, b, c}.
  */
class ExactCollapseSpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(600, "s")

  private val Orc1 = "orcid:0000-0002-1825-0097"
  private val Orc2 = "orcid:0000-0001-5109-3700"
  private val Orc3 = "orcid:0000-0002-1694-233X"

  private def id(c: Char): String = "sc-mention:v1:" + c.toString * 64

  private def prov(id: String): Provenance =
    Provenance(SourceType.Dblp, "snap", id, TestSupport.runId("collapse"), "p", 1)

  private def entry(identifier: String, c: Char, all: List[String]): String =
    upickle.default.write(
      IdentifierIndexEntry(
        1,
        identifier,
        identifier.takeWhile(_ != ':'),
        EntityKind.MentionEntity,
        id(c),
        all,
        prov(id(c))
      )
    )

  private def input(c: Char, name: String, all: List[String]): String =
    upickle.default.write(
      MentionBlockingInput(
        1,
        id(c),
        "dblp:conf/x/W" + c,
        name,
        Some(2020),
        None,
        Nil,
        None,
        all,
        prov(id(c))
      )
    )

  private val entries: List[String] = List(
    entry(Orc1, '1', List(Orc1)),
    entry(Orc1, '2', List(Orc1)),
    entry(Orc1, '3', List(Orc1)),
    entry(Orc2, '5', List(Orc2)),
    entry(Orc2, '6', List(Orc2)),
    entry(Orc2, '7', List(Orc2)),
    entry("openalex:A1", 'a', List("openalex:A1")),
    entry("openalex:A1", 'b', List("openalex:A1", Orc3)),
    entry(Orc3, 'b', List("openalex:A1", Orc3)),
    entry(Orc3, 'c', List("openalex:A9", Orc3)),
    entry("openalex:A9", 'c', List("openalex:A9", Orc3))
  )

  private val mentions: List[String] = List(
    input('1', "Ann Lee", List(Orc1)),
    input('2', "Ann Lee", List(Orc1)),
    input('3', "Ann Lee", List(Orc1)),
    input('4', "Ann Lee", Nil),
    input('5', "Bo Chen", List(Orc2)),
    input('6', "Bo Chang", List(Orc2)),
    input('7', "Bo Chen", List(Orc2)),
    input('8', "Bo Chen", Nil),
    input('9', "Bo Chang", Nil),
    input('a', "Cy Park", List("openalex:A1")),
    input('b', "Cy Park", List("openalex:A1", Orc3)),
    input('c', "Cy Park", List("openalex:A9", Orc3))
  )

  final case class Chained(j04: JobResult, j05: BlockingResult)

  /** J04 runs with the default cap; J05 with `cap` (a low cap makes blocks oversize, not groups).
    */
  private def chained(cap: Int = 1000): Chained = {
    val dir = TestSupport.tempDir("collapse")
    val idx = TestSupport.write(dir.resolve("index/part-0.jsonl"), entries.mkString("\n") + "\n")
    val men = TestSupport.write(dir.resolve("men/part-0.jsonl"), mentions.mkString("\n") + "\n")
    val p4 = TestSupport.params(dir.resolve("out"), "collapse", 1)
    val params = TestSupport.params(dir.resolve("out"), "collapse", 2, maxBlock = cap)
    val conf = TestSupport.localConf(dir)
    val j04 = ExactIdentifierJoinJob.run(conf, p4, List(idx.toString))
    assert(j04.success, j04.diagnostics)
    // J05 takes J04's output root and reads exact-matches/, exact-conflicts/ and exact-truncated/
    val j05 = BlockingKeyJob.run(
      conf,
      params,
      List(dir.resolve("men").toString),
      Nil,
      Nil,
      List(j04.outputPath)
    )
    assert(j05.success, j05.rounds.map(_.diagnostics).mkString("; "))
    Chained(j04, j05)
  }

  private lazy val c = chained()

  private def blocks(x: Chained): Map[String, Set[String]] =
    x.j05.rounds
      .flatMap(r => TestSupport.lines(r.outputPath, "blocks"))
      .map(upickle.default.read[BlockRecord](_))
      .map(b => b.blockingKey -> b.members.map(_.entityId).toSet)
      .toMap

  test("J04 classifies the fixture: three complete groups and one exact conflict") {
    val g = (d: String) =>
      TestSupport.lines(c.j04.outputPath, d).map(upickle.default.read[ExactIdentifierGroup](_))
    assertEquals(
      g("exact-matches").map(_.identifierKey).sorted,
      List(Orc1, Orc2, "openalex:A1").sorted
    )
    assertEquals(g("exact-conflicts").map(_.identifierKey), List(Orc3))
    assertEquals(g("exact-conflicts").head.members.map(_.entityId), List(id('b'), id('c')))
    assertEquals(
      g("exact-matches").find(_.identifierKey == "openalex:A1").get.members,
      List(
        GroupMember(EntityKind.MentionEntity, id('a')),
        GroupMember(EntityKind.MentionEntity, id('b'))
      )
    )
  }

  test("a complete group whose members share a key collapses to its first member") {
    assertEquals(blocks(c)("rk1|0|lee|a"), Set(id('1'), id('4')))
  }

  test("a member of a complete group under another name variant is blocked") {
    val b = blocks(c)
    assertEquals(b("rk1|0|chen|b"), Set(id('5'), id('8'))) // 7 collapsed into 5
    assertEquals(b("rk1|0|chang|b"), Set(id('6'), id('9'))) // 6 is blocked in its own block
  }

  test(
    "review finding 2: a member of a conflict group is blocked, even if a complete group holds it"
  ) {
    val park = blocks(c)("rk1|0|park|c")
    assert(park.contains(id('b')), park.toString)
    assertEquals(park, Set(id('a'), id('b'), id('c')))
  }

  test("collapsed members are counted as EXACT_GROUP_MEMBERS_COLLAPSED and are not mapper drops") {
    val r0 = c.j05.rounds.head
    assertEquals(r0.counter("EXACT_GROUP_MEMBERS_COLLAPSED"), 3L) // 2, 3 and 7
    // every mention is read and emitted under its key; none is excluded before blocking
    assertEquals(r0.counter(C.InputRecords), 12L)
    assertEquals(r0.counter(C.AcceptedRecords), 12L)
    assertEquals(r0.counter("EXACT_MATCHED_EXCLUDED"), 0L) // the counter of the first version
    assertEquals(r0.counter(C.BlockKeysEmitted), 12L)
  }

  test("collapsed members do not count toward the block cap") {
    // cap 2: the lee block has 4 members, 2 collapse, so 2 remain and the block is not oversize
    val capped = chained(cap = 2)
    assertEquals(blocks(capped).get("rk1|0|lee|a"), Some(Set(id('1'), id('4'))))
    assertEquals(
      capped.j05.rounds.head.counter("EXACT_GROUP_MEMBERS_COLLAPSED"),
      3L
    )
  }

  test("a truncated group is never collapsed: its members all reach blocking") {
    // cap 2 on J04: the group of ORCID 1 and 2 (3 members each) is truncated, so the J05 reader
    // must keep 1, 2, 3 and 5, 6, 7. The members of J04's oversize-groups/ are in no group record.
    val dir = TestSupport.tempDir("collapse-trunc")
    val idx = TestSupport.write(dir.resolve("index/part-0.jsonl"), entries.mkString("\n") + "\n")
    val men = TestSupport.write(dir.resolve("men/part-0.jsonl"), mentions.mkString("\n") + "\n")
    val p4 = TestSupport.params(dir.resolve("out"), "collapse-trunc", 1, maxBlock = 2)
    val conf = TestSupport.localConf(dir)
    val j04 = ExactIdentifierJoinJob.run(conf, p4, List(idx.toString))
    assert(j04.success, j04.diagnostics)
    assertEquals(j04.counter("EXACT_TRUNCATED_GROUPS"), 2L) // ORCID 1 and ORCID 2
    val p5 = TestSupport.params(dir.resolve("out"), "collapse-trunc", 2, maxBlock = 1000)
    val j05 = BlockingKeyJob.run(
      conf,
      p5,
      List(dir.resolve("men").toString),
      Nil,
      Nil,
      List(j04.outputPath)
    )
    assert(j05.success)
    val b = j05.rounds
      .flatMap(r => TestSupport.lines(r.outputPath, "blocks"))
      .map(upickle.default.read[BlockRecord](_))
      .map(x => x.blockingKey -> x.members.map(_.entityId).toSet)
      .toMap
    assertEquals(b("rk1|0|lee|a"), Set(id('1'), id('2'), id('3'), id('4')))
    assertEquals(b("rk1|0|chen|b"), Set(id('5'), id('7'), id('8')))
    assertEquals(j05.rounds.head.counter("EXACT_GROUP_MEMBERS_COLLAPSED"), 0L)
    assert(SchemaVersions.Records == 1)
  }
}
