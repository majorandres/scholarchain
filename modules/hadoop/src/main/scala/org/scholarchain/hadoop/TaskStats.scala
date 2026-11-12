package org.scholarchain.hadoop

import java.nio.charset.StandardCharsets
import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.{FileSystem, Path}
import org.apache.hadoop.mapreduce.{TaskInputOutputContext, TaskType}
import org.apache.hadoop.mapreduce.lib.output.FileOutputFormat
import upickle.default.{macroRW, ReadWriter}

/** What one map or reduce task reports about itself: the largest value of each maximum it tracks
  * (largest team, largest group, largest block). Written when the task ends, read by the driver
  * after the job (P4-11).
  *
  * The rows replace the per-task counters `NAME@<task>` of the first version: a counter is added
  * across tasks, so a maximum needed one counter per task, and the number of counters grew with the
  * number of tasks until Hadoop's `mapreduce.job.counters.max` (120) failed the job. Rows are
  * files, so their number never limits the job.
  */
final case class TaskStatsRow(
    schemaVersion: Int,
    job: String,
    runId: String,
    kind: String,
    task: Int,
    maxima: Map[String, Long],
    histograms: Map[String, Map[String, Long]] = Map.empty
)

object TaskStatsRow {
  implicit val rw: ReadWriter[TaskStatsRow] = macroRW
}

/** The job maximums and size histograms, folded from the rows of every task. A histogram is summed
  * over the tasks, bucket by bucket.
  */
final case class TaskStatsSummary(
    tasks: Int,
    maxima: Map[String, Long],
    histograms: Map[String, Map[String, Long]] = Map.empty
)

/** A histogram of sizes with bounded, deterministic buckets (P4-28): the bucket of a size is the
  * smallest power of two that is at least the size (1, 2, 4, 8, ...), and every size above
  * 2^[[MaxExponent]] falls in the bucket [[Overflow]]. There are at most `MaxExponent + 2` buckets,
  * whatever the data and the cap. The bucket counts add up across tasks.
  */
object SizeHistogram {
  val MaxExponent = 24
  val Overflow = "gt_" + (1L << MaxExponent)

  def bucket(size: Long): String =
    if (size <= 1L) "1"
    else if (size > (1L << MaxExponent)) Overflow
    else (1L << (64 - java.lang.Long.numberOfLeadingZeros(size - 1L))).toString

  /** Buckets in increasing order of their upper bound, the overflow bucket last. */
  val bucketOrder: Ordering[String] = Ordering.by[String, (Int, Long)] { b =>
    if (b == Overflow) (1, 0L) else (0, b.toLong)
  }

  /** A task-local histogram. */
  final class Builder {
    private val counts = scala.collection.mutable.HashMap.empty[String, Long]
    def add(size: Long): Unit = {
      val b = bucket(size)
      counts(b) = counts.getOrElse(b, 0L) + 1L
    }
    def result: Map[String, Long] = counts.toMap
  }
}

/** The per-task statistics output `_task-stats/`.
  *
  * It lies next to the job output directory, not inside it: for the output `<dir>/run=<r>` the rows
  * are in `<dir>/_task-stats/run=<r>/<m|r>-<task index>.json` (a J05 round `<dir>/round=NN` has its
  * rows in `<dir>/_task-stats/round=NN/`). The number of rows follows the number of tasks, which is
  * a property of the cluster and the input splits, not of the data, so the job output directory
  * holds only data that is equal for equal input; and the underscore hides the directory from
  * readers that list their parent. Each task writes one file, named by its type and index and
  * overwritten by a retry, so a rerun of a task never adds a row.
  */
object TaskStats {
  val DirName = "_task-stats"
  val SummaryFile = "job-summary.json"

  /** The statistics directory of a job output directory. */
  def dirFor(output: Path): Path = new Path(new Path(output.getParent, DirName), output.getName)

  private def kindOf(t: TaskType): String = if (t == TaskType.MAP) "m" else "r"

  /** Removes the statistics rows of an output directory. The driver calls it before a job starts,
    * so a rerun of the same output (for example after the output directory was deleted, with more
    * reducers in the earlier run) never folds the rows of the earlier run into its maxima (P4-26
    * 8a). Only this output's own `_task-stats/<output name>/` is removed.
    */
  def clear(conf: Configuration, output: Path): Unit = {
    val dir = dirFor(output)
    val fs = dir.getFileSystem(conf)
    if (fs.exists(dir)) fs.delete(dir, true)
  }

  /** Writes this task's row. Nothing is written when the task tracks no maximum or histogram. */
  def write(
      ctx: TaskInputOutputContext[?, ?, ?, ?],
      job: String,
      runId: String,
      maxima: Map[String, Long],
      histograms: Map[String, Map[String, Long]] = Map.empty
  ): Unit =
    if (maxima.nonEmpty || histograms.nonEmpty) {
      val conf = ctx.getConfiguration
      val out = FileOutputFormat.getOutputPath(ctx)
      val id = ctx.getTaskAttemptID.getTaskID
      val row =
        TaskStatsRow(1, job, runId, kindOf(id.getTaskType), id.getId, maxima, histograms)
      val file = new Path(dirFor(out), "%s-%06d.json".format(kindOf(id.getTaskType), id.getId))
      val fs: FileSystem = file.getFileSystem(conf)
      val os = fs.create(file, true)
      try os.write(upickle.default.write(row).getBytes(StandardCharsets.UTF_8))
      finally os.close()
    }

  /** The rows of this job and run, folded: the job maximum of each name is the largest value. */
  def read(conf: Configuration, output: Path, job: String, runId: String): TaskStatsSummary = {
    val dir = dirFor(output)
    val fs = dir.getFileSystem(conf)
    if (!fs.exists(dir)) TaskStatsSummary(0, Map.empty)
    else {
      val rows = fs
        .listStatus(dir)
        .toList
        .filter(s => s.isFile && s.getPath.getName.endsWith(".json"))
        .filterNot(_.getPath.getName == SummaryFile)
        .sortBy(_.getPath.getName)
        .map { s =>
          val in = fs.open(s.getPath)
          try
            upickle.default.read[TaskStatsRow](
              new String(in.readAllBytes(), StandardCharsets.UTF_8)
            )
          finally in.close()
        }
        .filter(r => r.job == job && r.runId == runId)
      val maxima = rows
        .flatMap(_.maxima.toList)
        .groupBy(_._1)
        .map { case (name, xs) => name -> xs.map(_._2).max }
      val histograms = rows
        .flatMap(_.histograms.toList)
        .groupBy(_._1)
        .map { case (name, hs) =>
          name -> hs.flatMap(_._2.toList).groupBy(_._1).map { case (b, xs) =>
            b -> xs.map(_._2).sum
          }
        }
      TaskStatsSummary(rows.size, maxima, histograms)
    }
  }

  /** Writes the summary of the job next to its rows: the maximums and every counter. */
  def writeSummary(
      conf: Configuration,
      output: Path,
      job: String,
      runId: String,
      success: Boolean,
      stats: TaskStatsSummary,
      counters: Map[String, Long]
  ): Unit =
    if (stats.tasks > 0) {
      val file = new Path(dirFor(output), SummaryFile)
      val fs = file.getFileSystem(conf)
      val json = ujson.Obj(
        "schemaVersion" -> 1,
        "job" -> job,
        "runId" -> runId,
        "success" -> success,
        "tasksWithStats" -> stats.tasks,
        "maxima" -> ujson.Obj.from(stats.maxima.toList.sortBy(_._1).map { case (k, v) =>
          k -> ujson.Num(v.toDouble)
        }),
        "counters" -> ujson.Obj.from(counters.toList.sortBy(_._1).map { case (k, v) =>
          k -> ujson.Num(v.toDouble)
        }),
        "histograms" -> ujson.Obj.from(stats.histograms.toList.sortBy(_._1).map { case (n, h) =>
          n -> ujson.Obj.from(h.toList.sortBy(_._1)(SizeHistogram.bucketOrder).map { case (b, v) =>
            b -> ujson.Num(v.toDouble)
          })
        })
      )
      val os = fs.create(file, true)
      try os.write(ujson.write(json, indent = 2).getBytes(StandardCharsets.UTF_8))
      finally os.close()
    }
}
