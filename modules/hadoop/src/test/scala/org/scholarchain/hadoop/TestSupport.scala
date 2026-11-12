package org.scholarchain.hadoop

import java.io.{BufferedReader, File, InputStreamReader}
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}
import java.util.zip.GZIPInputStream
import org.apache.hadoop.conf.Configuration
import org.scholarchain.core.{DatasetSnapshot, SourceType, StableIds}
import scala.jdk.CollectionConverters.*

/** Helpers for local MapReduce tests: samples from the repository, a LocalJobRunner configuration,
  * and readers for the gzip JSON-lines output.
  */
object TestSupport {

  /** The repository root: the nearest parent that holds `datasets/samples`. */
  lazy val repoRoot: Path = {
    var p = Paths.get(System.getProperty("user.dir")).toAbsolutePath
    while (p != null && !Files.isDirectory(p.resolve("datasets").resolve("samples")))
      p = p.getParent
    require(p != null, "repository root with datasets/samples not found from user.dir")
    p
  }

  def sample(relative: String): Path =
    repoRoot.resolve("datasets").resolve("samples").resolve(relative)

  val DblpRealSample: String = "dblp/dblp_real_sample.xml"
  val DblpSyntheticSample: String = "dblp/dblp_synthetic_sample.xml"

  def tempDir(prefix: String): Path = Files.createTempDirectory("scholarchain-hadoop-" + prefix)

  /** A LocalJobRunner configuration that keeps all scratch files under `scratch`. */
  def localConf(scratch: Path): Configuration = {
    val c = new Configuration()
    c.set("fs.defaultFS", "file:///")
    c.set("mapreduce.framework.name", "local")
    c.set("hadoop.tmp.dir", scratch.resolve("hadoop-tmp").toString)
    c.set("mapreduce.cluster.local.dir", scratch.resolve("local").toString)
    c.setInt("mapreduce.local.map.tasks.maximum", 1)
    c.setBoolean("mapreduce.fileoutputcommitter.cleanup.skipped", true)
    c
  }

  val Commit = "0123456789abcdef0123456789abcdef01234567"
  val ConfigHash = "sha256:" + "a" * 64

  def runId(stage: String, attempt: Int = 1): String =
    StableIds.runId(
      Commit,
      ConfigHash,
      stage,
      attempt,
      List(DatasetSnapshot(SourceType.Dblp, "dblp.xml.2026-11-01"))
    )

  def params(
      out: Path,
      stage: String = "test",
      attempt: Int = 1,
      maxTeam: Int = 50,
      maxBlock: Int = 1000,
      reducers: Int = 2
  ): JobParams =
    JobParams(
      "dblp.xml.2026-11-01",
      runId(stage, attempt),
      maxTeam,
      maxBlock,
      reducers,
      out.toString,
      Map(
        // J01 has no fallback (P4-3): the tests give the dump's manifest label
        "dblp" -> "dblp.xml.2026-11-01",
        "openalex" -> "openalex.sample.2026-11-11",
        "crossref" -> "crossref.sample.2026-11-11",
        "orcid" -> "orcid.sample.2026-11-11"
      )
    )

  /** All part files below `<outputPath>/<dir>`, as lines. Empty when the directory is absent. */
  def lines(outputPath: String, dir: String): List[String] = {
    val root = new File(outputPath, dir)
    if (!root.isDirectory) Nil
    else
      root
        .listFiles()
        .toList
        .filter(f => f.getName.startsWith("part-") && f.getName.endsWith(".gz"))
        .sortBy(_.getName)
        .flatMap(readGz)
  }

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

  /** The reject sub-directories that exist below the output path. */
  def rejectReasons(outputPath: String): List[String] = {
    val root = new File(outputPath, "rejects")
    if (!root.isDirectory) Nil else root.list().toList.sorted
  }

  def write(path: Path, text: String): Path = {
    Files.createDirectories(path.getParent)
    Files.write(path, text.getBytes(StandardCharsets.ISO_8859_1))
    path
  }

  def writeBytes(path: Path, bytes: Array[Byte]): Path = {
    Files.createDirectories(path.getParent)
    Files.write(path, bytes)
    path
  }

  def read(path: Path): String = new String(Files.readAllBytes(path), StandardCharsets.ISO_8859_1)

  /** A DBLP document with the dump's declaration and DOCTYPE around the records. */
  def dblpDocument(records: String*): String =
    "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>\n" +
      "<!DOCTYPE dblp SYSTEM \"dblp-2023-06-28.dtd\">\n<dblp>\n" +
      records.mkString("\n") + "\n</dblp>\n"
}
