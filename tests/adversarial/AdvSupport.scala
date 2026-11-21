package org.scholarchain.tests

import java.io.{BufferedReader, File, InputStreamReader}
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.util.zip.GZIPInputStream
import org.apache.hadoop.conf.Configuration
import org.scholarchain.core.{
  AuthorPaperRecord,
  ConfigLoader,
  DatasetSnapshot,
  ExactIdentifierGroup,
  HadoopConfig,
  IdentifierIndexEntry,
  MentionTeam,
  OversizeGroupMember,
  SourceRecordDetails,
  SourceType,
  StableIds,
  Validator,
  Wire
}
import org.scholarchain.hadoop.{
  CoauthorPairExpansionJob,
  DblpExtractJob,
  JobParams,
  JobResult,
  PublicationTeamJob
}
import scala.jdk.CollectionConverters.*

/** One cross-module suite at a time. sbt runs the suites of a project in parallel inside one JVM
  * whose default heap is 1 GiB, and every suite here starts real MapReduce jobs. Serializing them
  * keeps the peak heap of `sbt check` bounded (a failure of memory looked like "job failed: NA").
  */
object SuiteGate {
  private val permit = new java.util.concurrent.Semaphore(1)
  def acquire(): Unit = permit.acquire()
  def release(): Unit = permit.release()
}

trait SerialSuite extends munit.FunSuite {
  override def beforeAll(): Unit = {
    SuiteGate.acquire()
    super.beforeAll()
  }
  override def afterAll(): Unit =
    try super.afterAll()
    finally SuiteGate.release()
}

/** Shared helpers of the cross-module tests (test-engineer, directory tests). Everything runs on
  * Hadoop's LocalJobRunner over fixtures generated into temporary directories. Nothing reads the
  * process environment, the network or AWS: configuration is built by core's `ConfigLoader` from an
  * injected map of obviously fake values.
  */
object AdvSupport {

  val Snapshot: String = "dblp.xml.2026-11-01"

  /** P4-3: the snapshot label of every synthetic adversarial DBLP fixture given to J01. It is a
    * clearly labelled test label, not a manifest label.
    */
  val DblpFixtureLabel: String = "dblp-adversarial-fixture.test"

  /** P4-3: the manifest labels of the committed samples, verbatim from
    * `datasets/dataset-manifest.yaml` (`sample_snapshot_labels`).
    */
  val DblpRealSampleLabel: String = "dblp-real-sample.2026-11-11"
  val DblpSyntheticSampleLabel: String = "dblp-synthetic-sample.2026-11-11"

  val Commit: String = "0123456789abcdef0123456789abcdef01234567"
  val ConfigHash: String = "sha256:" + "a" * 64

  /** Fake values for every required key. They never name a real bucket, endpoint or model. */
  val FakeEnv: Map[String, String] = Map(
    "SCHOLARCHAIN_AWS_REGION" -> "test-region-1",
    "SCHOLARCHAIN_BUCKET_RAW" -> "test-bucket-raw",
    "SCHOLARCHAIN_BUCKET_CURATED" -> "test-bucket-curated",
    "SCHOLARCHAIN_BUCKET_GRAPH" -> "test-bucket-graph",
    "SCHOLARCHAIN_BUCKET_RAG" -> "test-bucket-rag",
    "SCHOLARCHAIN_BUCKET_ARTIFACTS" -> "test-bucket-artifacts",
    "SCHOLARCHAIN_BUCKET_LOGS" -> "test-bucket-logs",
    "SCHOLARCHAIN_BUCKET_REPORTS" -> "test-bucket-reports",
    "SCHOLARCHAIN_VECTOR_BUCKET" -> "test-vector-bucket",
    "SCHOLARCHAIN_TABLE_PREFIX" -> "test-table-prefix",
    "SCHOLARCHAIN_NEPTUNE_ENDPOINT" -> "neptune.test.invalid",
    "SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN" -> "arn:aws:iam::000000000000:role/test-neptune-load",
    "SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID" -> "test-synthesis-model",
    "SCHOLARCHAIN_LLM_ADJUDICATION_MODEL_ID" -> "test-adjudication-model",
    "SCHOLARCHAIN_ANTHROPIC_SECRET_ID" -> "test/anthropic-secret-id",
    "SCHOLARCHAIN_EMBEDDING_MODEL_ID" -> "test-embedding-model",
    "SCHOLARCHAIN_EMBEDDING_DIMENSION" -> "8",
    "SCHOLARCHAIN_VOYAGE_SECRET_ID" -> "test/voyage-secret-id"
  )

  /** The `hadoop` section of core's configuration with optional environment overrides. */
  def hadoopConfig(overrides: Map[String, String] = Map.empty): HadoopConfig =
    ConfigLoader.load(FakeEnv ++ overrides) match {
      case Right(c) => c.hadoop
      case Left(es) => throw new AssertionError("configuration did not load: " + es)
    }

  def capEnv(maxTeam: Int, maxBlock: Int = 1000, reducers: Int = 2): Map[String, String] =
    Map(
      "SCHOLARCHAIN_HADOOP_MAX_TEAM_SIZE" -> maxTeam.toString,
      "SCHOLARCHAIN_HADOOP_MAX_BLOCK_SIZE" -> maxBlock.toString,
      "SCHOLARCHAIN_HADOOP_NUM_REDUCERS" -> reducers.toString
    )

  def runId(stage: String, attempt: Int): String =
    StableIds.runId(
      Commit,
      ConfigHash,
      stage,
      attempt,
      List(DatasetSnapshot(SourceType.Dblp, Snapshot))
    )

  /** Job parameters whose caps and reducer count come from `HadoopConfig` (never from literals). */
  def params(
      scratch: Path,
      stage: String,
      attempt: Int = 1,
      maxTeam: Int = 50,
      maxBlock: Int = 1000,
      reducers: Int = 2
  ): JobParams =
    JobParams.fromHadoopConfig(
      hadoopConfig(capEnv(maxTeam, maxBlock, reducers)),
      scratch.resolve("out").toString,
      Snapshot,
      runId(stage, attempt),
      Map(
        "dblp" -> DblpFixtureLabel,
        "openalex" -> "openalex-api.2026-11-11",
        "crossref" -> "crossref-api.2026-11-11",
        "orcid" -> "orcid-public-api-v3.0.2026-11-11"
      )
    )

  def tempDir(prefix: String): Path = Files.createTempDirectory("scholarchain-adv-" + prefix)

  /** A LocalJobRunner configuration that keeps scratch files under `scratch`. */
  def localConf(scratch: Path): Configuration = {
    val c = new Configuration()
    c.set("fs.defaultFS", "file:///")
    c.set("mapreduce.framework.name", "local")
    c.set("hadoop.tmp.dir", scratch.resolve("hadoop-tmp").toString)
    c.set("mapreduce.cluster.local.dir", scratch.resolve("local").toString)
    c.setInt("mapreduce.local.map.tasks.maximum", 1)
    // Hadoop's default map sort buffer is 100 MB per map task. Test suites run in parallel inside
    // one sbt JVM, so a small buffer keeps the heap bounded (more spills, same results).
    c.setInt("mapreduce.task.io.sort.mb", 8)
    c.setBoolean("mapreduce.fileoutputcommitter.cleanup.skipped", true)
    c
  }

  // ----- files -------------------------------------------------------------------------------

  def writeBytes(path: Path, bytes: Array[Byte]): Path = {
    Files.createDirectories(path.getParent)
    Files.write(path, bytes)
    path
  }

  /** Writes `text` as ISO-8859-1, like the DBLP dump. Characters above U+00FF must be entities. */
  def writeLatin1(path: Path, text: String): Path =
    writeBytes(path, text.getBytes(StandardCharsets.ISO_8859_1))

  def writeUtf8(path: Path, text: String): Path =
    writeBytes(path, text.getBytes(StandardCharsets.UTF_8))

  val Header: String =
    "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>\n" +
      "<!DOCTYPE dblp SYSTEM \"dblp-2023-06-28.dtd\">\n<dblp>\n"

  def dblpDocument(records: String*): String = Header + records.mkString("\n") + "\n</dblp>\n"

  /** A small, valid inproceedings record. `authors` are XML snippets (name or name with attributes
    * are written by the caller through [[author]]).
    */
  def inproc(
      key: String,
      authors: Seq[String],
      title: String = "A Title",
      year: Option[String] = Some("2020"),
      booktitle: Option[String] = Some("ADV"),
      mdate: String = "2024-01-01",
      extra: String = ""
  ): String =
    "<inproceedings mdate=\"" + mdate + "\" key=\"" + key + "\">" +
      authors.map(a => "<author>" + a + "</author>").mkString +
      "<title>" + title + "</title>" +
      booktitle.map(b => "<booktitle>" + b + "</booktitle>").getOrElse("") +
      year.map(y => "<year>" + y + "</year>").getOrElse("") + extra + "</inproceedings>"

  // ----- reading outputs ---------------------------------------------------------------------

  def readGz(f: File): List[String] = {
    val r = new BufferedReader(
      new InputStreamReader(
        new GZIPInputStream(Files.newInputStream(f.toPath)),
        StandardCharsets.UTF_8
      )
    )
    try r.lines().iterator().asScala.toList
    finally r.close()
  }

  /** All lines of all `part-*.gz` files below `<out>/<dir>`; empty when the directory is absent. */
  def lines(out: String, dir: String): List[String] = {
    val root = new File(out, dir)
    if (!root.isDirectory) Nil
    else
      root
        .listFiles()
        .toList
        .filter(f => f.getName.startsWith("part-") && f.getName.endsWith(".gz"))
        .sortBy(_.getName)
        .flatMap(readGz)
  }

  def lines(r: JobResult, dir: String): List[String] = lines(r.outputPath, dir)

  def rejectReasons(r: JobResult): List[String] = {
    val root = new File(r.outputPath, "rejects")
    if (!root.isDirectory) Nil else root.list().toList.sorted
  }

  /** The source record ID of a reject line, whether uPickle wrote the Option as a string or a list.
    */
  def srcId(v: ujson.Value): List[String] = v("sourceRecordId") match {
    case ujson.Str(s) => List(s)
    case a: ujson.Arr => a.value.toList.map(_.str)
    case _            => Nil
  }

  def rejects(r: JobResult, reason: String): List[ujson.Value] =
    lines(r, "rejects/" + reason).map(ujson.read(_))

  /** Typed, validated read through core's wire format. */
  def read[T](r: JobResult, dir: String)(implicit
      rd: upickle.default.Reader[T],
      v: Validator[T]
  ): List[T] =
    lines(r, dir).map(l =>
      Wire.read[T](l).fold(e => throw new AssertionError(e.toString + l), identity)
    )

  /** Output lines with the run ID masked, sorted: for comparing two runs. */
  def masked(r: JobResult, runId: String, dir: String): List[String] =
    lines(r, dir).map(_.replace(runId, "RUN")).sorted

  /** The output sub-directories (everything except `rejects`) that exist below a job output. */
  def dirs(r: JobResult): List[String] = {
    val root = new File(r.outputPath)
    val top = root.list().toList.filter(n => new File(root, n).isDirectory).sorted
    val rej = rejectReasons(r).map("rejects/" + _)
    top.filterNot(_ == "rejects") ++ rej
  }

  // ----- job chains --------------------------------------------------------------------------

  final case class Chain(j01: JobResult, j07: JobResult, j08: JobResult, params: JobParams)

  def ok(r: JobResult): JobResult = {
    if (!r.success) throw new AssertionError(r.job + " failed: " + r.diagnostics)
    r
  }

  /** J01, then J07 over its works and mentions, then J08 over the teams. */
  def chain(base: Path, inputs: Seq[String], p: JobParams, conf: Configuration): Chain = {
    val j01 = ok(
      DblpExtractJob.run(conf, p, inputs, inputLabels = inputs.map(_ => DblpFixtureLabel))
    )
    val j07 = ok(
      PublicationTeamJob.run(
        conf,
        p,
        List(j01.outputPath + "works"),
        List(j01.outputPath + "author-mentions")
      )
    )
    val j08 = ok(CoauthorPairExpansionJob.run(conf, p, List(j07.outputPath + "publication-teams")))
    Chain(j01, j07, j08, p)
  }

  // ----- typed access to Hadoop handoff outputs: core records read with core's reader and ------
  // validator (Wire.read), so drift of the Hadoop output from the core contract fails the tests.

  object Out {
    def str(v: ujson.Value, f: String): String = v(f).str
    def strs(v: ujson.Value, f: String): List[String] = v(f).arr.map(_.str).toList

    /** J07 `publication-teams`: workId, teamSize, oversize, members[{position, mentionId,
      * rawName}].
      */
    final case class Team(
        workId: String,
        teamSize: Int,
        oversize: Boolean,
        positions: List[Int],
        mentionIds: List[String],
        rawNames: List[String]
    )

    def teams(r: JobResult): List[Team] =
      read[MentionTeam](r, "publication-teams").map { t =>
        Team(
          t.workId,
          t.teamSize,
          t.oversize,
          t.members.map(_.position),
          t.members.map(_.mentionId),
          t.members.map(_.rawName)
        )
      }

    /** J04 `exact-matches` and `exact-conflicts`. */
    final case class Group(
        identifier: String,
        members: List[(String, String)],
        memberCount: Int,
        truncated: Boolean,
        sourceDatasets: List[String],
        conflictNamespaces: List[String]
    )

    def groups(r: JobResult, dir: String): List[Group] =
      read[ExactIdentifierGroup](r, dir).map { g =>
        Group(
          g.identifierKey,
          g.members.map(m => (m.entityKind.wire, m.entityId)),
          g.memberCount,
          g.truncated,
          g.sourceDatasets.map(_.wire),
          g.conflictNamespaces
        )
      }

    /** J04 `oversize-groups`: (identifierKey, entityKind, entityId). */
    def oversize(r: JobResult): List[(String, String, String)] =
      read[OversizeGroupMember](r, "oversize-groups").map(o =>
        (o.identifierKey, o.entityKind.wire, o.entityId)
      )

    /** J03 `identifier-index`: (identifierKey, entityKind, entityId). */
    def index(r: JobResult): List[(String, String, String)] =
      read[IdentifierIndexEntry](r, "identifier-index").map(e =>
        (e.identifierKey, e.entityKind.wire, e.entityId)
      )

    /** J07 `author-papers` as core records, validated. */
    def authorPapers(r: JobResult): List[AuthorPaperRecord] =
      read[AuthorPaperRecord](r, "author-papers")

    /** J01 `source-record-details` as core records, validated. */
    def details(r: JobResult): List[SourceRecordDetails] =
      read[SourceRecordDetails](r, "source-record-details")
  }
}
