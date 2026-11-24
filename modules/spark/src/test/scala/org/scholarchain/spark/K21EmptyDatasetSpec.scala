package org.scholarchain.spark

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import scala.collection.JavaConverters._

/** Decision K21 (phase 14, run 5): on EMR, Hadoop writes no directory for an empty output, and the
  * J09 export manifest lists the dataset with records 0. `Inputs.load` must read the manifest, not
  * the missing path.
  */
class K21EmptyDatasetSpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(20, "min")

  private val spark = SparkTest.spark

  private def deleteTree(p: Path): Unit = {
    val s = Files.walk(p)
    try s.iterator().asScala.toList.reverse.foreach(Files.delete)
    finally s.close()
  }

  private def writeManifest(root: Path, entries: String): Unit =
    Files.write(
      root.resolve("j09").resolve("_export-manifest.json"),
      ("""{"schemaVersion":1,"runId":"""" + Fixture.J09RunId + """","snapshot":"fixture",""" +
        """"datasets":[""" + entries + "]}\n").getBytes(StandardCharsets.UTF_8)
    )

  private def entry(name: String, n: Long): String =
    """{"dataset":"""" + name + """","directory":"""" + name + """","records":""" + n + "}"

  private val allNames = List(
    "works",
    "author-mentions",
    "author-papers",
    "coauthor-pair-candidates",
    "coauthor-pair-candidates-oversize",
    "researchers",
    "venues",
    "institutions",
    "topics",
    "work-topic-links",
    "affiliation-links"
  )

  test("K21: topics and work-topic-links with records 0 and no directory load as empty frames") {
    val root = Fixture.tempDir("sc-k21-")
    val (j09, er) = Fixture.writeInputs(root)
    deleteTree(root.resolve("j09").resolve("topics"))
    deleteTree(root.resolve("j09").resolve("work-topic-links"))
    writeManifest(
      root,
      allNames
        .map(n => entry(n, if (n == "topics" || n == "work-topic-links") 0 else 1))
        .mkString(",")
    )
    val in = Inputs.load(spark, j09, er, SparkTest.jobParams())
    assertEquals(in.topics.count(), 0L)
    assertEquals(in.workTopicLinks.count(), 0L)
    assertEquals(in.topics.schema, Schemas.topics)
    assertEquals(in.workTopicLinks.schema, Schemas.workTopicLinks)
    assert(in.works.count() > 0L)
  }

  test("K21: the whole pipeline runs with empty topics and work-topic-links, metrics unchanged") {
    val r = SparkTest.runParts(
      Fixture.mainParts.copy(topics = Nil, workTopicLinks = Nil)
    )
    val d = SparkTest.default.result
    assertEquals(r.in.topics.count(), 0L)
    assertEquals(r.result.metrics.count(), d.metrics.count())
    assertEquals(r.result.graph.edges.count(), d.graph.edges.count())
    assertEquals(r.result.summaries.count(), d.summaries.count())
    // touching every output table forces the whole plan
    assert(r.result.rejects.count() >= 0L)
    assert(r.result.comparison.count() >= 0L)
    // the Phase 6 write and the exports-only job (CSV, evidence, semantic units) run on it too
    val out = Fixture.tempDir("sc-k21-out-")
    GraphOutputs.write(spark, r.result, out.toString, None)
    val root = out.resolve("run=" + org.scholarchain.core.HadoopConfig.runSegment(r.ctx.runId))
    val ex = ExportJob.run(
      spark,
      root.toString,
      ExportParams(
        supportingWorkIdsInline = 1,
        evidenceShards = 8,
        summarySplit = SparkTest.sparkConfig("target/unused").summarySplit,
        maxSemanticSummaries = 10000,
        csvRowsPerFile = 3
      )
    )
    assert(ex != null)
  }

  test("K21: records 0 with an existing directory still gives the empty frame") {
    val root = Fixture.tempDir("sc-k21-dir-")
    val (j09, er) = Fixture.writeInputs(root)
    // the topics directory holds rows, but the manifest says the export wrote none
    writeManifest(root, allNames.map(n => entry(n, if (n == "topics") 0 else 1)).mkString(","))
    val in = Inputs.load(spark, j09, er, SparkTest.jobParams())
    assertEquals(in.topics.count(), 0L)
  }

  test("K21: records > 0 with a missing directory fails and names the path") {
    val root = Fixture.tempDir("sc-k21-missing-")
    val (j09, er) = Fixture.writeInputs(root)
    deleteTree(root.resolve("j09").resolve("topics"))
    val ex = intercept[Exception](Inputs.load(spark, j09, er, SparkTest.jobParams()))
    assert(ex.getMessage.contains("topics"), ex.getMessage)
    assert(ex.getMessage.contains("Path does not exist"), ex.getMessage)
  }

  test("K21: a dataset the manifest does not list fails and names the dataset and the manifest") {
    val root = Fixture.tempDir("sc-k21-unlisted-")
    val (j09, er) = Fixture.writeInputs(root)
    writeManifest(root, allNames.filterNot(_ == "topics").map(entry(_, 1)).mkString(","))
    val ex = intercept[IllegalArgumentException](
      Inputs.load(spark, j09, er, SparkTest.jobParams())
    )
    assert(ex.getMessage.contains("topics"), ex.getMessage)
    assert(ex.getMessage.contains("_export-manifest.json"), ex.getMessage)
  }
}
