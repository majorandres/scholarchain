package org.scholarchain.tests

import java.nio.file.{Files, Path, Paths, StandardCopyOption}

import scala.jdk.CollectionConverters.*
import scala.util.Using

/** Requirement E13 (no label leakage into matching), phase 05 Part B1 item 5.
  *
  * The module's own scanner (`LeakageCheck` in `LeakageSpec`) lives in the module's test tree,
  * which the integration tests cannot reach and may not edit. This suite therefore holds an
  * independent scanner with the same rule and a wider pattern list (every labels file version, not
  * only `labels-v1`), runs it over the real module sources, and proves it is not blind by planting
  * a reference in a copy of those sources under a temporary directory. The module's sources are
  * only read, never written.
  *
  * Rule: only the packages `evaluation`, `queue` and `cli` may name the gold directory, a labels
  * file or the evaluation package. Everything else (policy, scoring, clustering, resolve,
  * adjudication, exact, load, io, model, config) may not.
  */
class ErLabelLeakageSpec extends munit.FunSuite {

  private val Allowed = Set("evaluation", "queue", "cli")

  private val Forbidden: List[(String, scala.util.matching.Regex)] = List(
    "the gold path" -> "(?i)\\bgold\\b".r,
    "a labels file" -> "labels-v[0-9]+".r,
    "the evaluation package" -> "entityresolution\\.evaluation".r,
    "an import of an evaluation package" -> "(?m)^\\s*import\\s+.*\\bevaluation\\b".r,
    "a use of Evaluation.run" -> "\\bEvaluation\\s*\\.\\s*run\\b".r
  )

  private def scalaFiles(root: Path): List[Path] =
    if (!Files.isDirectory(root)) Nil
    else
      Using.resource(Files.walk(root))(
        _.iterator().asScala.filter(_.toString.endsWith(".scala")).toList.sortBy(_.toString)
      )

  /** Violations in every file of `root` outside the allowed first-level packages. */
  private def violations(root: Path): List[String] =
    scalaFiles(root)
      .filterNot(f => Allowed.contains(root.relativize(f).getName(0).toString))
      .flatMap { f =>
        val text = Files.readString(f)
        Forbidden.collect {
          case (what, re) if re.findFirstIn(text).isDefined =>
            root.relativize(f).toString + " references " + what
        }
      }

  private def findUp(rel: Path): Path = {
    var cur = Paths.get("").toAbsolutePath
    while (cur != null) {
      val cand = cur.resolve(rel)
      if (Files.exists(cand)) return cand
      cur = cur.getParent
    }
    throw new IllegalStateException(
      "not found from " + Paths.get("").toAbsolutePath + ": " + rel
    )
  }

  private val pkg: Path = findUp(
    Paths.get(
      "modules",
      "entity-resolution",
      "src",
      "main",
      "scala",
      "org",
      "scholarchain",
      "entityresolution"
    )
  )

  /** A copy of the module's main package under a temp directory, so a plant never touches modules/.
    */
  private def copyOfModule(): Path = {
    val dst = Files.createTempDirectory("er-leak-copy")
    scalaFiles(pkg).foreach { f =>
      val to = dst.resolve(pkg.relativize(f).toString)
      Files.createDirectories(to.getParent)
      Files.copy(f, to, StandardCopyOption.REPLACE_EXISTING)
    }
    dst
  }

  test("E13: the module sources have the packages the rule is about (the scan is not empty)") {
    val dirs = Using.resource(Files.list(pkg))(
      _.iterator().asScala.filter(Files.isDirectory(_)).map(_.getFileName.toString).toSet
    )
    List("policy", "scoring", "clustering", "resolve", "adjudication", "exact", "load").foreach(p =>
      assert(dirs.contains(p), p)
    )
    Allowed.foreach(p => assert(dirs.contains(p), p))
    assert(scalaFiles(pkg).size > 20)
  }

  test(
    "E13: no matching, scoring, clustering or adjudication source names the gold path, a labels file or evaluation"
  ) {
    assertEquals(violations(pkg), Nil)
  }

  test("E13: the scanner is not blind: the allowed packages do carry such references") {
    val inAllowed =
      scalaFiles(pkg).filter(f => Allowed.contains(pkg.relativize(f).getName(0).toString))
    val hits = inAllowed.flatMap(f =>
      Forbidden.filter { case (_, re) => re.findFirstIn(Files.readString(f)).isDefined }.map(_._1)
    )
    assert(hits.contains("a labels file"), hits.toString)
    assert(
      hits.contains("the gold path") || hits.contains("an import of an evaluation package"),
      hits.toString
    )
  }

  test("E13: a copy of the real sources is clean, and each planted reference makes the scan fail") {
    val clean = copyOfModule()
    assertEquals(violations(clean), Nil)
    val plants = List(
      (
        "scoring/Scorer.scala",
        "object Plant { val p = \"modules/entity-resolution/gold/labels-v2.csv\" }",
        "the gold path"
      ),
      ("scoring/Scorer.scala", "object Plant { val f = \"labels-v2\" }", "a labels file"),
      ("policy/Policy.scala", "object Plant { val f = \"labels-v1.csv\" }", "a labels file"),
      (
        "clustering/Clusterer.scala",
        "import org.scholarchain.entityresolution.evaluation.Evaluation",
        "the evaluation package"
      ),
      ("resolve/Decider.scala", "object Plant { val gold = 1 }", "the gold path"),
      ("resolve/Resolver.scala", "import evaluation._", "an import of an evaluation package"),
      (
        "adjudication/Adjudicator.scala",
        "object Plant { def x = Evaluation.run() }",
        "a use of Evaluation.run"
      ),
      ("exact/ExactLinks.scala", "object Plant { val f = \"gold/labels-v2.csv\" }", "a labels file")
    )
    plants.foreach { case (file, code, what) =>
      val dir = copyOfModule()
      val target = dir.resolve(file)
      Files.writeString(target, Files.readString(target) + "\n" + code + "\n")
      val found = violations(dir)
      assert(
        found.exists(v => v.startsWith(file) && v.contains(what)),
        file + " / " + what + " -> " + found
      )
    }
    // a plant in a new file of a checked package is found too
    val newFile = copyOfModule()
    Files.writeString(
      newFile.resolve("scoring").resolve("Planted.scala"),
      "package x\nobject P { val gold = 1 }\n"
    )
    assert(violations(newFile).exists(_.startsWith("scoring/Planted.scala")))
    // a plant in an allowed package is, by the rule, not a violation
    val allowed = copyOfModule()
    val q = allowed.resolve("queue").resolve("ReviewQueue.scala")
    Files.writeString(q, Files.readString(q) + "\nobject Plant { val f = \"labels-v2\" }\n")
    assertEquals(violations(allowed), Nil)
    // a clean file with look-alike words is not flagged
    val lookalike = copyOfModule()
    Files.writeString(
      lookalike.resolve("scoring").resolve("Ok.scala"),
      "package x\nobject Ok { val goldfish = 1; val evaluate = 2; val labels = 3 }\n"
    )
    assertEquals(violations(lookalike), Nil)
  }

  test("E13: the module keeps its own leakage test, and that test plants references (read only)") {
    val spec = findUp(
      Paths.get(
        "modules",
        "entity-resolution",
        "src",
        "test",
        "scala",
        "org",
        "scholarchain",
        "entityresolution",
        "LeakageSpec.scala"
      )
    )
    val text = Files.readString(spec)
    assert(text.contains("a planted reference is found"), "the module leakage test has no plant")
    assert(text.contains("checkedDirs"), "the module leakage test does not scan the packages")
  }
}
