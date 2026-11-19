package org.scholarchain.entityresolution

import java.nio.file.{Files, Path, Paths}

import scala.jdk.CollectionConverters._

/** E13: nothing that matches, scores, clusters or adjudicates may reference the gold-set path or
  * the evaluation package. Only the evaluation entry point reads the labels; the review-queue
  * generator and the command line only name the file paths.
  */
object LeakageCheck {

  /** Packages that may name the gold path or the evaluation package. */
  val Allowed: Set[String] = Set("evaluation", "queue", "cli")

  private val Forbidden: List[(String, scala.util.matching.Regex)] = List(
    "the gold path" -> "(?i)\\bgold\\b".r,
    "the labels file" -> "labels-v[0-9]+".r,
    "the evaluation package" -> "entityresolution\\.evaluation".r,
    "an import of an evaluation package" -> "(?m)^\\s*import\\s+.*\\bevaluation\\b".r
  )

  /** Every `.scala` file below `root`, with the reason, for each forbidden reference. */
  def violations(root: Path): List[String] =
    if (!Files.isDirectory(root)) Nil
    else {
      val s = Files.walk(root)
      try
        s.iterator()
          .asScala
          .filter(_.toString.endsWith(".scala"))
          .toList
          .sortBy(_.toString)
          .flatMap { f =>
            val text = Files.readString(f)
            Forbidden.collect {
              case (what, re) if re.findFirstIn(text).isDefined =>
                f.toString + " references " + what
            }
          }
      finally s.close()
    }

  private val LabelerQueueFile = "^review-queue-v([0-9]+)\\.(csv|md)$".r

  /** P5-8: a labeler-facing queue file of version 2 or later (`review-queue-vN.csv` or `.md`, not
    * the `-features.csv` file) may not carry a feature column or a feature value. The v1 files stay
    * unchanged as evidence and are not checked. Returns the reasons, one per violation.
    */
  def labelerFileViolations(goldDir: Path): List[String] =
    if (!Files.isDirectory(goldDir)) Nil
    else {
      val s = Files.list(goldDir)
      try
        s.iterator()
          .asScala
          .toList
          .sortBy(_.toString)
          .flatMap { f =>
            f.getFileName.toString match {
              case LabelerQueueFile(v, ext) if v.toInt >= 2 =>
                val text = Files.readString(f)
                if (ext == "csv") {
                  val header = org.scholarchain.entityresolution.queue.Csv
                    .parse(text)
                    .headOption
                    .getOrElse(Nil)
                  header
                    .filter(org.scholarchain.entityresolution.queue.ReviewQueue.isFeatureColumn)
                    .map(c => f.getFileName.toString + " has the feature column " + c) ++
                    (if (text.contains("f1."))
                       List(f.getFileName.toString + " carries an f1.* value")
                     else Nil)
                } else (if (text.contains("f1.") || text.contains("Features:"))
                          List(f.getFileName.toString + " carries a feature value")
                        else Nil)
              case _ => Nil
            }
          }
      finally s.close()
    }

  /** The gold directory of the module, found from the working directory upwards. */
  def goldDir(): Path = {
    var cur = Paths.get("").toAbsolutePath
    val rel = Paths.get("modules", "entity-resolution", "gold")
    while (cur != null) {
      val cand = cur.resolve(rel)
      if (Files.isDirectory(cand)) return cand
      cur = cur.getParent
    }
    throw new IllegalStateException("gold directory not found from " + Paths.get("").toAbsolutePath)
  }

  /** The source directories that the rule covers: every package except the allowed ones. */
  def checkedDirs(pkg: Path): List[Path] = {
    val s = Files.list(pkg)
    try
      s.iterator()
        .asScala
        .filter(Files.isDirectory(_))
        .filterNot(d => Allowed.contains(d.getFileName.toString))
        .toList
        .sortBy(_.toString)
    finally s.close()
  }

  def mainPackage(): Path = {
    var cur = Paths.get("").toAbsolutePath
    val rel = Paths.get(
      "modules",
      "entity-resolution",
      "src",
      "main",
      "scala",
      "org",
      "scholarchain",
      "entityresolution"
    )
    while (cur != null) {
      val cand = cur.resolve(rel)
      if (Files.isDirectory(cand)) return cand
      cur = cur.getParent
    }
    throw new IllegalStateException("module sources not found from " + Paths.get("").toAbsolutePath)
  }
}

class LeakageSpec extends munit.FunSuite {

  private val pkg = LeakageCheck.mainPackage()

  test("the policy, scoring, clustering and adjudication packages are covered by the rule") {
    val names = LeakageCheck.checkedDirs(pkg).map(_.getFileName.toString)
    List("policy", "scoring", "clustering", "adjudication").foreach(p =>
      assert(names.contains(p), p)
    )
    List("evaluation", "queue", "cli").foreach(p => assert(!names.contains(p), p))
  }

  test(
    "no class outside evaluation, queue and cli references the gold path or the evaluation package"
  ) {
    val v = LeakageCheck.checkedDirs(pkg).flatMap(LeakageCheck.violations)
    assertEquals(v, Nil)
  }

  test("the check is not blind: the allowed packages do reference them") {
    assert(
      LeakageCheck.violations(pkg.resolve("evaluation")).nonEmpty || LeakageCheck
        .violations(pkg.resolve("cli"))
        .nonEmpty
    )
    assert(LeakageCheck.violations(pkg.resolve("cli")).exists(_.contains("labels file")))
  }

  test("a planted reference is found, in each package and in each form") {
    val root = Files.createTempDirectory("er-plant")
    List(
      ("scoring", "object P { val p = \"modules/entity-resolution/gold/labels-v1.csv\" }"),
      ("policy", "object P { val gold = 1 }"),
      ("clustering", "import org.scholarchain.entityresolution.evaluation.Evaluation\nobject P"),
      ("adjudication", "import evaluation._\nobject P"),
      ("resolve", "object P { val f = \"labels-v1\" }")
    ).foreach { case (p, code) =>
      val d = Files.createDirectories(root.resolve(p))
      Files.writeString(d.resolve("Planted.scala"), "package x\n" + code + "\n")
    }
    val found = LeakageCheck.checkedDirs(root).flatMap(LeakageCheck.violations)
    assertEquals(found.size, 7)
    List("scoring", "policy", "clustering", "adjudication", "resolve").foreach { p =>
      assert(found.exists(_.contains("/" + p + "/")), p)
    }
    // a clean file is not flagged
    val clean = Files.createDirectories(Files.createTempDirectory("er-clean").resolve("scoring"))
    Files.writeString(
      clean.resolve("Ok.scala"),
      "package x\nobject Ok { val goldfish = 1; val eval = 2 }\n"
    )
    assertEquals(LeakageCheck.violations(clean), Nil)
  }

  test("P5-8: a labeler-facing queue file (v2 and later) carries no feature column or value") {
    // the real queue files of the module: v1 is evidence and exempt, v2 and later are checked
    assertEquals(LeakageCheck.labelerFileViolations(LeakageCheck.goldDir()), Nil)
  }

  test("P5-8: the check is not blind: a planted feature column or f1.* value is found") {
    val dir = Files.createTempDirectory("er-gold-plant")
    val clean = "candidateId,entity_kind,left_name\nsc-candidate:v1:a,researcher,Ann Lee\n"
    Files.writeString(dir.resolve("review-queue-v2.csv"), clean)
    Files.writeString(dir.resolve("review-queue-v2.md"), "# Review queue v2\n\nrows\n")
    assertEquals(LeakageCheck.labelerFileViolations(dir), Nil)
    // a features column
    Files.writeString(
      dir.resolve("review-queue-v2.csv"),
      "candidateId,entity_kind,features\nsc-candidate:v1:a,researcher,x\n"
    )
    assert(LeakageCheck.labelerFileViolations(dir).exists(_.contains("feature column")))
    // an f1.* column name
    Files.writeString(dir.resolve("review-queue-v3.csv"), "candidateId,f1.id_orcid_agree\na,1\n")
    assert(LeakageCheck.labelerFileViolations(dir).exists(_.contains("review-queue-v3.csv")))
    // a feature value in a cell and in the readable file
    Files.writeString(
      dir.resolve("review-queue-v2.csv"),
      clean.replace("Ann Lee", "f1.name_exact=1")
    )
    Files.writeString(dir.resolve("review-queue-v2.md"), "Features: `{}`\n")
    val found = LeakageCheck.labelerFileViolations(dir)
    assert(found.exists(_.contains("review-queue-v2.csv carries an f1")), found.toString)
    assert(found.exists(_.contains("review-queue-v2.md")), found.toString)
    // the features file itself and the v1 queue are not labeler files
    val other = Files.createTempDirectory("er-gold-exempt")
    Files.writeString(other.resolve("review-queue-v2-features.csv"), "candidateId,features\na,{}\n")
    Files.writeString(other.resolve("review-queue-v1.csv"), "candidateId,features\na,{}\n")
    assertEquals(LeakageCheck.labelerFileViolations(other), Nil)
  }

  test("P5-8: the generated v2 queue files pass the labeler check") {
    val policy = org.scholarchain.entityresolution.policy.Policy
      .loadResource(org.scholarchain.entityresolution.policy.Policy.ResourceV2)
    val settings = org.scholarchain.entityresolution.config.ErSettings
      .fromEnv(Map("SCHOLARCHAIN_ER_POLICY_VERSION" -> "er-policy-v2"))
      .fold(e => fail(e.mkString), identity)
    val dir = Files.createTempDirectory("er-gold-generated")
    val chain = TestData.World.build(TestData.tempDir("er-leak-chain"))
    org.scholarchain.entityresolution.queue.ReviewQueue
      .generate(chain, settings, policy, dir.resolve("review-queue-v2.csv"))
      .fold(e => fail(e.mkString), identity)
    assert(Files.exists(dir.resolve("review-queue-v2-features.csv")))
    assertEquals(LeakageCheck.labelerFileViolations(dir), Nil)
  }

  test(
    "no code reads or writes a label file: the labels path appears only in evaluation and the command line"
  ) {
    val s = Files.walk(pkg)
    val mentioning =
      try
        s.iterator()
          .asScala
          .filter(_.toString.endsWith(".scala"))
          .filter(f => "labels-v[0-9]+".r.findFirstIn(Files.readString(f)).isDefined)
          .map(pkg.relativize(_).toString)
          .toList
      finally s.close()
    assert(
      mentioning.forall(f =>
        f.startsWith("cli/") || f.startsWith("evaluation/") || f.startsWith("queue/")
      ),
      mentioning.toString
    )
  }
}
