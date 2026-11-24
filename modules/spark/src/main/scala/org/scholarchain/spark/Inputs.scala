package org.scholarchain.spark

import org.apache.hadoop.fs.Path
import org.apache.spark.sql.types._
import org.apache.spark.sql.{DataFrame, Row, SparkSession}
import org.scholarchain.core.Hashing

import java.nio.charset.StandardCharsets

/** Explicit Spark schemas of the S1 inputs. Each one lists the fields of a core record in wire
  * order (HandoffRecords.scala, Records.scala), with Option fields nullable. Schema inference is
  * never used. `SchemasSpec` checks every schema against the JSON that the core record writes, so a
  * field renamed in core fails a test here.
  */
object Schemas {
  private def s(n: String): StructField = StructField(n, StringType, nullable = true)
  private def i(n: String): StructField = StructField(n, IntegerType, nullable = true)
  private def d(n: String): StructField = StructField(n, DoubleType, nullable = true)
  private def strings(n: String): StructField =
    StructField(n, ArrayType(StringType, containsNull = true), nullable = true)

  /** Provenance of core (Records.scala). */
  val provenance: StructType = StructType(
    Seq(
      s("sourceDataset"),
      s("snapshot"),
      s("sourceRecordId"),
      s("runId"),
      s("policyVersion"),
      i("schemaVersion")
    )
  )

  private val prov: StructField = StructField("provenance", provenance, nullable = true)

  /** WorkRecord. */
  val works: StructType = StructType(
    Seq(
      i("schemaVersion"),
      s("workId"),
      s("title"),
      i("year"),
      s("venueId"),
      s("workType"),
      strings("externalIds"),
      prov
    )
  )

  /** AuthorMention. */
  val authorMentions: StructType = StructType(
    Seq(
      i("schemaVersion"),
      s("mentionId"),
      s("workId"),
      i("position"),
      s("rawName"),
      s("normalizedName"),
      strings("externalIds"),
      s("affiliation"),
      prov
    )
  )

  /** AuthorPaperRecord. */
  val authorPapers: StructType = StructType(
    Seq(
      i("schemaVersion"),
      s("mentionId"),
      s("workId"),
      i("position"),
      i("teamSize"),
      i("year"),
      s("venueId"),
      s("normalizedName"),
      prov
    )
  )

  /** CoauthorPairCandidate (mention IDs in researcherA and researcherB at this stage). */
  val pairCandidates: StructType = StructType(
    Seq(
      i("schemaVersion"),
      s("researcherA"),
      s("researcherB"),
      s("workId"),
      i("year"),
      i("positionA"),
      i("positionB"),
      prov
    )
  )

  /** CanonicalResearcher. */
  val researchers: StructType = StructType(
    Seq(
      i("schemaVersion"),
      s("researcherId"),
      s("displayName"),
      strings("externalIds"),
      strings("nameVariants"),
      prov
    )
  )

  /** Venue. */
  val venues: StructType =
    StructType(Seq(i("schemaVersion"), s("venueId"), s("name"), s("venueType"), prov))

  /** Institution. */
  val institutions: StructType =
    StructType(Seq(i("schemaVersion"), s("institutionId"), s("name"), s("country"), prov))

  /** Topic. */
  val topics: StructType = StructType(Seq(i("schemaVersion"), s("topicId"), s("label"), prov))

  /** WorkTopicLink. */
  val workTopicLinks: StructType =
    StructType(Seq(i("schemaVersion"), s("workId"), s("topicId"), d("score"), prov))

  /** AffiliationLink. */
  val affiliationLinks: StructType =
    StructType(Seq(i("schemaVersion"), s("subjectId"), s("workId"), s("institutionId"), prov))

  /** EntityAssignment (Phase 5 `assignments/`). */
  val assignments: StructType = StructType(
    Seq(
      i("schemaVersion"),
      s("entityId"),
      s("canonicalId"),
      s("matchPath"),
      i("clusterSize"),
      strings("decisionIds"),
      strings("reasons"),
      s("policyVersion"),
      prov
    )
  )
}

/** The input tables of the run, read with explicit schemas. `works` and the pair inputs are
  * partitioned by `partition_year=` on disk: the partition column is dropped here because the
  * record's own `year` field is the source of truth.
  */
final case class SparkInputs(
    works: DataFrame,
    authorMentions: DataFrame,
    authorPapers: DataFrame,
    pairCandidates: DataFrame,
    researchers: DataFrame,
    venues: DataFrame,
    institutions: DataFrame,
    topics: DataFrame,
    workTopicLinks: DataFrame,
    affiliationLinks: DataFrame,
    assignments: DataFrame
)

object Inputs {

  /** J09 subdirectory names (the export's `_export-manifest.json` lists them). */
  object J09 {
    val Works = "works"
    val AuthorMentions = "author-mentions"
    val AuthorPapers = "author-papers"
    val Pairs = "coauthor-pair-candidates"
    val PairsOversize = "coauthor-pair-candidates-oversize"
    val Researchers = "researchers"
    val Venues = "venues"
    val Institutions = "institutions"
    val Topics = "topics"
    val WorkTopicLinks = "work-topic-links"
    val AffiliationLinks = "affiliation-links"
  }

  private def dir(base: String, name: String): String =
    base.reverse.dropWhile(_ == '/').reverse + "/" + name

  /** Reads one dataset with an explicit schema. FAILFAST: a malformed line fails the job instead of
    * vanishing. Only the schema's own columns are kept, which drops `partition_year`.
    */
  def read(spark: SparkSession, path: String, schema: StructType): DataFrame =
    spark.read
      .schema(schema)
      .option("mode", "FAILFAST")
      .json(path)
      .select(schema.fieldNames.map(org.apache.spark.sql.functions.col): _*)

  /** Records per dataset, from the J09 `_export-manifest.json` (`datasets[].dataset` and
    * `datasets[].records`). A few KB, read once more here because `identity` keeps only hashes.
    */
  def exportRecordCounts(spark: SparkSession, j09Dir: String): Map[String, Long] = {
    val uri = dir(j09Dir, "_export-manifest.json")
    val export = ujson.read(readSmallText(spark, uri))
    export.obj
      .get("datasets")
      .collect { case a: ujson.Arr => a.value.toList }
      .getOrElse(
        throw new IllegalArgumentException("the J09 export manifest has no datasets list: " + uri)
      )
      .map { e =>
        val name = e.obj.get("dataset").collect { case ujson.Str(n) => n }.getOrElse {
          throw new IllegalArgumentException("a datasets entry has no dataset name in " + uri)
        }
        val records = e.obj.get("records").collect { case ujson.Num(n) => n.toLong }.getOrElse {
          throw new IllegalArgumentException("dataset " + name + " has no records count in " + uri)
        }
        name -> records
      }
      .toMap
  }

  private def emptyFrame(spark: SparkSession, schema: StructType): DataFrame =
    spark.createDataFrame(spark.sparkContext.emptyRDD[Row], schema)

  def load(spark: SparkSession, j09Dir: String, erDir: String, params: JobParams): SparkInputs = {
    val counts = exportRecordCounts(spark, j09Dir)
    // The manifest decides. On EMR, Hadoop writes no directory for an empty output, so a dataset
    // with records 0 is an empty frame with its schema and its path is not read, whether or not a
    // directory exists: the manifest is the one source of truth for what the export wrote, so the
    // same run behaves the same on S3 (no directory) and on a local disk (empty part file). A
    // dataset with records > 0 is read, so a missing path stays an error naming the path. A
    // dataset the manifest does not list is an error, never assumed empty.
    def j(name: String, schema: StructType): DataFrame =
      counts.get(name) match {
        case Some(0L) => emptyFrame(spark, schema)
        case Some(_)  => read(spark, dir(j09Dir, name), schema)
        case None     =>
          throw new IllegalArgumentException(
            "dataset " + name + " is not listed in the J09 export manifest " +
              dir(j09Dir, "_export-manifest.json")
          )
      }
    val pairs = j(J09.Pairs, Schemas.pairCandidates)
    SparkInputs(
      works = j(J09.Works, Schemas.works),
      authorMentions = j(J09.AuthorMentions, Schemas.authorMentions),
      authorPapers = j(J09.AuthorPapers, Schemas.authorPapers),
      pairCandidates =
        if (params.includeOversizePairs)
          pairs.unionByName(j(J09.PairsOversize, Schemas.pairCandidates))
        else pairs,
      researchers = j(J09.Researchers, Schemas.researchers),
      venues = j(J09.Venues, Schemas.venues),
      institutions = j(J09.Institutions, Schemas.institutions),
      topics = j(J09.Topics, Schemas.topics),
      workTopicLinks = j(J09.WorkTopicLinks, Schemas.workTopicLinks),
      affiliationLinks = j(J09.AffiliationLinks, Schemas.affiliationLinks),
      assignments = read(spark, dir(erDir, "assignments"), Schemas.assignments)
    )
  }

  /** Reads a small text file (a manifest). Bounded: manifests are a few KB. */
  def readSmallText(spark: SparkSession, uri: String): String = {
    val p = new Path(uri)
    val fs = p.getFileSystem(spark.sparkContext.hadoopConfiguration)
    val in = fs.open(p)
    try scala.io.Source.fromInputStream(in, StandardCharsets.UTF_8.name()).mkString
    finally in.close()
  }

  /** The S1 identities: J09 export manifest (run ID, sha256), ER `summary.json` (run ID, policy
    * version, adjudication cache sha256; P5-24 N1).
    */
  def identity(spark: SparkSession, j09Dir: String, erDir: String): InputIdentity = {
    val exportText = readSmallText(spark, dir(j09Dir, "_export-manifest.json"))
    val export = ujson.read(exportText)
    val summaryText = readSmallText(spark, dir(erDir, "summary.json"))
    val summary = ujson.read(summaryText)
    val summaryUri = dir(erDir, "summary.json")
    // ER writes {"used": false} with no path and no sha256 when it ran without --adjudications.
    // "No cache" is recorded as the empty string in both fields: the run ID hashes it as an empty
    // part (distinct from any 64-hex sha256), and Neptune reads an empty CSV cell as no property.
    // used=true needs both fields; anything else is an error naming the file.
    val cacheObj = summary.obj.get("adjudicationCache").collect { case o: ujson.Obj => o }
    val (cacheSha256, cachePath) = cacheObj.flatMap(_.value.get("used")) match {
      case Some(ujson.False) => ("", "")
      case Some(ujson.True)  =>
        def field(name: String): String =
          cacheObj
            .flatMap(_.value.get(name))
            .collect { case ujson.Str(s) if s.nonEmpty => s }
            .getOrElse(
              throw new IllegalArgumentException(
                "adjudicationCache.used is true but " + name + " is missing in " + summaryUri
              )
            )
        (field("sha256"), field("path"))
      case _ =>
        throw new IllegalArgumentException(
          "adjudicationCache.used is missing or not a boolean in " + summaryUri
        )
    }
    val snapshot = export.obj
      .get("snapshot")
      .collect { case ujson.Str(s) if s.nonEmpty => s }
      .getOrElse(
        throw new IllegalArgumentException(
          "the J09 export manifest has no snapshot: " + dir(j09Dir, "_export-manifest.json")
        )
      )
    InputIdentity(
      j09Dir = j09Dir,
      j09RunId = export("runId").str,
      j09ExportManifestSha256 = Hashing.contentHash(exportText),
      erDir = erDir,
      erRunId = summary("runId").str,
      erPolicyVersion = summary("policyVersion").str,
      adjudicationCacheSha256 = cacheSha256,
      adjudicationCachePath = cachePath,
      datasetSnapshot = snapshot
    )
  }
}
