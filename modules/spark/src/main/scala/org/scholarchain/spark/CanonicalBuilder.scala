package org.scholarchain.spark

import org.apache.spark.sql.functions._
import org.apache.spark.sql.{Column, DataFrame}
import org.apache.spark.storage.StorageLevel
import org.scholarchain.core.MatchPath

/** The canonical tables of job 1 (S2). Every table carries `graphVersion` and `runId`, except the
  * two internal maps (`mentionNodes`, `workMap`), which later jobs join against.
  *
  *   - `mentionNodes`: mentionId, erCanonicalId, matchPath, clusterSize, resolved, nodeId.
  *   - `workMap`: sourceWorkId, workNodeId, matchPath.
  *   - `researchers`: one row per researcher node, resolved or not.
  *   - `works`: one row per canonical work.
  *   - `workOversize`: an internal table, one row per canonical work: workNodeId, sourceWorkCount,
  *     oversizeSourceCount, oversize. A canonical work is oversize only when every source work it
  *     merges has more than `maxTeamSize` distinct author positions in the author-papers input,
  *     which is the quantity Hadoop J07 and J08 cap (P6-13). It is not written to the output.
  *   - `authored`: one row per (researcher node, canonical work).
  *   - `venues`, `topics`, `institutions`: de-duplicated by ID.
  *   - `workTopic`, `affiliations`: validated link tables.
  *   - `rejects`: every violation, see [[Rejects]].
  */
final case class CanonicalTables(
    mentionNodes: DataFrame,
    workMap: DataFrame,
    researchers: DataFrame,
    works: DataFrame,
    workOversize: DataFrame,
    authored: DataFrame,
    venues: DataFrame,
    topics: DataFrame,
    institutions: DataFrame,
    workTopic: DataFrame,
    affiliations: DataFrame,
    rejects: DataFrame
)

object CanonicalBuilder {

  val MentionPrefix: String = "sc-mention:"
  val Stage: String = "canonical"

  /** The match paths that accepted a link (E6 paths 1 to 4). Only these resolve a mention. */
  val AcceptingPaths: List[String] =
    List(
      MatchPath.ExactId,
      MatchPath.DeterministicBibliographic,
      MatchPath.Probabilistic,
      MatchPath.LlmAdjudicated
    ).map(_.wire)

  /** Match paths that mean no link was accepted: the mention is not resolved (S2). */
  val NoLinkPaths: List[String] =
    List(MatchPath.Singleton, MatchPath.OversizeBlockNotCompared, MatchPath.MissingBlockingKey)
      .map(_.wire)

  /** Every match path that core defines. A path outside this list is counted as an invariant
    * violation (`job1.assignments.unknownMatchPath`), and its mention is not resolved.
    */
  val KnownPaths: List[String] = AcceptingPaths ++ NoLinkPaths

  private def keep(df: DataFrame): DataFrame = df.persist(StorageLevel.MEMORY_AND_DISK)

  private def stamp(df: DataFrame, ctx: RunContext): DataFrame =
    df.withColumn("graphVersion", lit(ctx.graphVersion)).withColumn("runId", lit(ctx.runId))

  private def emptyStrings: Column = typedLit(Seq.empty[String])

  def build(in: SparkInputs, ctx: RunContext, report: RunReport): CanonicalTables = {
    // ---- assignments: one row per entity (duplicates are counted, then merged deterministically)
    val perEntity = keep(
      in.assignments
        .groupBy("entityId")
        .agg(
          count(lit(1)).as("_rows"),
          min(struct(col("canonicalId"), col("matchPath"), col("clusterSize"))).as("_a")
        )
    )
    val assignmentTotals = perEntity
      .agg(sum("_rows").as("rows"), count(lit(1)).as("entities"))
      .head()
    // sum over no row is null (an empty ER output): zero rows and zero entities
    val assignmentRows = if (assignmentTotals.isNullAt(0)) 0L else assignmentTotals.getLong(0)
    val assignmentEntities = assignmentTotals.getLong(1)
    report.count("job1.assignments.rows", assignmentRows)
    report.count("job1.assignments.entities", assignmentEntities)
    report.invariant("job1.assignments.duplicateEntityRows", assignmentRows - assignmentEntities)

    val assignments = perEntity.select(
      col("entityId"),
      col("_a.canonicalId").as("canonicalId"),
      col("_a.matchPath").as("matchPath"),
      col("_a.clusterSize").as("clusterSize")
    )
    val isMention = col("entityId").startsWith(MentionPrefix)
    report.invariant(
      "job1.assignments.unknownMatchPath",
      assignments
        .filter(coalesce(!col("matchPath").isin(KnownPaths: _*), lit(true)))
        .count()
    )

    // ---- mention -> node (S2): resolved mentions take their canonical ID, the others keep their own
    val mentionNodes = keep(
      assignments
        .filter(isMention)
        .select(
          col("entityId").as("mentionId"),
          col("canonicalId").as("erCanonicalId"),
          col("matchPath"),
          col("clusterSize"),
          // an allow-list: only an accepting path resolves a mention, so an unknown or missing path
          // fails closed (the mention keeps its own ID) and is counted below (finding 5)
          coalesce(col("matchPath").isin(AcceptingPaths: _*), lit(false)).as("resolved")
        )
        .withColumn(
          "nodeId",
          when(col("resolved"), col("erCanonicalId")).otherwise(col("mentionId"))
        )
    )
    val workMap = keep(
      assignments
        .filter(!isMention)
        .select(
          col("entityId").as("sourceWorkId"),
          col("canonicalId").as("workNodeId"),
          col("matchPath")
        )
    )

    // P5-18: a resolved canonical ID is held by exactly one cluster. Its rows cannot outnumber the
    // cluster size, and all its members state the same size.
    val p518 = mentionNodes
      .filter(col("resolved"))
      .groupBy("nodeId")
      .agg(
        count(lit(1)).as("n"),
        min("clusterSize").as("minSize"),
        countDistinct("clusterSize").as("sizes")
      )
      .filter(col("n") > col("minSize") || col("sizes") > 1)
      .count()
    report.invariant("job1.p5_18.canonicalIdsHeldByMoreThanOneCluster", p518)

    // ---- researchers
    val names =
      in.authorMentions.groupBy("mentionId").agg(min("rawName").as("rawName"))
    val perNode = mentionNodes
      .join(names, Seq("mentionId"), "left")
      .groupBy("nodeId")
      .agg(
        max("resolved").as("resolved"),
        count(lit(1)).as("mentionCount"),
        min("rawName").as("minRawName"),
        sort_array(collect_set("rawName")).as("rawNames"),
        min("erCanonicalId").as("erCanonicalId")
      )
    val records = in.researchers
      .groupBy("researcherId")
      .agg(
        min("displayName").as("displayName"),
        sort_array(array_distinct(flatten(collect_list("externalIds")))).as("externalIds"),
        sort_array(array_distinct(flatten(collect_list("nameVariants")))).as("nameVariants")
      )
    val researchers = keep(
      stamp(
        perNode
          .join(records, perNode("nodeId") === records("researcherId"), "left")
          .select(
            col("nodeId"),
            lit("researcher").as("nodeType"),
            col("resolved"),
            coalesce(col("displayName"), col("minRawName"), col("nodeId")).as("displayName"),
            coalesce(col("externalIds"), emptyStrings).as("externalIds"),
            sort_array(
              array_distinct(
                concat(
                  coalesce(col("nameVariants"), emptyStrings),
                  coalesce(col("rawNames"), emptyStrings)
                )
              )
            ).as("nameVariants"),
            col("mentionCount"),
            col("researcherId").isNotNull.as("hasResearcherRecord"),
            col("erCanonicalId")
          ),
        ctx
      )
    )

    // ---- works
    val rawWorks = in.works.join(workMap, in.works("workId") === workMap("sourceWorkId"), "left")
    val worksNotInEr = Rejects.rows(
      rawWorks.filter(col("workNodeId").isNull),
      "works",
      Rejects.WorkNotInEr,
      "a J09 work record has no ER assignment",
      ctx,
      entity = col("workId")
    )
    val worksBase = keep(
      rawWorks
        .filter(col("workNodeId").isNotNull)
        .groupBy("workNodeId")
        .agg(
          min(struct(col("workId"), col("title"), col("venueId"), col("workType"))).as("_rep"),
          min("year").as("year"),
          countDistinct("year").as("_yearValues"),
          sort_array(collect_set("workId")).as("sourceWorkIds"),
          sort_array(collect_set(col("provenance.sourceDataset"))).as("sourceDatasets")
        )
        .select(
          col("workNodeId").as("nodeId"),
          lit("work").as("nodeType"),
          col("_rep.title").as("title"),
          col("year"),
          col("_yearValues").gt(1).as("yearConflict"),
          col("_rep.venueId").as("venueId"),
          col("_rep.workType").as("workType"),
          col("sourceWorkIds"),
          col("sourceDatasets")
        )
    )

    // ---- authored: both endpoints must exist (job 1, validation)
    val ap = in.authorPapers
      .select("mentionId", "workId", "position")
      .join(mentionNodes.select("mentionId", "nodeId"), Seq("mentionId"), "left")
      .join(
        workMap.select(col("sourceWorkId").as("workId"), col("workNodeId")),
        Seq("workId"),
        "left"
      )
    // one reject row per author-paper row (finding 6): a row whose mention and work both lack an ER
    // assignment is one MENTION_AND_WORK_NOT_IN_ER row, not two
    val apNoMention = Rejects.rows(
      ap.filter(col("nodeId").isNull && col("workNodeId").isNotNull),
      "authored",
      Rejects.MentionNotInEr,
      "an author-paper mention has no ER assignment, so it has no researcher node",
      ctx,
      entity = col("mentionId"),
      work = col("workId")
    )
    val apNoWork = Rejects.rows(
      ap.filter(col("workNodeId").isNull && col("nodeId").isNotNull),
      "authored",
      Rejects.WorkNotInEr,
      "an author-paper work has no ER assignment, so it has no work node",
      ctx,
      entity = col("workId"),
      other = col("mentionId")
    )
    val apNoMentionNoWork = Rejects.rows(
      ap.filter(col("nodeId").isNull && col("workNodeId").isNull),
      "authored",
      Rejects.MentionAndWorkNotInEr,
      "an author-paper row has neither a mention nor a work with an ER assignment",
      ctx,
      entity = col("mentionId"),
      work = col("workId")
    )
    val apMapped = ap.filter(col("nodeId").isNotNull && col("workNodeId").isNotNull)
    val (apWorkOk, apWorkMissing) =
      Rejects.split(apMapped, "workNodeId", worksBase, "nodeId")
    val (apOk, apResearcherMissing) =
      Rejects.split(apWorkOk, "nodeId", researchers, "nodeId")
    val apNoWorkNode = Rejects.rows(
      apWorkMissing,
      "authored",
      Rejects.WorkNodeMissing,
      "the canonical work of an authorship has no work record, so the edge has no end node",
      ctx,
      entity = col("workNodeId"),
      other = col("nodeId")
    )
    val apNoResearcherNode = Rejects.rows(
      apResearcherMissing,
      "authored",
      Rejects.ResearcherNodeMissing,
      "the researcher node of an authorship is not in the researcher table",
      ctx,
      entity = col("nodeId"),
      work = col("workNodeId")
    )
    val authored = keep(
      stamp(
        apOk
          .groupBy("nodeId", "workNodeId")
          .agg(min("position").as("position"), count(lit(1)).as("mentionCount"))
          .join(worksBase.select(col("nodeId").as("workNodeId"), col("year")), Seq("workNodeId"))
          .join(
            researchers.select(col("nodeId"), col("resolved")),
            Seq("nodeId")
          )
          .select(
            col("nodeId").as("researcherNodeId"),
            col("workNodeId"),
            col("year"),
            col("position"),
            col("mentionCount"),
            col("resolved")
          ),
        ctx
      )
    )

    val teamSize = authored
      .groupBy("workNodeId")
      .agg(count(lit(1)).as("teamSize"))
    val works = keep(
      stamp(
        worksBase
          .join(teamSize, worksBase("nodeId") === teamSize("workNodeId"), "left")
          .drop("workNodeId")
          .withColumn("teamSize", coalesce(col("teamSize"), lit(0L))),
        ctx
      )
    )

    // ---- oversize works (P6-13): per source work, its team is the number of distinct author
    // positions in the author-papers input, which is what J07 and J08 apply the cap to. A canonical
    // work is oversize only when every source work it merges is over the cap. A source work with no
    // author-papers row has team 0, so it is not over the cap.
    val sourceTeam = in.authorPapers
      .groupBy("workId")
      .agg(countDistinct("position").as("sourceTeamSize"))
    val workOversize = keep(
      rawWorks
        .filter(col("workNodeId").isNotNull)
        .select(col("workNodeId"), col("workId"))
        .distinct()
        .join(sourceTeam, Seq("workId"), "left")
        .groupBy("workNodeId")
        .agg(
          count(lit(1)).as("sourceWorkCount"),
          sum(
            when(coalesce(col("sourceTeamSize"), lit(0L)) > ctx.params.maxTeamSize.toLong, 1L)
              .otherwise(0L)
          ).as("oversizeSourceCount")
        )
        .withColumn("oversize", col("oversizeSourceCount") === col("sourceWorkCount"))
    )

    // ---- venues, topics, institutions
    val venues = keep(
      stamp(
        in.venues
          .groupBy("venueId")
          .agg(
            min("name").as("name"),
            min("venueType").as("venueType"),
            sort_array(collect_set(col("provenance.sourceDataset"))).as("sourceDatasets")
          )
          .select(
            col("venueId").as("nodeId"),
            lit("venue").as("nodeType"),
            col("name"),
            col("venueType"),
            col("sourceDatasets")
          ),
        ctx
      )
    )
    val topics = keep(
      stamp(
        in.topics
          .groupBy("topicId")
          .agg(
            min("label").as("label"),
            sort_array(collect_set(col("provenance.sourceDataset"))).as("sourceDatasets")
          )
          .select(
            col("topicId").as("nodeId"),
            lit("topic").as("nodeType"),
            col("label"),
            col("sourceDatasets")
          ),
        ctx
      )
    )
    val institutions = keep(
      stamp(
        in.institutions
          .groupBy("institutionId")
          .agg(
            min("name").as("name"),
            min("country").as("country"),
            sort_array(collect_set(col("provenance.sourceDataset"))).as("sourceDatasets")
          )
          .select(
            col("institutionId").as("nodeId"),
            lit("institution").as("nodeType"),
            col("name"),
            col("country"),
            col("sourceDatasets")
          ),
        ctx
      )
    )
    val worksUnknownVenue = works
      .filter(col("venueId").isNotNull)
      .join(venues.select(col("nodeId").as("venueId")), Seq("venueId"), "left_anti")
      .count()
    report.count("job1.works.withVenueIdNotInVenues", worksUnknownVenue)

    // ---- work to topic links
    val wt = in.workTopicLinks
      .select("workId", "topicId", "score")
      .join(
        workMap.select(col("sourceWorkId").as("workId"), col("workNodeId")),
        Seq("workId"),
        "left"
      )
    val wtNoWork = Rejects.rows(
      wt.filter(col("workNodeId").isNull),
      "workTopic",
      Rejects.WorkNotInEr,
      "a work-topic link names a work with no ER assignment",
      ctx,
      entity = col("workId"),
      other = col("topicId")
    )
    val (wtWorkOk, wtWorkMissing) =
      Rejects.split(wt.filter(col("workNodeId").isNotNull), "workNodeId", works, "nodeId")
    val (wtOk, wtTopicMissing) = Rejects.split(wtWorkOk, "topicId", topics, "nodeId")
    val wtNoWorkNode = Rejects.rows(
      wtWorkMissing,
      "workTopic",
      Rejects.WorkNodeMissing,
      "the canonical work of a topic link has no work record",
      ctx,
      entity = col("workNodeId"),
      other = col("topicId")
    )
    val wtNoTopic = Rejects.rows(
      wtTopicMissing,
      "workTopic",
      Rejects.TopicNotFound,
      "a work-topic link names a topic that is not in the topic table",
      ctx,
      entity = col("topicId"),
      work = col("workNodeId")
    )
    val workTopic = keep(
      stamp(
        wtOk
          .groupBy("workNodeId", "topicId")
          .agg(max("score").as("score"), count(lit(1)).as("sourceLinkCount")),
        ctx
      )
    )

    // ---- affiliations: a mention subject maps to its node, a researcher subject must be a node
    val af = in.affiliationLinks.select("subjectId", "workId", "institutionId")
    val afIsMention = col("subjectId").startsWith(MentionPrefix)
    val afMention = af
      .filter(afIsMention)
      .join(
        mentionNodes.select(col("mentionId").as("subjectId"), col("nodeId")),
        Seq("subjectId"),
        "left"
      )
    val afNoMention = Rejects.rows(
      afMention.filter(col("nodeId").isNull),
      "affiliations",
      Rejects.MentionNotInEr,
      "an affiliation names a mention with no ER assignment",
      ctx,
      entity = col("subjectId"),
      other = col("institutionId"),
      work = col("workId")
    )
    val afAll = afMention
      .filter(col("nodeId").isNotNull)
      .unionByName(af.filter(!afIsMention).withColumn("nodeId", col("subjectId")))
    val (afNodeOk, afNodeMissing) = Rejects.split(afAll, "nodeId", researchers, "nodeId")
    val (afOk, afInstitutionMissing) =
      Rejects.split(afNodeOk, "institutionId", institutions, "nodeId")
    val afNoResearcher = Rejects.rows(
      afNodeMissing,
      "affiliations",
      Rejects.ResearcherNodeMissing,
      "an affiliation names a researcher that is not a node",
      ctx,
      entity = col("nodeId"),
      other = col("institutionId"),
      work = col("workId")
    )
    val afNoInstitution = Rejects.rows(
      afInstitutionMissing,
      "affiliations",
      Rejects.InstitutionNotFound,
      "an affiliation names an institution that is not in the institution table",
      ctx,
      entity = col("institutionId"),
      other = col("nodeId"),
      work = col("workId")
    )
    val affiliations = keep(
      stamp(
        afOk
          .groupBy("nodeId", "institutionId")
          .agg(count(lit(1)).as("affiliationRecordCount")),
        ctx
      )
    )

    val rejects = keep(
      Rejects.unionAll(
        Seq(
          worksNotInEr,
          apNoMention,
          apNoWork,
          apNoMentionNoWork,
          apNoWorkNode,
          apNoResearcherNode,
          wtNoWork,
          wtNoWorkNode,
          wtNoTopic,
          afNoMention,
          afNoResearcher,
          afNoInstitution
        )
      )
    )

    recordCounts(report, mentionNodes, researchers, works, authored, venues, topics, institutions)
    report.count("job1.workTopic.rows", workTopic.count())
    report.count("job1.affiliations.rows", affiliations.count())
    rejects
      .groupBy("stage", "reason")
      .count()
      .collect() // bounded: one row per (stage, reason), under 20 groups
      .foreach { r =>
        report.count("job1.rejects." + r.getString(0) + "." + r.getString(1), r.getLong(2))
      }
    report.invariant(
      "job1.authored.endpointsMissing",
      apWorkMissing.count() + apResearcherMissing.count()
    )
    report.count("job1.rejects.total", rejects.count())

    CanonicalTables(
      mentionNodes,
      workMap,
      researchers,
      works,
      workOversize,
      authored,
      venues,
      topics,
      institutions,
      workTopic,
      affiliations,
      rejects
    )
  }

  private def recordCounts(
      report: RunReport,
      mentionNodes: DataFrame,
      researchers: DataFrame,
      works: DataFrame,
      authored: DataFrame,
      venues: DataFrame,
      topics: DataFrame,
      institutions: DataFrame
  ): Unit = {
    report.count("job1.mentions", mentionNodes.count())
    val byResolved = researchers.groupBy("resolved").count().collect() // bounded: 2 rows
    val resolvedCount = byResolved.filter(_.getBoolean(0)).map(_.getLong(1)).sum
    val unresolvedCount = byResolved.filterNot(_.getBoolean(0)).map(_.getLong(1)).sum
    report.count("job1.researchers.resolved", resolvedCount)
    report.count("job1.researchers.unresolved", unresolvedCount)
    report.count("job1.works", works.count())
    report.count("job1.works.withoutYear", works.filter(col("year").isNull).count())
    report.count("job1.works.yearConflict", works.filter(col("yearConflict")).count())
    report.count("job1.authored", authored.count())
    report.count("job1.venues", venues.count())
    report.count("job1.topics", topics.count())
    report.count("job1.institutions", institutions.count())
  }
}
