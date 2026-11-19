package org.scholarchain.hadoop

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.Path
import org.apache.hadoop.io.{LongWritable, Text}
import org.apache.hadoop.mapreduce.lib.input.{FileInputFormat, FileSplit}
import org.scholarchain.core.SourceType
import org.scholarchain.hadoop.dblp.{
  DblpEntities,
  DblpFrameMarks,
  DblpMapping,
  DblpParser,
  DblpRecordTypes,
  DblpXmlInputFormat
}

/** Configuration keys of J01. */
object DblpExtractKeys {

  /** Optional path of a DTD file (local or in the job's file system). Default: the bundled DTD. */
  val DtdPath: String = "scholarchain.dblp.dtd.path"

  /** Comma-separated record types to accept. Default: the ten types of the DTD. */
  val RecordTypes: String = "scholarchain.dblp.recordTypes"

  /** The snapshot label of each input (P4-3): `count` entries, entry `i` being a qualified input
    * path (a file, or a directory that holds the input files) and its label. A split takes the
    * label of the longest path that contains it. Separate keys, because a Hadoop configuration is
    * written as XML and cannot hold a control character as a separator.
    */
  val InputCount: String = "scholarchain.j01.input.count"
  def inputPath(i: Int): String = "scholarchain.j01.input." + i + ".path"
  def inputLabel(i: Int): String = "scholarchain.j01.input." + i + ".label"
}

/** J01 map: one DBLP record to its normalized records.
  *
  * Input: key = byte offset of the record, value = record XML (DblpXmlInputFormat). Output: key =
  * `W|dblp|<record key>` or `V|<venue ID>`, value = ExtractBundle JSON. Every record of a split
  * carries the snapshot label of the input that the split belongs to.
  */
class DblpExtractMapper extends BaseMapper {
  override protected def jobName: String = JobNames.J01
  override protected def policyVersion: String = PolicyVersions.J01

  private var parser: DblpParser = null
  private var allowed: Set[String] = Set.empty
  private var splitLabel: String = null
  private val KeyAttr = "key=\"([^\"]*)\"".r

  override protected def snapshotFor(source: SourceType): String =
    if (source == SourceType.Dblp && splitLabel != null) splitLabel else super.snapshotFor(source)

  /** The label of the input that holds `splitPath`; the longest matching input path wins. */
  private def labelOf(conf: Configuration, splitPath: String): String = {
    val n = conf.getInt(DblpExtractKeys.InputCount, 0)
    val matches = (0 until n)
      .map(i => (conf.get(DblpExtractKeys.inputPath(i)), conf.get(DblpExtractKeys.inputLabel(i))))
      .filter { case (p, _) => splitPath == p || splitPath.startsWith(p.stripSuffix("/") + "/") }
    if (matches.nonEmpty) matches.maxBy(_._1.length)._2
    else throw new IllegalStateException("the input " + splitPath + " has no snapshot label")
  }

  override def setup(context: Ctx): Unit = {
    super.setup(context)
    val conf = context.getConfiguration
    splitLabel = labelOf(
      conf,
      context.getInputSplit match {
        case s: FileSplit => s.getPath.toString
        case other        => throw new IllegalStateException("not a file split: " + other)
      }
    )
    val entities = Option(conf.get(DblpExtractKeys.DtdPath)) match {
      case Some(p) =>
        val path = new Path(p)
        val in = path.getFileSystem(conf).open(path)
        DblpEntities.fromStream(in)
      case None => DblpEntities.bundled()
    }
    parser = DblpParser(entities)
    allowed = Option(conf.get(DblpExtractKeys.RecordTypes))
      .map(_.split(",").map(_.trim).filter(_.nonEmpty).toSet)
      .getOrElse(DblpRecordTypes.AllSet)
  }

  private def keyOf(text: String): Option[String] = KeyAttr.findFirstMatchIn(text).map(_.group(1))

  override def map(key: LongWritable, value: Text, context: Ctx): Unit = {
    count(context, C.InputRecords)
    val text = value.toString
    if (text.startsWith(DblpFrameMarks.Markup)) {
      val rest = text.substring(DblpFrameMarks.Markup.length)
      val kind = rest.takeWhile(_ != ':')
      count(context, C.UnterminatedMarkup)
      rejector.reject(
        "unterminated_markup",
        SourceType.Dblp,
        None,
        "an unterminated " + kind +
          " has no end within the markup limit; it was read as plain text and the records after it were read",
        rest.substring(kind.length + 1)
      )
    } else if (text.startsWith(DblpFrameMarks.Oversize)) {
      count(context, C.OversizeRecordBytes)
      rejector.reject(
        "oversize_record",
        SourceType.Dblp,
        keyOf(text),
        "record longer than " + DblpInputKeysView.max(context.getConfiguration) + " bytes",
        text.substring(DblpFrameMarks.Oversize.length)
      )
    } else if (text.startsWith(DblpFrameMarks.Unterminated)) {
      rejector.reject(
        "unterminated_record",
        SourceType.Dblp,
        keyOf(text),
        "record has no end tag before the next record or the end of the input",
        text.substring(DblpFrameMarks.Unterminated.length)
      )
    } else
      parser.parse(text) match {
        case Left(f) =>
          if (f.reason == "missing_key") count(context, C.MissingKey)
          rejector.reject(f.reason, SourceType.Dblp, keyOf(text), f.detail, text)
        case Right(rec) if !allowed.contains(rec.recordType) =>
          rejector.reject(
            "unsupported_record_type",
            SourceType.Dblp,
            Some(rec.key),
            "record type " + rec.recordType + " is not in " + allowed.toList.sorted.mkString(","),
            text
          )
        case Right(rec) =>
          DblpMapping.map(rec, splitLabel, params.runId, PolicyVersions.J01) match {
            case Left(f) =>
              if (f.reason == "schema_failure") count(context, C.SchemaFailures)
              if (f.reason == "invalid_key" || f.reason == "missing_name")
                count(context, C.MissingKey)
              rejector.reject(f.reason, SourceType.Dblp, Some(rec.key), f.detail, text)
            case Right(m) =>
              m.notes.foreach { n =>
                if (n.reason == "invalid_identifier") count(context, C.InvalidIdentifiers)
                n.counter.foreach(c => count(context, c))
                rejector.reject(n.reason, SourceType.Dblp, Some(rec.key), n.detail, text)
              }
              count(context, C.EditorsNotEmitted, m.editorsNotEmitted.toLong)
              context.write(
                new Text(BundleKeys.forRecord(SourceType.Dblp, rec.key)),
                new Text(Json.write(BundleKeys.recordBundle(m.bundle)))
              )
              BundleKeys.entityBundles(m.bundle).foreach { case (k, b) =>
                context.write(new Text(k), new Text(Json.write(b)))
              }
          }
      }
  }
}

private object DblpInputKeysView {
  def max(conf: Configuration): Int =
    conf.getInt(
      org.scholarchain.hadoop.dblp.DblpInputKeys.MaxRecordBytes,
      org.scholarchain.hadoop.dblp.DblpInputKeys.DefaultMaxRecordBytes
    )
}

/** J01 reduce: see [[BundleReducer]]. */
class DblpExtractReducer extends BundleReducer {
  override protected def jobName: String = JobNames.J01
  override protected def policyVersion: String = PolicyVersions.J01
}

/** J01 DblpExtractJob: DBLP XML to normalized DBLP records.
  *
  * Outputs under `<base>/j01-dblp-extract/snapshot=<s>/run=<r>/`: `works/`, `author-mentions/`,
  * `researchers/` (DBLP person records), `venues/`, `institutions/`, `affiliation-links/`,
  * `work-links/`, `source-record-details/`, `non-person-homepages/` and `rejects/<reason>/`.
  */
object DblpExtractJob {

  /** The qualified paths that one input stands for: a glob is expanded, anything else is qualified
    * as it is.
    */
  private def qualified(conf: Configuration, input: String): List[String] = {
    val p = new Path(input)
    val fs = p.getFileSystem(conf)
    val matched = Option(fs.globStatus(p)).map(_.toList.map(_.getPath)).getOrElse(Nil)
    (if (matched.isEmpty) List(p) else matched).map(m => fs.makeQualified(m).toString)
  }

  /** The data files that one input stands for: a glob is expanded, a directory is listed (hidden
    * and `_` files are skipped, as Hadoop's input listing does), a file counts as itself.
    */
  private[hadoop] def filesOf(conf: Configuration, input: String): List[String] =
    qualified(conf, input).flatMap { q =>
      val p = new Path(q)
      val fs = p.getFileSystem(conf)
      if (fs.exists(p) && fs.getFileStatus(p).isDirectory)
        fs.listStatus(p)
          .toList
          .filter(s =>
            s.isFile && !s.getPath.getName.startsWith("_") && !s.getPath.getName.startsWith(".")
          )
          .map(_.getPath.toString)
      else List(q)
    }

  /** `inputLabels`: one snapshot label for each input (P4-3, P4-23). With a single input and none,
    * the `dblp` label in `params.sourceSnapshots` applies. With more than one input, one label for
    * all of them, or none, is refused. A run that finds no label is refused with an
    * IllegalArgumentException; the run's snapshot is never used in its place.
    */
  def configure(
      base: Configuration,
      params: JobParams,
      inputs: Seq[String],
      dtdPath: Option[String] = None,
      recordTypes: Option[Seq[String]] = None,
      inputLabels: Seq[String] = Nil
  ): (org.apache.hadoop.mapreduce.Job, String) = {
    val labels = SnapshotLabels.forDblpInputs(params, inputs, inputLabels) match {
      case Left(err) => throw new IllegalArgumentException(err)
      case Right(ls) => ls
    }
    // One label stands for one file: an input that expands to several files (a glob or a
    // directory) would give them all the same label, which is the mislabel P4-3 forbids (P4-32).
    inputs.foreach { in =>
      val files = filesOf(base, in)
      if (files.size > 1)
        throw new IllegalArgumentException(
          s"the input $in expands to ${files.size} files and has one snapshot label; " +
            "give each DBLP file as its own --input with its own label in --input-snapshots"
        )
    }
    val job = Jobs.newJob(base, JobNames.J01, params)
    val conf = job.getConfiguration
    dtdPath.foreach(p => conf.set(DblpExtractKeys.DtdPath, p))
    recordTypes.foreach(t => conf.set(DblpExtractKeys.RecordTypes, t.mkString(",")))
    val pairs = inputs.zip(labels).flatMap { case (in, label) =>
      qualified(conf, in).map(p => (p, label))
    }
    conf.setInt(DblpExtractKeys.InputCount, pairs.size)
    pairs.zipWithIndex.foreach { case ((p, label), i) =>
      conf.set(DblpExtractKeys.inputPath(i), p)
      conf.set(DblpExtractKeys.inputLabel(i), label)
    }
    job.setJarByClass(classOf[DblpExtractJob.type])
    job.setInputFormatClass(classOf[DblpXmlInputFormat])
    job.setMapperClass(classOf[DblpExtractMapper])
    job.setReducerClass(classOf[DblpExtractReducer])
    inputs.foreach(i => FileInputFormat.addInputPath(job, new Path(i)))
    (job, Jobs.setOutput(job, params, JobNames.J01))
  }

  def run(
      base: Configuration,
      params: JobParams,
      inputs: Seq[String],
      dtdPath: Option[String] = None,
      recordTypes: Option[Seq[String]] = None,
      inputLabels: Seq[String] = Nil
  ): JobResult = {
    val (job, out) = configure(base, params, inputs, dtdPath, recordTypes, inputLabels)
    Jobs.run(job, JobNames.J01, out)
  }

  /** `--input a,b` with `--input-snapshots la,lb` (one label for each input; one input may use
    * `--snapshot-dblp` instead).
    */
  def drive(conf: Configuration, cli: Cli): Either[String, JobResult] =
    for {
      params <- cli.jobParams(sys.env)
      inputs <- cli.required("input").map(_.split(",").toSeq.map(_.trim).filter(_.nonEmpty))
      labels = cli.list("input-snapshots")
      _ <- SnapshotLabels.forDblpInputs(params, inputs, labels)
    } yield run(
      conf,
      params,
      inputs,
      cli.optional("dtd"),
      cli.optional("record-types").map(_.split(",").toSeq),
      labels
    )

  def main(args: Array[String]): Unit = Cli.exit(Cli.runTool(args)(drive))
}
