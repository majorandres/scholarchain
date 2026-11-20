package org.scholarchain.spark

import org.apache.spark.sql.functions.{col, regexp_replace}
import org.apache.spark.sql.{DataFrame, SparkSession}

import java.nio.file.Paths

/** Traces the differences that CompareR3 reports for the researcher summaries and the path rows.
  * Researcher summaries are joined on (subjectId, window): the same subjects must be in both runs,
  * and the texts that differ must be exactly the r2 text with the oversize sentence added, for the
  * subjects whose r3 collaboration row has `oversizeWorkCount > 0`. Path pairs are matched on their
  * node pair. Writes JSON lines of named counts.
  *
  * Args: `<out-r2> <out-r3> <result.json>`.
  */
object R3Trace {

  def main(args: Array[String]): Unit = {
    val spark = SparkSession.builder().appName("r3-trace").master("local[*]").getOrCreate()
    spark.sparkContext.setLogLevel("WARN")
    try {
      val run2 = Wave3Fs.runDir(Paths.get(args(0)))
      val run3 = Wave3Fs.runDir(Paths.get(args(1)))
      def view(run: java.nio.file.Path, top: String, child: String, name: String): Unit =
        spark.read
          .option("basePath", run.resolve(top).toString)
          .parquet(run.resolve(top).resolve(child).toString)
          .createOrReplaceTempView(name)
      view(run2, "semantic-summaries", "summaryType=researcher", "s2")
      view(run3, "semantic-summaries", "summaryType=researcher", "s3")
      view(run3, "metrics", "type=collaboration", "m3")
      view(run2, "semantic-summaries", "summaryType=path", "p2")
      view(run3, "semantic-summaries", "summaryType=path", "p3")
      view(run2, "path-evidence", "type=pair", "pp2")
      view(run3, "path-evidence", "type=pair", "pp3")
      val queries = List(
        "researcherSubjects" ->
          ("SELECT (SELECT count(*) FROM s2) AS r2, (SELECT count(*) FROM s3) AS r3, " +
            "(SELECT count(*) FROM s2 a LEFT ANTI JOIN s3 b ON a.subjectId=b.subjectId AND a.window=b.window) AS onlyR2, " +
            "(SELECT count(*) FROM s3 b LEFT ANTI JOIN s2 a ON a.subjectId=b.subjectId AND a.window=b.window) AS onlyR3"),
        "researcherTextDiff" ->
          ("SELECT count(*) AS joined, sum(CASE WHEN a.text = b.text THEN 1 ELSE 0 END) AS textEqual, " +
            "sum(CASE WHEN a.text <> b.text THEN 1 ELSE 0 END) AS textDiffers, " +
            "sum(CASE WHEN a.text <> b.text AND substring(b.text, 1, length(a.text)) = a.text AND substring(b.text, length(a.text) + 1) LIKE ' Works with more than %' THEN 1 ELSE 0 END) AS differsByAppendedOversizeSentence, " +
            "sum(CASE WHEN a.text <> b.text AND NOT (substring(b.text, 1, length(a.text)) = a.text AND substring(b.text, length(a.text) + 1) LIKE ' Works with more than %') THEN 1 ELSE 0 END) AS differsOtherwise, " +
            "sum(CASE WHEN a.text = b.text AND a.contentHash <> b.contentHash THEN 1 ELSE 0 END) AS sameTextDifferentHash, " +
            "sum(CASE WHEN a.selectionRank <> b.selectionRank THEN 1 ELSE 0 END) AS rankChanged, " +
            "sum(CASE WHEN a.text <> b.text AND coalesce(m.oversizeWorkCount, 0) = 0 THEN 1 ELSE 0 END) AS textDiffersButOversizeZero, " +
            "sum(CASE WHEN a.text = b.text AND coalesce(m.oversizeWorkCount, 0) > 0 THEN 1 ELSE 0 END) AS textEqualButOversizePositive, " +
            "sum(CASE WHEN coalesce(m.oversizeWorkCount, 0) > 0 THEN 1 ELSE 0 END) AS summariesWithOversizePositive " +
            "FROM s2 a JOIN s3 b ON a.subjectId=b.subjectId AND a.window=b.window " +
            "LEFT JOIN m3 m ON m.nodeId=b.subjectId AND m.window=b.window"),
        "pathPairsSharedBetweenRuns" ->
          ("SELECT (SELECT count(*) FROM pp2) AS pairsR2, (SELECT count(*) FROM pp3) AS pairsR3, " +
            "(SELECT count(*) FROM pp2 a JOIN pp3 b ON a.nodeA=b.nodeA AND a.nodeB=b.nodeB) AS sameNodePair, " +
            "(SELECT count(*) FROM pp2 a JOIN pp3 b ON a.nodeA=b.nodeA AND a.nodeB=b.nodeB AND a.hopDistance=b.hopDistance AND a.status=b.status AND a.pairId=b.pairId) AS sameNodePairSameHopsStatusId"),
        "pathSummariesSharedSubjects" ->
          ("SELECT (SELECT count(*) FROM p2 a JOIN p3 b ON a.subjectId=b.subjectId) AS sameSubject, " +
            "(SELECT count(*) FROM p2 a JOIN p3 b ON a.subjectId=b.subjectId AND a.text=b.text) AS sameSubjectSameText, " +
            "(SELECT count(*) FROM p2 a JOIN p3 b ON a.subjectId=b.subjectId AND a.text=b.text AND a.selectionRank<>b.selectionRank) AS sameTextRankChanged")
      )
      val out = ujson.Obj.from(queries.map { case (n, q) =>
        val rows = spark.sql(q).toJSON.collect().toList
        println(n + ": " + rows.mkString(" "))
        n -> ujson.Arr.from(rows.map(r => ujson.read(r)))
      })
      Wave3Fs.write(Paths.get(args(2)), ujson.write(out, indent = 2) + "\n")
    } finally spark.stop()
  }
}

/** Repair-01 wave R3 comparison of the post-repair run (r3) against the pre-repair run (r2), table
  * by table, ignoring the run ID. The r3 side is projected to the r2 schema before the multiset
  * comparison (`exceptAll` both ways on each row's JSON):
  *
  *   - columns that exist only in r3 are dropped (for example `oversizeWorkCount`; each one is
  *     reported under `columnsOnlyInRun3`);
  *   - a table with a `scope` column keeps only the rows of `scope = all`, and `scope` is dropped
  *     (r2 had only the scope all); the number of rows with other scopes is reported.
  *
  * Tables that differ after the projection are reported with up to 5 sample rows per side so that
  * the difference can be traced. The manifest comparison lists the counter, ratio, input and
  * configuration keys that are only in one run, and the keys with different values.
  *
  * Args: `<out-r2> <out-r3> <result.json>`.
  */
object CompareR3 {

  /** The run ID is ignored: every `sc-run:v1:<64 hex>` or `sc-run-v1-<64 hex>` in a row text
    * becomes `RUN`. This also masks the two input run IDs, which are equal in both runs.
    */
  private def maskRunId(rows: DataFrame): DataFrame =
    rows.select(regexp_replace(col("r"), "sc-run[:-]v1[:-][0-9a-f]{64}", "RUN").as("r"))

  private def projectR3(df3: DataFrame, cols2: Set[String]): (DataFrame, List[String], Long) = {
    val hasScope = df3.columns.contains("scope") && !cols2.contains("scope")
    val otherScope = if (hasScope) df3.filter(col("scope") =!= "all").count() else 0L
    val scoped = if (hasScope) df3.filter(col("scope") === "all").drop("scope") else df3
    val extra = scoped.columns.filterNot(cols2.contains).toList
    (
      extra.foldLeft(scoped)((d, c) => d.drop(c)),
      extra ++ (if (hasScope) List("scope") else Nil),
      otherScope
    )
  }

  private def keyDiff(a: ujson.Value, b: ujson.Value): ujson.Obj = {
    val ma = a.objOpt.map(_.toMap).getOrElse(Map.empty[String, ujson.Value])
    val mb = b.objOpt.map(_.toMap).getOrElse(Map.empty[String, ujson.Value])
    val onlyA = (ma.keySet -- mb.keySet).toList.sorted
    val onlyB = (mb.keySet -- ma.keySet).toList.sorted
    val changed = (ma.keySet intersect mb.keySet).toList.sorted.filter(k => ma(k) != mb(k))
    ujson.Obj(
      "onlyInR2" -> ujson.Arr.from(onlyA.map(ujson.Str(_))),
      "onlyInR3" -> ujson.Arr.from(onlyB.map(ujson.Str(_))),
      "valueChanged" -> ujson.Arr.from(
        changed.map(k => ujson.Obj("key" -> k, "r2" -> ma(k), "r3" -> mb(k)))
      ),
      "equalCount" -> (ma.keySet intersect mb.keySet).count(k => ma(k) == mb(k)).toDouble
    )
  }

  def main(args: Array[String]): Unit = {
    val spark = SparkSession.builder().appName("r3-compare").master("local[*]").getOrCreate()
    spark.sparkContext.setLogLevel("WARN")
    try {
      val run2 = Wave3Fs.runDir(Paths.get(args(0)))
      val run3 = Wave3Fs.runDir(Paths.get(args(1)))
      val t2 = Wave3Fs.tables(run2).map(t => t.name -> t).toMap
      val t3 = Wave3Fs.tables(run3).map(t => t.name -> t).toMap
      val names = (t2.keySet ++ t3.keySet).toList.sorted
      val rows = names.map { n =>
        (t2.get(n), t3.get(n)) match {
          case (Some(a), Some(b)) =>
            val raw2 = Wave3Fs.load(spark, a)
            val raw3 = Wave3Fs.load(spark, b)
            val (p3, dropped, otherScope) =
              if (a.csv) (raw3, Nil, 0L) else projectR3(raw3, raw2.columns.toSet)
            val missingIn3 = raw2.columns.filterNot(c => p3.columns.contains(c)).toList
            val d2 = maskRunId(Wave3Fs.asRows(raw2)).persist()
            val d3 = maskRunId(Wave3Fs.asRows(p3)).persist()
            val c2 = d2.count()
            val c3 = d3.count()
            val only2 = d2.exceptAll(d3).count()
            val only3 = d3.exceptAll(d2).count()
            val equal = c2 == c3 && only2 == 0L && only3 == 0L
            val sample2 =
              if (equal) Array.empty[String]
              else d2.exceptAll(d3).limit(5).collect().map(_.getString(0))
            val sample3 =
              if (equal) Array.empty[String]
              else d3.exceptAll(d2).limit(5).collect().map(_.getString(0))
            d2.unpersist()
            d3.unpersist()
            println(
              n + ": " + (if (equal) "EQUAL" else "DIFFERENT") + " rows r2 " + c2 + " / r3 " + c3 +
                " (only r2 " + only2 + ", only r3 " + only3 + "), dropped " + dropped +
                ", rows in other scopes " + otherScope
            )
            ujson.Obj(
              "table" -> n,
              "result" -> (if (equal) "equal" else "different"),
              "rowsR2" -> c2.toDouble,
              "rowsR3AfterProjection" -> c3.toDouble,
              "rowsOnlyInR2" -> only2.toDouble,
              "rowsOnlyInR3" -> only3.toDouble,
              "columnsOnlyInRun3" -> ujson.Arr.from(dropped.map(ujson.Str(_))),
              "columnsOnlyInRun2" -> ujson.Arr.from(missingIn3.map(ujson.Str(_))),
              "r3RowsInOtherScopes" -> otherScope.toDouble,
              "sampleOnlyInR2" -> ujson.Arr.from(sample2.map(ujson.Str(_))),
              "sampleOnlyInR3" -> ujson.Arr.from(sample3.map(ujson.Str(_)))
            )
          case (a, b) =>
            println(n + ": NOT COMPARABLE (in r2=" + a.nonEmpty + ", in r3=" + b.nonEmpty + ")")
            ujson.Obj(
              "table" -> n,
              "result" -> "not comparable",
              "presentInR2" -> a.nonEmpty,
              "presentInR3" -> b.nonEmpty
            )
        }
      }
      val m2 = ujson.read(Wave3Fs.read(run2.resolve("run-manifest.json")))
      val m3 = ujson.read(Wave3Fs.read(run3.resolve("run-manifest.json")))
      def sec(m: ujson.Value, k: String): ujson.Value = m.obj.getOrElse(k, ujson.Null)
      val result = ujson.Obj(
        "r2" -> run2.toString,
        "r3" -> run3.toString,
        "runIdR2" -> m2("runId").str,
        "runIdR3" -> m3("runId").str,
        "runIdsEqual" -> (m2("runId").str == m3("runId").str),
        "tablesCompared" -> rows.count(r => r("result").str != "not comparable").toDouble,
        "tablesEqualAfterProjection" -> rows.count(r => r("result").str == "equal").toDouble,
        "tablesDifferent" -> rows.count(r => r("result").str == "different").toDouble,
        "tablesNotComparable" -> rows.count(r => r("result").str == "not comparable").toDouble,
        "counters" -> keyDiff(sec(m2, "counters"), sec(m3, "counters")),
        "ratios" -> keyDiff(sec(m2, "ratios"), sec(m3, "ratios")),
        "invariantFailures" -> keyDiff(sec(m2, "invariantFailures"), sec(m3, "invariantFailures")),
        "inputs" -> keyDiff(sec(m2, "inputs"), sec(m3, "inputs")),
        "configuration" -> keyDiff(sec(m2, "configuration"), sec(m3, "configuration")),
        "timingsMillis" -> keyDiff(sec(m2, "timingsMillis"), sec(m3, "timingsMillis")),
        "tables" -> ujson.Arr.from(rows)
      )
      Wave3Fs.write(Paths.get(args(2)), ujson.write(result, indent = 2) + "\n")
    } finally spark.stop()
  }
}
