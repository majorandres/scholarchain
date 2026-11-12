package org.scholarchain.hadoop

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.Path
import org.apache.hadoop.io.{LongWritable, Text}
import org.apache.hadoop.mapreduce.Job
import org.apache.hadoop.mapreduce.lib.input.{MultipleInputs, TextInputFormat}
import org.scholarchain.core.SourceType

/** J02 map: one JSON line of one source to its normalized records. One mapper class per source
  * (OpenAlex, Crossref, ORCID), each with its own normalizer.
  *
  * Input: key = byte offset, value = one JSON object per line (TextInputFormat). Output: key =
  * `W|<source>|<record ID>` or `V|<venue ID>`, value = ExtractBundle JSON.
  */
abstract class SourceNormalizeMapper(normalizer: SourceNormalizer) extends BaseMapper {
  override protected def jobName: String = JobNames.J02
  override protected def policyVersion: String = PolicyVersions.J02

  override def map(key: LongWritable, value: Text, context: Ctx): Unit = {
    val line = value.toString
    if (line.trim.isEmpty) count(context, "BLANK_LINES")
    else {
      count(context, C.InputRecords)
      val source = normalizer.source
      normalizer.normalize(line, params.snapshotOf(source), params.runId) match {
        case Left(f) =>
          if (f.reason == "missing_key" || f.reason == "invalid_key" || f.reason == "missing_name")
            count(context, C.MissingKey)
          if (f.reason == "schema_failure") count(context, C.SchemaFailures)
          if (f.reason == "invalid_identifier") count(context, C.InvalidIdentifiers)
          rejector.reject(f.reason, source, None, f.detail, line)
        case Right(m) =>
          m.notes.foreach { n =>
            if (n.reason == "invalid_identifier") count(context, C.InvalidIdentifiers)
            rejector.reject(n.reason, source, Some(m.bundle.sourceRecordId), n.detail, line)
          }
          context.write(
            new Text(BundleKeys.forRecord(source, m.bundle.sourceRecordId)),
            new Text(Json.write(BundleKeys.recordBundle(m.bundle)))
          )
          BundleKeys.entityBundles(m.bundle).foreach { case (k, b) =>
            context.write(new Text(k), new Text(Json.write(b)))
          }
      }
    }
  }
}

class OpenAlexNormalizeMapper extends SourceNormalizeMapper(OpenAlexNormalizer)
class CrossrefNormalizeMapper extends SourceNormalizeMapper(CrossrefNormalizer)
class OrcidNormalizeMapper extends SourceNormalizeMapper(OrcidNormalizer)

/** J02 reduce: see [[BundleReducer]]. */
class SourceNormalizeReducer extends BundleReducer {
  override protected def jobName: String = JobNames.J02
  override protected def policyVersion: String = PolicyVersions.J02
}

/** J02 SourceNormalizeJob: OpenAlex, Crossref and ORCID records to the shared contracts.
  *
  * Outputs under `<base>/j02-source-normalize/snapshot=<s>/run=<r>/`: `works/`, `author-mentions/`,
  * `researchers/`, `venues/`, `institutions/`, `topics/`, `work-topic-links/`,
  * `affiliation-links/`, `source-record-details/` and `rejects/<reason>/`. Source-specific IDs are
  * kept (`openalex:W...`, `openalex:A...`, `doi:...`, `orcid:...`).
  */
object SourceNormalizeJob {

  /** Input paths by source. A source with no path is not read. Every source with input needs its
    * own snapshot label in `params.sourceSnapshots` (P4-3); there is no fallback to the run's
    * snapshot, and the job refuses (IllegalArgumentException) when one is missing.
    */
  def configure(
      base: Configuration,
      params: JobParams,
      inputs: Map[SourceType, Seq[String]]
  ): (Job, String) = {
    SnapshotLabels.requireForSources(params, inputs.filter(_._2.nonEmpty).keys)
    val job = Jobs.newJob(base, JobNames.J02, params)
    job.setJarByClass(classOf[SourceNormalizeReducer])
    job.setReducerClass(classOf[SourceNormalizeReducer])
    def add(source: SourceType, mapper: Class[? <: SourceNormalizeMapper]): Unit =
      inputs.getOrElse(source, Nil).foreach { p =>
        MultipleInputs.addInputPath(job, new Path(p), classOf[TextInputFormat], mapper)
      }
    add(SourceType.OpenAlex, classOf[OpenAlexNormalizeMapper])
    add(SourceType.Crossref, classOf[CrossrefNormalizeMapper])
    add(SourceType.Orcid, classOf[OrcidNormalizeMapper])
    (job, Jobs.setOutput(job, params, JobNames.J02))
  }

  def run(
      base: Configuration,
      params: JobParams,
      inputs: Map[SourceType, Seq[String]]
  ): JobResult = {
    val (job, out) = configure(base, params, inputs)
    Jobs.run(job, JobNames.J02, out)
  }

  def drive(conf: Configuration, cli: Cli): Either[String, JobResult] =
    cli.jobParams(sys.env).flatMap { params =>
      val sources: List[(SourceType, String)] = List(
        (SourceType.OpenAlex, "openalex"),
        (SourceType.Crossref, "crossref"),
        (SourceType.Orcid, "orcid")
      )
      val inputs: Map[SourceType, Seq[String]] =
        sources.flatMap { case (s, opt) =>
          cli.optional(opt).map(v => (s, v.split(",").toSeq))
        }.toMap
      if (inputs.isEmpty) Left("give at least one of --openalex, --crossref, --orcid")
      else {
        val missing = SnapshotLabels.missingForSources(params, inputs.keys)
        if (missing.nonEmpty) Left(missing.mkString("; "))
        else Right(run(conf, params, inputs))
      }
    }

  def main(args: Array[String]): Unit = Cli.exit(Cli.runTool(args)(drive))
}
