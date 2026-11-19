package org.scholarchain.hadoop

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import org.scholarchain.core.SourceType

/** P4-3: snapshot labels are required per input and are the manifest's labels, verbatim. */
class SnapshotLabelsSpec extends munit.FunSuite {

  /** The six labels of decision P4-3. */
  private val Labels: Set[String] = Set(
    "dblp.xml.2026-11-01",
    "dblp-real-sample.2026-11-11",
    "dblp-synthetic-sample.2026-11-11",
    "openalex-api.2026-11-11",
    "crossref-api.2026-11-11",
    "orcid-public-api-v3.0.2026-11-11"
  )

  /** Anything that looks like a snapshot label of these datasets. */
  private val LabelShape =
    ("dblp(?:\\.xml|-real-sample|-synthetic-sample)\\.\\d{4}-\\d{2}-\\d{2}|" +
      "(?:openalex|crossref)-api\\.\\d{4}-\\d{2}-\\d{2}|" +
      "orcid-public-api-v[0-9.]+?\\.\\d{4}-\\d{2}-\\d{2}").r

  private def text(rel: String): String =
    new String(Files.readAllBytes(TestSupport.repoRoot.resolve(rel)), StandardCharsets.UTF_8)

  private def labelsIn(rel: String): Set[String] = LabelShape.findAllIn(text(rel)).toSet

  private val LocalChain = "modules/hadoop/scripts/run-local-chain.sh"
  private val TierChain = "modules/hadoop/scripts/run-tier-chain.sh"
  private val RunSnapshot = "dblp.xml.2026-11-01"

  /** The command lines of a driver: the quoted `sbt` arguments of `exec sbt` (local chain) and the
    * `step` lines (tier chain). The comment header and the usage text are not command lines.
    */
  private def commandLines(script: String): List[String] =
    script.linesIterator
      .map(_.trim)
      .filter(l => l.startsWith("\"hadoop/Test/runMain") || l.startsWith("step "))
      .toList

  private val LabelArg = "--(?:input-snapshots|snapshot-[a-z]+) ([^\\s\"]+)".r

  /** The value of `SNAP=` in the script: the run's snapshot. */
  private def runSnapshot(script: String): String =
    "(?m)^SNAP=\"([^\"]+)\"".r.findFirstMatchIn(script).map(_.group(1)).getOrElse("")

  /** The labels that the command lines pass (`--input-snapshots`, `--snapshot-<source>`) and the
    * run's snapshot (`--snapshot $SNAP`), with `$SNAP` resolved. P4-23: only command lines count,
    * so a label in a comment header cannot hide a wrong one in a command.
    */
  private def commandLineLabels(script: String): Set[String] = {
    val snap = runSnapshot(script)
    val lines = commandLines(script)
    val passed = lines.flatMap(l => LabelArg.findAllMatchIn(l).map(_.group(1)))
    // `--snapshot $SNAP` is in the COMMON variable, which every command line expands
    val run =
      if (script.contains("COMMON=\"--snapshot $SNAP ") && lines.forall(_.contains("$COMMON")))
        List(snap)
      else Nil
    (passed.flatMap(_.replace("$SNAP", snap).split(",").toList) ++ run).toSet
  }

  private def shaped(label: String): Boolean = LabelShape.pattern.matcher(label).matches()

  private val LocalLabels = Labels // the run snapshot is the sixth label

  test("every label that the README uses and the drivers pass appears in the manifest") {
    val manifest = text("datasets/dataset-manifest.yaml")
    val readme = labelsIn("modules/hadoop/README.md")
    assertEquals(readme, Labels) // the README documents all six
    val local = commandLineLabels(text(LocalChain))
    val tier = commandLineLabels(text(TierChain))
    // the local chain passes all six on its command lines; the tier chain only the dump's label
    assertEquals(local, LocalLabels)
    assertEquals(tier, Set(RunSnapshot))
    (local ++ tier ++ readme).foreach { l =>
      assert(shaped(l), "not a label of the manifest: " + l)
      assert(manifest.contains(l), "label not in the manifest: " + l)
    }
    assertEquals(runSnapshot(text(LocalChain)), RunSnapshot)
    assertEquals(runSnapshot(text(TierChain)), RunSnapshot)
  }

  test("phase 5: the tier-main chain gives each fetched source its E4 label, all in the manifest") {
    val rel = "modules/hadoop/scripts/run-tier-main-chain.sh"
    val script = text(rel)
    val manifest = text("datasets/dataset-manifest.yaml")
    val e4 = Set(
      "openalex-api.tier-main.v1",
      "crossref-api.tier-main.v1",
      "orcid-public-api-v3.0.tier-main.v1"
    )
    val seen = commandLineLabels(script)
    assertEquals(seen, e4 + RunSnapshot)
    seen.foreach(l => assert(manifest.contains(l), "label not in the manifest: " + l))
    assertEquals(runSnapshot(script), RunSnapshot)
    // J02 labels every source on its own command line, J01 labels its input
    val j02 = commandLines(script).filter(_.contains("SourceNormalizeJob"))
    assertEquals(j02.size, 1)
    List("openalex", "crossref", "orcid").foreach { s =>
      assert(j02.head.contains("--snapshot-" + s + " "), s)
    }
    val j01 = commandLines(script).filter(_.contains("DblpExtractJob"))
    assertEquals(j01.size, 1)
    assert(j01.head.contains("--input-snapshots $SNAP"))
    // J05 gets J04's output root, J03 gets the non-person list and the work links
    assert(commandLines(script).filter(_.contains("BlockingKeyJob")).head.contains("--j04-output"))
    val j03 = commandLines(script).filter(_.contains("ExactIdentifierIndexJob")).head
    assert(j03.contains("--non-person-homepages") && j03.contains("--work-links"))
    assert(text("modules/hadoop/README.md").contains("run-tier-main-chain.sh"))
    // the same J03 options in the two other drivers
    List(LocalChain, TierChain).foreach { r =>
      val l = commandLines(text(r)).filter(_.contains("ExactIdentifierIndexJob")).head
      assert(l.contains("--non-person-homepages") && l.contains("--work-links"), r)
    }
  }

  test("P4-23: the label test sees a wrong label on a command line, and not one in a comment") {
    val local = text(LocalChain)
    val good = commandLineLabels(local)
    // a label changed on the command lines only (the comment header keeps the right one)
    val wrong = local.replace(
      "--snapshot-openalex openalex-api.2026-11-11",
      "--snapshot-openalex openalex.sample.2026-11-11"
    )
    assert(wrong != local, "the mutation did not change the script")
    val seen = commandLineLabels(wrong)
    assertNotEquals(seen, good)
    assert(seen.contains("openalex.sample.2026-11-11"))
    assertEquals(seen.filterNot(shaped), Set("openalex.sample.2026-11-11"))
    // a label changed in the comment header only does not change what the commands pass
    val comment = local.replace(
      "#   openalex-api.2026-11-11 ",
      "#   openalex.sample.2026-11-11 "
    )
    assert(comment != local, "the comment mutation did not change the script")
    assertEquals(commandLineLabels(comment), good)
    // the same for the tier driver
    val tier = text(TierChain)
    val wrongTier =
      tier.replace("--input-snapshots $SNAP", "--input-snapshots dblp.sample.2026-11-11")
    assert(wrongTier != tier)
    assertEquals(commandLineLabels(wrongTier).filterNot(shaped), Set("dblp.sample.2026-11-11"))
  }

  test("P4-26 item 6: both drivers pass J04's output root to J05, and the README lists both") {
    List(LocalChain, TierChain).foreach { rel =>
      val j05 = commandLines(text(rel)).filter(_.contains("BlockingKeyJob"))
      assertEquals(j05.size, 1, rel)
      assert(
        j05.head.contains("--j04-output $(d j04-exact-identifier-join)"),
        rel + ": " + j05.head
      )
      assert(text("modules/hadoop/README.md").contains(rel.split("/").last), rel)
    }
  }

  test("the label constants of decision P4-3 are in the manifest") {
    val manifest = text("datasets/dataset-manifest.yaml")
    Labels.foreach(l => assert(manifest.contains(l), l))
  }

  private def j02Inputs(dir: Path): Map[SourceType, Seq[String]] =
    Map(
      SourceType.OpenAlex -> Seq(TestSupport.sample("openalex/works_sample.jsonl").toString),
      SourceType.Crossref -> Seq(TestSupport.sample("crossref/works_sample.jsonl").toString)
    )

  test("J02 refuses to run when a source with input has no snapshot label (no fallback)") {
    val dir = TestSupport.tempDir("labels-j02")
    val base = TestSupport.params(dir.resolve("out"), "labels-j02")
    // only the OpenAlex label is given: Crossref has input and no label
    val params = base.copy(sourceSnapshots = Map("openalex" -> "openalex-api.2026-11-11"))
    val e = intercept[IllegalArgumentException] {
      SourceNormalizeJob.configure(TestSupport.localConf(dir), params, j02Inputs(dir))
    }
    assert(e.getMessage.contains("crossref"), e.getMessage)
    assert(!e.getMessage.contains("openalex"), e.getMessage)
  }

  private val Fixture =
    "modules/hadoop/src/test/resources/dblp/fixture_undeclared_entity.xml"

  test("J01 gives each input its own label: the real and the synthetic sample differ") {
    val dir = TestSupport.tempDir("labels-j01")
    val params = TestSupport.params(dir.resolve("out"), "labels-j01")
    val inputs = List(
      TestSupport.sample(TestSupport.DblpRealSample).toString,
      TestSupport.sample(TestSupport.DblpSyntheticSample).toString,
      TestSupport.repoRoot.resolve(Fixture).toString
    )
    val labels = List(
      "dblp-real-sample.2026-11-11",
      "dblp-synthetic-sample.2026-11-11",
      "dblp-undeclared-fixture.2026-11-12"
    )
    val r = DblpExtractJob.run(TestSupport.localConf(dir), params, inputs, None, None, labels)
    assert(r.success, r.diagnostics)
    def snapshotOf(dirName: String): Map[String, String] =
      TestSupport
        .lines(r.outputPath, dirName)
        .map(l => ujson.read(l))
        .map(v =>
          (
            v.obj.get("workId").orElse(v.obj.get("mentionId")).get.str,
            v("provenance")("snapshot").str
          )
        )
        .toMap
    val works = snapshotOf("works")
    assertEquals(works("dblp:conf/dac/RoquetSRTSK24"), "dblp-real-sample.2026-11-11")
    assertEquals(works("dblp:conf/synthetic/ChenG16"), "dblp-synthetic-sample.2026-11-11")
    assertEquals(
      works.values.toSet,
      Set("dblp-real-sample.2026-11-11", "dblp-synthetic-sample.2026-11-11")
    )
    val mentionSnaps = snapshotOf("author-mentions").values.toSet
    assertEquals(
      mentionSnaps,
      Set("dblp-real-sample.2026-11-11", "dblp-synthetic-sample.2026-11-11")
    )
    // a reject carries the label of its own input, and the venues of both samples keep theirs
    val bad = TestSupport.lines(r.outputPath, "rejects/malformed_xml").map(ujson.read(_))
    assertEquals(bad.map(_("snapshot").str), List("dblp-undeclared-fixture.2026-11-12"))
    assert(
      TestSupport
        .lines(r.outputPath, "venues")
        .map(l => ujson.read(l)("provenance")("snapshot").str)
        .forall(labels.contains)
    )
  }

  test("J01 with one label for all inputs, and the label of the dblp source in the parameters") {
    val dir = TestSupport.tempDir("labels-j01-one")
    val base = TestSupport.params(dir.resolve("out"), "labels-j01-one")
    val inputs = List(TestSupport.sample(TestSupport.DblpRealSample).toString)
    val r1 = DblpExtractJob.run(
      TestSupport.localConf(dir),
      base,
      inputs,
      None,
      None,
      List("L1.2026-11-11")
    )
    assert(r1.success, r1.diagnostics)
    assertEquals(
      TestSupport
        .lines(r1.outputPath, "works")
        .map(ujson.read(_)("provenance")("snapshot").str)
        .toSet,
      Set("L1.2026-11-11")
    )
    val p2 = TestSupport.params(dir.resolve("out2"), "labels-j01-one", 2)
    val withSource = p2.copy(sourceSnapshots = p2.sourceSnapshots + ("dblp" -> "L2.2026-11-11"))
    val r2 = DblpExtractJob.run(TestSupport.localConf(dir), withSource, inputs)
    assertEquals(
      TestSupport
        .lines(r2.outputPath, "works")
        .map(ujson.read(_)("provenance")("snapshot").str)
        .toSet,
      Set("L2.2026-11-11")
    )
  }

  test("J01 refuses a run that needs labels and has none, or a wrong number of labels") {
    val dir = TestSupport.tempDir("labels-j01-refuse")
    val unlabelled = TestSupport.params(dir.resolve("out"), "labels-j01-refuse")
    val strict = unlabelled.copy(sourceSnapshots = unlabelled.sourceSnapshots - "dblp")
    val in = List(
      TestSupport.sample(TestSupport.DblpRealSample).toString,
      TestSupport.sample(TestSupport.DblpSyntheticSample).toString
    )
    val conf = TestSupport.localConf(dir)
    val none = intercept[IllegalArgumentException](DblpExtractJob.configure(conf, strict, in))
    assert(none.getMessage.contains("no snapshot label"), none.getMessage)
    val count = intercept[IllegalArgumentException](
      DblpExtractJob.configure(conf, strict, in, None, None, List("a", "b", "c"))
    )
    assert(count.getMessage.contains("2 inputs but 3"), count.getMessage)
    val blank = intercept[IllegalArgumentException](
      DblpExtractJob.configure(conf, strict, in, None, None, List("a", " "))
    )
    assert(blank.getMessage.contains("empty snapshot label"), blank.getMessage)
    // the run's snapshot is not a label: the 'dblp' source label is, for one input
    val sourceLabel = strict.copy(sourceSnapshots = Map("dblp" -> "x"))
    val ok = DblpExtractJob.configure(conf, sourceLabel, in.take(1))
    assert(ok._1 != null)
  }

  test("P4-23: with more than one input every input needs its own label") {
    val dir = TestSupport.tempDir("labels-j01-many")
    val params = TestSupport.params(dir.resolve("out"), "labels-j01-many") // has a dblp label
    val in = List(
      TestSupport.sample(TestSupport.DblpRealSample).toString,
      TestSupport.sample(TestSupport.DblpSyntheticSample).toString
    )
    val conf = TestSupport.localConf(dir)
    // one label for two inputs: refused (it was accepted before P4-23)
    val one = intercept[IllegalArgumentException](
      DblpExtractJob.configure(conf, params, in, None, None, List("dblp-real-sample.2026-11-11"))
    )
    assert(one.getMessage.contains("2 inputs but 1 snapshot labels"), one.getMessage)
    // the dblp source label (--snapshot-dblp) stands for one label too: refused for two inputs
    val source = intercept[IllegalArgumentException](DblpExtractJob.configure(conf, params, in))
    assert(source.getMessage.contains("--snapshot-dblp"), source.getMessage)
    assert(source.getMessage.contains("2 DBLP inputs"), source.getMessage)
    // a label per input is accepted, and so is one label for one input
    assert(
      DblpExtractJob
        .configure(
          conf,
          params,
          in,
          None,
          None,
          List("dblp-real-sample.2026-11-11", "dblp-synthetic-sample.2026-11-11")
        )
        ._1 != null
    )
    assert(DblpExtractJob.configure(conf, params, in.take(1))._1 != null)
    // the pure rule
    assertEquals(SnapshotLabels.forDblpInputs(params, in, Nil).isLeft, true)
    assertEquals(
      SnapshotLabels.forDblpInputs(params, in.take(1), Nil),
      Right(List("dblp.xml.2026-11-01"))
    )
    assertEquals(SnapshotLabels.forDblpInputs(params, in, List("a", "b")), Right(List("a", "b")))
  }

  test("P4-32: one label for an input glob or directory with more than one file is refused") {
    val dir = TestSupport.tempDir("labels-j01-glob")
    val params = TestSupport.params(dir.resolve("out"), "labels-j01-glob") // has a dblp label
    val doc = TestSupport.dblpDocument("<article key=\"a/A\"><title>T</title></article>")
    val a = TestSupport.write(dir.resolve("in/a.xml"), doc)
    TestSupport.write(dir.resolve("in/b.xml"), doc)
    val conf = TestSupport.localConf(dir)
    val glob = dir.resolve("in").toString + "/*.xml"
    // the dblp source label (--snapshot-dblp) and an explicit single label are both refused
    List(Nil, List("dblp-real-sample.2026-11-11")).foreach { labels =>
      val e = intercept[IllegalArgumentException](
        DblpExtractJob.configure(conf, params, List(glob), None, None, labels)
      )
      assert(e.getMessage.contains("expands to 2 files"), e.getMessage)
    }
    val d = intercept[IllegalArgumentException](
      DblpExtractJob.configure(conf, params, List(dir.resolve("in").toString))
    )
    assert(d.getMessage.contains("expands to 2 files"), d.getMessage)
    // one file, or a glob that matches one file, is accepted
    assert(DblpExtractJob.configure(conf, params, List(a.toString))._1 != null)
    assert(
      DblpExtractJob.configure(conf, params, List(dir.resolve("in").toString + "/a.*"))._1 != null
    )
  }

  test("P4-23: the J01 command line refuses one label or --snapshot-dblp for two inputs") {
    val dir = TestSupport.tempDir("labels-cli-many")
    val common = Array(
      "--snapshot",
      "dblp.xml.2026-11-01",
      "--run-id",
      TestSupport.runId("labels-cli-many"),
      "--output-base",
      dir.resolve("out").toString,
      "--input",
      TestSupport.sample(TestSupport.DblpRealSample).toString + "," +
        TestSupport.sample(TestSupport.DblpSyntheticSample).toString
    )
    val oneLabel = Cli.runTool(
      common ++ Array("--input-snapshots", "dblp-real-sample.2026-11-11"),
      TestSupport.localConf(dir)
    )(DblpExtractJob.drive)
    assertEquals(oneLabel, 2)
    val sourceLabel = Cli.runTool(
      common ++ Array("--snapshot-dblp", "dblp-real-sample.2026-11-11"),
      TestSupport.localConf(dir)
    )(DblpExtractJob.drive)
    assertEquals(sourceLabel, 2)
    assert(!dir.resolve("out").toFile.exists(), "nothing was run")
  }

  test("P4-3 repair-01: a programmatic J01 run with no label refuses, with no fallback") {
    val dir = TestSupport.tempDir("labels-j01-nofallback")
    // parameters with no label for the dblp source, and no switch that asks for labels
    val labelled = TestSupport.params(dir.resolve("out"), "labels-j01-nofallback")
    val plain = labelled.copy(sourceSnapshots = labelled.sourceSnapshots - "dblp")
    assert(plain.sourceSnapshots.get("dblp").isEmpty)
    val in = List(TestSupport.sample(TestSupport.DblpRealSample).toString)
    val e = intercept[IllegalArgumentException](
      DblpExtractJob.configure(TestSupport.localConf(dir), plain, in)
    )
    assert(e.getMessage.contains("no snapshot label"), e.getMessage)
    val run = intercept[IllegalArgumentException](
      DblpExtractJob.run(TestSupport.localConf(dir), plain, in)
    )
    assert(run.getMessage.contains("no snapshot label"), run.getMessage)
  }

  test(
    "the command lines of J01 and J02 return exit code 2 and run nothing when a label is missing"
  ) {
    val dir = TestSupport.tempDir("labels-cli")
    val common = Array(
      "--snapshot",
      "dblp.xml.2026-11-01",
      "--run-id",
      TestSupport.runId("labels-cli"),
      "--output-base",
      dir.resolve("out").toString
    )
    val j01 = Cli.runTool(
      common ++ Array("--input", TestSupport.sample(TestSupport.DblpRealSample).toString),
      TestSupport.localConf(dir)
    )(DblpExtractJob.drive)
    assertEquals(j01, 2)
    val j02 = Cli.runTool(
      common ++ Array(
        "--openalex",
        TestSupport.sample("openalex/works_sample.jsonl").toString,
        "--crossref",
        TestSupport.sample("crossref/works_sample.jsonl").toString,
        "--snapshot-openalex",
        "openalex-api.2026-11-11"
      ),
      TestSupport.localConf(dir)
    )(SourceNormalizeJob.drive)
    assertEquals(j02, 2)
    assert(!dir.resolve("out").toFile.exists(), "nothing was run")
    // and with its labels, the same command runs
    val withLabels = Cli.runTool(
      common ++ Array(
        "--input",
        TestSupport.sample(TestSupport.DblpRealSample).toString,
        "--input-snapshots",
        "dblp-real-sample.2026-11-11"
      ),
      TestSupport.localConf(dir)
    )(DblpExtractJob.drive)
    assertEquals(withLabels, 0)
  }

  test("J02 stamps each source's label on its records and rejects") {
    val dir = TestSupport.tempDir("labels-j02-run")
    val base = TestSupport.params(dir.resolve("out"), "labels-j02-run")
    val params = base.copy(sourceSnapshots =
      Map(
        "openalex" -> "openalex-api.2026-11-11",
        "crossref" -> "crossref-api.2026-11-11"
      )
    )
    val r = SourceNormalizeJob.run(TestSupport.localConf(dir), params, j02Inputs(dir))
    assert(r.success, r.diagnostics)
    val snaps = TestSupport
      .lines(r.outputPath, "works")
      .map(l => ujson.read(l)("provenance")("snapshot").str)
      .toSet
    assertEquals(snaps, Set("openalex-api.2026-11-11", "crossref-api.2026-11-11"))
  }
}
