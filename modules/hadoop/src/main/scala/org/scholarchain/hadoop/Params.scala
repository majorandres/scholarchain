package org.scholarchain.hadoop

import com.typesafe.config.Config
import org.apache.hadoop.conf.Configuration
import org.scholarchain.core.{ConfigLoader, HadoopConfig, Ids, SourceType}

/** Parameters shared by every job. They are written into the Hadoop `Configuration` by the driver
  * and read back by tasks, so tasks share no mutable state: each reads an immutable copy.
  *
  * The caps (maxTeamSize, maxBlockSize), numReducers and the input and table limits come from
  * core's `HadoopConfig` (H5, P4-10), never from constants in this module. The optional limits are
  * `None` when the caller did not take them from the configuration; a task then uses the default of
  * the component that reads them, and a value that is already set in the Hadoop `Configuration`
  * (for example by `-D name=value`) is never replaced.
  *
  * J01 and J02 refuse to run unless every input has its own snapshot label (P4-3); there is no
  * switch and no fallback.
  */
final case class JobParams(
    snapshot: String,
    runId: String,
    maxTeamSize: Int,
    maxBlockSize: Int,
    numReducers: Int,
    outputBase: String,
    sourceSnapshots: Map[String, String],
    dblpMaxRecordBytes: Option[Int] = None,
    dblpMaxMarkupBytes: Option[Int] = None,
    dblpLookBehindBytes: Option[Long] = None,
    maxSideTableEntries: Option[Int] = None,
    skipSameWorkPairs: Option[Boolean] = None,
    skipSameSourcePairs: Option[Boolean] = None
) {

  /** Snapshot label of one source dataset; falls back to the run's snapshot. J01 and J02 never use
    * the fallback (see [[SnapshotLabels]]); the jobs that read ScholarChain's own outputs (J03 to
    * J09) have only the run's snapshot.
    */
  def snapshotOf(source: SourceType): String = sourceSnapshots.getOrElse(source.wire, snapshot)

  /** `<base>/<job>/snapshot=<snapshot>/run=<run segment>/` from core's
    * `HadoopConfig.jobOutputPath`. The directory name is the path-safe run segment
    * (`sc-run-v1-<hex>`); the run ID inside every record's provenance is unchanged.
    */
  def outputPath(job: String): String =
    HadoopConfig.jobOutputPath(outputBase, job, snapshot, runId)

  /** Problems that make the parameters unusable. */
  def problems: List[String] =
    List(
      if (snapshot.trim.nonEmpty) Nil else List("snapshot must be non-empty"),
      if (Ids.isRunId(runId)) Nil else List("runId must be a stable run ID (sc-run:v1:<hex>)"),
      if (maxTeamSize >= 2) Nil else List("maxTeamSize must be >= 2"),
      if (maxBlockSize >= 2) Nil else List("maxBlockSize must be >= 2"),
      if (numReducers > 0) Nil else List("numReducers must be > 0"),
      if (outputBase.trim.nonEmpty) Nil else List("outputBase must be non-empty"),
      dblpMaxRecordBytes.filter(_ <= 0).toList.map(_ => "dblpMaxRecordBytes must be > 0"),
      dblpMaxMarkupBytes.filter(_ <= 0).toList.map(_ => "dblpMaxMarkupBytes must be > 0"),
      dblpLookBehindBytes.filter(_ < 0).toList.map(_ => "dblpLookBehindBytes must be >= 0"),
      maxSideTableEntries.filter(_ <= 0).toList.map(_ => "maxSideTableEntries must be > 0")
    ).flatten

  def writeTo(conf: Configuration): Unit = {
    conf.set(JobParams.KSnapshot, snapshot)
    conf.set(JobParams.KRunId, runId)
    conf.setInt(JobParams.KMaxTeam, maxTeamSize)
    conf.setInt(JobParams.KMaxBlock, maxBlockSize)
    conf.setInt(JobParams.KReducers, numReducers)
    conf.set(JobParams.KOutputBase, outputBase)
    sourceSnapshots.foreach { case (s, v) => conf.set(JobParams.KSourceSnapshotPrefix + s, v) }
    // limits: a value that the caller already put in the configuration (-D) wins
    def unset(key: String): Boolean = conf.get(key) == null
    dblpMaxRecordBytes.filter(_ => unset(JobParams.KDblpMaxRecord)).foreach { v =>
      conf.setInt(JobParams.KDblpMaxRecord, v)
    }
    dblpMaxMarkupBytes.filter(_ => unset(JobParams.KDblpMaxMarkup)).foreach { v =>
      conf.setInt(JobParams.KDblpMaxMarkup, v)
    }
    dblpLookBehindBytes.filter(_ => unset(JobParams.KDblpLookBehind)).foreach { v =>
      conf.setLong(JobParams.KDblpLookBehind, v)
    }
    maxSideTableEntries.filter(_ => unset(JobParams.KMaxSideTable)).foreach { v =>
      conf.setInt(JobParams.KMaxSideTable, v)
    }
    skipSameWorkPairs.filter(_ => unset(JobParams.KSkipSameWork)).foreach { v =>
      conf.setBoolean(JobParams.KSkipSameWork, v)
    }
    skipSameSourcePairs.filter(_ => unset(JobParams.KSkipSameSource)).foreach { v =>
      conf.setBoolean(JobParams.KSkipSameSource, v)
    }
  }
}

object JobParams {

  val KSnapshot = "scholarchain.job.snapshot"
  val KRunId = "scholarchain.job.runId"
  val KMaxTeam = "scholarchain.hadoop.maxTeamSize"
  val KMaxBlock = "scholarchain.hadoop.maxBlockSize"
  val KReducers = "scholarchain.hadoop.numReducers"
  val KOutputBase = "scholarchain.hadoop.outputBase"
  val KSourceSnapshotPrefix = "scholarchain.job.sourceSnapshot."

  /** Keys that the input format and the J05 and J06 tasks read. They are the names those components
    * have always read; the values now come from core's configuration (P4-10).
    */
  val KDblpMaxRecord: String = org.scholarchain.hadoop.dblp.DblpInputKeys.MaxRecordBytes
  val KDblpMaxMarkup: String = org.scholarchain.hadoop.dblp.DblpInputKeys.MaxMarkupBytes
  val KDblpLookBehind: String = org.scholarchain.hadoop.dblp.DblpInputKeys.LookBehindBytes
  val KMaxSideTable: String = BlockingKeysConf.MaxSideTableEntries
  val KSkipSameWork: String = CandidateJoinConf.SkipSameWorkPairs
  val KSkipSameSource: String = CandidateJoinConf.SkipSameSourcePairs

  private def optInt(conf: Configuration, key: String): Option[Int] =
    Option(conf.get(key)).map(_ => conf.getInt(key, 0))

  def fromConf(conf: Configuration): JobParams =
    JobParams(
      conf.get(KSnapshot),
      conf.get(KRunId),
      conf.getInt(KMaxTeam, 0),
      conf.getInt(KMaxBlock, 0),
      conf.getInt(KReducers, 0),
      conf.get(KOutputBase, ""),
      SourceType.values.flatMap { s =>
        Option(conf.get(KSourceSnapshotPrefix + s.wire)).map(v => s.wire -> v)
      }.toMap,
      optInt(conf, KDblpMaxRecord),
      optInt(conf, KDblpMaxMarkup),
      Option(conf.get(KDblpLookBehind)).map(_ => conf.getLong(KDblpLookBehind, 0L)),
      optInt(conf, KMaxSideTable),
      Option(conf.get(KSkipSameWork)).map(_ => conf.getBoolean(KSkipSameWork, true)),
      Option(conf.get(KSkipSameSource)).map(_ => conf.getBoolean(KSkipSameSource, true))
    )

  /** Parameters whose caps, reducer count and limits are those of core's `HadoopConfig`. */
  def fromHadoopConfig(
      h: HadoopConfig,
      outputBase: String,
      snapshot: String,
      runId: String,
      sourceSnapshots: Map[String, String]
  ): JobParams =
    JobParams(
      snapshot,
      runId,
      h.maxTeamSize,
      h.maxBlockSize,
      h.numReducers,
      outputBase,
      sourceSnapshots,
      Some(h.dblpMaxRecordBytes),
      Some(h.dblpMaxMarkupBytes),
      Some(h.dblpLookBehindBytes),
      Some(h.maxSideTableEntries),
      Some(h.skipSameWorkPairs),
      Some(h.skipSameSourcePairs)
    )
}

/** Reads the `hadoop` section of core's layered configuration without needing the storage, LLM or
  * embedding keys. Defaults come from core's `scholarchain-defaults.conf`; environment variables
  * (SCHOLARCHAIN_HADOOP_*) override them. Every field of core's `HadoopConfig` is read (P4-10).
  *
  * `ConfigLoader.validate` takes the whole `ScholarChainConfig`, which needs the storage, LLM and
  * embedding keys that a Hadoop driver does not have, so the `hadoop` rules are checked here with
  * the same messages. When core adds a `hadoop` rule, it must be added here too (UnitSpec tests
  * each rule, including look-behind greater than the markup limit).
  */
object HadoopSettings {

  def fromEnv(env: Map[String, String]): Either[List[String], HadoopConfig] =
    try {
      val c: Config = ConfigLoader
        .resolve(ConfigLoader.classpathDefaults(), ConfigLoader.classpathVersioned(), env)
        .getConfig(ConfigLoader.Root)
      val team = c.getInt("hadoop.maxTeamSize")
      val block = c.getInt("hadoop.maxBlockSize")
      val reducers = c.getInt("hadoop.numReducers")
      val base =
        if (c.hasPath("hadoop.outputBase")) Some(c.getString("hadoop.outputBase")) else None
      val maxRecord = c.getInt("hadoop.dblpMaxRecordBytes")
      val maxMarkup = c.getInt("hadoop.dblpMaxMarkupBytes")
      val lookBehind = c.getLong("hadoop.dblpLookBehindBytes")
      val sideTable = c.getInt("hadoop.maxSideTableEntries")
      val skipSame = c.getBoolean("hadoop.skipSameWorkPairs")
      val skipSameSource = c.getBoolean("hadoop.skipSameSourcePairs")
      val problems = List(
        if (team >= 2) Nil else List("hadoop.maxTeamSize must be >= 2"),
        if (block >= 2) Nil else List("hadoop.maxBlockSize must be >= 2"),
        if (reducers > 0) Nil else List("hadoop.numReducers must be > 0"),
        base.toList.filter(_.trim.isEmpty).map(_ => "hadoop.outputBase must be non-empty"),
        if (maxRecord > 0) Nil else List("hadoop.dblpMaxRecordBytes must be > 0"),
        if (maxMarkup > 0) Nil else List("hadoop.dblpMaxMarkupBytes must be > 0"),
        if (lookBehind >= 0L) Nil else List("hadoop.dblpLookBehindBytes must be >= 0"),
        // core's rule (ConfigLoader.validate): a split start is exact only when the look-behind
        // reaches back further than the longest markup the scanner reads
        if (lookBehind > maxMarkup.toLong) Nil
        else
          List(
            "hadoop.dblpLookBehindBytes must be greater than hadoop.dblpMaxMarkupBytes, got " +
              lookBehind + " and " + maxMarkup
          ),
        if (sideTable > 0) Nil else List("hadoop.maxSideTableEntries must be > 0")
      ).flatten
      if (problems.isEmpty)
        Right(
          HadoopConfig(
            team,
            block,
            reducers,
            base,
            maxRecord,
            maxMarkup,
            lookBehind,
            sideTable,
            skipSame,
            skipSameSource
          )
        )
      else Left(problems)
    } catch {
      case e: com.typesafe.config.ConfigException =>
        Left(List("configuration error: " + e.getMessage))
    }
}
