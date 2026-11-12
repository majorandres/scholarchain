package org.scholarchain.hadoop

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.Path
import org.apache.hadoop.io.{LongWritable, Text}
import org.apache.hadoop.mapreduce.Job
import org.apache.hadoop.mapreduce.lib.input.{FileInputFormat, MultipleInputs, TextInputFormat}
import org.apache.hadoop.mapreduce.lib.input.FileSplit
import org.scholarchain.core.{
  AuthorMention,
  AuthorPaperRecord,
  ByteOrder,
  CoauthorPairCandidate,
  MentionTeam,
  Provenance,
  SchemaVersions,
  SourceType,
  TeamMember,
  UndirectedPair,
  Wire,
  WorkRecord
}
import scala.collection.mutable.ArrayBuffer

/** J07 map: a work or an author mention to (work ID, tagged record).
  *
  * Input: key = byte offset, value = one JSON record (WorkRecord or AuthorMention) of J01 or J02.
  * Output: key = work ID, value = `W` or `M` followed by the JSON.
  */
class WorkTeamMapper extends BaseMapper {
  override protected def jobName: String = JobNames.J07
  override protected def policyVersion: String = PolicyVersions.J07

  override def map(key: LongWritable, value: Text, context: Ctx): Unit = {
    val line = value.toString
    if (line.trim.nonEmpty) {
      count(context, C.InputRecords)
      Wire.read[WorkRecord](line) match {
        case Left(errors) =>
          count(context, C.SchemaFailures)
          rejector.reject(
            "schema_failure",
            SourceType.ScholarChain,
            None,
            errors.mkString("; "),
            line
          )
        case Right(w) => context.write(new Text(w.workId), new Text("W" + line))
      }
    }
  }
}

class MentionTeamMapper extends BaseMapper {
  override protected def jobName: String = JobNames.J07
  override protected def policyVersion: String = PolicyVersions.J07

  override def map(key: LongWritable, value: Text, context: Ctx): Unit = {
    val line = value.toString
    if (line.trim.nonEmpty) {
      count(context, C.InputRecords)
      Wire.read[AuthorMention](line) match {
        case Left(errors) =>
          count(context, C.SchemaFailures)
          rejector.reject(
            "schema_failure",
            SourceType.ScholarChain,
            None,
            errors.mkString("; "),
            line
          )
        case Right(m) => context.write(new Text(m.workId), new Text("M" + line))
      }
    }
  }
}

/** J07 reduce: all records of one work.
  *
  * Writes one MentionTeam for every retained work (also a work with no author), and one
  * AuthorPaperRecord per author mention. A team larger than maxTeamSize is still written, flagged
  * `oversize` (OVERSIZE_AUTHOR_TEAMS). An author mention without a work is rejected as
  * `orphan_mention`. Copies of the same work or mention are duplicates; different versions of the
  * same work are conflicts; the version with the larger JSON text is kept.
  */
class TeamReducer extends BaseReducer {
  override protected def jobName: String = JobNames.J07
  override protected def policyVersion: String = PolicyVersions.J07

  private var largestTeam = 0L

  override protected def taskMaxima: Map[String, Long] = Map(C.LargestTeam -> largestTeam)

  override def reduce(key: Text, values: java.lang.Iterable[Text], context: RCtx): Unit = {
    val works = ArrayBuffer.empty[String]
    val mentions = ArrayBuffer.empty[String]
    val it = values.iterator()
    while (it.hasNext) {
      val v = it.next().toString
      if (v.startsWith("W")) works += v.substring(1) else mentions += v.substring(1)
    }
    val workId = key.toString
    val distinctWorks = works.distinct.sorted
    if (distinctWorks.isEmpty) {
      mentions.foreach { m =>
        rejector.reject(
          "orphan_mention",
          SourceType.ScholarChain,
          Some(workId),
          "author mention of a work that is not in the input",
          m
        )
      }
    } else {
      val workJson = distinctWorks.last
      val work = upickle.default.read[WorkRecord](workJson)
      (works.size - distinctWorks.size) match {
        case 0 => ()
        case n =>
          count(context, C.DuplicateRecords, n.toLong)
          (0 until n).foreach(_ =>
            rejector.reject(
              "duplicate_work",
              work.provenance.sourceDataset,
              Some(workId),
              "identical copy",
              workJson
            )
          )
      }
      distinctWorks.dropRight(1).foreach { other =>
        count(context, C.ConflictRecords)
        rejector.reject(
          "conflicting_work",
          work.provenance.sourceDataset,
          Some(workId),
          "different version of the same work; kept the other",
          other
        )
      }

      // mentions by position; one per position
      val parsed = mentions.distinct.sorted.map(upickle.default.read[AuthorMention](_))
      val duplicates = mentions.size - mentions.distinct.size
      if (duplicates > 0) {
        count(context, C.DuplicateRecords, duplicates.toLong)
        rejector.reject(
          "duplicate_mention",
          work.provenance.sourceDataset,
          Some(workId),
          s"$duplicates identical copies of author mentions",
          workId
        )
      }
      val byPosition = parsed.groupBy(_.position).toList.sortBy(_._1)
      val members = byPosition.map { case (position, atPosition) =>
        val kept = atPosition.last // larger JSON text of the sorted list
        atPosition.dropRight(1).foreach { other =>
          count(context, C.ConflictRecords)
          rejector.reject(
            "conflicting_mention",
            other.provenance.sourceDataset,
            Some(workId),
            "two different mentions at position " + position + "; kept " + kept.mentionId,
            Json.write(other)
          )
        }
        kept
      }

      val p = work.provenance.copy(runId = params.runId, policyVersion = policyVersion)
      val size = members.size
      val oversize = size > params.maxTeamSize
      if (size > largestTeam) largestTeam = size.toLong
      val team = MentionTeam(
        SchemaVersions.Records,
        workId,
        work.year,
        size,
        oversize,
        members.map(m => TeamMember(m.position, m.mentionId, m.rawName)),
        p
      )
      Checked.validate(team) match {
        case Left(errors) =>
          count(context, C.SchemaFailures)
          rejector.reject(
            "schema_failure",
            work.provenance.sourceDataset,
            Some(workId),
            "team: " + errors.mkString("; ").take(400),
            Json.write(team)
          )
        case Right(ok) =>
          sink.writeJson("publication-teams", ok)
          count(context, C.TeamsEmitted)
          count(context, C.AcceptedRecords)
          if (size == 0) count(context, C.WorksWithoutAuthors)
          if (oversize) count(context, C.OversizeAuthorTeams)
          members.foreach { m =>
            val paper = AuthorPaperRecord(
              SchemaVersions.Records,
              m.mentionId,
              workId,
              m.position,
              size,
              work.year,
              work.venueId,
              m.normalizedName,
              m.provenance.copy(runId = params.runId, policyVersion = policyVersion)
            )
            Checked.validate(paper) match {
              case Left(errors) =>
                count(context, C.SchemaFailures)
                rejector.reject(
                  "schema_failure",
                  m.provenance.sourceDataset,
                  Some(workId),
                  "author paper: " + errors.mkString("; ").take(400),
                  Json.write(paper)
                )
              case Right(okPaper) =>
                sink.writeJson("author-papers", okPaper)
                count(context, C.AuthorPapersEmitted)
            }
          }
          rejectRepeatedNames(work, members, context)
          writeBlockingInputs(work, members, p, context)
      }
    }
  }

  /** P4-8: a team that lists the same normalized name more than once gets one reject line for each
    * (work, normalized name): a name list that repeats a person is a data-quality finding (the same
    * author twice, or two people with one name and no dblp suffix). The team record is kept whole
    * and no pair is changed; this is a report, not a drop. The normalization is that of
    * `entityResolutionKeys` (`Names.parse`), so "Yoshua Bengio" and "Bengio, Yoshua" are the same
    * name, while "Wei Wang 0001" and "Wei Wang 0002" are not (the dblp suffix is kept). A name with
    * no usable family part is not compared. The line is bounded: it lists the first
    * `RepeatedNames.MaxPositions` positions and at most `Rejector.ExcerptChars` characters of the
    * printed names.
    */
  private def rejectRepeatedNames(
      work: WorkRecord,
      members: List[AuthorMention],
      context: RCtx
  ): Unit = {
    val byName = members
      .map(m => (RepeatedNames.normalize(m.rawName), m))
      .collect { case (Some(n), m) => (n, m) }
      .groupBy(_._1)
      .filter(_._2.size >= 2)
    byName.toList.sortBy(_._1)(ByteOrder.ordering).foreach { case (name, group) =>
      val ms = group.map(_._2).sortBy(_.position)
      val shown = ms.take(RepeatedNames.MaxPositions).map(_.position.toString).mkString(", ")
      val more =
        if (ms.size > RepeatedNames.MaxPositions)
          " (+" + (ms.size - RepeatedNames.MaxPositions) + " more)"
        else ""
      count(context, C.RepeatedAuthorNames)
      rejector.reject(
        "repeated_author_in_team",
        work.provenance.sourceDataset,
        Some(work.workId),
        "normalized name '" + name + "' appears " + ms.size + " times at positions " + shown + more,
        ms.map(_.rawName).distinct.mkString(" | "),
        Some(work.provenance.snapshot)
      )
    }
  }

  /** The inputs of J05 for this work: one for the work, and one for each author mention with the
    * names of the other authors. Names are cut to `maxTeamSize`, so a giant team cannot make the
    * records quadratic (COAUTHORS_TRUNCATED counts the mentions that were cut).
    */
  private def writeBlockingInputs(
      work: WorkRecord,
      members: List[AuthorMention],
      p: Provenance,
      context: RCtx
  ): Unit = {
    val cap = params.maxTeamSize
    val names = members.map(_.rawName)
    sink.writeJson(
      "work-blocking-inputs",
      WorkBlockingInput(
        SchemaVersions.Records,
        work.workId,
        work.title,
        work.year,
        work.venueId,
        names.take(cap),
        work.externalIds,
        p
      )
    )
    members.zipWithIndex.foreach { case (m, i) =>
      val others = names.patch(i, Nil, 1)
      if (others.size > cap) count(context, C.CoauthorsTruncated)
      sink.writeJson(
        "mention-blocking-inputs",
        MentionBlockingInput(
          SchemaVersions.Records,
          m.mentionId,
          work.workId,
          m.rawName,
          work.year,
          work.venueId,
          others.take(cap),
          m.affiliation,
          m.externalIds,
          m.provenance.copy(runId = params.runId, policyVersion = policyVersion)
        )
      )
    }
  }

}

/** Name comparison inside one team (P4-8), by the name normalization of `entityResolutionKeys`. */
object RepeatedNames {

  /** The most positions that a repeated-author reject lists. */
  val MaxPositions: Int = 20

  /** The normalized name with the dblp suffix, or None when the name has no family part. */
  def normalize(raw: String): Option[String] = {
    val parsed = org.scholarchain.entityresolution.keys.Names.parse(raw)
    if (parsed.family.isEmpty) None else Some(parsed.canonicalWithSuffix)
  }
}

/** J07 PublicationTeamJob: works and author mentions to publication teams and author-paper records.
  *
  * Outputs under `<base>/j07-publication-team/snapshot=<s>/run=<r>/`: `publication-teams/`,
  * `author-papers/`, `work-blocking-inputs/`, `mention-blocking-inputs/` (the inputs of J05) and
  * `rejects/<reason>/`.
  */
object PublicationTeamJob {

  def configure(
      base: Configuration,
      params: JobParams,
      works: Seq[String],
      mentions: Seq[String]
  ): (Job, String) = {
    val job = Jobs.newJob(base, JobNames.J07, params)
    job.setJarByClass(classOf[TeamReducer])
    job.setReducerClass(classOf[TeamReducer])
    works.foreach(p =>
      MultipleInputs.addInputPath(
        job,
        new Path(p),
        classOf[TextInputFormat],
        classOf[WorkTeamMapper]
      )
    )
    mentions.foreach(p =>
      MultipleInputs
        .addInputPath(job, new Path(p), classOf[TextInputFormat], classOf[MentionTeamMapper])
    )
    (job, Jobs.setOutput(job, params, JobNames.J07))
  }

  def run(
      base: Configuration,
      params: JobParams,
      works: Seq[String],
      mentions: Seq[String]
  ): JobResult = {
    val (job, out) = configure(base, params, works, mentions)
    Jobs.run(job, JobNames.J07, out)
  }

  def drive(conf: Configuration, cli: Cli): Either[String, JobResult] =
    for {
      params <- cli.jobParams(sys.env)
      works <- cli.required("works").map(_.split(",").toSeq)
      mentions <- cli.required("mentions").map(_.split(",").toSeq)
    } yield run(conf, params, works, mentions)

  def main(args: Array[String]): Unit = Cli.exit(Cli.runTool(args)(drive))
}

/** Pair expansion of one team. Pure and deterministic.
  *
  * A team of n members gives n(n-1)/2 pairs, one for each i < j in author order, each ordered by
  * core's `UndirectedPair.canonicalWithPositions` (byte order of the mention IDs, each position
  * kept with its mention).
  */
object PairExpansion {

  def expansionSize(n: Int): Long = if (n < 2) 0L else n.toLong * (n - 1) / 2

  /** The pairs of `team`, in a deterministic order. A pair of two members with the same mention ID
    * is a self-pair and is dropped by core's rule (the caller counts the shortfall).
    */
  def pairs(
      team: MentionTeam,
      runId: String,
      policyVersion: String
  ): Iterator[CoauthorPairCandidate] = {
    val members = team.members.toVector
    val prov = team.provenance.copy(runId = runId, policyVersion = policyVersion)
    for {
      i <- Iterator.range(0, members.size)
      j <- Iterator.range(i + 1, members.size)
      pair <- {
        val a = members(i)
        val b = members(j)
        UndirectedPair
          .canonicalWithPositions(a.mentionId, a.position, b.mentionId, b.position)
          .map { case ((idA, posA), (idB, posB)) =>
            CoauthorPairCandidate(
              SchemaVersions.Records,
              idA,
              idB,
              team.workId,
              team.year,
              posA,
              posB,
              prov
            )
          }
          .iterator
      }
    } yield pair
  }
}

/** J08 map: a publication team to its coauthor pair candidates.
  *
  * Input: key = byte offset, value = MentionTeam JSON (J07 output). Output: key =
  * `<mention A>\u0000<mention B>\u0000<work ID>`, value = CoauthorPairCandidate JSON. The pairs of
  * a team above maxTeamSize do not enter the shuffle: they are written to `oversize-pairs/` and
  * counted (OVERSIZE_TEAMS, OVERSIZE_PAIRS). The mapper keeps its own largest team and expansion
  * and publishes them as maxima in cleanup.
  */
class PairExpansionMapper extends BaseMapper {
  override protected def jobName: String = JobNames.J08
  override protected def policyVersion: String = PolicyVersions.J08

  private var teams = 0L
  private var pairsEmitted = 0L
  private var oversizeTeams = 0L
  private var oversizePairs = 0L
  private var largestTeam = 0
  private var largestTeamWork: Option[String] = None
  private var largestExpansion = 0L

  override def map(key: LongWritable, value: Text, context: Ctx): Unit = {
    val line = value.toString
    if (line.trim.nonEmpty) {
      count(context, C.InputRecords)
      Wire.read[MentionTeam](line) match {
        case Left(errors) =>
          count(context, C.SchemaFailures)
          rejector.reject(
            "schema_failure",
            SourceType.ScholarChain,
            None,
            errors.mkString("; ").take(400),
            line
          )
        case Right(team) => expand(team, context)
      }
    }
  }

  private def expand(team: MentionTeam, context: Ctx): Unit = {
    teams += 1
    count(context, C.AcceptedRecords)
    val n = team.members.size
    val expansion = PairExpansion.expansionSize(n)
    if (n > largestTeam) {
      largestTeam = n
      largestTeamWork = Some(team.workId)
    }
    if (expansion > largestExpansion) largestExpansion = expansion
    val oversize = n > params.maxTeamSize
    if (oversize) {
      oversizeTeams += 1
      count(context, C.OversizeTeams)
    }
    val pairs = PairExpansion.pairs(team, params.runId, policyVersion)
    var produced = 0L
    pairs.foreach { pair =>
      produced += 1
      Checked.validate(pair) match {
        case Left(errors) =>
          count(context, C.SchemaFailures)
          rejector.reject(
            "schema_failure",
            team.provenance.sourceDataset,
            Some(team.workId),
            errors.mkString("; "),
            Json.write(pair)
          )
        case Right(ok) =>
          val json = Json.write(ok)
          if (oversize) {
            sink.writeLine("oversize-pairs", json)
            oversizePairs += 1
            count(context, C.OversizePairs)
          } else {
            context.write(
              new Text(ok.researcherA + "\u0000" + ok.researcherB + "\u0000" + ok.workId),
              new Text(json)
            )
            pairsEmitted += 1
            count(context, C.EmittedPairs)
          }
      }
    }
    // self-pairs: the expected number is n(n-1)/2; any shortfall was dropped by the core rule
    val dropped = expansion - produced
    if (dropped > 0) count(context, C.SelfPairsDropped, dropped)
  }

  override protected def taskMaxima: Map[String, Long] =
    Map(C.LargestTeam -> largestTeam.toLong, C.LargestExpansion -> largestExpansion)

  override def cleanup(context: Ctx): Unit = {
    sink.writeJson(
      "team-stats",
      TeamStats(
        SchemaVersions.Records,
        largestTeam,
        largestTeamWork,
        largestExpansion,
        teams,
        pairsEmitted,
        oversizeTeams,
        oversizePairs,
        params.maxTeamSize,
        Provenance(
          SourceType.ScholarChain,
          params.snapshot,
          statsRecordId(context),
          params.runId,
          policyVersion,
          SchemaVersions.Records
        )
      )
    )
    super.cleanup(context)
  }

  /** The source record ID of this task's statistics: the input file name and the split start. It
    * names the input the statistics are about, and is the same in every run over the same input. (A
    * Hadoop task ID changes between runs and is not part of a record.)
    */
  private def statsRecordId(context: Ctx): String =
    context.getInputSplit match {
      case s: FileSplit => "team-stats:" + s.getPath.getName + "@" + s.getStart
      case _            => "team-stats"
    }
}

/** J08 reduce: one call per pair. Copies of the same pair (a team read twice) are duplicates; one
  * is written and the others go to `rejects/duplicate_pair/` (DUPLICATE_RECORDS).
  */
class PairReducer extends BaseReducer {
  override protected def jobName: String = JobNames.J08
  override protected def policyVersion: String = PolicyVersions.J08

  override def reduce(key: Text, values: java.lang.Iterable[Text], context: RCtx): Unit = {
    val all = ArrayBuffer.empty[String]
    val it = values.iterator()
    while (it.hasNext) all += it.next().toString
    val distinct = all.distinct.sorted
    val kept = distinct.last
    sink.writeLine("coauthor-pairs", kept)
    val pair = upickle.default.read[CoauthorPairCandidate](kept)
    (all.size - distinct.size) match {
      case 0 => ()
      case n =>
        count(context, C.DuplicateRecords, n.toLong)
        (0 until n).foreach(_ =>
          rejector.reject(
            "duplicate_pair",
            pair.provenance.sourceDataset,
            Some(pair.workId),
            "identical copy of a pair",
            kept
          )
        )
    }
    distinct.dropRight(1).foreach { other =>
      count(context, C.ConflictRecords)
      rejector.reject(
        "conflicting_pair",
        pair.provenance.sourceDataset,
        Some(pair.workId),
        "same pair with different content; kept the other version",
        other
      )
    }
  }
}

/** J08 CoauthorPairExpansionJob: publication teams to coauthor pair candidates.
  *
  * Outputs under `<base>/j08-coauthor-pair-expansion/snapshot=<s>/run=<r>/`: `coauthor-pairs/`,
  * `oversize-pairs/`, `team-stats/` (one record per map task) and `rejects/<reason>/`.
  */
object CoauthorPairExpansionJob {

  def configure(base: Configuration, params: JobParams, teams: Seq[String]): (Job, String) = {
    val job = Jobs.newJob(base, JobNames.J08, params)
    job.setJarByClass(classOf[PairReducer])
    job.setInputFormatClass(classOf[TextInputFormat])
    job.setMapperClass(classOf[PairExpansionMapper])
    job.setReducerClass(classOf[PairReducer])
    teams.foreach(p => FileInputFormat.addInputPath(job, new Path(p)))
    (job, Jobs.setOutput(job, params, JobNames.J08))
  }

  def run(base: Configuration, params: JobParams, teams: Seq[String]): JobResult = {
    val (job, out) = configure(base, params, teams)
    Jobs.run(job, JobNames.J08, out)
  }

  def drive(conf: Configuration, cli: Cli): Either[String, JobResult] =
    for {
      params <- cli.jobParams(sys.env)
      teams <- cli.required("teams").map(_.split(",").toSeq)
    } yield run(conf, params, teams)

  def main(args: Array[String]): Unit = Cli.exit(Cli.runTool(args)(drive))
}
