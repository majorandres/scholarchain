package org.scholarchain.hadoop

import java.nio.charset.StandardCharsets
import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.Path
import org.apache.hadoop.io.{LongWritable, Text}
import org.apache.hadoop.mapreduce.Job
import org.apache.hadoop.mapreduce.lib.input.{FileInputFormat, FileSplit, TextInputFormat}
import org.scholarchain.core.{
  AffiliationLink,
  AuthorMention,
  AuthorPaperRecord,
  CanonicalResearcher,
  CoauthorPairCandidate,
  ExactIdentifierGroup,
  Institution,
  MatchCandidate,
  MatchDecision,
  MentionTeam,
  OversizeGroupMember,
  SchemaVersions,
  SourceType,
  Topic,
  Validator,
  Venue,
  Wire,
  WorkLink,
  WorkRecord,
  WorkTopicLink
}
import scala.collection.mutable
import upickle.default.Reader

/** What J09 needs from one line of a dataset: the natural key (the shuffle and de-duplication key)
  * and the year of the partition, when the dataset is partitioned by year.
  */
final case class ExportRow(naturalKey: String, year: Option[Int])

/** One J09 output dataset: its directory name, how it is partitioned, and how a line is read and
  * validated (with the core validator).
  */
final class ExportDataset(
    val name: String,
    val partitionedByYear: Boolean,
    val parse: String => Either[String, ExportRow]
) {

  /** The counter that counts the records written to this dataset. */
  val counterName: String = C.ExportedPrefix + name.toUpperCase.replace('-', '_')

  /** The output directory of a record: `<name>` or `<name>/partition_year=<year>`. */
  def directory(row: ExportRow): String =
    if (!partitionedByYear) name
    else
      name + "/" + ExportDatasets.YearPartition + "=" +
        row.year.map(_.toString).getOrElse(ExportDatasets.NullPartition)
}

/** The datasets of the export, in core's wire format. The directory names are the contract with
  * Spark. Partitioning (H6, H7):
  *
  *   - every dataset is hash-partitioned by its natural key into one gzip part file per reducer
  *     (`hadoop.numReducers`);
  *   - the datasets that carry a year are also partitioned by year, in Hive style
  *     (`partition_year=2019`), so Spark can prune by time window. The partition column is named
  *     `partition_year` so it does not clash with the `year` field inside the records. A record
  *     with no year goes to `partition_year=__HIVE_DEFAULT_PARTITION__`, which Spark reads as null.
  */
object ExportDatasets {
  val YearPartition: String = "partition_year"
  val NullPartition: String = "__HIVE_DEFAULT_PARTITION__"

  private def of[T](name: String, byYear: Boolean)(key: T => String, year: T => Option[Int])(
      implicit
      r: Reader[T],
      v: Validator[T]
  ): ExportDataset =
    new ExportDataset(
      name,
      byYear,
      line =>
        Wire.read[T](line) match {
          case Left(errors) => Left(errors.mkString("; ").take(400))
          case Right(t)     => Right(ExportRow(key(t), year(t)))
        }
    )

  private def k(parts: String*): String = parts.mkString("\u0001")

  val All: List[ExportDataset] = List(
    of[WorkRecord]("works", true)(_.workId, _.year),
    of[AuthorMention]("author-mentions", false)(_.mentionId, _ => None),
    of[MentionTeam]("mention-teams", true)(_.workId, _.year),
    of[AuthorPaperRecord]("author-papers", true)(r => k(r.mentionId, r.workId), _.year),
    of[CoauthorPairCandidate]("coauthor-pair-candidates", true)(
      r => k(r.researcherA, r.researcherB, r.workId),
      _.year
    ),
    of[CoauthorPairCandidate]("coauthor-pair-candidates-oversize", true)(
      r => k(r.researcherA, r.researcherB, r.workId),
      _.year
    ),
    of[ExactIdentifierGroup]("exact-identifier-groups", false)(_.identifierKey, _ => None),
    of[ExactIdentifierGroup]("exact-identifier-conflicts", false)(_.identifierKey, _ => None),
    // groups above maxBlockSize (P4-1): incomplete, never must-link evidence
    of[ExactIdentifierGroup]("exact-identifier-truncated", false)(_.identifierKey, _ => None),
    of[OversizeGroupMember]("exact-identifier-oversize-members", false)(
      r => k(r.identifierKey, r.entityKind.wire, r.entityId),
      _ => None
    ),
    of[MatchCandidate]("match-candidates", false)(_.candidateId, _ => None),
    of[MatchDecision]("match-decisions", false)(_.decisionId, _ => None),
    // An entity that two sources both describe (a venue in DBLP and in Crossref) is two records with
    // two provenances. Both are kept: the natural key includes the source dataset.
    of[CanonicalResearcher]("researchers", false)(
      r => k(r.researcherId, r.provenance.sourceDataset.wire),
      _ => None
    ),
    of[Venue]("venues", false)(r => k(r.venueId, r.provenance.sourceDataset.wire), _ => None),
    of[Topic]("topics", false)(r => k(r.topicId, r.provenance.sourceDataset.wire), _ => None),
    of[Institution]("institutions", false)(
      r => k(r.institutionId, r.provenance.sourceDataset.wire),
      _ => None
    ),
    of[WorkTopicLink]("work-topic-links", false)(r => k(r.workId, r.topicId), _ => None),
    of[AffiliationLink]("affiliation-links", false)(
      r => k(r.subjectId, r.workId.getOrElse(""), r.institutionId),
      _ => None
    ),
    of[WorkLink]("work-links", false)(r => k(r.workId, r.linkType, r.value), _ => None)
  )

  val ByName: Map[String, ExportDataset] = All.map(d => d.name -> d).toMap
}

/** Configuration keys of J09. The input of a dataset is `scholarchain.j09.input.<dataset>`, a
  * comma-separated list of directories (qualified paths: a local path, `hdfs://` or `s3://` made
  * from the configured bucket and the hadoop prefix; never a literal bucket in code).
  */
object ExportConf {
  val InputPrefix: String = "scholarchain.j09.input."
  def inputKey(dataset: String): String = InputPrefix + dataset
}

/** J09 map: one line of one dataset, validated, to (natural key, directory and line).
  *
  * The dataset is the one whose configured input directory contains the split's file. Input: key =
  * byte offset, value = one JSON record of core. Output: key = `<natural key>\u0000<dataset>`,
  * value = `<directory>\u0000<line>`. The partitioner hashes the part of the key before the first
  * U+0000, so the natural key spreads the records of a dataset over all reducers. A line that fails
  * core's validator is rejected as `schema_failure`.
  */
class ExportMapper extends BaseMapper {
  override protected def jobName: String = JobNames.J09
  override protected def policyVersion: String = PolicyVersions.J09

  private var dataset: Option[ExportDataset] = None
  private var splitPath = ""

  override def setup(context: Ctx): Unit = {
    super.setup(context)
    val conf = context.getConfiguration
    splitPath = context.getInputSplit match {
      case s: FileSplit => s.getPath.toString
      case other        => throw new IllegalStateException("not a file split: " + other)
    }
    dataset = ExportDatasets.All.find { d =>
      SideInputs
        .paths(conf, ExportConf.inputKey(d.name))
        .exists(p => splitPath.startsWith(p.stripSuffix("/") + "/"))
    }
  }

  override def map(key: LongWritable, value: Text, context: Ctx): Unit = {
    val line = value.toString
    if (line.trim.nonEmpty) {
      count(context, C.InputRecords)
      dataset match {
        case None =>
          count(context, C.SchemaFailures)
          rejector.reject(
            "unknown_dataset",
            SourceType.ScholarChain,
            None,
            "the file " + splitPath + " belongs to no configured export dataset",
            line
          )
        case Some(d) =>
          d.parse(line) match {
            case Left(err) =>
              count(context, C.SchemaFailures)
              rejector.reject(
                "schema_failure",
                SourceType.ScholarChain,
                None,
                d.name + ": " + err,
                line
              )
            case Right(row) =>
              count(context, C.AcceptedRecords)
              context.write(
                new Text(row.naturalKey + "\u0000" + d.name),
                new Text(d.directory(row) + "\u0000" + line)
              )
          }
      }
    }
  }
}

/** J09 reduce: all copies of one record. Identical copies are written once and the others go to
  * `rejects/duplicate_export_record/`. Copies that differ are a conflict: the byte-larger line is
  * written and the others go to `rejects/conflicting_export_record/`. Nothing is dropped silently.
  * The record goes to `<dataset>[/partition_year=<year>]/part-r-NNNNN.gz`.
  */
class ExportReducer extends BaseReducer {
  override protected def jobName: String = JobNames.J09
  override protected def policyVersion: String = PolicyVersions.J09

  override def reduce(key: Text, values: java.lang.Iterable[Text], context: RCtx): Unit = {
    val datasetName = key.toString.substring(key.toString.indexOf('\u0000') + 1)
    val all = mutable.ArrayBuffer.empty[String]
    val it = values.iterator()
    while (it.hasNext) all += it.next().toString
    val distinct = all.distinct.sorted
    val kept = distinct.last
    val sep = kept.indexOf('\u0000')
    sink.writeLine(kept.substring(0, sep), kept.substring(sep + 1))
    count(context, ExportDatasets.ByName(datasetName).counterName)
    (all.size - distinct.size) match {
      case 0 => ()
      case n =>
        count(context, C.DuplicateRecords, n.toLong)
        (0 until n).foreach(_ =>
          rejector.reject(
            "duplicate_export_record",
            SourceType.ScholarChain,
            None,
            datasetName + ": identical copy",
            kept.substring(sep + 1)
          )
        )
    }
    distinct.dropRight(1).foreach { other =>
      count(context, C.ConflictRecords)
      rejector.reject(
        "conflicting_export_record",
        SourceType.ScholarChain,
        None,
        datasetName + ": same natural key with different content; kept the other version",
        other.substring(other.indexOf('\u0000') + 1)
      )
    }
  }
}

/** J09 GraphCandidateExportJob: the outputs of J01 to J08 (and, when present, match decisions) to
  * Spark-ready datasets in core's JSON-lines wire format.
  *
  * Output `<base>/j09-graph-candidate-export/snapshot=<s>/run=<r>/<dataset>/...`, see
  * [[ExportDatasets]]. Match decisions do not exist before Phase 5: the job takes them as an
  * optional input and works without them. The driver also writes `_export-manifest.json` (hidden
  * from Spark's file listing by the leading underscore) that names every dataset, its partitioning,
  * record count and input directories.
  */
object GraphCandidateExportJob {

  /** The input directories by dataset, from the output paths of the earlier jobs. A directory that
    * does not exist is not an input (a source with no topics has no `topics/`).
    */
  final case class Inputs(byDataset: Map[String, List[String]]) {
    def nonEmpty: Boolean = byDataset.values.exists(_.nonEmpty)
  }

  def inputs(
      conf: Configuration,
      j01: Option[String],
      j02: Option[String],
      j04: Option[String],
      j06: Option[String],
      j07: Option[String],
      j08: Option[String],
      matchDecisions: Seq[String]
  ): Inputs = {
    def exists(dir: String): Boolean = {
      val p = new Path(dir)
      val fs = p.getFileSystem(conf)
      fs.exists(p) && fs.getFileStatus(p).isDirectory
    }
    def qualified(dir: String): String = {
      val p = new Path(dir)
      p.getFileSystem(conf).makeQualified(p).toString
    }
    val acc = mutable.LinkedHashMap.empty[String, List[String]]
    def add(dataset: String, root: Option[String], sub: String): Unit =
      root.foreach { r =>
        val dir = r.stripSuffix("/") + "/" + sub
        if (exists(dir)) acc(dataset) = acc.getOrElse(dataset, Nil) :+ qualified(dir)
      }
    List(j01, j02).foreach { j =>
      List(
        "works",
        "author-mentions",
        "researchers",
        "venues",
        "topics",
        "institutions",
        "work-topic-links",
        "affiliation-links",
        "work-links"
      ).foreach(d => add(d, j, d))
    }
    add("exact-identifier-groups", j04, "exact-matches")
    add("exact-identifier-conflicts", j04, "exact-conflicts")
    add("exact-identifier-truncated", j04, "exact-truncated")
    add("exact-identifier-oversize-members", j04, "oversize-groups")
    add("match-candidates", j06, "candidates")
    add("mention-teams", j07, "publication-teams")
    add("author-papers", j07, "author-papers")
    add("coauthor-pair-candidates", j08, "coauthor-pairs")
    add("coauthor-pair-candidates-oversize", j08, "oversize-pairs")
    matchDecisions.filter(exists).foreach { d =>
      acc("match-decisions") = acc.getOrElse("match-decisions", Nil) :+ qualified(d)
    }
    Inputs(acc.toMap)
  }

  def configure(base: Configuration, params: JobParams, in: Inputs): (Job, String) = {
    val job = Jobs.newJob(base, JobNames.J09, params)
    in.byDataset.foreach { case (d, dirs) =>
      job.getConfiguration.set(ExportConf.inputKey(d), dirs.mkString(","))
    }
    job.setJarByClass(classOf[ExportReducer])
    job.setInputFormatClass(classOf[TextInputFormat])
    job.setMapperClass(classOf[ExportMapper])
    job.setReducerClass(classOf[ExportReducer])
    in.byDataset.values.flatten.foreach(p => FileInputFormat.addInputPath(job, new Path(p)))
    (job, Jobs.setOutput(job, params, JobNames.J09))
  }

  def run(base: Configuration, params: JobParams, in: Inputs): JobResult = {
    val (job, out) = configure(base, params, in)
    val result = Jobs.run(job, JobNames.J09, out)
    if (result.success) writeManifest(base, params, in, result)
    result
  }

  def manifest(params: JobParams, in: Inputs, result: JobResult): ExportManifest =
    ExportManifest(
      SchemaVersions.Records,
      params.snapshot,
      params.runId,
      PolicyVersions.J09,
      in.byDataset.contains("match-decisions"),
      ExportDatasets.All.map { d =>
        ExportManifestEntry(
          d.name,
          d.name,
          if (d.partitionedByYear)
            "hash(natural key) into " + params.numReducers + " parts; " +
              ExportDatasets.YearPartition + "=<year>"
          else "hash(natural key) into " + params.numReducers + " parts",
          result.counter(d.counterName),
          in.byDataset.getOrElse(d.name, Nil)
        )
      }
    )

  private def writeManifest(
      base: Configuration,
      params: JobParams,
      in: Inputs,
      result: JobResult
  ): Unit = {
    val path = new Path(result.outputPath, "_export-manifest.json")
    val fs = path.getFileSystem(base)
    val out = fs.create(path, false)
    try
      out.write(
        upickle.default
          .write(manifest(params, in, result), indent = 2)
          .getBytes(StandardCharsets.UTF_8)
      )
    finally out.close()
  }

  def drive(conf: Configuration, cli: Cli): Either[String, JobResult] =
    cli.jobParams(sys.env).flatMap { params =>
      val in = inputs(
        conf,
        cli.optional("j01"),
        cli.optional("j02"),
        cli.optional("j04"),
        cli.optional("j06"),
        cli.optional("j07"),
        cli.optional("j08"),
        cli.optional("match-decisions").map(_.split(",").toSeq).getOrElse(Nil)
      )
      if (!in.nonEmpty) Left("none of the given job output directories has an export dataset")
      else Right(run(conf, params, in))
    }

  def main(args: Array[String]): Unit = Cli.exit(Cli.runTool(args)(drive))
}
