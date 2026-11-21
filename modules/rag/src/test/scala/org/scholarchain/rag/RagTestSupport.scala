package org.scholarchain.rag

import org.scholarchain.core.{ConfigLoader, ScholarChainConfig}
import org.scholarchain.storage.{SemanticUnit, SemanticUnitRecord}

import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Paths}
import java.security.MessageDigest
import scala.jdk.CollectionConverters._

/** Test configuration: placeholder names only. The embedding model and its default settings come
  * from the defaults file, the dimension is 4 so that fake vectors are small. The process
  * environment is never read: the map below is the whole environment.
  */
object RagTestConfig {
  val env: Map[String, String] = Map(
    "SCHOLARCHAIN_AWS_REGION" -> "test-region-1",
    "SCHOLARCHAIN_BUCKET_RAW" -> "test-raw-bucket",
    "SCHOLARCHAIN_BUCKET_CURATED" -> "test-curated-bucket",
    "SCHOLARCHAIN_BUCKET_GRAPH" -> "test-graph-bucket",
    "SCHOLARCHAIN_BUCKET_RAG" -> "test-rag-bucket",
    "SCHOLARCHAIN_BUCKET_ARTIFACTS" -> "test-artifacts-bucket",
    "SCHOLARCHAIN_BUCKET_LOGS" -> "test-logs-bucket",
    "SCHOLARCHAIN_BUCKET_REPORTS" -> "test-reports-bucket",
    "SCHOLARCHAIN_VECTOR_BUCKET" -> "test-vector-bucket",
    "SCHOLARCHAIN_TABLE_PREFIX" -> "test-prefix",
    "SCHOLARCHAIN_NEPTUNE_ENDPOINT" -> "neptune.test.invalid",
    "SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN" -> "arn:aws:iam::000000000000:role/test-load-role",
    "SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID" -> "test-synthesis-model",
    "SCHOLARCHAIN_ANTHROPIC_SECRET_ID" -> "test/anthropic-secret-id",
    "SCHOLARCHAIN_EMBEDDING_DIMENSION" -> "4",
    "SCHOLARCHAIN_VOYAGE_SECRET_ID" -> "test/voyage-secret-id"
  )

  lazy val cfg: ScholarChainConfig = ConfigLoader.load(env) match {
    case Right(c) => c
    case Left(es) => throw new IllegalStateException(es.mkString("; "))
  }

  /** The same configuration with the default dimension (1024) and so the real model version
    * `voyage-4-lite@1024:float:v1`, as the recorded fixture vectors have.
    */
  lazy val defaultDimensionCfg: ScholarChainConfig =
    ConfigLoader.load(env - "SCHOLARCHAIN_EMBEDDING_DIMENSION") match {
      case Right(c) => c
      case Left(es) => throw new IllegalStateException(es.mkString("; "))
    }
}

object RagFiles {

  /** The repository root: the nearest parent of the working directory that holds `build.sbt`. */
  lazy val repoRoot: File = {
    var d = new File(System.getProperty("user.dir")).getAbsoluteFile
    while (d != null && !new File(d, "build.sbt").exists()) d = d.getParentFile
    if (d == null)
      throw new IllegalStateException("build.sbt not found above the working directory")
    d
  }

  /** The object itself. `Value.obj` gives its map, and converting that back makes a COPY, so an
    * edit through it is lost.
    */
  def asObj(v: ujson.Value): ujson.Obj = v match {
    case o: ujson.Obj => o
    case _            => throw new IllegalArgumentException("not a JSON object")
  }

  /** A deep copy that can be edited. */
  def editable(v: ujson.Value): ujson.Obj = asObj(ujson.read(ujson.write(v)))

  def lines(path: java.nio.file.Path): List[String] =
    Files.readAllLines(path, StandardCharsets.UTF_8).asScala.toList.filter(_.trim.nonEmpty)

  def resourceBytes(name: String): Array[Byte] = {
    val in = getClass.getResourceAsStream(name)
    require(in != null, "missing test resource " + name)
    try in.readAllBytes()
    finally in.close()
  }

  def sha256(bytes: Array[Byte]): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).map(b => f"${b & 0xff}%02x").mkString

  lazy val fixtureLines: List[String] =
    new String(resourceBytes("/fixture/units.jsonl"), StandardCharsets.UTF_8).linesIterator
      .filter(_.trim.nonEmpty)
      .toList

  lazy val fixture: List[SemanticUnitRecord] = fixtureLines.map(SemanticUnit.parseRecord(_))

  def ofType(t: String): List[SemanticUnitRecord] = fixture.filter(_.unit.documentType == t)

  val RealUnitsDir: String =
    "modules/spark/target/w3-r4/out/run=sc-run-v1-08187dc437c8d6af50d513c6b44ed4368472efc7430096fbfdc45703cf718231/export/semantic-units"
}

/** Checks of rendered text against its unit. */
object TextChecks {

  private def strings(v: ujson.Value): List[String] = v match {
    case ujson.Str(s) => List(s)
    case o: ujson.Obj => o.value.values.toList.flatMap(strings)
    case a: ujson.Arr => a.value.toList.flatMap(strings)
    case _            => Nil
  }

  private def numbers(v: ujson.Value): List[Double] = v match {
    case ujson.Num(d) => List(d)
    case o: ujson.Obj => o.value.values.toList.flatMap(numbers)
    case a: ujson.Arr => a.value.toList.flatMap(numbers)
    case _            => Nil
  }

  private val Digits = "\\d+".r

  /** Every string value of the unit: IDs, names, titles, the run ID, the window. */
  def unitStrings(rec: SemanticUnitRecord): List[String] =
    strings(rec.fields) ++ List(rec.unit.entityId, rec.unit.window) ++ rec.runId.toList

  /** The digit runs of `text` that are in no way a number of the unit. A digit run is allowed when
    * it is a digit run of a string in the unit (an ID, a name, the run ID), or of a number of the
    * unit as written by the template (whole, or rounded to three decimals), or of the number as the
    * JSON writes it.
    */
  def unexplainedDigitRuns(rec: SemanticUnitRecord, text: String): List[String] = {
    val fromStrings = unitStrings(rec).flatMap(s => Digits.findAllIn(s).toList)
    val nums = numbers(rec.fields) ++ rec.unit.filterable.values.collect {
      case org.scholarchain.storage.MetaValue.Whole(n) => n.toDouble
    }
    val fromNumbers = nums.flatMap { d =>
      Digits.findAllIn(TemplateKit.fmt(d)).toList ++ Digits
        .findAllIn(ujson.write(ujson.Num(d)))
        .toList
    }
    val allowed = (fromStrings ++ fromNumbers).toSet
    Digits.findAllIn(text).toList.filterNot(allowed.contains)
  }
}
