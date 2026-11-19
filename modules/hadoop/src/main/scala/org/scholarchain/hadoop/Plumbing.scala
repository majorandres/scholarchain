package org.scholarchain.hadoop

import java.nio.charset.StandardCharsets
import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.Path
import org.apache.hadoop.io.{LongWritable, NullWritable, Text}
import org.apache.hadoop.io.compress.{DefaultCodec, GzipCodec}
import org.apache.hadoop.mapreduce.{Job, Mapper, Partitioner, Reducer, TaskInputOutputContext}
import org.apache.hadoop.mapreduce.lib.output.{
  FileOutputFormat,
  LazyOutputFormat,
  MultipleOutputs,
  TextOutputFormat
}
import org.scholarchain.core.{Provenance, SchemaVersions, SourceType, Validator}
import upickle.default.Writer

/** Counter names. One group for all jobs, so a report reads the same names everywhere. Counters are
  * the only cross-task numbers, and they are additive.
  */
object C {
  val Group: String = "scholarchain"

  val InputRecords = "INPUT_RECORDS"
  val AcceptedRecords = "ACCEPTED_RECORDS"
  val RejectedRecords = "REJECTED_RECORDS"
  val DuplicateRecords = "DUPLICATE_RECORDS"
  val ConflictRecords = "CONFLICT_RECORDS"
  val OversizeBlocks = "OVERSIZE_BLOCKS"
  val OversizeAuthorTeams = "OVERSIZE_AUTHOR_TEAMS"
  val EmittedPairs = "EMITTED_PAIRS"
  val MissingKey = "MISSING_KEY"
  val SchemaFailures = "SCHEMA_FAILURES"

  // Job-specific counters
  val WorksEmitted = "WORKS_EMITTED"
  val MentionsEmitted = "MENTIONS_EMITTED"
  val ResearchersEmitted = "RESEARCHERS_EMITTED"
  val VenuesEmitted = "VENUES_EMITTED"
  val DetailsEmitted = "DETAILS_EMITTED"

  /** Homepage records with a `publtype` (J01, P4-24), and one counter per known `publtype`. A
    * `publtype` outside the known list is counted in `NON_PERSON_HOMEPAGES_OTHER`, so the number of
    * counters stays bounded whatever the data; the record keeps its own `publtype` value.
    */
  val NonPersonHomepages = "NON_PERSON_HOMEPAGES"
  val KnownHomepageTypes: List[String] = List("disambiguation", "group", "noshow")

  def nonPersonHomepageCounter(publtype: Option[String]): String =
    publtype.map(_.trim.toLowerCase) match {
      case Some(t) if KnownHomepageTypes.contains(t) => NonPersonHomepages + "_" + t.toUpperCase
      case _                                         => NonPersonHomepages + "_OTHER"
    }
  val EditorsNotEmitted = "EDITOR_ELEMENTS_NOT_EMITTED"
  val InvalidIdentifiers = "INVALID_IDENTIFIERS"
  val InvalidYears = "INVALID_YEARS"
  val IndexEntries = "INDEX_ENTRIES"

  // J03 dblpname and arxiv (E1, E5)
  val DblpnameMentionKeys = "DBLPNAME_MENTION_KEYS"
  val DblpnameHomepageKeys = "DBLPNAME_HOMEPAGE_KEYS"
  val DblpnameExcludedMentionNames = "DBLPNAME_EXCLUDED_MENTION_NAMES"
  val DblpnameExcludedHomepageNames = "DBLPNAME_EXCLUDED_HOMEPAGE_NAMES"
  val ArxivKeysFromLinks = "ARXIV_KEYS_FROM_LINKS"
  val ArxivKeysFromDois = "ARXIV_KEYS_FROM_DOIS"

  /** Maxima (per task, maximum over tasks): the distinct non-person names and the works with an
    * arXiv link that a J03 task loaded.
    */
  val NonPersonNamesLoaded = "NON_PERSON_NAMES_LOADED"
  val ArxivLinkWorksLoaded = "ARXIV_LINK_WORKS_LOADED"
  val ExactMatchGroups = "EXACT_MATCH_GROUPS"
  val ExactConflictGroups = "EXACT_CONFLICT_GROUPS"
  val ExactTruncatedGroups = "EXACT_TRUNCATED_GROUPS"
  val RepeatedAuthorNames = "REPEATED_AUTHOR_NAMES"
  val TeamsEmitted = "TEAMS_EMITTED"
  val AuthorPapersEmitted = "AUTHOR_PAPERS_EMITTED"
  val WorksWithoutAuthors = "WORKS_WITHOUT_AUTHORS"
  val OversizePairs = "OVERSIZE_PAIRS"
  val OversizeTeams = "OVERSIZE_TEAMS"
  val SelfPairsDropped = "SELF_PAIRS_DROPPED"
  val LargestTeam = "LARGEST_TEAM_SIZE"
  val LargestExpansion = "LARGEST_PAIR_EXPANSION"
  val LargestBlock = "LARGEST_GROUP_SIZE"
  val SplitRecords = "RECORDS_READ_BY_INPUT_FORMAT"
  val OversizeRecordBytes = "OVERSIZE_RECORD_BYTES_REJECTED"

  // Typed links and enrichment records (J01, J02)
  val TopicsEmitted = "TOPICS_EMITTED"
  val InstitutionsEmitted = "INSTITUTIONS_EMITTED"
  val WorkTopicLinksEmitted = "WORK_TOPIC_LINKS_EMITTED"
  val AffiliationLinksEmitted = "AFFILIATION_LINKS_EMITTED"
  val WorkLinksEmitted = "WORK_LINKS_EMITTED"
  val EmptyAuthorElements = "EMPTY_AUTHOR_ELEMENTS"
  val UnterminatedMarkup = "UNTERMINATED_MARKUP"

  // Blocking (J05) and candidate join (J06)
  val BlockKeysEmitted = "BLOCK_KEYS_EMITTED"
  val BlocksEmitted = "BLOCKS_EMITTED"
  val BlockMembersEmitted = "BLOCK_MEMBERS_EMITTED"
  val SingletonBlocks = "SINGLETON_BLOCKS"

  /** The same entity twice in one group: the copies a re-keyed member leaves in each of its
    * oversize groups, or a duplicated input line. Removed while the group is small.
    */
  val DuplicateMembers = "DUPLICATE_MEMBERS"
  val RekeyedBlocks = "REKEYED_BLOCKS"
  val RekeyedMembers = "REKEYED_MEMBERS"
  val OversizeMembers = "OVERSIZE_MEMBERS"
  val OversizeFinalBlocks = "OVERSIZE_FINAL_BLOCKS"

  /** Members of a complete exact group that a block reducer dropped for good, because a smaller
    * member of the same group is in that block and the block ended within the cap (P4-2, P4-21). A
    * member that was collapsed in a block that then spilled is re-keyed, not dropped, and is not
    * counted here. They do not count toward the block cap.
    */
  val ExactGroupMembersCollapsed = "EXACT_GROUP_MEMBERS_COLLAPSED"

  /** Complete exact groups that a block reducer could not track once its bound was reached: their
    * later members are blocked, not collapsed.
    */
  val ExactCollapseUntracked = "EXACT_COLLAPSE_UNTRACKED_GROUPS"
  val MissingVenueName = "MISSING_VENUE_NAME"
  val CoauthorsTruncated = "COAUTHORS_TRUNCATED"
  val LargestBlockBeforeRekey = "LARGEST_BLOCK_BEFORE_REKEY"
  val LargestBlockAfterRekey = "LARGEST_BLOCK_AFTER_REKEY"
  val LargestOversizeBlock = "LARGEST_OVERSIZE_BLOCK"
  val PairsExpanded = "PAIRS_EXPANDED"
  val CandidatesEmitted = "CANDIDATES_EMITTED"
  val DuplicateCandidates = "DUPLICATE_CANDIDATES"
  val SameWorkPairsSkipped = "SAME_WORK_PAIRS_SKIPPED"
  val SameSourcePairsSkipped = "SAME_SOURCE_PAIRS_SKIPPED"
  val LargestBlockPairs = "LARGEST_BLOCK_PAIRS"

  // Export (J09)
  val ExportedPrefix = "EXPORTED_"
}

/** JSON in the wire format of core (uPickle). */
object Json {
  def write[T](t: T)(implicit w: Writer[T]): String = upickle.default.write(t)
}

/** Names of the jobs. They are path segments (`<base>/<job>/snapshot=.../run=.../`). */
object JobNames {
  val J01 = "j01-dblp-extract"
  val J02 = "j02-source-normalize"
  val J03 = "j03-exact-identifier-index"
  val J04 = "j04-exact-identifier-join"
  val J05 = "j05-blocking-key"
  val J06 = "j06-candidate-join"
  val J07 = "j07-publication-team"
  val J08 = "j08-coauthor-pair-expansion"
  val J09 = "j09-graph-candidate-export"
}

/** Policy versions stamped on provenance, one per job. They name the code that produced a record.
  */
object PolicyVersions {
  val J01 = "hadoop-j01-dblp-extract-v1"
  val J02 = "hadoop-j02-source-normalize-v1"
  val J03 = "hadoop-j03-exact-identifier-index-v1"
  val J04 = "hadoop-j04-exact-identifier-join-v1"
  val J05 = "hadoop-j05-blocking-key-v1"
  val J06 = "hadoop-j06-candidate-join-v1"
  val J07 = "hadoop-j07-publication-team-v1"
  val J08 = "hadoop-j08-coauthor-pair-expansion-v1"
  val J09 = "hadoop-j09-graph-candidate-export-v1"
}

/** FNV-1a hash of bytes: stable across JVMs, unlike `Object.hashCode`. */
object StableHash {
  def fnv1a(bytes: Array[Byte]): Int = {
    var h = 0x811c9dc5
    var i = 0
    while (i < bytes.length) {
      h ^= (bytes(i) & 0xff)
      h *= 0x01000193
      i += 1
    }
    h
  }

  def bucket(bytes: Array[Byte], buckets: Int): Int = (fnv1a(bytes) & Int.MaxValue) % buckets
}

/** Explicit partition strategy for every job: FNV-1a of the key's natural part, modulo the number
  * of reducers. The natural part of a composite key is the text before the first U+0000, so every
  * composite key of one natural key goes to the same reducer. The partitioner holds no state.
  */
class NaturalKeyPartitioner extends Partitioner[Text, Text] {
  override def getPartition(key: Text, value: Text, numPartitions: Int): Int = {
    val bytes = key.getBytes
    val len = key.getLength
    var end = 0
    while (end < len && bytes(end) != 0) end += 1
    val part = java.util.Arrays.copyOfRange(bytes, 0, end)
    StableHash.bucket(part, numPartitions)
  }
}

/** Writes JSON lines into named subdirectories of the job output (`<dir>/part-m-00000.gz` from a
  * mapper, `<dir>/part-r-00000.gz` from a reducer). The compression codec is the job's output codec
  * (gzip). One sink belongs to one task, so nothing is shared.
  */
final class JsonSink(ctx: TaskInputOutputContext[?, ?, ?, ?]) {
  private val mos =
    new MultipleOutputs[NullWritable, Text](
      ctx.asInstanceOf[TaskInputOutputContext[?, ?, NullWritable, Text]]
    )
  private val line = new Text()

  def writeJson[T](dir: String, record: T)(implicit w: Writer[T]): Unit =
    writeLine(dir, upickle.default.write(record))

  def writeLine(dir: String, json: String): Unit = {
    line.set(json)
    mos.write(JsonSink.NamedOutput, NullWritable.get(), line, dir + "/part")
  }

  def close(): Unit = mos.close()
}

object JsonSink {
  val NamedOutput: String = "out"
}

/** Builds reject records and writes them to `rejects/<reason>/`. `snapshotOf` gives the snapshot
  * label of a source; a caller that knows the label of the record itself (the input split in J01,
  * the kept version in a reducer) passes it as `snapshot`.
  */
final class Rejector(
    job: String,
    policyVersion: String,
    runId: String,
    snapshotOf: SourceType => String,
    sink: JsonSink,
    ctx: TaskInputOutputContext[?, ?, ?, ?]
) {

  /** Writes a reject and counts it (REJECTED_RECORDS and a counter per reason). */
  def reject(
      reason: String,
      source: SourceType,
      sourceRecordId: Option[String],
      detail: String,
      excerpt: String,
      snapshot: Option[String] = None
  ): Unit = {
    val safeReason = reason.toLowerCase.replaceAll("[^a-z0-9_-]", "_")
    val rec = RejectRecord(
      SchemaVersions.Records,
      job,
      safeReason,
      source.wire,
      snapshot.getOrElse(snapshotOf(source)),
      sourceRecordId,
      detail,
      Rejector.clip(excerpt),
      runId,
      policyVersion
    )
    sink.writeJson("rejects/" + safeReason, rec)
    ctx.getCounter(C.Group, C.RejectedRecords).increment(1)
    ctx.getCounter(C.Group, "REJECT_" + safeReason.toUpperCase.replace('-', '_')).increment(1)
  }
}

object Rejector {
  val ExcerptChars: Int = 400

  def clip(s: String): String =
    if (s == null) "" else if (s.length <= ExcerptChars) s else s.substring(0, ExcerptChars) + "..."
}

/** Validation with the validators from core. */
object Checked {

  /** Returns the record, or the list of violations. */
  def validate[T](t: T)(implicit v: Validator[T]): Either[List[String], T] =
    v.validate(t) match {
      case Nil  => Right(t)
      case errs => Left(errs)
    }
}

/** Groups map-output keys by the natural part of a composite key, the text before the first U+0000.
  * The sort order stays the byte order of the whole key, so the values of one group arrive in the
  * order of the rest of the key (a secondary sort): equal members are next to each other and are
  * removed without a table, and the output does not depend on the arrival order. J04 and J05 use
  * it.
  */
class NaturalKeyGroupingComparator
    extends org.apache.hadoop.io.WritableComparator(classOf[Text], true) {
  private def natural(w: org.apache.hadoop.io.WritableComparable[?]): Array[Byte] = {
    val t = w.asInstanceOf[Text]
    val bytes = t.getBytes
    var end = 0
    while (end < t.getLength && bytes(end) != 0) end += 1
    java.util.Arrays.copyOfRange(bytes, 0, end)
  }

  override def compare(
      a: org.apache.hadoop.io.WritableComparable[?],
      b: org.apache.hadoop.io.WritableComparable[?]
  ): Int = java.util.Arrays.compareUnsigned(natural(a), natural(b))
}

/** Common base of every mapper: reads the parameters, opens the sink, closes it at the end. */
abstract class BaseMapper extends Mapper[LongWritable, Text, Text, Text] {
  type Ctx = Mapper[LongWritable, Text, Text, Text]#Context

  protected var params: JobParams = null
  protected var sink: JsonSink = null

  protected def jobName: String
  protected def policyVersion: String
  protected var rejector: Rejector = null

  /** The snapshot label of a source for this task. A job whose label depends on the input (J01)
    * overrides it.
    */
  protected def snapshotFor(source: SourceType): String = params.snapshotOf(source)

  /** The maxima of this task (largest team, group, block), written to `_task-stats/` at the end. */
  protected def taskMaxima: Map[String, Long] = Map.empty

  override def setup(context: Ctx): Unit = {
    params = JobParams.fromConf(context.getConfiguration)
    sink = new JsonSink(context)
    rejector =
      new Rejector(jobName, policyVersion, params.runId, s => snapshotFor(s), sink, context)
  }

  protected def count(context: Ctx, name: String, n: Long = 1): Unit =
    context.getCounter(C.Group, name).increment(n)

  override def cleanup(context: Ctx): Unit = {
    sink.close()
    TaskStats.write(context, jobName, params.runId, taskMaxima)
  }
}

/** Common base of every reducer. */
abstract class BaseReducer extends Reducer[Text, Text, Text, Text] {
  type RCtx = Reducer[Text, Text, Text, Text]#Context

  protected var params: JobParams = null
  protected var sink: JsonSink = null
  protected var rejector: Rejector = null

  protected def jobName: String
  protected def policyVersion: String

  /** The maxima of this task, written to `_task-stats/` at the end. */
  protected def taskMaxima: Map[String, Long] = Map.empty

  /** The size histograms of this task (name to bucket to count), written to `_task-stats/` with the
    * maxima and summed over the tasks by the driver (P4-28).
    */
  protected def taskHistograms: Map[String, Map[String, Long]] = Map.empty

  override def setup(context: RCtx): Unit = {
    params = JobParams.fromConf(context.getConfiguration)
    sink = new JsonSink(context)
    rejector =
      new Rejector(jobName, policyVersion, params.runId, s => params.snapshotOf(s), sink, context)
  }

  protected def count(context: RCtx, name: String, n: Long = 1): Unit =
    context.getCounter(C.Group, name).increment(n)

  override def cleanup(context: RCtx): Unit = {
    sink.close()
    TaskStats.write(context, jobName, params.runId, taskMaxima, taskHistograms)
  }
}

/** The result of one finished job. `counters` holds the Hadoop counters of group `scholarchain`
  * and, under their plain names, the job maxima that the driver folded from `_task-stats/`
  * (`taskStatsTasks` rows). The maxima are not counters: their number never depends on the number
  * of tasks.
  */
final case class JobResult(
    job: String,
    success: Boolean,
    outputPath: String,
    counters: Map[String, Long],
    diagnostics: String = "",
    taskMaxima: Map[String, Long] = Map.empty,
    taskStatsTasks: Int = 0,
    histograms: Map[String, Map[String, Long]] = Map.empty
) {
  def counter(name: String): Long = counters.getOrElse(name, 0L)
}

object Jobs {

  /** Common job configuration (H6): gzip JSON-lines output, DefaultCodec map-output compression
    * (pure Java, no native library), an explicit partitioner, and a lazy default output so empty
    * part files are not created. Does not set mapper, reducer, input or output path.
    */
  def newJob(conf: Configuration, name: String, params: JobParams): Job = {
    val problems = params.problems
    if (problems.nonEmpty)
      throw new IllegalArgumentException("invalid job parameters: " + problems.mkString("; "))
    val c = new Configuration(conf)
    params.writeTo(c)
    c.setBoolean("mapreduce.map.output.compress", true)
    c.setClass(
      "mapreduce.map.output.compress.codec",
      classOf[DefaultCodec],
      classOf[org.apache.hadoop.io.compress.CompressionCodec]
    )
    val job = Job.getInstance(c, name + " " + params.runId)
    job.setMapOutputKeyClass(classOf[Text])
    job.setMapOutputValueClass(classOf[Text])
    job.setOutputKeyClass(classOf[Text])
    job.setOutputValueClass(classOf[Text])
    job.setPartitionerClass(classOf[NaturalKeyPartitioner])
    job.setNumReduceTasks(params.numReducers)
    LazyOutputFormat.setOutputFormatClass(job, classOf[TextOutputFormat[Text, Text]])
    MultipleOutputs.addNamedOutput(
      job,
      JsonSink.NamedOutput,
      classOf[TextOutputFormat[NullWritable, Text]],
      classOf[NullWritable],
      classOf[Text]
    )
    FileOutputFormat.setCompressOutput(job, true)
    FileOutputFormat.setOutputCompressorClass(job, classOf[GzipCodec])
    job
  }

  def setOutput(job: Job, params: JobParams, jobName: String): String = {
    val out = params.outputPath(jobName)
    FileOutputFormat.setOutputPath(job, new Path(out))
    out
  }

  /** Runs the job, collects the counters of the `scholarchain` group, then reads the per-task
    * statistics (`_task-stats/`, see [[TaskStats]]) and adds the job maximums. A summary of the
    * maximums and every counter is written next to the rows.
    */
  def run(job: Job, jobName: String, outputPath: String): JobResult = {
    // rows of an earlier run of this output are never folded into this run's maxima (P4-26 8a)
    // Only when the output path is free: Hadoop's output check refuses an existing output, and the
    // refused rerun must not delete the statistics and job summary of the completed run (P4-32).
    val outPath = new Path(outputPath)
    if (!outPath.getFileSystem(job.getConfiguration).exists(outPath))
      TaskStats.clear(job.getConfiguration, outPath)
    val ok = job.waitForCompletion(true)
    val counters = scala.collection.mutable.TreeMap.empty[String, Long]
    val it = job.getCounters.getGroup(C.Group).iterator()
    while (it.hasNext) {
      val c = it.next()
      counters(c.getName) = c.getValue
    }
    val diagnostics = if (ok) "" else String.valueOf(job.getStatus.getFailureInfo)
    val conf = job.getConfiguration
    val runId = conf.get(JobParams.KRunId)
    val out = new Path(outputPath)
    val stats = TaskStats.read(conf, out, jobName, runId)
    val all = counters.toMap ++ stats.maxima
    TaskStats.writeSummary(conf, out, jobName, runId, ok, stats, all)
    JobResult(
      jobName,
      ok,
      outputPath,
      all,
      diagnostics,
      stats.maxima,
      stats.tasks,
      stats.histograms
    )
  }

  def provenance(
      source: SourceType,
      snapshot: String,
      recordId: String,
      runId: String,
      policy: String
  ): Provenance =
    Provenance(source, snapshot, recordId, runId, policy, SchemaVersions.Records)

  def utf8(s: String): Array[Byte] = s.getBytes(StandardCharsets.UTF_8)
}
