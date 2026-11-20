package org.scholarchain.spark

import org.apache.spark.sql.functions.{col, lit}
import org.apache.spark.sql.{Column, DataFrame}

/** The rejects table: one row per integrity violation, written next to the graph and counted in the
  * run report. A violation is never dropped silently (CLAUDE.md, provenance). The schema is shared
  * by every job and every wave, so the output has one `rejects/` table:
  *
  * `stage` (the job and table that found it), `reason` (a fixed code), `entityId` (the ID that
  * violates), `otherId` and `workId` (context, nullable), `detail` (a fixed sentence of the rule).
  */
object Rejects {

  val Columns: Seq[String] =
    Seq("stage", "reason", "entityId", "otherId", "workId", "detail", "graphVersion", "runId")

  // Reason codes.
  val MentionNotInEr = "MENTION_NOT_IN_ER"
  val WorkNotInEr = "WORK_NOT_IN_ER"
  val MentionAndWorkNotInEr = "MENTION_AND_WORK_NOT_IN_ER"
  val WorkNodeMissing = "WORK_NODE_MISSING"
  val ResearcherNodeMissing = "RESEARCHER_NODE_MISSING"
  val TopicNotFound = "TOPIC_NOT_FOUND"
  val InstitutionNotFound = "INSTITUTION_NOT_FOUND"
  val PairMentionNotInEr = "PAIR_MENTION_NOT_IN_ER"
  val PairWorkNotInEr = "PAIR_WORK_NOT_IN_ER"
  val PairWorkNodeMissing = "PAIR_WORK_NODE_MISSING"

  val NoString: Column = lit(null).cast("string")

  /** Turns the rows of `df` into reject rows. `entity` is the violating ID. */
  def rows(
      df: DataFrame,
      stage: String,
      reason: String,
      detail: String,
      ctx: RunContext,
      entity: Column,
      other: Column = NoString,
      work: Column = NoString
  ): DataFrame =
    df.select(
      lit(stage).as("stage"),
      lit(reason).as("reason"),
      entity.cast("string").as("entityId"),
      other.cast("string").as("otherId"),
      work.cast("string").as("workId"),
      lit(detail).as("detail"),
      lit(ctx.graphVersion).as("graphVersion"),
      lit(ctx.runId).as("runId")
    )

  def unionAll(dfs: Seq[DataFrame]): DataFrame = dfs.reduce(_.unionByName(_))

  /** Splits `df` by whether `keyColumn` is among the IDs of `existing` (a DataFrame whose column
    * `existingColumn` is the ID set). The existing set must hold each ID once, so no row is
    * duplicated. A left join keeps every row of `df` exactly once in one of the two results.
    */
  def split(
      df: DataFrame,
      keyColumn: String,
      existing: DataFrame,
      existingColumn: String
  ): (DataFrame, DataFrame) = {
    val ex = existing.select(col(existingColumn).as("_exists_id")).distinct()
    val joined = df.join(ex, df(keyColumn) === ex("_exists_id"), "left")
    (
      joined.filter(col("_exists_id").isNotNull).drop("_exists_id"),
      joined.filter(col("_exists_id").isNull).drop("_exists_id")
    )
  }
}
