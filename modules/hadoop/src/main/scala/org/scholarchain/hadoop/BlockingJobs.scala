package org.scholarchain.hadoop

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.Path
import org.apache.hadoop.io.{LongWritable, Text}
import org.apache.hadoop.mapreduce.Job
import org.apache.hadoop.mapreduce.lib.input.{FileInputFormat, MultipleInputs, TextInputFormat}
import org.apache.hadoop.mapreduce.lib.output.FileOutputFormat
import org.scholarchain.core.{
  ByteOrder,
  EntityKind,
  ExactIdentifierGroup,
  OversizeGroupMember,
  Provenance,
  SchemaVersions,
  SourceType,
  Venue
}
import org.scholarchain.entityresolution.keys.{
  BlockingKeys,
  BlockingScheme,
  KeyResult,
  ResearcherKeyInput,
  WorkKeyInput
}
import scala.collection.mutable

/** Configuration keys of J05. Paths are comma-separated; none is a literal bucket. */
object BlockingKeysConf {

  /** J01 and J02 `venues/` directories: venue ID to venue name. */
  val Venues: String = "scholarchain.j05.venues"

  /** J04 output roots (P4-2). A block reducer reads `exact-matches/`, `exact-conflicts/`,
    * `exact-truncated/` and `oversize-groups/` below each root, and blocks only the first member of
    * each complete group that it sees in a block.
    */
  val ExactRoots: String = "scholarchain.j05.exactRoots"

  /** Largest number of entries of a side table; a bigger table fails the task. The value comes from
    * core's configuration (`hadoop.maxSideTableEntries`, P4-10); this default is only the fallback
    * of a component that is run with no parameters.
    */
  val MaxSideTableEntries: String = "scholarchain.j05.maxSideTableEntries"
  val DefaultMaxSideTableEntries: Int = 5000000
}

/** The two kinds of blocked records and their key schemes (entityResolutionKeys, `k1`). */
object BlockKinds {
  val Researcher: String = "researcher"
  val Work: String = "work"

  val ResearcherScheme: BlockingScheme[ResearcherKeyInput] = BlockingKeys.ResearcherV1
  val WorkScheme: BlockingScheme[WorkKeyInput] = BlockingKeys.WorkV1

  def researcherInput(m: BlockMember): ResearcherKeyInput =
    ResearcherKeyInput(m.name, m.year, m.venue, m.people, m.affiliation)

  def workInput(m: BlockMember): WorkKeyInput =
    WorkKeyInput(m.name, m.year, m.venue, m.people.headOption)

  def keysAt(kind: String, level: Int, m: BlockMember): KeyResult =
    if (kind == Researcher) ResearcherScheme.keysAt(level, researcherInput(m))
    else WorkScheme.keysAt(level, workInput(m))

  def hasNextLevel(kind: String, level: Int): Boolean =
    if (kind == Researcher) ResearcherScheme.hasNextLevel(level)
    else WorkScheme.hasNextLevel(level)

  /** The first finer level than `level` at which the member has keys. */
  def refine(kind: String, level: Int, m: BlockMember): Option[Int] =
    (if (kind == Researcher) ResearcherScheme.refine(researcherInput(m), level)
     else WorkScheme.refine(workInput(m), level)).map(_._1)

  def levelCount(kind: String): Int =
    if (kind == Researcher) ResearcherScheme.levelCount else WorkScheme.levelCount
}

/** The table a J05 mapper joins with: venue names. Read once in `setup`, never changed afterwards.
  * No entity is excluded from blocking any more (P4-2): every mention and work emits its keys.
  */
final class BlockSideTables(val venueNames: Map[String, String])

object BlockSideTables {

  /** The entry limit of a side table: the job's `maxSideTableEntries`, a bigger table fails. */
  def limit(conf: Configuration): Int =
    conf.getInt(BlockingKeysConf.MaxSideTableEntries, BlockingKeysConf.DefaultMaxSideTableEntries)

  def guard(conf: Configuration, n: Int, what: String): Unit =
    if (n > limit(conf))
      throw new IllegalStateException(
        what + " has more than " + limit(conf) + " entries (" +
          BlockingKeysConf.MaxSideTableEntries + ")"
      )

  def load(conf: Configuration): BlockSideTables = {
    val venues = mutable.HashMap.empty[String, String]
    SideInputs.foreachLine(conf, SideInputs.paths(conf, BlockingKeysConf.Venues)) { line =>
      val v = upickle.default.read[Venue](line)
      // the same venue ID from two sources: the byte-order smallest name, so the choice is stable
      venues.get(v.venueId) match {
        case Some(old) if ByteOrder.compare(old, v.name) <= 0 => ()
        case _                                                => venues(v.venueId) = v.name
      }
      guard(conf, venues.size, "the venue table")
    }
    new BlockSideTables(venues.toMap)
  }
}

/** What a J05 reducer knows about J04's groups (P4-2, P4-22), read from `exact-matches/`,
  * `exact-conflicts/`, `exact-truncated/` and `oversize-groups/` below each J04 output root. Only
  * mentions and works are kept, because only they are blocked.
  *
  *   - `groupsOf`: for a member of a complete group (a group in `exact-matches/`), the IDs of the
  *     complete groups that hold it. A group ID has no meaning outside this table.
  *   - `neverDropped`: every member of a conflict group or of a truncated group, the members that
  *     the group record lists and the members that J04 evicted to `oversize-groups/`. Such a member
  *     is never collapsed, even when it is also in a complete group: its other group is evidence of
  *     a clash or is incomplete.
  *
  * The tables are read-only after `setup`. A table above `maxSideTableEntries` fails the task.
  */
final class ExactGroupTable(
    val groupsOf: Map[String, List[Int]],
    val neverDropped: Set[String]
) {
  def groups(entityId: String): List[Int] = groupsOf.getOrElse(entityId, Nil)
}

object ExactGroupTable {

  val Empty: ExactGroupTable = new ExactGroupTable(Map.empty, Set.empty)

  def load(conf: Configuration): ExactGroupTable = {
    val roots = SideInputs.paths(conf, BlockingKeysConf.ExactRoots)
    if (roots.isEmpty) Empty
    else {
      val ids = mutable.HashMap.empty[String, Int]
      val groupsOf = mutable.HashMap.empty[String, List[Int]]
      val never = mutable.HashSet.empty[String]
      def blocked(m: org.scholarchain.core.GroupMember): Boolean =
        m.entityKind == EntityKind.MentionEntity || m.entityKind == EntityKind.WorkEntity
      roots.zipWithIndex.foreach { case (root, rootIndex) =>
        val base = root.stripSuffix("/")
        SideInputs.foreachLine(conf, List(base + "/exact-matches")) { line =>
          val g = upickle.default.read[ExactIdentifierGroup](line)
          val gid = ids.getOrElseUpdate(s"$rootIndex|${g.identifierKey}", ids.size)
          g.members.filter(blocked).foreach { m =>
            groupsOf(m.entityId) = gid :: groupsOf.getOrElse(m.entityId, Nil)
          }
          BlockSideTables.guard(conf, groupsOf.size, "the exact-group table")
        }
        List("exact-conflicts", "exact-truncated").foreach { dir =>
          SideInputs.foreachLine(conf, List(base + "/" + dir)) { line =>
            val g = upickle.default.read[ExactIdentifierGroup](line)
            g.members.filter(blocked).foreach(m => never += m.entityId)
            BlockSideTables.guard(conf, never.size, "the conflict and truncated member table")
          }
        }
        // P4-22: the members that a truncated or conflict group does not list (they were evicted
        // at J04's cap) are members of that group too, and are never dropped either
        SideInputs.foreachLine(conf, List(base + "/oversize-groups")) { line =>
          val m = upickle.default.read[OversizeGroupMember](line)
          if (m.entityKind == EntityKind.MentionEntity || m.entityKind == EntityKind.WorkEntity)
            never += m.entityId
          BlockSideTables.guard(conf, never.size, "the conflict and truncated member table")
        }
      }
      new ExactGroupTable(groupsOf.toMap, never.toSet)
    }
  }
}

/** Base of the J05 mappers: reads the venue table and emits a member under its keys. */
abstract class BlockMapperBase extends BaseMapper {
  override protected def jobName: String = JobNames.J05
  override protected def policyVersion: String = PolicyVersions.J05

  protected var tables: BlockSideTables = null

  override def setup(context: Ctx): Unit = {
    super.setup(context)
    tables = BlockSideTables.load(context.getConfiguration)
  }

  protected def entry(
      kind: String,
      level: Int,
      member: BlockMember,
      source: Provenance
  ): BlockEntry =
    BlockEntry(
      SchemaVersions.Records,
      kind,
      level,
      member,
      source.copy(runId = params.runId, policyVersion = policyVersion)
    )

  /** Emits `entry` under every key of its level. A member with no key at that level is rejected as
    * `missing_blocking_key` and counted as MISSING_KEY.
    */
  protected def emit(entry: BlockEntry, context: Ctx): Unit =
    BlockKinds.keysAt(entry.kind, entry.level, entry.member) match {
      case KeyResult.Keys(keys) =>
        // composite key `<blocking key>\u0000<entity ID>`: the partitioner and the grouping
        // comparator use the blocking key, the sort orders the members of a group by ID
        val value = new Text(Json.write(entry))
        keys.foreach { k =>
          context.write(new Text(k + "\u0000" + entry.member.entityId), value)
          count(context, C.BlockKeysEmitted)
        }
      case KeyResult.Missing(reason) =>
        count(context, C.MissingKey)
        rejector.reject(
          "missing_blocking_key",
          SourceType.ScholarChain,
          Some(entry.member.entityId),
          "no " + entry.kind + " blocking key at level " + entry.level + ": " + reason,
          Json.write(entry.member)
        )
    }

  protected def venueName(venueId: Option[String], context: Ctx): Option[String] =
    venueId.flatMap { id =>
      val n = tables.venueNames.get(id)
      if (n.isEmpty) count(context, C.MissingVenueName)
      n
    }

  protected def schemaFailure(err: Exception, line: String, context: Ctx): Unit = {
    count(context, C.SchemaFailures)
    rejector.reject(
      "schema_failure",
      SourceType.ScholarChain,
      None,
      String.valueOf(err.getMessage).take(300),
      line
    )
  }
}

/** J05 map, round 0: a mention to its level-0 researcher keys. Every mention emits its keys; the
  * members of a complete exact group are collapsed later, inside each block ([[BlockReducer]]).
  *
  * Input: key = byte offset, value = MentionBlockingInput JSON (J07). Output: key = blocking key,
  * value = BlockEntry JSON.
  */
class MentionBlockMapper extends BlockMapperBase {
  override def map(key: LongWritable, value: Text, context: Ctx): Unit = {
    val line = value.toString
    if (line.trim.nonEmpty) {
      count(context, C.InputRecords)
      val parsed =
        try Right(upickle.default.read[MentionBlockingInput](line))
        catch { case e: Exception => Left(e) }
      parsed match {
        case Left(e)   => schemaFailure(e, line, context)
        case Right(in) =>
          count(context, C.AcceptedRecords)
          emit(
            entry(
              BlockKinds.Researcher,
              0,
              BlockMember(
                in.mentionId,
                in.workId,
                in.name,
                in.year,
                venueName(in.venueId, context),
                in.coauthors,
                in.affiliation,
                in.externalIds,
                in.provenance.sourceDataset.wire
              ),
              in.provenance
            ),
            context
          )
      }
    }
  }
}

/** J05 map, round 0: a work to its level-0 work keys. Every work emits its keys.
  *
  * Input: key = byte offset, value = WorkBlockingInput JSON (J07). Output as
  * [[MentionBlockMapper]].
  */
class WorkBlockMapper extends BlockMapperBase {
  override def map(key: LongWritable, value: Text, context: Ctx): Unit = {
    val line = value.toString
    if (line.trim.nonEmpty) {
      count(context, C.InputRecords)
      val parsed =
        try Right(upickle.default.read[WorkBlockingInput](line))
        catch { case e: Exception => Left(e) }
      parsed match {
        case Left(e)   => schemaFailure(e, line, context)
        case Right(in) =>
          count(context, C.AcceptedRecords)
          emit(
            entry(
              BlockKinds.Work,
              0,
              BlockMember(
                in.workId,
                in.workId,
                in.title,
                in.year,
                venueName(in.venueId, context),
                in.authors,
                None,
                in.externalIds,
                in.provenance.sourceDataset.wire
              ),
              in.provenance
            ),
            context
          )
      }
    }
  }
}

/** J05 map, rounds 1 and later: a member that an earlier round re-keyed, to its keys at the finer
  * level it was given.
  *
  * Input: key = byte offset, value = BlockEntry JSON (`pending/` of the previous round).
  */
class PendingBlockMapper extends BlockMapperBase {
  override def map(key: LongWritable, value: Text, context: Ctx): Unit = {
    val line = value.toString
    if (line.trim.nonEmpty) {
      count(context, C.InputRecords)
      val parsed =
        try Right(upickle.default.read[BlockEntry](line))
        catch { case e: Exception => Left(e) }
      parsed match {
        case Left(e)   => schemaFailure(e, line, context)
        case Right(be) =>
          count(context, C.AcceptedRecords)
          emit(be, context)
      }
    }
  }
}

/** J05 reduce: all members that share one blocking key.
  *
  *   - One member: nothing to compare (SINGLETON_BLOCKS).
  *   - 2 to `maxBlockSize` members: one [[BlockRecord]] in `blocks/`.
  *   - More than `maxBlockSize` members (OVERSIZE_BLOCKS): the group is never held. The members
  *     buffered so far, and every member after them, are re-keyed with the next finer level that
  *     gives the member a key (`pending/`, REKEYED_MEMBERS) or, when the member has none or the
  *     level was the finest, written to `oversize-blocks/` (OVERSIZE_MEMBERS). A summary record per
  *     oversize group goes to `oversize-block-summaries/`.
  *
  * The reducer buffers at most `maxBlockSize` blocked members and at most `maxBlockSize` collapsed
  * ones (see the collapse paragraphs below), so a giant group cannot exhaust the heap. The members
  * of a group arrive sorted by ID (secondary sort, see [[NaturalKeyGroupingComparator]]), so copies
  * of one member are adjacent and are removed with DUPLICATE_MEMBERS, in a small group and in an
  * oversize group alike. A member that was re-keyed from several oversize groups leaves one copy in
  * each of them.
  *
  * Exact groups (P4-2, P4-21, P4-22). Members arrive in ID order, so in a block the first member of
  * a complete exact group (J04 `exact-matches/`) that the reducer sees is the smallest one. It is
  * blocked. A later member is collapsed when every complete group that holds it already has a
  * blocked member in this block; the exact match already links them. A member that is in a conflict
  * group or in a truncated group (listed, or evicted to `oversize-groups/`) is never collapsed. A
  * collapsed member is not counted toward `maxBlockSize`.
  *
  * A collapse is final only in a block that ends within the cap (P4-21). The reducer keeps the
  * collapsed members in the same buffer as the blocked ones, marked as collapsed. If the block ends
  * within the cap they are dropped and counted (EXACT_GROUP_MEMBERS_COLLAPSED counts only these
  * final drops). If the block spills, the collapse is void: every member, collapsed or not, and
  * every member after the spill, is re-keyed with the next finer level (or listed in
  * `oversize-blocks/` at the last level), and at the finer level the collapse is applied again from
  * the start, with that block's own members. The buffer holds at most `maxBlockSize` blocked
  * members and at most `maxBlockSize` collapsed ones; a collapse buffer that overflows is a spill
  * (OVERSIZE_BLOCKS). The set of groups seen in one block is bounded by `maxSideTableEntries`;
  * beyond it a group is not tracked (EXACT_COLLAPSE_UNTRACKED_GROUPS) and its later members are
  * blocked.
  *
  * The reducer records two size histograms in `_task-stats/` (P4-28, see [[SizeHistogram]]):
  * `blockSizeArrived` (distinct members that reached the key, collapsed ones included) and
  * `blockSizeBlocked` (members the block holds after the final collapse; for a spilled block, all
  * arrived members).
  */
class BlockReducer extends BaseReducer {
  override protected def jobName: String = JobNames.J05
  override protected def policyVersion: String = PolicyVersions.J05

  private var largestGroup = 0L
  private var largestBeforeRekey = 0L
  private var largestAfterRekey = 0L
  private var largestOversize = 0L

  private var exact: ExactGroupTable = ExactGroupTable.Empty
  private var trackLimit = 0

  private val arrivedHistogram = new SizeHistogram.Builder
  private val blockedHistogram = new SizeHistogram.Builder

  override def setup(context: RCtx): Unit = {
    super.setup(context)
    exact = ExactGroupTable.load(context.getConfiguration)
    trackLimit = BlockSideTables.limit(context.getConfiguration)
  }

  override protected def taskHistograms: Map[String, Map[String, Long]] = Map(
    "blockSizeArrived" -> arrivedHistogram.result,
    "blockSizeBlocked" -> blockedHistogram.result
  )

  override protected def taskMaxima: Map[String, Long] = Map(
    C.LargestBlock -> largestGroup,
    C.LargestBlockBeforeRekey -> largestBeforeRekey,
    C.LargestBlockAfterRekey -> largestAfterRekey,
    C.LargestOversizeBlock -> largestOversize
  )

  private def provenance(key: String): Provenance =
    Provenance(
      SourceType.ScholarChain,
      params.snapshot,
      key,
      params.runId,
      policyVersion,
      SchemaVersions.Records
    )

  override def reduce(key: Text, values: java.lang.Iterable[Text], context: RCtx): Unit = {
    val composite = key.toString
    val blockingKey = composite.substring(0, composite.indexOf('\u0000'))
    val cap = params.maxBlockSize
    // (entry, collapsed): the collapse is void if the block spills (P4-21)
    val buffer = mutable.ArrayBuffer.empty[(BlockEntry, Boolean)]
    var previousId: String = null
    var kind = ""
    var level = 0
    var arrived = 0L // distinct members that reached the key
    var blocked = 0L // members that are not collapsed
    var collapsed = 0L // buffered members that are collapsed
    var rekeyed = 0L
    var oversized = 0L
    var spilling = false

    def spill(e: BlockEntry): Unit = {
      val next =
        if (BlockKinds.hasNextLevel(e.kind, e.level)) BlockKinds.refine(e.kind, e.level, e.member)
        else None
      next match {
        case Some(l2) =>
          sink.writeJson(
            "pending",
            BlockEntry(
              SchemaVersions.Records,
              e.kind,
              l2,
              e.member,
              e.provenance.copy(runId = params.runId, policyVersion = policyVersion)
            )
          )
          rekeyed += 1
          count(context, C.RekeyedMembers)
        case None =>
          sink.writeJson(
            "oversize-blocks",
            OversizeBlockMember(
              SchemaVersions.Records,
              blockingKey,
              e.kind,
              e.level,
              e.member.entityId,
              if (BlockKinds.hasNextLevel(e.kind, e.level)) "no_finer_key"
              else "last_level_oversize",
              provenance(blockingKey)
            )
          )
          oversized += 1
          count(context, C.OversizeMembers)
      }
    }

    // complete exact groups that a blocked member of this block belongs to
    val seen = mutable.HashSet.empty[Int]
    var untracked = false

    val it = values.iterator()
    while (it.hasNext) {
      val e = upickle.default.read[BlockEntry](it.next().toString)
      kind = e.kind
      level = e.level
      val id = e.member.entityId
      if (id == previousId) count(context, C.DuplicateMembers)
      else {
        previousId = id
        arrived += 1
        if (spilling) spill(e) // after a spill every member is re-keyed, collapsed or not
        else {
          val groups = exact.groups(id)
          val drop =
            groups.nonEmpty && !exact.neverDropped.contains(id) && groups.forall(seen.contains)
          if (drop) collapsed += 1
          else {
            groups.foreach { g =>
              if (seen.size < trackLimit) seen += g
              else if (!untracked) {
                untracked = true
                count(context, C.ExactCollapseUntracked)
              }
            }
            blocked += 1
          }
          buffer += ((e, drop))
          if (blocked > cap || collapsed > cap) {
            spilling = true
            count(context, C.OversizeBlocks)
            buffer.foreach(x => spill(x._1)) // the collapsed members too (P4-21)
            buffer.clear()
          }
        }
      }
    }

    // the size of the block: all arrived members if it spilled, else the members left after the
    // final collapse
    val total = if (spilling) arrived else blocked
    arrivedHistogram.add(arrived)
    blockedHistogram.add(total)
    if (total > largestGroup) largestGroup = total
    if (level == 0 && total > largestBeforeRekey) largestBeforeRekey = total
    if (!spilling && collapsed > 0) count(context, C.ExactGroupMembersCollapsed, collapsed)
    if (spilling) {
      if (rekeyed > 0) count(context, C.RekeyedBlocks)
      if (oversized > 0) {
        count(context, C.OversizeFinalBlocks)
        if (total > largestOversize) largestOversize = total
      }
      sink.writeJson(
        "oversize-block-summaries",
        OversizeBlockSummary(
          SchemaVersions.Records,
          blockingKey,
          kind,
          level,
          total,
          rekeyed,
          oversized,
          provenance(blockingKey)
        )
      )
    } else if (total == 1) count(context, C.SingletonBlocks)
    else if (total >= 2) {
      val members =
        buffer.toList.filterNot(_._2).map(_._1.member).sortBy(_.entityId)(ByteOrder.ordering)
      sink.writeJson(
        "blocks",
        BlockRecord(
          SchemaVersions.Records,
          blockingKey,
          kind,
          level,
          members.size,
          members,
          provenance(blockingKey)
        )
      )
      count(context, C.BlocksEmitted)
      count(context, C.BlockMembersEmitted, members.size.toLong)
      if (members.size > largestAfterRekey) largestAfterRekey = members.size.toLong
    }
  }
}

/** All rounds of J05 together. */
final case class BlockingResult(rounds: List[JobResult], outputPath: String) {
  def success: Boolean = rounds.nonEmpty && rounds.forall(_.success)

  private val maxNames = Set(
    C.LargestBlock,
    C.LargestBlockBeforeRekey,
    C.LargestBlockAfterRekey,
    C.LargestOversizeBlock
  )

  /** Counters of the whole run: sums over the rounds, and maxima for the largest-group values. */
  def counters: Map[String, Long] =
    rounds
      .flatMap(_.counters.toList)
      .groupBy(_._1)
      .map { case (name, xs) =>
        name -> (if (maxNames.contains(name)) xs.map(_._2).max else xs.map(_._2).sum)
      }

  /** The job maxima of all rounds (from `_task-stats/`), the largest value of each name. */
  def taskMaxima: Map[String, Long] = counters.filter(c => maxNames.contains(c._1))

  def counter(name: String): Long = counters.getOrElse(name, 0L)

  /** The size histograms of all rounds, summed bucket by bucket (P4-28). */
  def histograms: Map[String, Map[String, Long]] =
    rounds
      .flatMap(_.histograms.toList)
      .groupBy(_._1)
      .map { case (name, hs) =>
        name -> hs.flatMap(_._2.toList).groupBy(_._1).map { case (b, xs) => b -> xs.map(_._2).sum }
      }

  def asJobResult: JobResult =
    JobResult(
      JobNames.J05,
      success,
      outputPath,
      counters,
      rounds.map(_.diagnostics).filter(_.nonEmpty).mkString("; "),
      taskMaxima,
      rounds.map(_.taskStatsTasks).sum,
      histograms
    )

  /** The `blocks/` directories of every round. */
  def blockDirs: List[String] = rounds.map(r => r.outputPath + "/blocks")
}

/** J05 BlockingKeyJob: records that J04 did not match exactly to bounded candidate blocks.
  *
  * It runs in rounds, each a MapReduce job. Round 0 keys every mention and work at level 0. A group
  * above `maxBlockSize` is re-keyed in the next round at a finer level (a re-key needs a new
  * shuffle), until every group is bounded or a member has no finer key. At most one round per key
  * level runs. Output of round `N` is `<base>/j05-blocking-key/snapshot=<s>/run=<r>/round=NN/` with
  * `blocks/`, `pending/` (input of round N+1), `oversize-blocks/`, `oversize-block-summaries/` and
  * `rejects/<reason>/`.
  */
object BlockingKeyJob {

  def roundPath(params: JobParams, round: Int): String =
    params.outputPath(JobNames.J05) + "round=" + "%02d".format(round)

  /** Round 0 reads the J07 blocking inputs; later rounds read the previous round's `pending/`. */
  def configureRound(
      base: Configuration,
      params: JobParams,
      round: Int,
      mentionInputs: Seq[String],
      workInputs: Seq[String],
      pending: Option[String],
      venues: Seq[String],
      exactRoots: Seq[String]
  ): (Job, String) = {
    val job = Jobs.newJob(base, JobNames.J05 + " round " + round, params)
    job.getConfiguration.set(BlockingKeysConf.Venues, venues.mkString(","))
    job.getConfiguration.set(BlockingKeysConf.ExactRoots, exactRoots.mkString(","))
    job.setJarByClass(classOf[BlockReducer])
    job.setReducerClass(classOf[BlockReducer])
    job.setGroupingComparatorClass(classOf[NaturalKeyGroupingComparator])
    pending match {
      case None =>
        mentionInputs.foreach(p =>
          MultipleInputs
            .addInputPath(job, new Path(p), classOf[TextInputFormat], classOf[MentionBlockMapper])
        )
        workInputs.foreach(p =>
          MultipleInputs
            .addInputPath(job, new Path(p), classOf[TextInputFormat], classOf[WorkBlockMapper])
        )
      case Some(p) =>
        job.setInputFormatClass(classOf[TextInputFormat])
        job.setMapperClass(classOf[PendingBlockMapper])
        FileInputFormat.addInputPath(job, new Path(p))
    }
    val out = roundPath(params, round)
    FileOutputFormat.setOutputPath(job, new Path(out))
    (job, out)
  }

  def run(
      base: Configuration,
      params: JobParams,
      mentionInputs: Seq[String],
      workInputs: Seq[String],
      venues: Seq[String],
      exactRoots: Seq[String]
  ): BlockingResult = {
    val maxRounds =
      math.max(BlockKinds.levelCount(BlockKinds.Researcher), BlockKinds.levelCount(BlockKinds.Work))
    val rounds = scala.collection.mutable.ListBuffer.empty[JobResult]
    var pending: Option[String] = None
    var round = 0
    var go = true
    while (go) {
      val (job, out) =
        configureRound(
          base,
          params,
          round,
          mentionInputs,
          workInputs,
          pending,
          venues,
          exactRoots
        )
      val result = Jobs.run(job, JobNames.J05, out)
      rounds += result
      round += 1
      pending =
        if (result.success && result.counter(C.RekeyedMembers) > 0) Some(out + "/pending") else None
      go = pending.isDefined && round < maxRounds
    }
    if (pending.isDefined) // cannot happen: each round moves a member to a strictly finer level
      rounds += JobResult(
        JobNames.J05,
        success = false,
        roundPath(params, round),
        Map.empty,
        "members still re-keyed after " + maxRounds + " rounds"
      )
    BlockingResult(rounds.toList, params.outputPath(JobNames.J05))
  }

  /** `--j04-output` is J04's output root: J05 reads its `exact-matches/`, `exact-conflicts/`,
    * `exact-truncated/` and `oversize-groups/` itself (P4-2).
    */
  def drive(conf: Configuration, cli: Cli): Either[String, JobResult] =
    cli.jobParams(sys.env).flatMap { params =>
      val (mentions, works) = (cli.list("mention-inputs"), cli.list("work-inputs"))
      if (mentions.isEmpty && works.isEmpty)
        Left("give at least one of --mention-inputs, --work-inputs (J07 output directories)")
      else
        Right(
          run(
            conf,
            params,
            mentions,
            works,
            cli.list("venues"),
            cli.list("j04-output")
          ).asJobResult
        )
    }

  def main(args: Array[String]): Unit = Cli.exit(Cli.runTool(args)(drive))
}
