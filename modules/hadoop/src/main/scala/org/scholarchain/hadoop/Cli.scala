package org.scholarchain.hadoop

import org.apache.hadoop.conf.{Configuration, Configured}
import org.apache.hadoop.util.{Tool, ToolRunner}

/** Minimal `--name value` argument parser shared by the job drivers. */
final class Cli private (values: Map[String, String]) {

  def optional(name: String): Option[String] = values.get(name)

  def required(name: String): Either[String, String] =
    values.get(name).toRight("missing required option --" + name)

  /** A comma-separated option as a list; empty when the option is absent. */
  def list(name: String): Seq[String] =
    values.get(name).map(_.split(",").toSeq.map(_.trim).filter(_.nonEmpty)).getOrElse(Nil)

  /** Job parameters. The caps, the reducer count and the input and table limits come from core's
    * configuration (defaults, or SCHOLARCHAIN_HADOOP_* variables); `--max-team-size`,
    * `--max-block-size` and `--reducers` override them for a bounded local run, and a Hadoop
    * `-D name=value` overrides a limit in the job's configuration (see [[Cli.runTool]]). The output
    * base is `--output-base`, or SCHOLARCHAIN_HADOOP_OUTPUT_BASE.
    *
    * J01 and J02 refuse an input that has no snapshot label (P4-3), on the command line or not.
    */
  def jobParams(env: Map[String, String]): Either[String, JobParams] =
    for {
      hadoop <- HadoopSettings.fromEnv(env).left.map(_.mkString("; "))
      snapshot <- required("snapshot")
      runId <- required("run-id")
      base <- optional("output-base")
        .orElse(hadoop.outputBase)
        .toRight("missing --output-base (or SCHOLARCHAIN_HADOOP_OUTPUT_BASE)")
      sources = values.collect {
        case (k, v) if k.startsWith("snapshot-") => k.stripPrefix("snapshot-") -> v
      }
      team <- intOption("max-team-size", hadoop.maxTeamSize)
      block <- intOption("max-block-size", hadoop.maxBlockSize)
      reducers <- intOption("reducers", hadoop.numReducers)
      params = JobParams
        .fromHadoopConfig(hadoop, base, snapshot, runId, sources)
        .copy(
          maxTeamSize = team,
          maxBlockSize = block,
          numReducers = reducers
        )
      _ <- Either.cond(params.problems.isEmpty, (), params.problems.mkString("; "))
    } yield params

  private def intOption(name: String, default: Int): Either[String, Int] =
    values.get(name) match {
      case None    => Right(default)
      case Some(v) => v.toIntOption.toRight("--" + name + " must be an integer, got " + v)
    }
}

object Cli {

  def parse(args: Array[String]): Cli = {
    val m = scala.collection.mutable.LinkedHashMap.empty[String, String]
    var i = 0
    while (i < args.length) {
      val a = args(i)
      if (a.startsWith("--") && i + 1 < args.length) {
        m(a.stripPrefix("--")) = args(i + 1)
        i += 2
      } else i += 1
    }
    new Cli(m.toMap)
  }

  /** Runs a job driver through Hadoop's `ToolRunner` (P4-10), so the generic options work:
    * `-D name=value` (for example `-D mapreduce.job.counters.max=200`), `-conf`, `-fs`, `-files`.
    * ToolRunner removes them from the argument list; `body` receives the resulting configuration
    * and the job's own `--name value` options. Returns the exit code: 0 when the job succeeded, 1
    * when it failed, 2 when its options or inputs are refused (a missing snapshot label, for
    * example).
    */
  def runTool(args: Array[String], base: Configuration = new Configuration())(
      body: (Configuration, Cli) => Either[String, JobResult]
  ): Int = {
    val tool = new Configured with Tool {
      override def run(rest: Array[String]): Int =
        try finish(body(getConf, parse(rest)))
        catch {
          case e: IllegalArgumentException =>
            System.err.println("error: " + e.getMessage)
            2
        }
    }
    ToolRunner.run(base, tool, args)
  }

  /** Ends the process with `code` when it is not 0. */
  def exit(code: Int): Unit = if (code != 0) sys.exit(code)

  /** Prints the counters and the job maximums of a finished job, or the error, and returns the exit
    * code.
    */
  def finish(result: Either[String, JobResult]): Int =
    result match {
      case Left(err) =>
        System.err.println("error: " + err)
        2
      case Right(r) =>
        println("job " + r.job + " " + (if (r.success) "SUCCEEDED" else "FAILED"))
        println("output " + r.outputPath)
        r.counters.toList
          .filterNot(c => r.taskMaxima.contains(c._1))
          .sortBy(_._1)
          .foreach { case (k, v) => println("  " + k + " = " + v) }
        if (r.taskMaxima.nonEmpty) {
          println("  job maxima from _task-stats/ (" + r.taskStatsTasks + " tasks)")
          r.taskMaxima.toList.sortBy(_._1).foreach { case (k, v) =>
            println("  max " + k + " = " + v)
          }
        }
        r.histograms.toList.sortBy(_._1).foreach { case (name, h) =>
          println("  histogram " + name + " (bucket upper bound = count)")
          h.toList.sortBy(_._1)(SizeHistogram.bucketOrder).foreach { case (b, n) =>
            println("    " + (if (b == SizeHistogram.Overflow) b else "<= " + b) + " = " + n)
          }
        }
        if (!r.success) {
          System.err.println("failure: " + r.diagnostics)
          1
        } else 0
    }
}
