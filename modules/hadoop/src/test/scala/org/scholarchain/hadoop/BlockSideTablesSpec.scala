package org.scholarchain.hadoop

import java.nio.file.{Files, Path}
import org.scholarchain.core.{
  EntityKind,
  ExactIdentifierGroup,
  GroupMember,
  OversizeGroupMember,
  SourceType,
  Wire
}

/** J05's table of J04's groups (P4-2, P4-22): read from the `exact-matches/`, `exact-conflicts/`,
  * `exact-truncated/` and `oversize-groups/` directories of a J04 output root.
  *
  * Rule: a member of a complete group has the IDs of its complete groups; a member of a conflict or
  * truncated group is never dropped; nothing depends on the order the directories are read in.
  */
class BlockSideTablesSpec extends munit.FunSuite {

  private def prov =
    Jobs.provenance(SourceType.Dblp, "s", "r", "sc-run:v1:" + "a" * 64, "test")

  private def group(
      key: String,
      ids: List[String],
      conflict: Boolean = false,
      truncated: Boolean = false
  ): ExactIdentifierGroup =
    ExactIdentifierGroup(
      1,
      key,
      "doi",
      ids.map(i => GroupMember(EntityKind.MentionEntity, i)),
      ids.size + (if (truncated) 3 else 0),
      truncated,
      List(SourceType.Dblp),
      if (conflict) List("orcid") else Nil,
      prov
    )

  private def evictedLine(kind: EntityKind, id: String): String =
    upickle.default.write(OversizeGroupMember(1, "doi:10.1/z", kind, id, prov))

  private def root(
      matches: List[ExactIdentifierGroup],
      conflicts: List[ExactIdentifierGroup],
      truncated: List[ExactIdentifierGroup],
      evicted: List[(EntityKind, String)] = Nil
  ): Path = {
    val dir: Path = TestSupport.tempDir("sidetables")
    def put(d: String, gs: List[ExactIdentifierGroup]): Unit =
      if (gs.nonEmpty) {
        Files.createDirectories(dir.resolve(d))
        Files.writeString(
          dir.resolve(d).resolve("part-r-00000"),
          gs.map(Wire.write(_)).mkString("", "\n", "\n")
        )
      }
    put("exact-matches", matches)
    put("exact-conflicts", conflicts)
    put("exact-truncated", truncated)
    // the members that J04 evicted from a truncated group (P4-22)
    if (evicted.nonEmpty) {
      Files.createDirectories(dir.resolve("oversize-groups"))
      Files.writeString(
        dir.resolve("oversize-groups").resolve("part-r-00000"),
        evicted.map { case (k, i) => evictedLine(k, i) }.mkString("", "\n", "\n")
      )
    }
    // other J04 outputs below the root are not read
    Files.createDirectories(dir.resolve("rejects"))
    Files.writeString(dir.resolve("rejects").resolve("part-r-00000"), "{not a group}\n")
    dir
  }

  private def load(r: Path): ExactGroupTable = {
    val conf = TestSupport.localConf(r)
    conf.set(BlockingKeysConf.ExactRoots, r.toString)
    ExactGroupTable.load(conf)
  }

  test("the table holds the complete groups of each member, and the members of the others") {
    val r = root(
      matches =
        List(group("doi:10.1/x", List("m1", "m2", "m3")), group("doi:10.1/y", List("m2", "m4"))),
      conflicts = List(group("orcid:0000-0002-1825-0097", List("m2", "m9"), conflict = true)),
      truncated = List(group("doi:10.1/z", List("t1", "t2"), truncated = true)),
      // t3 was evicted from the truncated group, and m4 is evicted from one while it is in a
      // complete group too (P4-22); a researcher is not blocked, so it is not kept
      evicted = List(
        (EntityKind.MentionEntity, "t3"),
        (EntityKind.MentionEntity, "m4"),
        (EntityKind.ResearcherEntity, "r1")
      )
    )
    val t = load(r)
    assertEquals(t.groups("m4").size, 1) // m4 is also in a complete group
    assertEquals(t.groups("t3"), Nil)
    assertEquals(t.groups("m1").size, 1)
    assertEquals(t.groups("m2").size, 2) // m2 is in two complete groups
    assertEquals(t.groups("m3"), t.groups("m1")) // same group ID
    assertEquals(t.groups("m9"), Nil) // a conflict member is in no complete group
    assertEquals(t.neverDropped, Set("m2", "m9", "t1", "t2", "t3", "m4"))
    assertEquals(t.groups("t1"), Nil)
    assertEquals(t.groups("unknown"), Nil)
  }

  test("nothing is read when no J04 root is given, and a missing directory is an empty table") {
    val conf = TestSupport.localConf(TestSupport.tempDir("sidetables-none"))
    assertEquals(ExactGroupTable.load(conf).groupsOf, Map.empty[String, List[Int]])
    assertEquals(load(root(Nil, Nil, Nil)).neverDropped, Set.empty[String])
  }

  test("a table above maxSideTableEntries fails loudly") {
    val r = root(matches = List(group("doi:10.1/x", List("m1", "m2", "m3"))), Nil, Nil)
    val conf = TestSupport.localConf(r)
    conf.set(BlockingKeysConf.ExactRoots, r.toString)
    conf.setInt(BlockingKeysConf.MaxSideTableEntries, 2)
    val e = intercept[IllegalStateException](ExactGroupTable.load(conf))
    assert(e.getMessage.contains(BlockingKeysConf.MaxSideTableEntries), e.getMessage)
  }
}
