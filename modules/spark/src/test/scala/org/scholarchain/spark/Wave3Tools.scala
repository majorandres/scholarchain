package org.scholarchain.spark

import org.apache.spark.sql.functions.{col, struct, to_json}
import org.apache.spark.sql.{DataFrame, SparkSession}

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}
import scala.collection.JavaConverters._

/** Helpers shared by the wave 3 tools. They list local directories only (the wave 3 run is local).
  */
object Wave3Fs {

  def listDirs(p: Path): List[Path] =
    if (!Files.isDirectory(p)) Nil
    else {
      val s = Files.list(p)
      try
        s.iterator().asScala.filter(d => Files.isDirectory(d)).toList.sortBy(_.getFileName.toString)
      finally s.close()
    }

  def write(p: Path, text: String): Unit = {
    Files.createDirectories(p.getParent)
    Files.write(p, text.getBytes(StandardCharsets.UTF_8))
    ()
  }

  def read(p: Path): String = new String(Files.readAllBytes(p), StandardCharsets.UTF_8)

  /** The one `run=<segment>` directory under an output root. */
  def runDir(out: Path): Path =
    listDirs(out).filter(_.getFileName.toString.startsWith("run=")) match {
      case List(d) => d
      case other   =>
        throw new IllegalStateException("expected one run= directory under " + out + ": " + other)
    }

  /** A table of the output layout: logical name, the base path for partition discovery, its path
    * and whether it is CSV.
    */
  final case class TableRef(name: String, base: Path, path: Path, csv: Boolean)

  private val ParquetTops =
    List(
      "nodes",
      "edges",
      "metrics",
      "components",
      "communities",
      "path-evidence",
      "semantic-summaries",
      "rejects"
    )

  def tables(run: Path): List[TableRef] = {
    val parquet = for {
      top <- ParquetTops
      child <- listDirs(run.resolve(top))
      if child.getFileName.toString.contains("=")
    } yield TableRef(top + "/" + child.getFileName, run.resolve(top), child, csv = false)
    val csv = for {
      group <- List("vertices", "edges")
      child <- listDirs(run.resolve("neptune").resolve(group))
    } yield TableRef("neptune/" + group + "/" + child.getFileName, child, child, csv = true)
    parquet ++ csv
  }

  def load(spark: SparkSession, t: TableRef): DataFrame =
    if (t.csv) spark.read.text(t.path.toString)
    else spark.read.option("basePath", t.base.toString).parquet(t.path.toString)

  /** One JSON string per row, so equality works for arrays and structs too. */
  def asRows(df: DataFrame): DataFrame =
    df.select(to_json(struct(df.columns.map(c => col("`" + c + "`")): _*)).as("r"))

  def esc(s: String): String = ujson.write(ujson.Str(s))
}

/** Compares two outputs of the same run table by table: equal row counts, and the sorted rows equal
  * (`exceptAll` in both directions, a distributed multiset comparison). Writes a JSON result.
  *
  * Args: `<out1> <out2> <result.json>`, where `<out>` is the `--out` directory of a run.
  */
object CompareRuns {

  def main(args: Array[String]): Unit = {
    val spark = SparkSession.builder().appName("w3-compare").master("local[*]").getOrCreate()
    spark.sparkContext.setLogLevel("WARN")
    try {
      val run1 = Wave3Fs.runDir(Paths.get(args(0)))
      val run2 = Wave3Fs.runDir(Paths.get(args(1)))
      val t1 = Wave3Fs.tables(run1).map(t => t.name -> t).toMap
      val t2 = Wave3Fs.tables(run2).map(t => t.name -> t).toMap
      val names = (t1.keySet ++ t2.keySet).toList.sorted
      val rows = names.map { n =>
        (t1.get(n), t2.get(n)) match {
          case (Some(a), Some(b)) =>
            val da = Wave3Fs.asRows(Wave3Fs.load(spark, a)).persist()
            val db = Wave3Fs.asRows(Wave3Fs.load(spark, b)).persist()
            val ca = da.count()
            val cb = db.count()
            val onlyA = da.exceptAll(db).count()
            val onlyB = db.exceptAll(da).count()
            da.unpersist()
            db.unpersist()
            val equal = ca == cb && onlyA == 0L && onlyB == 0L
            println(n + ": " + (if (equal) "EQUAL" else "DIFFERENT") + " rows " + ca + " / " + cb)
            ujson.Obj(
              "table" -> n,
              "result" -> (if (equal) "equal" else "different"),
              "rowsRun1" -> ca.toDouble,
              "rowsRun2" -> cb.toDouble,
              "rowsOnlyInRun1" -> onlyA.toDouble,
              "rowsOnlyInRun2" -> onlyB.toDouble
            )
          case (a, b) =>
            println(n + ": DIFFERENT (present in run1=" + a.nonEmpty + ", run2=" + b.nonEmpty + ")")
            ujson.Obj("table" -> n, "result" -> "different", "note" -> "missing in one run")
        }
      }
      val m1 = ujson.read(Wave3Fs.read(run1.resolve("run-manifest.json")))
      val m2 = ujson.read(Wave3Fs.read(run2.resolve("run-manifest.json")))
      val runIdEqual = m1("runId").str == m2("runId").str
      val sameKeys = List("inputs", "configuration", "counters", "ratios", "invariantFailures")
        .map(k => k -> (m1.obj.get(k) == m2.obj.get(k)))
      val result = ujson.Obj(
        "run1" -> run1.toString,
        "run2" -> run2.toString,
        "runId1" -> m1("runId").str,
        "runId2" -> m2("runId").str,
        "runIdsEqual" -> runIdEqual,
        "manifestSectionsEqual" -> ujson.Obj.from(sameKeys.map { case (k, v) =>
          k -> ujson.Bool(v)
        }),
        "tablesCompared" -> names.size.toDouble,
        "tablesEqual" -> rows.count(r => r("result").str == "equal").toDouble,
        "tablesDifferent" -> rows.count(r => r("result").str != "equal").toDouble,
        "tables" -> ujson.Arr.from(rows)
      )
      Wave3Fs.write(Paths.get(args(2)), ujson.write(result, indent = 2) + "\n")
    } finally spark.stop()
  }
}

/** Registers each output table as a temporary view (`/` and `=` and `-` in the name become `_`; the
  * view has the partition columns) and runs the SQL queries of a file. A query file has blocks that
  * start with a line `-- name`. Each result is written as JSON lines (at most 5000 rows) to
  * `<outDir>/<name>.jsonl`.
  *
  * Args: `<out> <queries.sql> <outDir>`.
  */
object RunQueries {

  def viewName(n: String): String = n.replaceAll("[^A-Za-z0-9]", "_")

  def main(args: Array[String]): Unit = {
    val spark = SparkSession.builder().appName("w3-queries").master("local[*]").getOrCreate()
    spark.sparkContext.setLogLevel("WARN")
    try {
      val run = Wave3Fs.runDir(Paths.get(args(0)))
      Wave3Fs
        .tables(run)
        .foreach(t => Wave3Fs.load(spark, t).createOrReplaceTempView(viewName(t.name)))
      // `<top>_all` views over all partitions of tables that share one schema.
      List("rejects", "semantic-summaries").foreach { top =>
        val dir = run.resolve(top)
        if (java.nio.file.Files.isDirectory(dir))
          spark.read
            .option("basePath", dir.toString)
            .parquet(dir.toString)
            .createOrReplaceTempView(viewName(top) + "_all")
      }
      val outDir = Paths.get(args(2))
      val lines = Wave3Fs.read(Paths.get(args(1))).split("\n").toList
      val blocks = lines
        .foldLeft(List.empty[(String, List[String])]) { (acc, l) =>
          if (l.startsWith("-- ")) (l.drop(3).trim, Nil) :: acc
          else
            acc match {
              case (n, ls) :: rest => (n, l :: ls) :: rest
              case Nil             => Nil
            }
        }
        .reverse
        .map { case (n, ls) => n -> ls.reverse.mkString("\n").trim.stripSuffix(";") }
      blocks.foreach { case (name, sql) =>
        val rows = spark.sql(sql).limit(5000).toJSON.collect()
        Wave3Fs.write(outDir.resolve(name + ".jsonl"), rows.mkString("\n") + "\n")
        println(name + ": " + rows.length + " rows")
      }
    } finally spark.stop()
  }
}

/** Copies the small evidence files. Args: `copy:<src>:<dst>` copies a file, `filter:<src>:<dst>`
  * copies a log without its Spark `INFO` lines (at most 5000 lines kept), so a run log stays small.
  */
object CopyEvidence {

  def main(args: Array[String]): Unit =
    args.foreach { a =>
      val parts = a.split(":", 3)
      val src = Paths.get(parts(1))
      val dst = Paths.get(parts(2))
      Files.createDirectories(dst.getParent)
      parts(0) match {
        case "copy" =>
          Files.copy(src, dst, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
          ()
        case "filter" =>
          val kept = Files
            .readAllLines(src, StandardCharsets.UTF_8)
            .asScala
            .filter(l => !l.contains(" INFO ") && l.trim.nonEmpty)
            .take(5000)
          Wave3Fs.write(dst, kept.mkString("\n") + "\n")
        case other => throw new IllegalArgumentException("unknown action " + other)
      }
      println(a)
    }
}

/** Summarises a Spark event log (S10) without reading task events: for each job its stages (with
  * parent stage IDs, so the DAG), and for each stage its task count (the partition count), run
  * time, input bytes and shuffle read and write bytes. Jobs carry the pipeline job name (the job
  * group set by `RunReport.timed`). Output: `stages.csv`, `jobs.csv` and `pipeline-jobs.csv` in
  * `<outDir>`.
  *
  * Args: `<event log file> <outDir>`.
  */
object EventLogSummary {

  private final case class Stage(
      id: Int,
      attempt: Int,
      name: String,
      tasks: Int,
      parents: List[Int],
      runTimeMs: Long,
      inputBytes: Long,
      shuffleReadBytes: Long,
      shuffleReadRecords: Long,
      shuffleWriteBytes: Long,
      shuffleWriteRecords: Long,
      submitted: Long,
      completed: Long,
      failed: Boolean
  )

  private final case class Job(
      id: Int,
      group: String,
      callSite: String,
      stageIds: List[Int],
      start: Long,
      end: Long,
      result: String
  )

  private def accum(info: ujson.Value, name: String): Long =
    info.obj
      .get("Accumulables")
      .map(_.arr.toList)
      .getOrElse(Nil)
      .find(a => a.obj.get("Name").exists(_.str == name))
      .map(a =>
        a("Value") match {
          case ujson.Str(s) => scala.util.Try(s.toLong).getOrElse(0L)
          case ujson.Num(d) => d.toLong
          case _            => 0L
        }
      )
      .getOrElse(0L)

  private def csvCell(s: String): String = "\"" + s.replace("\"", "\"\"").replace("\n", " ") + "\""

  def main(args: Array[String]): Unit = {
    val stages = scala.collection.mutable.ListBuffer.empty[Stage]
    val jobs = scala.collection.mutable.LinkedHashMap.empty[Int, Job]
    val reader = Files.newBufferedReader(Paths.get(args(0)), StandardCharsets.UTF_8)
    try {
      var line = reader.readLine()
      while (line != null) {
        if (line.contains("\"Event\":\"SparkListenerStageCompleted\"")) {
          val info = ujson.read(line)("Stage Info")
          val sub = info.obj.get("Submission Time").map(_.num.toLong).getOrElse(0L)
          val comp = info.obj.get("Completion Time").map(_.num.toLong).getOrElse(0L)
          stages += Stage(
            info("Stage ID").num.toInt,
            info("Stage Attempt ID").num.toInt,
            info("Stage Name").str,
            info("Number of Tasks").num.toInt,
            info("Parent IDs").arr.toList.map(_.num.toInt),
            accum(info, "internal.metrics.executorRunTime"),
            accum(info, "internal.metrics.input.bytesRead"),
            accum(info, "internal.metrics.shuffle.read.remoteBytesRead") +
              accum(info, "internal.metrics.shuffle.read.localBytesRead"),
            accum(info, "internal.metrics.shuffle.read.recordsRead"),
            accum(info, "internal.metrics.shuffle.write.bytesWritten"),
            accum(info, "internal.metrics.shuffle.write.recordsWritten"),
            sub,
            comp,
            info.obj.contains("Failure Reason")
          )
        } else if (line.contains("\"Event\":\"SparkListenerJobStart\"")) {
          val j = ujson.read(line)
          val props = j.obj
            .get("Properties")
            .map(_.obj)
            .getOrElse(scala.collection.mutable.LinkedHashMap.empty[String, ujson.Value])
          def p(k: String): String = props.get(k).collect { case ujson.Str(s) => s }.getOrElse("")
          val id = j("Job ID").num.toInt
          jobs(id) = Job(
            id,
            p("spark.jobGroup.id"),
            p("callSite.short"),
            j("Stage IDs").arr.toList.map(_.num.toInt),
            j("Submission Time").num.toLong,
            0L,
            "running"
          )
        } else if (line.contains("\"Event\":\"SparkListenerJobEnd\"")) {
          val j = ujson.read(line)
          val id = j("Job ID").num.toInt
          jobs.get(id).foreach { old =>
            jobs(id) = old.copy(
              end = j("Completion Time").num.toLong,
              result = j("Job Result")("Result").str
            )
          }
        }
        line = reader.readLine()
      }
    } finally reader.close()

    // One row per stage attempt; the last attempt of a stage is the one that ran last.
    val byId = stages.toList.groupBy(_.id).map { case (id, l) => id -> l.sortBy(_.attempt).last }
    val stageToJob = jobs.values.flatMap(j => j.stageIds.map(_ -> j.id)).toMap
    val outDir = Paths.get(args(1))
    val stageHeader =
      "jobId,jobGroup,stageId,attempt,name,partitionsTasks,parentStageIds,shuffleBoundaryIn,shuffleBoundaryOut,runTimeMs,inputBytes,shuffleReadBytes,shuffleReadRecords,shuffleWriteBytes,shuffleWriteRecords,wallMs,failed"
    val stageRows = jobs.values.toList.sortBy(_.id).flatMap { j =>
      j.stageIds.sorted.flatMap(byId.get).map { s =>
        List(
          j.id.toString,
          csvCell(j.group),
          s.id.toString,
          s.attempt.toString,
          csvCell(s.name.take(80)),
          s.tasks.toString,
          csvCell(s.parents.sorted.mkString(" ")),
          (s.shuffleReadBytes > 0L || s.shuffleReadRecords > 0L).toString,
          (s.shuffleWriteBytes > 0L || s.shuffleWriteRecords > 0L).toString,
          s.runTimeMs.toString,
          s.inputBytes.toString,
          s.shuffleReadBytes.toString,
          s.shuffleReadRecords.toString,
          s.shuffleWriteBytes.toString,
          s.shuffleWriteRecords.toString,
          math.max(0L, s.completed - s.submitted).toString,
          s.failed.toString
        ).mkString(",")
      }
    }
    Wave3Fs.write(outDir.resolve("stages.csv"), (stageHeader :: stageRows).mkString("\n") + "\n")

    val jobHeader =
      "jobId,jobGroup,callSite,result,wallMs,stages,tasksTotal,shuffleBoundaries,maxPartitions,shuffleReadBytes,shuffleWriteBytes,inputBytes"
    def jobRow(j: Job): (Job, List[Stage]) = j -> j.stageIds.flatMap(byId.get)
    val jobStats = jobs.values.toList.sortBy(_.id).map(jobRow)
    val jobRows = jobStats.map { case (j, ss) =>
      List(
        j.id.toString,
        csvCell(j.group),
        csvCell(j.callSite.take(60)),
        j.result,
        math.max(0L, j.end - j.start).toString,
        ss.size.toString,
        ss.map(_.tasks).sum.toString,
        ss.count(s => s.shuffleWriteBytes > 0L || s.shuffleWriteRecords > 0L).toString,
        (if (ss.isEmpty) 0 else ss.map(_.tasks).max).toString,
        ss.map(_.shuffleReadBytes).sum.toString,
        ss.map(_.shuffleWriteBytes).sum.toString,
        ss.map(_.inputBytes).sum.toString
      ).mkString(",")
    }
    Wave3Fs.write(outDir.resolve("jobs.csv"), (jobHeader :: jobRows).mkString("\n") + "\n")

    val pipelineHeader =
      "pipelineJob,sparkJobs,stages,tasksTotal,shuffleBoundaries,maxPartitions,shuffleReadBytes,shuffleWriteBytes,inputBytes,runTimeMsSum,sparkJobWallMsSum"
    val order = jobStats.map(_._1.group).distinct
    val pipelineRows = order.map { g =>
      val js = jobStats.filter(_._1.group == g)
      val ss = js.flatMap(_._2)
      List(
        csvCell(if (g.isEmpty) "(no group: input reads, seals, counts outside a timed job)" else g),
        js.size.toString,
        ss.size.toString,
        ss.map(_.tasks).sum.toString,
        ss.count(s => s.shuffleWriteBytes > 0L || s.shuffleWriteRecords > 0L).toString,
        (if (ss.isEmpty) 0 else ss.map(_.tasks).max).toString,
        ss.map(_.shuffleReadBytes).sum.toString,
        ss.map(_.shuffleWriteBytes).sum.toString,
        ss.map(_.inputBytes).sum.toString,
        ss.map(_.runTimeMs).sum.toString,
        js.map { case (j, _) => math.max(0L, j.end - j.start) }.sum.toString
      ).mkString(",")
    }
    Wave3Fs.write(
      outDir.resolve("pipeline-jobs.csv"),
      (pipelineHeader :: pipelineRows).mkString("\n") + "\n"
    )
    println(
      "jobs " + jobs.size + ", stage attempts " + stages.size + ", stages " + byId.size +
        ", stages without a job " + byId.keys.count(id => !stageToJob.contains(id))
    )
  }
}
