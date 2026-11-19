package org.scholarchain.hadoop

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.Path
import org.apache.hadoop.io.{LongWritable, Text}
import org.apache.hadoop.mapreduce.Job
import org.apache.hadoop.mapreduce.lib.input.{FileInputFormat, TextInputFormat}
import org.scholarchain.core.{
  ByteOrder,
  MatchCandidate,
  Provenance,
  SchemaVersions,
  SourceType,
  StableIds,
  UndirectedPair
}
import org.scholarchain.entityresolution.keys.{
  MatchFeatures,
  PreparedResearcher,
  PreparedWork,
  ResearcherProfile,
  WorkProfile
}
import scala.collection.mutable.ArrayBuffer

/** Configuration keys of J06. */
object CandidateJoinConf {

  /** When true (the default), two mentions of one work are not paired: the authors of one work are
    * distinct people, so such a pair cannot be a match. The skipped pairs are counted
    * (SAME_WORK_PAIRS_SKIPPED).
    */
  val SkipSameWorkPairs: String = "scholarchain.j06.skipSameWorkPairs"

  /** When true (the default, `hadoop.skipSameSourcePairs`, E2), two members of one source dataset
    * are not paired, before any feature is computed: within a source its own identifiers (dblp
    * names, OpenAlex author IDs, DOIs) are authoritative, and Phase 5 matches across sources only.
    * A member with no recorded source is never skipped. The skipped pairs are counted
    * (SAME_SOURCE_PAIRS_SKIPPED).
    */
  val SkipSameSourcePairs: String = "scholarchain.j06.skipSameSourcePairs"
}

/** J06 map: all pairs inside one bounded block, with their features.
  *
  * Input: key = byte offset, value = BlockRecord JSON (J05 `blocks/`). The members of a block share
  * a blocking key, so the pairs are the candidates of that key. Each member is prepared once
  * (`MatchFeatures.prepare`), then the features of the pair come from
  * `MatchFeatures.researcherFeatures` or `workFeatures` (entityResolutionKeys, feature version
  * `f1`): nothing is computed here. Output: key = `<left>\u0000<right>` (canonical byte order),
  * value = MatchCandidate JSON.
  *
  * A block has at most `maxBlockSize` members (J05), so it gives at most `maxBlockSize` *
  * (`maxBlockSize` - 1) / 2 pairs.
  */
class CandidateJoinMapper extends BaseMapper {
  override protected def jobName: String = JobNames.J06
  override protected def policyVersion: String = PolicyVersions.J06

  private var skipSameWork = true
  private var skipSameSource = true

  override def setup(context: Ctx): Unit = {
    super.setup(context)
    skipSameWork = context.getConfiguration.getBoolean(CandidateJoinConf.SkipSameWorkPairs, true)
    skipSameSource =
      context.getConfiguration.getBoolean(CandidateJoinConf.SkipSameSourcePairs, true)
  }

  override def map(key: LongWritable, value: Text, context: Ctx): Unit = {
    val line = value.toString
    if (line.trim.nonEmpty) {
      count(context, C.InputRecords)
      val parsed =
        try Right(upickle.default.read[BlockRecord](line))
        catch { case e: Exception => Left(String.valueOf(e.getMessage).take(300)) }
      parsed match {
        case Left(err) =>
          count(context, C.SchemaFailures)
          rejector.reject("schema_failure", SourceType.ScholarChain, None, err, line)
        case Right(b) if b.memberCount != b.members.size || b.members.size < 2 =>
          count(context, C.SchemaFailures)
          rejector.reject(
            "schema_failure",
            SourceType.ScholarChain,
            Some(b.blockingKey),
            "block has " + b.members.size + " members, memberCount " + b.memberCount,
            line
          )
        case Right(b) if b.kind != BlockKinds.Researcher && b.kind != BlockKinds.Work =>
          count(context, C.SchemaFailures)
          rejector.reject(
            "schema_failure",
            SourceType.ScholarChain,
            Some(b.blockingKey),
            "unknown block kind " + b.kind,
            line
          )
        case Right(b) if b.members.size > params.maxBlockSize =>
          // J05 never writes such a block; refusing it keeps the pair expansion bounded
          count(context, C.OversizeBlocks)
          rejector.reject(
            "oversize_block",
            SourceType.ScholarChain,
            Some(b.blockingKey),
            "block of " + b.members.size + " members is above maxBlockSize " + params.maxBlockSize,
            line.take(Rejector.ExcerptChars)
          )
        case Right(b) =>
          count(context, C.AcceptedRecords)
          join(b, context)
      }
    }
  }

  private def prov(blockingKey: String): Provenance =
    Provenance(
      SourceType.ScholarChain,
      params.snapshot,
      blockingKey,
      params.runId,
      policyVersion,
      SchemaVersions.Records
    )

  private def join(b: BlockRecord, context: Ctx): Unit = {
    val p = prov(b.blockingKey)
    val researcher = b.kind == BlockKinds.Researcher
    val members = b.members.toVector
    val preparedR: Vector[PreparedResearcher] =
      if (researcher)
        members.map(m =>
          MatchFeatures.prepare(
            ResearcherProfile(m.name, m.year, m.venue, m.people, m.affiliation, m.externalIds)
          )
        )
      else Vector.empty
    val preparedW: Vector[PreparedWork] =
      if (!researcher)
        members.map(m =>
          MatchFeatures.prepare(WorkProfile(m.name, m.year, m.venue, m.people, m.externalIds))
        )
      else Vector.empty
    var i = 0
    while (i < members.size) {
      var j = i + 1
      while (j < members.size) {
        val a = members(i)
        val c = members(j)
        if (skipSameWork && researcher && a.workId == c.workId)
          count(context, C.SameWorkPairsSkipped)
        else if (skipSameSource && a.source.nonEmpty && a.source == c.source)
          count(context, C.SameSourcePairsSkipped)
        else
          UndirectedPair.canonicalOrDrop(a.entityId, c.entityId) match {
            case None                => count(context, C.SelfPairsDropped)
            case Some((left, right)) =>
              val features =
                if (researcher) MatchFeatures.researcherFeatures(preparedR(i), preparedR(j))
                else MatchFeatures.workFeatures(preparedW(i), preparedW(j))
              val candidate = MatchCandidate(
                SchemaVersions.Records,
                StableIds.matchCandidateId(left, right, b.blockingKey),
                left,
                right,
                b.blockingKey,
                features,
                p
              )
              count(context, C.PairsExpanded)
              Checked.validate(candidate) match {
                case Left(errors) =>
                  count(context, C.SchemaFailures)
                  rejector.reject(
                    "schema_failure",
                    SourceType.ScholarChain,
                    Some(b.blockingKey),
                    errors.mkString("; ").take(400),
                    Json.write(candidate)
                  )
                case Right(ok) =>
                  context.write(new Text(left + "\u0000" + right), new Text(Json.write(ok)))
              }
          }
        j += 1
      }
      i += 1
    }
  }
}

/** J06 reduce: all candidates of one pair, one for each blocking key that put the two together. The
  * candidate with the byte-order smallest blocking key is written to `candidates/`; every other
  * copy is counted (DUPLICATE_CANDIDATES) and written to `rejects/duplicate_candidate/`, so nothing
  * is dropped silently. The kept candidate does not depend on the order of the copies.
  */
class CandidateJoinReducer extends BaseReducer {
  override protected def jobName: String = JobNames.J06
  override protected def policyVersion: String = PolicyVersions.J06

  override def reduce(key: Text, values: java.lang.Iterable[Text], context: RCtx): Unit = {
    val all = ArrayBuffer.empty[(String, MatchCandidate)]
    val it = values.iterator()
    while (it.hasNext) {
      val json = it.next().toString
      val c = upickle.default.read[MatchCandidate](json)
      all += ((json, c))
    }
    val ordered = all.toList.sortBy { case (json, c) => (c.blockingKey, json) }(
      Ordering.Tuple2(ByteOrder.ordering, ByteOrder.ordering)
    )
    val (keptJson, kept) = ordered.head
    sink.writeLine("candidates", keptJson)
    count(context, C.CandidatesEmitted)
    ordered.tail.foreach { case (json, c) =>
      count(context, C.DuplicateCandidates)
      rejector.reject(
        "duplicate_candidate",
        SourceType.ScholarChain,
        Some(kept.candidateId),
        "the pair is also under blocking key " + c.blockingKey + "; kept " + kept.blockingKey,
        json
      )
    }
  }
}

/** J06 CandidateJoinJob: bounded blocks to MatchCandidate records.
  *
  * Output `<base>/j06-candidate-join/snapshot=<s>/run=<r>/`: `candidates/` and `rejects/<reason>/`.
  * The input is the `blocks/` directories of every J05 round ([[blockDirs]]).
  */
object CandidateJoinJob {

  /** The `round=NN/blocks` directories below a J05 output path that exist. */
  def blockDirs(conf: Configuration, j05Output: String): List[String] = {
    val root = new Path(j05Output)
    val fs = root.getFileSystem(conf)
    Option(fs.globStatus(new Path(root, "round=*/blocks")))
      .map(_.toList.filter(_.isDirectory).map(_.getPath.toString).sorted)
      .getOrElse(Nil)
  }

  /** `skipSameWorkPairs` overrides the configured value (`hadoop.skipSameWorkPairs`, in `params`)
    * for this run; None keeps it.
    */
  def configure(
      base: Configuration,
      params: JobParams,
      blocks: Seq[String],
      skipSameWorkPairs: Option[Boolean] = None,
      skipSameSourcePairs: Option[Boolean] = None
  ): (Job, String) = {
    val job = Jobs.newJob(base, JobNames.J06, params)
    skipSameWorkPairs.foreach(b =>
      job.getConfiguration.setBoolean(CandidateJoinConf.SkipSameWorkPairs, b)
    )
    skipSameSourcePairs.foreach(b =>
      job.getConfiguration.setBoolean(CandidateJoinConf.SkipSameSourcePairs, b)
    )
    job.setJarByClass(classOf[CandidateJoinReducer])
    job.setInputFormatClass(classOf[TextInputFormat])
    job.setMapperClass(classOf[CandidateJoinMapper])
    job.setReducerClass(classOf[CandidateJoinReducer])
    blocks.foreach(p => FileInputFormat.addInputPath(job, new Path(p)))
    (job, Jobs.setOutput(job, params, JobNames.J06))
  }

  def run(
      base: Configuration,
      params: JobParams,
      blocks: Seq[String],
      skipSameWorkPairs: Option[Boolean] = None,
      skipSameSourcePairs: Option[Boolean] = None
  ): JobResult = {
    val (job, out) = configure(base, params, blocks, skipSameWorkPairs, skipSameSourcePairs)
    Jobs.run(job, JobNames.J06, out)
  }

  def drive(conf: Configuration, cli: Cli): Either[String, JobResult] =
    for {
      params <- cli.jobParams(sys.env)
      j05 <- cli.required("j05-output")
      blocks = blockDirs(conf, j05)
      _ <- Either.cond(blocks.nonEmpty, (), "no round=*/blocks directory below " + j05)
      skip <- booleanOption(cli, "skip-same-work-pairs")
      skipSource <- booleanOption(cli, "skip-same-source-pairs")
    } yield run(conf, params, blocks, skip, skipSource)

  private def booleanOption(cli: Cli, name: String): Either[String, Option[Boolean]] =
    cli.optional(name) match {
      case None    => Right(None)
      case Some(v) =>
        v.toBooleanOption.map(b => Some(b)).toRight("--" + name + " must be true or false")
    }

  def main(args: Array[String]): Unit = Cli.exit(Cli.runTool(args)(drive))
}
