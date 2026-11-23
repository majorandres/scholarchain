package org.scholarchain.spark

import org.apache.spark.sql.functions.col
import org.apache.spark.sql.types.{DoubleType, FloatType}
import org.apache.spark.sql.{DataFrame, Row}
import org.scholarchain.core.{EntityAssignment, HadoopConfig}

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import scala.collection.JavaConverters._

/** Phase 11, repair round 1, finding W2: no Spark job had been run on empty input.
  *
  * Decision (empty input): a run with zero works, zero pairs and zero edges SUCCEEDS with zero
  * counts. It is not refused. This follows what the code already does: `S2OversizeSpec` and the
  * windows table already produce windows with no rows, and the per-(window, scope) summaries are
  * "one row per window, including windows with no node" (ComponentsJob). An empty week of data is a
  * valid, reportable run; refusing it would make the next run's absence of data look like a failure
  * of the code. The run report still carries every count (as 0) and every invariant.
  *
  * Two fixtures, counted by hand:
  *   - isolated: three solo works (R01, R02, R03 one each), no pair. Three nodes, no edge. Each
  *     node has P 1, C 0, T 0, A 0.0, M 0, W 0, degree 0, coreness 0, a component of size 1.
  *   - empty: no work, no mention, no pair, no researcher, no assignment. Nothing at all.
  */
class P11EmptyInputSpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(20, "min")

  private val spark = SparkTest.spark

  import Fixture._

  private val S1 = "openalex:S1"

  private val soloWorks: List[SW] = List(
    SW(W("E1"), W("E1"), Some(2024), S1, true, List(mem(1, "E1"))),
    SW(W("E2"), W("E2"), Some(2024), S1, true, List(mem(2, "E2"))),
    SW(W("E3"), W("E3"), Some(2023), S1, true, List(mem(3, "E3")))
  )

  private val isolatedParts: Parts = Parts(
    works = worksOf(soloWorks),
    authorMentions = authorMentionsOf(soloWorks),
    authorPapers = authorPapersOf(soloWorks),
    pairs = Nil,
    oversizePairs = Nil,
    researchers = researcherRecords,
    venues = venues,
    topics = topics,
    institutions = institutions,
    workTopicLinks = Nil,
    affiliationLinks = Nil,
    assignments = assignmentsOf(soloWorks)
  )

  private val emptyParts: Parts = Parts(
    Nil,
    Nil,
    Nil,
    Nil,
    Nil,
    Nil,
    Nil,
    Nil,
    Nil,
    Nil,
    Nil,
    List.empty[EntityAssignment]
  )

  private lazy val isolated = SparkTest.runParts(isolatedParts)
  private lazy val empty = SparkTest.runParts(emptyParts)

  private def rows(df: DataFrame): List[Row] = df.collect().toList // fixture-sized

  /** Every table of a result, by name. */
  private def tables(r: PipelineResult): Map[String, DataFrame] = Map(
    "metrics" -> r.metrics,
    "components.membership" -> r.components.membership,
    "components.components" -> r.components.components,
    "components.summary" -> r.components.summary,
    "communities.membership" -> r.communities.membership,
    "communities.communities" -> r.communities.communities,
    "communities.summary" -> r.communities.summary,
    "bridges" -> r.bridges,
    "kcore" -> r.kcore,
    "paths.pairs" -> r.paths.pairs,
    "paths.steps" -> r.paths.steps,
    "paths.diameter" -> r.paths.diameter,
    "comparison" -> r.comparison,
    "summaries" -> r.summaries,
    "graph.edges" -> r.graph.edges,
    "rejects" -> r.rejects
  )

  /** Rows with a NaN or an infinite value in any double or float column, per table. */
  private def nonFinite(r: PipelineResult): Map[String, Long] =
    tables(r).map { case (name, df) =>
      val bad = df.schema.fields
        .filter(f => f.dataType == DoubleType || f.dataType == FloatType)
        .map(f =>
          col(f.name).isNaN || col(f.name) === Double.PositiveInfinity ||
            col(f.name) === Double.NegativeInfinity
        )
      name -> (if (bad.isEmpty) 0L else df.filter(bad.reduce(_ || _)).count())
    }

  private def allText(root: Path): String =
    Files
      .walk(root)
      .iterator()
      .asScala
      .filter(p => Files.isRegularFile(p) && p.getFileName.toString.endsWith(".json"))
      .map(p => new String(Files.readAllBytes(p), StandardCharsets.UTF_8))
      .mkString("\n")

  private def assertJsonClean(label: String, text: String): Unit = {
    assert(!text.contains("NaN"), label + " has NaN")
    assert(!text.contains("Infinity"), label + " has Infinity")
  }

  // ---- a graph with researchers and no edge ---------------------------------------------------

  test("W2 isolated: jobs 1 to 10 complete; the metrics of every node are the hand values") {
    val res = isolated.result
    assertEquals(res.graph.edges.count(), 0L)
    val all = rows(res.metrics.filter(col("window") === "all"))
    assertEquals(all.map(_.getAs[String]("nodeId")).toSet, Set(r(1), r(2), r(3)))
    all.foreach { x =>
      val id = x.getAs[String]("nodeId")
      assertEquals(x.getAs[Long]("publicationCount"), 1L, id)
      assertEquals(x.getAs[Long]("distinctCoauthorCount"), 0L, id)
      assertEquals(x.getAs[Long]("totalCoauthorOccurrences"), 0L, id)
      assertEquals(x.getAs[Double]("averageCoauthorsPerPaper"), 0.0, id)
      assertEquals(x.getAs[Long]("maxCoauthorsOnOnePaper"), 0L, id)
      assertEquals(x.getAs[Long]("weightedDegree"), 0L, id)
    }
    assertEquals(nonFinite(res).filter(_._2 != 0L), Map.empty[String, Long])
  }

  test("W2 isolated: every node is a component of size 1 with coreness 0 and its own community") {
    val res = isolated.result
    val comp = rows(
      res.components.membership.filter(col("window") === "all" && col("scope") === "all")
    )
    assertEquals(comp.size, 3)
    comp.foreach(x => assertEquals(x.getAs[Long]("componentSize"), 1L, x.getAs[String]("nodeId")))
    val s = rows(
      res.components.summary.filter(col("window") === "all" && col("scope") === "all")
    ).head
    assertEquals(s.getAs[Long]("componentCount"), 3L)
    assertEquals(s.getAs[Long]("largestComponentSize"), 1L)
    assertEquals(s.getAs[Long]("singletonCount"), 3L)
    assertEquals(s.getAs[Double]("largestComponentFraction"), 1.0 / 3)
    val k = rows(res.kcore.filter(col("window") === "all"))
    assertEquals(k.map(_.getAs[String]("nodeId")).toSet, Set(r(1), r(2), r(3)))
    k.foreach(x => assertEquals(x.getAs[Int]("coreness"), 0, x.getAs[String]("nodeId")))
    // bridges has one row per node; with no coauthor every cross degree is 0 and the participation
    // coefficient is undefined (null, never NaN)
    val b = rows(res.bridges.filter(col("window") === "all"))
    assertEquals(b.size, 3)
    b.foreach { x =>
      assertEquals(x.getAs[Long]("crossCommunityDegree"), 0L)
      assertEquals(x.getAs[Long]("communitiesTouched"), 0L)
      assert(x.isNullAt(x.fieldIndex("participationCoefficient")), x.toString)
    }
    val cm = rows(
      res.communities.membership.filter(col("window") === "all" && col("scope") === "all")
    )
    assertEquals(cm.size, 3)
    assertEquals(cm.map(_.getAs[String]("communityId")).toSet.size, 3)
  }

  test("W2 isolated: no path is FOUND; a pair that is listed is NO_PATH; the diameter is finite") {
    val res = isolated.result
    val statuses = rows(res.paths.pairs).map(_.getAs[String]("status")).toSet
    assert(!statuses.contains(PathsJob.StatusFound), statuses.toString)
    assert(
      statuses.subsetOf(Set(PathsJob.StatusNoPath, PathsJob.StatusSelfPair)),
      statuses.toString
    )
    assertEquals(res.paths.steps.count(), 0L)
  }

  test("W2 isolated: summaries, invariants and rejects stay valid") {
    val res = isolated.result
    assert(res.summaries.count() > 0L)
    rows(res.summaries).foreach(x => assert(x.getAs[String]("text").nonEmpty))
    assertEquals(res.report.invariantFailures.filter(_._2 != 0L), Map.empty[String, Long])
    assertEquals(res.report.counters("job2.edges[window=all]"), 0L)
  }

  test("W2 isolated: the write and the export complete, and the manifests have no NaN") {
    val out = Fixture.tempDir("sc-p11-iso-")
    GraphOutputs.write(spark, isolated.result, out.toString, None)
    val root = out.resolve("run=" + HadoopConfig.runSegment(isolated.ctx.runId))
    assert(Files.exists(root.resolve("load-manifest.json")))
    assertJsonClean("phase6 manifests", allText(root))
    val params = ExportParams(
      supportingWorkIdsInline = 1,
      evidenceShards = 8,
      summarySplit = SparkTest.sparkConfig("target/unused").summarySplit,
      maxSemanticSummaries = 10000,
      csvRowsPerFile = 3
    )
    val ex = ExportJob.run(spark, root.toString, params)
    assert(ex.report.allInvariantsHold, ex.report.invariantFailures.filter(_._2 != 0L).toString)
    ujson.read(new String(Files.readAllBytes(root.resolve("load-manifest.json")), "UTF-8"))
    assertJsonClean("export manifests", allText(root))
  }

  // ---- fully empty input ----------------------------------------------------------------------

  test("W2 empty: a run over no work, no pair and no researcher succeeds with zero counts") {
    val res = empty.result
    tables(res).foreach { case (name, df) =>
      if (
        !Set(
          "summaries",
          "comparison",
          "components.summary",
          "communities.summary",
          "paths.diameter",
          "paths.pairs"
        ).contains(name)
      )
        assertEquals(df.count(), 0L, name)
    }
    assertEquals(nonFinite(res).filter(_._2 != 0L), Map.empty[String, Long])
    assertEquals(res.report.invariantFailures.filter(_._2 != 0L), Map.empty[String, Long])
    val s = rows(res.components.summary)
    s.foreach { x =>
      assertEquals(x.getAs[Long]("nodeCount"), 0L)
      assertEquals(x.getAs[Long]("componentCount"), 0L)
      // undefined with no node: null, as the job's own rule says (never NaN or 0 / 0)
      assert(x.isNullAt(x.fieldIndex("largestComponentFraction")), x.toString)
    }
  }

  // ---- Phase 11 repair round 2, finding m4: zero counters of windows with no row ----------------

  test("m4 empty: every window reports job2 and job3 counters as present and 0") {
    val windows = empty.ctx.windows.map(_.label)
    assert(windows.nonEmpty)
    val c = empty.result.report.counters
    windows.foreach { w =>
      List(
        "job2.edges[window=" + w + "]",
        "job2.jointPublications[window=" + w + "]",
        "job3.metricRows[window=" + w + "]",
        "job3.nodesWithEdgesButNoPublications[window=" + w + "]",
        "job3.metricRowsWithOversizeWorks[window=" + w + "]"
      ).foreach(k => assertEquals(c.get(k), Some(0L), k))
    }
  }

  test("m4 isolated: a graph with nodes and no edge reports job2.jointPublications 0") {
    val c = isolated.result.report.counters
    assertEquals(c.get("job2.jointPublications[window=all]"), Some(0L))
    assertEquals(c.get("job3.metricRows[window=all]"), Some(3L))
    assertEquals(c.get("job3.nodesWithEdgesButNoPublications[window=all]"), Some(0L))
    assertEquals(c.get("job3.metricRowsWithOversizeWorks[window=all]"), Some(0L))
  }

  // ---- Phase 11 repair round 2, finding m5: an empty table is written unpartitioned -------------

  /** Every object that has "partitionedBy" and "rows", anywhere in the document. */
  private def tableEntries(v: ujson.Value): List[ujson.Obj] = v match {
    case o: ujson.Obj =>
      val self = if (o.value.contains("partitionedBy") && o.value.contains("rows")) List(o) else Nil
      self ++ o.value.values.toList.flatMap(tableEntries)
    case a: ujson.Arr => a.value.toList.flatMap(tableEntries)
    case _            => Nil
  }

  private def manifestEntries(root: Path, file: String): List[ujson.Obj] =
    tableEntries(ujson.read(new String(Files.readAllBytes(root.resolve(file)), "UTF-8")))

  test("m5 empty: a table with zero rows lists no partition column in either manifest") {
    val out = Fixture.tempDir("sc-p11-m5-empty-")
    GraphOutputs.write(spark, empty.result, out.toString, None)
    val root = out.resolve("run=" + HadoopConfig.runSegment(empty.ctx.runId))
    val entries = manifestEntries(root, "load-manifest.json") ++
      manifestEntries(root, "run-manifest.json")
    val zero = entries.filter(_("rows").num == 0.0)
    assert(zero.size > 5, "expected many zero-row tables, got " + zero.size)
    zero.foreach(e => assertEquals(e("partitionedBy").arr.size, 0, e.toString))
  }

  test("m5 isolated: an empty table is unpartitioned and a table with rows keeps its columns") {
    val out = Fixture.tempDir("sc-p11-m5-iso-")
    GraphOutputs.write(spark, isolated.result, out.toString, None)
    val root = out.resolve("run=" + HadoopConfig.runSegment(isolated.ctx.runId))
    val entries = manifestEntries(root, "load-manifest.json")
    val (zero, nonZero) = entries.partition(_("rows").num == 0.0)
    assert(zero.nonEmpty)
    zero.foreach(e => assertEquals(e("partitionedBy").arr.size, 0, e.toString))
    assert(nonZero.exists(_("partitionedBy").arr.nonEmpty), "no partitioned table with rows")
  }

  test("W2 empty: the write and the export complete and the manifests have no NaN") {
    val out = Fixture.tempDir("sc-p11-empty-")
    GraphOutputs.write(spark, empty.result, out.toString, None)
    val root = out.resolve("run=" + HadoopConfig.runSegment(empty.ctx.runId))
    assertJsonClean("phase6 manifests", allText(root))
    val params = ExportParams(
      supportingWorkIdsInline = 1,
      evidenceShards = 8,
      summarySplit = SparkTest.sparkConfig("target/unused").summarySplit,
      maxSemanticSummaries = 10000,
      csvRowsPerFile = 3
    )
    val ex = ExportJob.run(spark, root.toString, params)
    assert(ex.report.allInvariantsHold, ex.report.invariantFailures.filter(_._2 != 0L).toString)
    assertJsonClean("export manifests", allText(root))
  }
}
