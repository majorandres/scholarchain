package org.scholarchain.spark

import org.apache.spark.sql.SparkSession

import java.nio.file.Paths

/** Repair-02 wave S3: the comparisons of the r4 run against r3 that `CompareR3` does not cover.
  * `CompareR3` itself works for r3 against r4 unchanged, because both runs have the same schemas,
  * so it applies no projection. This tool reads two output roots and writes bounded results only:
  * every query is an aggregate or has a LIMIT, and no full table is collected on the driver.
  *
  *   - `oversize-*`: the `oversizeWorkCount` of every metrics row, r3 against r4, per window: how
  *     many rows changed, the direction, whether any other metrics column changed, and whether
  *     every changed row belongs to a researcher who authored a multi-source canonical work (a work
  *     node with more than one source work ID);
  *   - `all-oversize-*`: per window, the researchers whose works are all oversize (for r3 and r4);
  *   - `resolved-communities-*`: the rows of `scope = resolved` in the four communities tables, r3
  *     against r4, as multiset differences;
  *   - `counters.json`: the manifest counters, ratios and invariants key by key, labelled `first`
  *     (r3) and `second` (r4), with the keys that changed and the keys that are new.
  *
  * Args: `<out-first> <out-second> <outDir>`.
  */
object R4Hand {

  private def view(spark: SparkSession, run: java.nio.file.Path, t: String, c: String, n: String) =
    spark.read
      .option("basePath", run.resolve(t).toString)
      .parquet(run.resolve(t).resolve(c).toString)
      .createOrReplaceTempView(n)

  private def keyDiff(a: ujson.Value, b: ujson.Value): ujson.Obj = {
    val ma = a.objOpt.map(_.toMap).getOrElse(Map.empty[String, ujson.Value])
    val mb = b.objOpt.map(_.toMap).getOrElse(Map.empty[String, ujson.Value])
    val changed = (ma.keySet intersect mb.keySet).toList.sorted.filter(k => ma(k) != mb(k))
    ujson.Obj(
      "keysFirst" -> ma.size.toDouble,
      "keysSecond" -> mb.size.toDouble,
      "equalKeys" -> (ma.keySet intersect mb.keySet).count(k => ma(k) == mb(k)).toDouble,
      "onlyInFirst" -> ujson.Arr.from(
        (ma.keySet -- mb.keySet).toList.sorted.map(k => ujson.Obj("key" -> k, "value" -> ma(k)))
      ),
      "onlyInSecond" -> ujson.Arr.from(
        (mb.keySet -- ma.keySet).toList.sorted.map(k => ujson.Obj("key" -> k, "value" -> mb(k)))
      ),
      "valueChanged" -> ujson.Arr.from(
        changed.map(k => ujson.Obj("key" -> k, "first" -> ma(k), "second" -> mb(k)))
      )
    )
  }

  def main(args: Array[String]): Unit = {
    val spark = SparkSession.builder().appName("r4-hand").master("local[*]").getOrCreate()
    spark.sparkContext.setLogLevel("WARN")
    try {
      val run1 = Wave3Fs.runDir(Paths.get(args(0)))
      val run2 = Wave3Fs.runDir(Paths.get(args(1)))
      val outDir = Paths.get(args(2))
      List(("1", run1), ("2", run2)).foreach { case (s, r) =>
        view(spark, r, "metrics", "type=collaboration", "m" + s)
        view(spark, r, "nodes", "type=work", "w" + s)
        view(spark, r, "edges", "type=authored", "a" + s)
        view(spark, r, "semantic-summaries", "summaryType=researcher", "s" + s)
        List("community", "membership", "cross-edges", "summary").foreach { t =>
          view(spark, r, "communities", "type=" + t, "c" + s + "_" + t.replace("-", "_"))
        }
      }
      // multi-source canonical works, and the researchers who authored one (per window: in-window).
      spark
        .sql(
          "SELECT a.researcherNodeId, a.year FROM a2 a JOIN w2 w ON a.workNodeId = w.nodeId " +
            "WHERE size(w.sourceWorkIds) > 1"
        )
        .createOrReplaceTempView("multi_authors")
      spark
        .sql(
          "SELECT DISTINCT researcherNodeId FROM multi_authors"
        )
        .createOrReplaceTempView("multi_authors_any")

      def run(name: String, sql: String): Unit = {
        val rows = spark.sql(sql).limit(5000).toJSON.collect()
        Wave3Fs.write(outDir.resolve(name + ".jsonl"), rows.mkString("\n") + "\n")
        println(name + ": " + rows.length + " rows")
      }

      val joined =
        "FROM m1 a JOIN m2 b ON a.window = b.window AND a.nodeId = b.nodeId"
      run(
        "metrics-row-counts",
        "SELECT window, 'first' AS run, count(1) AS rows FROM m1 GROUP BY window UNION ALL " +
          "SELECT window, 'second', count(1) FROM m2 GROUP BY window ORDER BY window, run"
      )
      val stripped = (c: String) => "regexp_replace(" + c + ", ' Works with more than.*$', '')"
      run(
        "researcher-summary-trace",
        "SELECT b.window AS window, count(1) AS joined, " +
          "sum(CASE WHEN a.text <> b.text THEN 1 ELSE 0 END) AS textDiffers, " +
          "sum(CASE WHEN " + stripped("a.text") + " <> " + stripped(
            "b.text"
          ) + " THEN 1 ELSE 0 END) AS textDiffersBeforeOversizeSentence, " +
          "sum(CASE WHEN a.text <> b.text AND m.oversizeFirst <> m.oversizeSecond THEN 1 ELSE 0 END) AS differsAndOversizeCountChanged, " +
          "sum(CASE WHEN a.text <> b.text AND m.oversizeFirst = m.oversizeSecond AND m.oversizeSecond > 0 THEN 1 ELSE 0 END) AS differsOversizeCountUnchangedPositive, " +
          "sum(CASE WHEN a.text <> b.text AND m.oversizeFirst = m.oversizeSecond AND m.oversizeSecond = 0 THEN 1 ELSE 0 END) AS differsWithNoOversizeAnywhere, " +
          "sum(CASE WHEN a.text = b.text AND m.oversizeFirst <> m.oversizeSecond THEN 1 ELSE 0 END) AS textEqualButOversizeChanged, " +
          "sum(CASE WHEN a.text = b.text AND m.oversizeSecond > 0 THEN 1 ELSE 0 END) AS textEqualButOversizePositive, " +
          "sum(CASE WHEN a.text <> b.text AND m.oversizeFirst > 0 AND m.oversizeSecond = 0 THEN 1 ELSE 0 END) AS sentenceDropped, " +
          "sum(CASE WHEN a.text <> b.text AND m.oversizeFirst > 0 AND m.oversizeSecond > 0 THEN 1 ELSE 0 END) AS sentenceReworded, " +
          "sum(CASE WHEN a.text <> b.text AND m.oversizeFirst = 0 AND m.oversizeSecond > 0 THEN 1 ELSE 0 END) AS sentenceAdded, " +
          "sum(CASE WHEN a.selectionRank <> b.selectionRank THEN 1 ELSE 0 END) AS rankChanged, " +
          "sum(CASE WHEN a.text = b.text AND a.contentHash <> b.contentHash THEN 1 ELSE 0 END) AS sameTextDifferentHash, " +
          "sum(CASE WHEN a.text <> b.text AND a.contentHash = b.contentHash THEN 1 ELSE 0 END) AS differentTextSameHash, " +
          "(SELECT count(1) FROM s1) AS subjectsFirstAllWindows, (SELECT count(1) FROM s2) AS subjectsSecondAllWindows " +
          "FROM s1 a JOIN s2 b ON a.subjectId = b.subjectId AND a.window = b.window " +
          "LEFT JOIN (SELECT x.nodeId, x.window, x.oversizeWorkCount AS oversizeFirst, y.oversizeWorkCount AS oversizeSecond " +
          "FROM m1 x JOIN m2 y ON x.nodeId = y.nodeId AND x.window = y.window) m ON m.nodeId = b.subjectId AND m.window = b.window " +
          "GROUP BY b.window ORDER BY b.window"
      )
      run(
        "researcher-summary-subjects",
        "SELECT (SELECT count(1) FROM s1 a LEFT ANTI JOIN s2 b ON a.subjectId = b.subjectId AND a.window = b.window) AS onlyFirst, " +
          "(SELECT count(1) FROM s2 b LEFT ANTI JOIN s1 a ON a.subjectId = b.subjectId AND a.window = b.window) AS onlySecond"
      )
      run(
        "researcher-summary-samples",
        "SELECT b.window AS window, b.subjectId AS subjectId, m.oversizeFirst AS oversizeFirst, m.oversizeSecond AS oversizeSecond, " +
          "a.text AS textFirst, b.text AS textSecond " +
          "FROM s1 a JOIN s2 b ON a.subjectId = b.subjectId AND a.window = b.window " +
          "LEFT JOIN (SELECT x.nodeId, x.window, x.oversizeWorkCount AS oversizeFirst, y.oversizeWorkCount AS oversizeSecond " +
          "FROM m1 x JOIN m2 y ON x.nodeId = y.nodeId AND x.window = y.window) m ON m.nodeId = b.subjectId AND m.window = b.window " +
          "WHERE a.text <> b.text ORDER BY b.window, b.subjectId LIMIT 6"
      )
      run(
        "oversize-rows-per-window",
        "SELECT b.window AS window, count(1) AS joinedRows, " +
          "sum(CASE WHEN a.oversizeWorkCount <> b.oversizeWorkCount THEN 1 ELSE 0 END) AS rowsChanged, " +
          "sum(CASE WHEN b.oversizeWorkCount < a.oversizeWorkCount THEN 1 ELSE 0 END) AS decreased, " +
          "sum(CASE WHEN b.oversizeWorkCount > a.oversizeWorkCount THEN 1 ELSE 0 END) AS increased, " +
          "sum(CASE WHEN b.oversizeWorkCount = 0 AND a.oversizeWorkCount > 0 THEN 1 ELSE 0 END) AS toZero, " +
          "sum(a.oversizeWorkCount) AS incidencesFirst, sum(b.oversizeWorkCount) AS incidencesSecond, " +
          "sum(a.oversizeWorkCount - b.oversizeWorkCount) AS netDecrease, " +
          "max(a.oversizeWorkCount) AS maxFirst, max(b.oversizeWorkCount) AS maxSecond " +
          joined + " GROUP BY b.window ORDER BY b.window"
      )
      run(
        "metrics-other-columns-changed",
        "SELECT b.window AS window, count(1) AS joinedRows, " +
          "sum(CASE WHEN NOT (a.resolved <=> b.resolved AND a.publicationCount <=> b.publicationCount " +
          "AND a.distinctCoauthorCount <=> b.distinctCoauthorCount AND a.totalCoauthorOccurrences <=> b.totalCoauthorOccurrences " +
          "AND a.averageCoauthorsPerPaper <=> b.averageCoauthorsPerPaper AND a.maxCoauthorsOnOnePaper <=> b.maxCoauthorsOnOnePaper " +
          "AND a.maxCoauthorWorkIds <=> b.maxCoauthorWorkIds AND a.weightedDegree <=> b.weightedDegree " +
          "AND a.windowStart <=> b.windowStart AND a.windowEnd <=> b.windowEnd AND a.metricVersion <=> b.metricVersion) " +
          "THEN 1 ELSE 0 END) AS rowsWithOtherColumnChanged, " +
          "sum(CASE WHEN a.metricVersion <> b.metricVersion THEN 1 ELSE 0 END) AS metricVersionChanged, " +
          "sum(CASE WHEN a.runId <> b.runId THEN 1 ELSE 0 END) AS runIdChanged, " +
          "min(a.metricVersion) AS metricVersionFirst, max(b.metricVersion) AS metricVersionSecond " +
          joined + " GROUP BY b.window ORDER BY b.window"
      )
      run(
        "oversize-changed-rows-vs-multi-source-works",
        "SELECT b.window AS window, count(1) AS changedRows, " +
          "sum(CASE WHEN m.researcherNodeId IS NOT NULL THEN 1 ELSE 0 END) AS changedRowsAuthoringAnyMultiSourceWork, " +
          "sum(CASE WHEN m.researcherNodeId IS NULL THEN 1 ELSE 0 END) AS changedRowsWithoutMultiSourceWork, " +
          "sum(CASE WHEN a.oversizeWorkCount < b.oversizeWorkCount THEN 1 ELSE 0 END) AS changedUpward " +
          joined + " LEFT JOIN multi_authors_any m ON m.researcherNodeId = b.nodeId " +
          "WHERE a.oversizeWorkCount <> b.oversizeWorkCount GROUP BY b.window ORDER BY b.window"
      )
      run(
        "oversize-changed-rows-in-window-multi-source",
        "SELECT t.window AS window, count(1) AS changedRows, " +
          "sum(CASE WHEN t.inWin > 0 THEN 1 ELSE 0 END) AS changedRowsWithMultiSourceWorkInWindow, " +
          "sum(CASE WHEN t.inWin = 0 THEN 1 ELSE 0 END) AS changedRowsWithoutInWindow " +
          "FROM (SELECT b.window AS window, b.nodeId AS nodeId, " +
          "sum(CASE WHEN ma.year BETWEEN b.windowStart AND b.windowEnd THEN 1 ELSE 0 END) AS inWin " +
          joined + " LEFT JOIN multi_authors ma ON ma.researcherNodeId = b.nodeId " +
          "WHERE a.oversizeWorkCount <> b.oversizeWorkCount GROUP BY b.window, b.nodeId) t " +
          "GROUP BY t.window ORDER BY t.window"
      )
      run(
        "oversize-change-histogram",
        "SELECT b.window AS window, a.oversizeWorkCount AS first, b.oversizeWorkCount AS second, count(1) AS rows " +
          joined + " WHERE a.oversizeWorkCount <> b.oversizeWorkCount " +
          "GROUP BY b.window, a.oversizeWorkCount, b.oversizeWorkCount ORDER BY b.window, rows DESC LIMIT 200"
      )
      run(
        "oversize-change-samples",
        "SELECT b.window AS window, b.nodeId AS nodeId, b.publicationCount AS publicationCount, " +
          "a.oversizeWorkCount AS first, b.oversizeWorkCount AS second " +
          joined + " WHERE a.oversizeWorkCount <> b.oversizeWorkCount ORDER BY b.window, b.nodeId LIMIT 20"
      )
      run(
        "all-oversize-researchers-per-window",
        "SELECT window, 'first' AS run, count(1) AS metricRows, " +
          "sum(CASE WHEN oversizeWorkCount > 0 AND oversizeWorkCount = publicationCount THEN 1 ELSE 0 END) AS allWorksOversize, " +
          "sum(CASE WHEN oversizeWorkCount > 0 AND oversizeWorkCount = publicationCount AND distinctCoauthorCount > 0 THEN 1 ELSE 0 END) AS allWorksOversizeWithCoauthors, " +
          "sum(CASE WHEN oversizeWorkCount > 0 THEN 1 ELSE 0 END) AS rowsWithOversizeWorks, sum(oversizeWorkCount) AS incidences FROM m1 GROUP BY window " +
          "UNION ALL " +
          "SELECT window, 'second', count(1), " +
          "sum(CASE WHEN oversizeWorkCount > 0 AND oversizeWorkCount = publicationCount THEN 1 ELSE 0 END), " +
          "sum(CASE WHEN oversizeWorkCount > 0 AND oversizeWorkCount = publicationCount AND distinctCoauthorCount > 0 THEN 1 ELSE 0 END), " +
          "sum(CASE WHEN oversizeWorkCount > 0 THEN 1 ELSE 0 END), sum(oversizeWorkCount) FROM m2 GROUP BY window ORDER BY window, run"
      )
      List("community", "membership", "cross_edges", "summary").foreach { t =>
        val f = "c1_" + t
        val s = "c2_" + t
        val cols = spark.table(f).columns.map(c => "`" + c + "`").mkString(", ")
        run(
          "resolved-communities-" + t.replace("_", "-"),
          "SELECT (SELECT count(1) FROM " + f + " WHERE scope = 'resolved') AS rowsFirst, " +
            "(SELECT count(1) FROM " + s + " WHERE scope = 'resolved') AS rowsSecond, " +
            "(SELECT count(1) FROM (SELECT " + cols + " FROM " + f + " WHERE scope = 'resolved' EXCEPT ALL SELECT " + cols + " FROM " + s + " WHERE scope = 'resolved') x) AS onlyInFirst, " +
            "(SELECT count(1) FROM (SELECT " + cols + " FROM " + s + " WHERE scope = 'resolved' EXCEPT ALL SELECT " + cols + " FROM " + f + " WHERE scope = 'resolved') y) AS onlyInSecond"
        )
      }
      val m1 = ujson.read(Wave3Fs.read(run1.resolve("run-manifest.json")))
      val m2 = ujson.read(Wave3Fs.read(run2.resolve("run-manifest.json")))
      def sec(m: ujson.Value, k: String): ujson.Value = m.obj.getOrElse(k, ujson.Null)
      val result = ujson.Obj(
        "runIdFirst" -> m1("runId").str,
        "runIdSecond" -> m2("runId").str,
        "runIdsEqual" -> (m1("runId").str == m2("runId").str),
        "allInvariantsHoldFirst" -> sec(m1, "allInvariantsHold"),
        "allInvariantsHoldSecond" -> sec(m2, "allInvariantsHold"),
        "counters" -> keyDiff(sec(m1, "counters"), sec(m2, "counters")),
        "ratios" -> keyDiff(sec(m1, "ratios"), sec(m2, "ratios")),
        "invariantFailures" -> keyDiff(sec(m1, "invariantFailures"), sec(m2, "invariantFailures")),
        "inputs" -> keyDiff(sec(m1, "inputs"), sec(m2, "inputs")),
        "configuration" -> keyDiff(sec(m1, "configuration"), sec(m2, "configuration")),
        "timingsMillis" -> keyDiff(sec(m1, "timingsMillis"), sec(m2, "timingsMillis"))
      )
      Wave3Fs.write(outDir.resolve("manifest-keys.json"), ujson.write(result, indent = 2) + "\n")
    } finally spark.stop()
  }
}
