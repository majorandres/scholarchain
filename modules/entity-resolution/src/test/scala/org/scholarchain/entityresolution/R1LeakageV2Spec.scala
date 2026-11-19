package org.scholarchain.entityresolution

import java.nio.file.Files

/** Part B repair-01, P5-21 finding 3 (module part): the leakage check forbids every `labels-vN`,
  * not only `labels-v1`.
  */
class R1LeakageV2Spec extends munit.FunSuite {

  private def plant(version: String): List[String] = {
    val root = Files.createTempDirectory("er-r1-plant")
    val d = Files.createDirectories(root.resolve("clustering"))
    Files.writeString(
      d.resolve("Planted.scala"),
      "package x\nobject P { val f = \"" + version + ".csv\" }\n"
    )
    LeakageCheck.checkedDirs(root).flatMap(LeakageCheck.violations)
  }

  test("a planted labels-v2 reference is found") {
    val found = plant("labels-v2")
    assert(found.exists(_.contains("the labels file")), found.toString)
  }

  test("every labels-vN is found, and a name that is not a labels file is not") {
    List("labels-v1", "labels-v3", "labels-v10").foreach { v =>
      assert(plant(v).nonEmpty, v)
    }
    assertEquals(plant("labels-vX"), Nil)
    assertEquals(plant("labels"), Nil)
  }

  test("the real sources carry no labels-vN outside evaluation, queue and cli") {
    val pkg = LeakageCheck.mainPackage()
    assertEquals(LeakageCheck.checkedDirs(pkg).flatMap(LeakageCheck.violations), Nil)
  }
}
