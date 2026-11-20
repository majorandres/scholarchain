package org.scholarchain.spark

import org.apache.spark.sql.expressions.UserDefinedFunction
import org.apache.spark.sql.functions._
import org.apache.spark.sql.{DataFrame, SparkSession}
import org.apache.spark.storage.StorageLevel
import org.scholarchain.core.Hashing

/** One bin of the hop histogram: `pairs` ordered (source, target) pairs at hop distance `dist`. */
final case class HopBin(dist: Int, pairs: Long)

/** The one row of the diameter table. `None` fields are null when the window has no component or no
  * reachable pair.
  */
final case class DiameterRow(
    window: String,
    windowStart: Int,
    windowEnd: Int,
    scope: String,
    componentId: Option[String],
    componentSize: Long,
    requestedSampleSize: Int,
    sampleSize: Long,
    seed: Long,
    exact: Boolean,
    percentile: Double,
    reachablePairs: Long,
    averagePathLength: Option[Double],
    effectiveDiameter: Option[Int],
    maxObservedDistance: Option[Int],
    bfsExhausted: Boolean,
    maxPathHops: Int,
    hopHistogram: Seq[HopBin],
    metricVersion: String,
    runId: String
)

/** Result of job 5.
  *
  *   - `pairs`: one row per selected pair (benchmark and file): pairId, window, nodeA < nodeB,
  *     origin, status, hopDistance, `pathNodeIds` (nodeA first), `supportingWorkIds`.
  *   - `steps`: one row per edge of each found path: pairId, stepIndex (from 1), the two nodes, the
  *     edge ID, `jointPublicationCount`, `supportingWorkIds`, first and last collaboration year.
  *   - `diameter`: one row with the sampled effective diameter and average path length.
  */
final case class PathResult(pairs: DataFrame, steps: DataFrame, diameter: DataFrame)

/** Result of a multi-source BFS. `visited` has `root`, `node`, `dist`, `parent` (null for the
  * root). `exhausted` is true when the search stopped because no root had a node left to reach, so
  * every node of a root's component is in `visited`; false when it stopped at `maxHops`.
  */
final case class BfsRun(visited: DataFrame, exhausted: Boolean, hops: Int)

/** Distributed breadth-first search from many roots at once, by frontier joins.
  *
  * State is the `visited` table (root, node, dist, parent) and the `frontier` (root, node) of the
  * last hop. One hop joins the frontier with the directed adjacency (`src`, `dst`), picks for each
  * (root, node) reached the smallest parent ID, removes (root, node) pairs already visited, and
  * checkpoints the new rows. The parent tie-break (smallest ID among the previous hop's neighbours)
  * makes the path of a pair deterministic: of all shortest paths it is the one whose node IDs are
  * smallest from the target back to the root, at each step. The graph is never collected: only one
  * count per hop reaches the driver.
  *
  * Cost: the table has one row per (root, reached node), so r roots on a component of n nodes hold
  * r * n rows. That is why the roots are bounded (benchmark pairs and the diameter sample) and why
  * all-pairs is never run.
  */
object Bfs {

  def run(adjacency: DataFrame, roots: DataFrame, maxHops: Int): BfsRun = {
    val start = Iterative.cp(
      roots
        .select(col("root"))
        .distinct()
        .select(
          col("root"),
          col("root").as("node"),
          lit(0).as("dist"),
          lit(null).cast("string").as("parent")
        )
    )
    var visited = start
    var frontier = start.select("root", "node")
    var hop = 0
    var exhausted = false
    while (!exhausted && hop < maxHops) {
      hop += 1
      val candidates = frontier
        .join(adjacency, frontier("node") === adjacency("src"))
        .select(frontier("root"), adjacency("dst").as("node"), frontier("node").as("parent"))
        .groupBy("root", "node")
        .agg(min("parent").as("parent"))
        .join(visited.select("root", "node"), Seq("root", "node"), "left_anti")
        .withColumn("dist", lit(hop))
        .select("root", "node", "dist", "parent")
      val reached = Iterative.cp(candidates)
      if (reached.count() == 0L) exhausted = true
      else {
        visited = visited.unionByName(reached)
        frontier = reached.select("root", "node")
      }
    }
    BfsRun(visited, exhausted, hop)
  }
}

/** Pure statistics of a hop histogram (kept outside Spark so it is testable by hand). */
object PathStats {

  /** (average path length, effective diameter) of the histogram `bins` (dist >= 1). The effective
    * diameter is the smallest distance d such that at least `percentile` of all reachable pairs
    * have distance <= d. No interpolation. Both are None for an empty histogram.
    */
  def summarize(bins: Seq[HopBin], percentile: Double): (Option[Double], Option[Int]) = {
    val sorted = bins.filter(_.dist >= 1).sortBy(_.dist)
    val total = sorted.map(_.pairs).sum
    if (total == 0L) (None, None)
    else {
      val avg = sorted.map(b => b.dist.toDouble * b.pairs).sum / total.toDouble
      val needed = math.ceil(percentile * total.toDouble - 1e-9).toLong
      val cum = sorted.scanLeft(0L)(_ + _.pairs).tail
      val eff = sorted.zip(cum).collectFirst { case (b, c) if c >= needed => b.dist }
      (Some(avg), eff)
    }
  }
}

/** Job 5: path support for selected researcher pairs, and a sampled estimate of the effective
  * diameter (S4, S5).
  *
  * The window is the widest configured window (`all` by default, see [[Iterative.widest]]). The
  * graph is that window's coauthorship graph over all nodes (S2), unweighted: the distance is the
  * number of coauthorship edges.
  *
  * Pair selection (S5, deterministic, no all-pairs). Candidate nodes are the members of the
  * window's largest component. The pool is the `M` nodes with the smallest sha256 of
  * `benchmark-pool|nodeId`, with `M = cfg.spark.benchmark.poolSize` (the configuration checks that
  * `M * (M - 1) / 2 >= pairCount`; a component smaller than `M` gives a smaller pool); of the
  * pool's pairs `(a, b)`, `a < b`, the `pairCount` with the smallest sha256 of `a|b` are the
  * benchmark pairs. The cross product is of the bounded pool only. Pairs from the optional
  * `cfg.spark.benchmark.pairsFile` (a CSV with two columns, node IDs, no header) are added; a pair
  * in both keeps the origin `benchmark`. A file pair whose node is not in the window is kept, with
  * the status `NODE_NOT_IN_WINDOW`. A pair is canonical: `nodeA < nodeB`.
  *
  * Distance and evidence. One multi-source BFS ([[Bfs]]) runs from the distinct `nodeA` of the
  * pairs together with the diameter sample. The path of a found pair is rebuilt from the parent
  * pointers, one distributed join per hop of the longest path, so evidence is only the path's nodes
  * and its edges (with `supportingWorkIds`, the works that make each edge). Status values: `FOUND`,
  * `NO_PATH` (the search ended with the root's component exhausted), `NOT_REACHED_WITHIN_MAX_HOPS`
  * (the search stopped at `maxPathHops`, so the pair may still be connected), `NODE_NOT_IN_WINDOW`
  * and `SELF_PAIR`.
  *
  * Diameter and average path length (sampled). The sample is the `diameterSampleSize` nodes of the
  * largest component with the smallest sha256 of `seed|nodeId` (`cfg.spark.diameter.seed`). BFS
  * from every sampled node counts, per hop distance d >= 1, the ordered pairs (sample node, reached
  * node). The average path length is their mean distance. The effective diameter is the smallest d
  * with at least `effectiveDiameterPercentile` of the pairs at distance <= d (default 0.9). The
  * sample size, the seed, the percentile and whether the sample is the whole component (`exact`)
  * are in the output row.
  *
  * Limits: (1) the estimate is of the largest component only, and the pairs counted are ordered
  * pairs from the sample sources, so it is an estimate of the distance distribution seen from those
  * sources. A fixed hash-ordered sample is deterministic but is not a statistical random sample
  * with a confidence interval. (2) Hop distance ignores edge weights and years, so a path can run
  * through one-off coauthorships. (3) If `maxPathHops` is reached before the search ends, longer
  * distances are missing and the diameter is a lower bound (`bfsExhausted = false`). (4) The
  * effective diameter is an integer, with no interpolation. (5) The BFS table has roots x
  * reached-nodes rows, so memory and shuffle grow with the number of roots, which is why they are
  * bounded by `pairCount`, the pairs file and `diameterSampleSize`. (6) One shortest path is kept
  * per pair (the smallest-ID one); other equally short paths are not listed.
  */
object PathsJob {

  val Stage: String = "paths"
  val Sep: String = Hashing.Separator.toString
  val StatusFound = "FOUND"
  val StatusNoPath = "NO_PATH"
  val StatusNotReached = "NOT_REACHED_WITHIN_MAX_HOPS"
  val StatusNodeNotInWindow = "NODE_NOT_IN_WINDOW"
  val StatusSelfPair = "SELF_PAIR"

  private def pairIdUdf(version: String): UserDefinedFunction =
    udf((a: String, b: String, window: String) =>
      Hashing.hashedId("sc-path", List(a, b, window, version))
    )

  def run(
      spark: SparkSession,
      nodes: DataFrame,
      edges: DataFrame,
      components: ComponentResult,
      ctx: RunContext,
      report: RunReport
  ): PathResult = {
    import spark.implicits._
    Iterative.ensureCheckpointDir(spark, ctx)
    val w = Iterative.widest(ctx)
    val cfg = ctx.cfg
    val params = ctx.params
    val k = "[window=" + w.label + "]"

    val nodesW = nodes.filter(col("window") === w.label).select("nodeId")
    val edgesW = edges
      .filter(col("window") === w.label)
      .select(
        "window",
        "edgeId",
        "nodeA",
        "nodeB",
        "jointPublicationCount",
        "supportingWorkIds",
        "firstCollaborationYear",
        "lastCollaborationYear"
      )
      .persist(StorageLevel.MEMORY_AND_DISK)

    // ---- the largest component of the window (scope all)
    val largestId = components.summary
      .filter(col("window") === w.label && col("scope") === ComponentsJob.ScopeAll)
      .select("largestComponentId", "largestComponentSize")
      .head() // one row (window, scope)
    val componentId = Option(largestId.getString(0))
    val componentSize = largestId.getLong(1)
    val comp = components.membership
      .filter(
        col("window") === w.label && col("scope") === ComponentsJob.ScopeAll &&
          col("componentId") === lit(componentId.orNull)
      )
      .select("nodeId")
      .persist(StorageLevel.MEMORY_AND_DISK)

    // ---- pairs: benchmark pool, then the pairs with the smallest hash
    val pool = Iterative.cp(
      comp
        .withColumn("h", sha2(concat_ws(Sep, lit("benchmark-pool"), col("nodeId")), 256))
        .orderBy("h", "nodeId")
        .limit(cfg.benchmark.poolSize)
        .select("nodeId")
    )
    val benchmark = pool
      .select(col("nodeId").as("nodeA"))
      .crossJoin(pool.select(col("nodeId").as("nodeB")))
      .filter(col("nodeA") < col("nodeB"))
      .withColumn("h", sha2(concat_ws(Sep, col("nodeA"), col("nodeB")), 256))
      .orderBy("h", "nodeA", "nodeB")
      .limit(cfg.benchmark.pairCount)
      .select(col("nodeA"), col("nodeB"), lit("benchmark").as("origin"))
    val filePairs = cfg.benchmark.pairsFile.map { f =>
      spark.read
        .option("mode", "FAILFAST")
        .option("header", "false")
        .schema("a STRING, b STRING")
        .csv(f)
        .select(trim(col("a")).as("a"), trim(col("b")).as("b"))
        .filter(col("a").isNotNull && col("b").isNotNull && col("a") =!= "" && col("b") =!= "")
        .select(
          least(col("a"), col("b")).as("nodeA"),
          greatest(col("a"), col("b")).as("nodeB"),
          lit("file").as("origin")
        )
    }
    val allPairs = filePairs
      .map(benchmark.unionByName(_))
      .getOrElse(benchmark)
      .groupBy("nodeA", "nodeB")
      .agg(min("origin").as("origin"))
    val knownA = nodesW.select(col("nodeId").as("nodeA"), lit(true).as("knownA"))
    val knownB = nodesW.select(col("nodeId").as("nodeB"), lit(true).as("knownB"))
    val pairs = Iterative.cp(
      allPairs
        .join(knownA, Seq("nodeA"), "left")
        .join(knownB, Seq("nodeB"), "left")
        .select(
          col("nodeA"),
          col("nodeB"),
          col("origin"),
          coalesce(col("knownA"), lit(false)).as("knownA"),
          coalesce(col("knownB"), lit(false)).as("knownB")
        )
    )

    // ---- BFS roots: the pair sources and the diameter sample
    val sample = Iterative.cp(
      comp
        .withColumn(
          "h",
          sha2(concat_ws(Sep, lit(cfg.diameterSeed.toString), col("nodeId")), 256)
        )
        .orderBy("h", "nodeId")
        .limit(cfg.diameterSampleSize)
        .select(col("nodeId").as("root"))
    )
    val pairRoots = pairs
      .filter(col("knownA") && col("knownB") && col("nodeA") =!= col("nodeB"))
      .select(col("nodeA").as("root"))
    val roots = pairRoots.unionByName(sample).distinct()
    val adjacency =
      Iterative.directed(edgesW).select("src", "dst").persist(StorageLevel.MEMORY_AND_DISK)
    val bfs = Bfs.run(adjacency, roots, params.maxPathHops)
    val visited = bfs.visited.persist(StorageLevel.MEMORY_AND_DISK)
    val pairId = pairIdUdf(ctx.graphVersion)

    // ---- pair status and distance
    val distance = visited
      .filter(col("dist") > 0)
      .select(col("root").as("nodeA"), col("node").as("nodeB"), col("dist").as("hopDistance"))
    val classified = pairs
      .join(distance, Seq("nodeA", "nodeB"), "left")
      .withColumn(
        "status",
        when(!col("knownA") || !col("knownB"), StatusNodeNotInWindow)
          .when(col("nodeA") === col("nodeB"), StatusSelfPair)
          .when(col("hopDistance").isNotNull, StatusFound)
          .when(lit(bfs.exhausted), StatusNoPath)
          .otherwise(StatusNotReached)
      )
      .withColumn("pairId", pairId(col("nodeA"), col("nodeB"), lit(w.label)))
      .select("pairId", "nodeA", "nodeB", "origin", "status", "hopDistance")
      .persist(StorageLevel.MEMORY_AND_DISK)

    // ---- path reconstruction: walk the parent pointers back from each target
    val found = classified
      .filter(col("status") === StatusFound)
      .select(
        col("pairId"),
        col("nodeA").as("root"),
        col("nodeB").as("node"),
        col("hopDistance").as("idx")
      )
    val parents = visited.filter(col("dist") > 0).select("root", "node", "parent")
    val longest = Option(found.agg(max("idx")).head().get(0)).map(_.asInstanceOf[Int]).getOrElse(0)
    var cur = Iterative.cp(found)
    var acc = cur
    var i = 0
    while (i < longest) {
      cur = Iterative.cp(
        cur
          .filter(col("idx") > 0)
          .join(parents, Seq("root", "node"))
          .select(col("pairId"), col("root"), col("parent").as("node"), (col("idx") - 1).as("idx"))
      )
      acc = acc.unionByName(cur)
      i += 1
    }
    val pathNodes = acc.persist(StorageLevel.MEMORY_AND_DISK)

    // ---- steps: consecutive nodes joined to their edge
    val from = pathNodes.select(col("pairId"), col("node").as("fromNode"), col("idx").as("i"))
    val to = pathNodes.select(col("pairId"), col("node").as("toNode"), col("idx").as("j"))
    val steps = from
      .join(to, Seq("pairId"))
      .filter(col("j") === col("i") + 1)
      .withColumn("lo", least(col("fromNode"), col("toNode")))
      .withColumn("hi", greatest(col("fromNode"), col("toNode")))
      .join(
        edgesW.select(
          col("edgeId"),
          col("nodeA").as("lo"),
          col("nodeB").as("hi"),
          col("jointPublicationCount"),
          col("supportingWorkIds"),
          col("firstCollaborationYear"),
          col("lastCollaborationYear")
        ),
        Seq("lo", "hi"),
        "left"
      )
      .select(
        col("pairId"),
        lit(w.label).as("window"),
        lit(w.startYear).as("windowStart"),
        lit(w.endYear).as("windowEnd"),
        (col("i") + 1).as("stepIndex"),
        col("fromNode").as("fromNodeId"),
        col("toNode").as("toNodeId"),
        col("edgeId"),
        col("jointPublicationCount"),
        col("supportingWorkIds"),
        col("firstCollaborationYear"),
        col("lastCollaborationYear"),
        lit(ctx.metricVersion).as("metricVersion"),
        lit(ctx.runId).as("runId")
      )
      .persist(StorageLevel.MEMORY_AND_DISK)

    val perPair = pathNodes
      .groupBy("pairId")
      .agg(sort_array(collect_list(struct(col("idx"), col("node")))).as("ordered"))
      .select(col("pairId"), transform(col("ordered"), x => x.getField("node")).as("pathNodeIds"))
    val perPairWorks = steps
      .groupBy("pairId")
      .agg(
        sort_array(array_distinct(flatten(collect_list(col("supportingWorkIds")))))
          .as("supportingWorkIds")
      )
    val pairsOut = classified
      .join(perPair, Seq("pairId"), "left")
      .join(perPairWorks, Seq("pairId"), "left")
      .select(
        col("pairId"),
        lit(w.label).as("window"),
        lit(w.startYear).as("windowStart"),
        lit(w.endYear).as("windowEnd"),
        col("nodeA"),
        col("nodeB"),
        col("origin"),
        col("status"),
        col("hopDistance"),
        coalesce(col("pathNodeIds"), typedLit(Seq.empty[String])).as("pathNodeIds"),
        coalesce(col("supportingWorkIds"), typedLit(Seq.empty[String])).as("supportingWorkIds"),
        lit(params.maxPathHops).as("maxPathHops"),
        lit(ctx.metricVersion).as("metricVersion"),
        lit(ctx.runId).as("runId")
      )
      .persist(StorageLevel.MEMORY_AND_DISK)

    // ---- diameter and average path length from the sampled roots
    val sampleSize = sample.count()
    val hist = visited
      .join(broadcast(sample), Seq("root")) // the sample has at most diameterSampleSize rows
      .filter(col("dist") > 0)
      .groupBy("dist")
      .agg(count(lit(1)).as("pairs"))
      .orderBy("dist")
      .collect() // bounded: at most maxPathHops rows
      .map(r => HopBin(r.getInt(0), r.getLong(1)))
      .toList
    val (avg, eff) = PathStats.summarize(hist, params.effectiveDiameterPercentile)
    val diameter = List(
      DiameterRow(
        w.label,
        w.startYear,
        w.endYear,
        "largest-component",
        componentId,
        componentSize,
        cfg.diameterSampleSize,
        sampleSize,
        cfg.diameterSeed,
        componentId.isDefined && sampleSize == componentSize,
        params.effectiveDiameterPercentile,
        hist.map(_.pairs).sum,
        avg,
        eff,
        if (hist.isEmpty) None else Some(hist.map(_.dist).max),
        bfs.exhausted,
        params.maxPathHops,
        hist,
        ctx.metricVersion,
        ctx.runId
      )
    ).toDF()

    // ---- counts and invariants
    report.count("job5.pairs.total" + k, pairsOut.count())
    pairsOut
      .groupBy("status")
      .agg(count(lit(1)).as("n"))
      .collect() // bounded: at most 5 statuses
      .foreach(r =>
        report
          .count("job5.pairs[window=" + w.label + ",status=" + r.getString(0) + "]", r.getLong(1))
      )
    // the benchmark pairs are drawn from the pool, so they touch at most `poolSize` researchers
    report.count("job5.benchmark.poolSize" + k, pool.count())
    report.count(
      "job5.benchmark.distinctResearchers" + k,
      pairsOut
        .filter(col("origin") === "benchmark")
        .select(col("nodeA").as("nodeId"))
        .unionByName(
          pairsOut.filter(col("origin") === "benchmark").select(col("nodeB").as("nodeId"))
        )
        .distinct()
        .count()
    )
    report.count("job5.steps" + k, steps.count())
    report.count("job5.bfs.roots" + k, roots.count())
    report.count("job5.bfs.hops" + k, bfs.hops.toLong)
    report.count("job5.bfs.exhausted" + k, if (bfs.exhausted) 1L else 0L)
    report.count("job5.diameter.sampleSize" + k, sampleSize)
    report.count("job5.diameter.requestedSampleSize" + k, cfg.diameterSampleSize.toLong)
    report.count("job5.diameter.reachablePairs" + k, hist.map(_.pairs).sum)
    eff.foreach(e => report.count("job5.diameter.effective" + k, e.toLong))
    avg.foreach(a => report.ratio("job5.diameter.averagePathLength" + k, a))
    report.invariant(
      "job5.foundPairsWhosePathLengthDiffersFromHops",
      pairsOut
        .filter(col("status") === StatusFound)
        .join(steps.groupBy("pairId").agg(count(lit(1)).as("n")), Seq("pairId"), "left")
        .filter(coalesce(col("n"), lit(0L)) =!= col("hopDistance").cast("long"))
        .count()
    )
    report.invariant("job5.pathStepsWithoutEdge", steps.filter(col("edgeId").isNull).count())
    report.invariant(
      "job5.foundPairsWithPathNotFromAToB",
      pairsOut
        .filter(col("status") === StatusFound)
        .filter(
          element_at(col("pathNodeIds"), 1) =!= col("nodeA") ||
            element_at(col("pathNodeIds"), -1) =!= col("nodeB")
        )
        .count()
    )
    report.invariant(
      "job5.benchmarkPairsOutsideLargestComponent",
      pairsOut
        .filter(col("origin") === "benchmark")
        .join(comp.select(col("nodeId").as("nodeA")), Seq("nodeA"), "left_anti")
        .count()
    )
    PathResult(pairsOut, steps, diameter)
  }
}
