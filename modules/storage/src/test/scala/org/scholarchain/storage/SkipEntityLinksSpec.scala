package org.scholarchain.storage

import org.scholarchain.core.{ConfigLoader, ScholarChainConfig}

import java.nio.file.{Files, Path}
import scala.collection.mutable.ListBuffer
import scala.jdk.CollectionConverters._

/** Phase 15 W2-S1: the opt-in `--skip-entity-links` flag of `LoadMain load`. Without the flag the
  * option is unknown (exit 2), so every test that expects the flag to work fails on the old code.
  */
class SkipEntityLinksSpec extends munit.FunSuite {

  private val Flag = "--skip-entity-links"
  private val cfg: ScholarChainConfig = ConfigLoader.load(LoadMain.FakeEnv).toOption.get
  private def tmp(): Path = Files.createTempDirectory("skiplinks-")

  private final class Run(val dir: Path = tmp()) {
    val lines: ListBuffer[String] = ListBuffer.empty
    def load(fx: FixtureExport, stores: String, rest: String*): Int = {
      lines.clear()
      LoadMain.run(
        "load" :: "--manifest" :: fx.manifestPath.toString :: "--stores" :: stores ::
          "--fake" :: dir.toString :: rest.toList,
        Map.empty,
        lines += _
      )
    }
    def loadChunks(fx: FixtureExport, rest: String*): Int = {
      lines.clear()
      LoadMain.run(
        "load-chunks" :: "--manifest" :: fx.manifestPath.toString :: "--fake" :: dir.toString ::
          rest.toList,
        Map.empty,
        lines += _
      )
    }
    def text: String = lines.mkString("\n")
    def env: LoadEnv = LoadMain.fakeEnv(cfg, dir)
    def stages(runId: String): Map[String, RunStatus] =
      env.ports.runLedger.stages(runId, 200).map(r => r.stage -> r.status).toMap
    def jobLines: Int = {
      val p = dir.resolve("graph").resolve("jobs.jsonl")
      if (Files.exists(p)) Files.readAllLines(p).size else 0
    }
  }

  private val All = "s3,dynamodb,neptune"
  private val RunB = "sc-run:v1:fixture-run-2"
  private val ErB = "sc-run:v1:fixture-er-2"
  private def fixtureA = FixtureExport.write(tmp())
  private def fixtureB = FixtureExport.write(tmp(), RunB, ErB)

  private def fileSizes(root: Path): Map[String, Long] =
    if (!Files.exists(root)) Map.empty
    else {
      val s = Files.walk(root)
      try
        s.iterator()
          .asScala
          .filter(Files.isRegularFile(_))
          .map(p => root.relativize(p).toString -> Files.size(p))
          .toMap
      finally s.close()
    }

  /** A Run whose EntityLinkCache guard holds run A's ER run (A loaded with dynamodb only). */
  private def runHoldingA(): Run = {
    val r = new Run
    assertEquals(r.load(fixtureA, "dynamodb"), 0, r.text)
    r
  }

  test("1: with the flag, run B loads artifacts and the graph over A's ER guard, exit 0") {
    val r = runHoldingA()
    val b = fixtureB
    assertEquals(r.load(b, All, Flag), 0, r.text)
    assert(r.text.contains("load#dynamodb#entity-links: SKIPPED-BY-FLAG"), r.text)
    assert(r.text.contains("load#dynamodb#artifacts: LOADED"), r.text)
    assert(r.text.contains("load#s3#evidence: LOADED"), r.text)
    assert(r.text.contains("load#neptune#vertices: LOADED"), r.text)
    assert(r.text.contains("load#neptune#edges: LOADED"), r.text)
    assertEquals(r.env.graphReader.snapshotRunIds(), List(b.runId))
    val st = r.stages(b.runId)
    assert(!st.contains("load#dynamodb#entity-links"), st.keySet.toString)
    assert(st.contains("load#dynamodb#artifacts") && st.contains("load#run"), st.keySet.toString)
  }

  test(
    "2: without the flag, run B is refused by the ER guard at entity-links and the Neptune stages do not run"
  ) {
    val r = runHoldingA()
    val b = fixtureB
    val jobs = r.jobLines
    assertEquals(r.load(b, All), 1, r.text)
    assert(r.text.contains("load#dynamodb#entity-links: FAILED"), r.text)
    assert(r.text.contains("holds ER run " + FixtureExport.DefaultEr), r.text)
    assert(!r.text.contains("load#neptune"), r.text)
    assertEquals(r.jobLines, jobs)
  }

  test("3: the load#run record carries the skip attributes and count, and only with the flag") {
    val r = runHoldingA()
    val b = fixtureB
    assertEquals(r.load(b, All, Flag), 0, r.text)
    val rec = r.env.ports.runLedger.get(b.runId, "load#run").get
    assertEquals(rec.attributes("skipEntityLinks"), "true")
    assertEquals(rec.attributes("skipEntityLinksFlag"), Flag)
    assertEquals(rec.attributes("skippedStage"), "load#dynamodb#entity-links")
    assertEquals(rec.counts("stagesSkippedByFlag"), 1L)
    // the same load without the flag: none of the four keys
    val plain = new Run
    val a = fixtureA
    assertEquals(plain.load(a, All), 0, plain.text)
    val prec = plain.env.ports.runLedger.get(a.runId, "load#run").get
    assert(!prec.attributes.contains("skipEntityLinks"), prec.attributes.toString)
    assert(!prec.attributes.contains("skipEntityLinksFlag"), prec.attributes.toString)
    assert(!prec.attributes.contains("skippedStage"), prec.attributes.toString)
    assert(!prec.counts.contains("stagesSkippedByFlag"), prec.counts.toString)
  }

  test("4: with the flag, the EntityLinkCache table and its guard row are not touched") {
    val r = runHoldingA()
    val a = fixtureA
    val cacheBefore = fileSizes(r.dir.resolve("tables")).get("EntityLinkCache.jsonl")
    val guardBefore = r.env.ports.runLedger.get("table#EntityLinkCache", "er-run").get
    assert(cacheBefore.isDefined)
    val b = fixtureB
    assertEquals(r.load(b, All, Flag, "--er", b.erDir.resolve("assignments").toString), 0, r.text)
    assertEquals(fileSizes(r.dir.resolve("tables")).get("EntityLinkCache.jsonl"), cacheBefore)
    val guardAfter = r.env.ports.runLedger.get("table#EntityLinkCache", "er-run").get
    assertEquals(guardAfter, guardBefore)
    assertEquals(guardAfter.attributes("er_run_id"), a.erRunId)
  }

  test("5: the flag without dynamodb in --stores exits 2 and writes nothing") {
    val r = new Run
    val fx = fixtureA
    assertEquals(r.load(fx, "s3,neptune", Flag), 2, r.text)
    assert(r.text.contains("--skip-entity-links needs dynamodb in --stores"), r.text)
    assertEquals(fileSizes(r.dir), Map.empty[String, Long])
  }

  test("6: the flag with --reload redoes the other stages and makes no entity-links attempt") {
    val r = new Run
    val fx = fixtureA
    assertEquals(r.load(fx, All, Flag), 0, r.text)
    assertEquals(r.load(fx, All, Flag, "--reload"), 0, r.text)
    val st = r.stages(fx.runId)
    assert(st.contains("load#dynamodb#artifacts#attempt2"), st.keySet.toString)
    assert(st.contains("load#s3#evidence#attempt2"), st.keySet.toString)
    assert(!st.keys.exists(_.startsWith("load#dynamodb#entity-links")), st.keySet.toString)
    assert(r.text.contains("load#dynamodb#entity-links: SKIPPED-BY-FLAG"), r.text)
  }

  test(
    "8: flag set but artifacts refused: flag attributes kept, no skippedStage, no skipped count"
  ) {
    val r = new Run
    val fx = fixtureA
    // a FAILED artifacts record makes the next load refuse that stage before entity-links is reached
    val led = r.env.ports.runLedger
    led.start(fx.runId, "load#dynamodb#artifacts", Map.empty)
    led.finish(fx.runId, "load#dynamodb#artifacts", RunStatus.Failed, Map.empty, Some("seeded"))
    assertEquals(r.load(fx, "dynamodb", Flag), 1, r.text)
    assert(!r.text.contains("SKIPPED-BY-FLAG"), r.text)
    val rec = r.env.ports.runLedger.get(fx.runId, "load#run").get
    assertEquals(rec.attributes("skipEntityLinks"), "true")
    assertEquals(rec.attributes("skipEntityLinksFlag"), Flag)
    assert(!rec.attributes.contains("skippedStage"), rec.attributes.toString)
    assert(!rec.counts.contains("stagesSkippedByFlag"), rec.counts.toString)
    assertEquals(rec.counts("stagesFailed"), 1L)
  }

  test("7: load-chunks refuses the flag with exit 2") {
    val r = new Run
    val fx = fixtureA
    assertEquals(r.loadChunks(fx, Flag), 2, r.text)
    assert(r.text.contains("load-chunks does not take --skip-entity-links"), r.text)
    assertEquals(fileSizes(r.dir), Map.empty[String, Long])
  }
}
