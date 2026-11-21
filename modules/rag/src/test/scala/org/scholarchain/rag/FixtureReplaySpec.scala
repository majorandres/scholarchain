package org.scholarchain.rag

import org.scholarchain.core.ScholarChainConfig
import org.scholarchain.storage.{
  BackedVectorStore,
  ContentHash,
  EmbeddingResult,
  MetaValue,
  RetryPolicy,
  SemanticUnit,
  VectorIndexNames,
  VectorMetadata,
  VectorRecord,
  VectorValidator
}
import org.scholarchain.storage.fake.{FakeEmbeddingPort, InMemoryVectorBackend}

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}

/** The replay of the recorded fixture vectors (phase-08 V10). No network. */
object FixtureReplay {

  val VectorsFile: Path =
    new java.io.File(
      RagFiles.repoRoot,
      EmbedMain.DefaultFixtureDir + "/" + EmbedMain.DefaultVectorsFile
    ).toPath

  val HumanCommand: String =
    "sbt \"rag/runMain org.scholarchain.rag.EmbedMain record-fixture\" (with VOYAGE_API_KEY set, from the repository root)"

  /** The message of the failure when the recorded vectors are missing. */
  def missingMessage(path: Path): String =
    "FAILED: the recorded fixture vectors are not at " + path + ". The replay tests no longer " +
      "skip. The human records them once with the record-fixture command: " + HumanCommand

  /** Reads the recorded vectors. A missing file FAILS the test (finding 5); it is never a skip. */
  def load(path: Path): FixtureVectors = {
    if (!Files.exists(path)) throw new AssertionError(missingMessage(path))
    FixtureVectors.parse(Files.readAllBytes(path))
  }

  /** Replays `vectors` against the fixture. Returns the problems, empty when the recording is
    * current and every expectation holds, and the rank (1-based, 0 when beyond topK) of each
    * expected key.
    */
  def check(
      vectors: FixtureVectors,
      unitsBytes: Array[Byte],
      expectBytes: Array[Byte],
      cfg: ScholarChainConfig
  ): (List[String], List[(String, Int)]) = {
    val problems = scala.collection.mutable.ListBuffer.empty[String]
    if (vectors.unitsSha256 != ContentHash.sha256(unitsBytes))
      problems += "units.jsonl changed since the vectors were recorded (sha256 differs)"
    if (vectors.expectationsSha256 != ContentHash.sha256(expectBytes))
      problems += "expectations.json changed since the vectors were recorded (sha256 differs)"
    if (vectors.modelVersion != cfg.embedding.modelVersion)
      problems += "model version " + vectors.modelVersion + " is not " + cfg.embedding.modelVersion
    if (vectors.dimension != cfg.embedding.dimension)
      problems += "dimension " + vectors.dimension + " is not " + cfg.embedding.dimension
    if (vectors.totalTokens <= 0) problems += "the recorded token count is not positive"

    val recs = new String(unitsBytes, StandardCharsets.UTF_8).linesIterator
      .filter(_.trim.nonEmpty)
      .map(l => SemanticUnit.parseRecord(l))
      .toList
    val recorded = vectors.units.map(u => u.key -> u).toMap
    if (recorded.keySet != recs.map(_.unit.vectorKey).toSet)
      problems += "the recorded unit keys are not the fixture unit keys"
    val ix = cfg.storage.vectorIndexes
    val store = new BackedVectorStore(
      new InMemoryVectorBackend(),
      VectorIndexNames.all(ix),
      new VectorValidator(cfg.embedding.dimension),
      cfg.storage.batch.s3VectorsPut,
      cfg.storage.batch.getVectors,
      RetryPolicy(cfg.storage.retry),
      _ => false
    )
    recs.foreach { rec =>
      recorded.get(rec.unit.vectorKey).foreach { u =>
        Templates.renderer(rec) match {
          case Left(why) => problems += "unit does not render: " + why
          case Right(r)
              if ContentHash.sha256(r.text.getBytes(StandardCharsets.UTF_8)) != u.textHash =>
            problems += "rendered text of " + u.key + " differs from the recorded text hash"
          case Right(r) if r.templateVersion != u.templateVersion =>
            problems += "template version of " + u.key + " differs from the recorded one"
          case Right(_) => ()
        }
        val md = VectorMetadata(
          rec.unit.filterable ++ Map[String, MetaValue](
            VectorMetadata.EmbeddingModel -> MetaValue.Text(vectors.modelVersion),
            VectorMetadata.TemplateVersion -> MetaValue.Text(u.templateVersion)
          ),
          "s3://replay-bucket/" + u.textHash + ".txt",
          u.textHash
        )
        val res = store.put(u.index, List(VectorRecord(u.key, u.vector, md)), None)
        res.rejected.foreach(r => problems += "vector of " + r.key + " rejected: " + r.reason)
      }
    }

    val expect = ujson.read(new String(expectBytes, StandardCharsets.UTF_8)).obj
    val topK = expect("topK").num.toInt
    val queryVectors = vectors.queries.map(q => q.id -> q.vector).toMap
    val ranks = expect("queries").arr.toList.map(_.obj).map { q =>
      val id = q("id").str
      queryVectors.get(id) match {
        case None =>
          problems += "no recorded vector for query " + id
          id -> 0
        case Some(v) =>
          val keys = store.query(q("index").str, v, topK, None).map(_.key)
          val want = q("mustContainInTop3").str
          val rank = keys.indexOf(want) + 1
          if (rank == 0)
            problems += "query " + id + ": expected key is not in the top " + topK + " (got " + keys
              .mkString(", ") + ")"
          id -> rank
      }
    }
    (problems.toList, ranks)
  }
}

class FixtureReplaySpec extends munit.FunSuite {

  private lazy val unitsBytes = RagFiles.resourceBytes("/fixture/units.jsonl")
  private lazy val expectBytes = RagFiles.resourceBytes("/fixture/expectations.json")

  // ---------------------------------------------------------------- the real recording

  private def realFile(): FixtureVectors = FixtureReplay.load(FixtureReplay.VectorsFile)

  test("replay: a missing vectors file fails with a message that names record-fixture") {
    withTemp { dir =>
      val missing = dir.resolve("no-such-vectors.jsonl")
      val e = intercept[AssertionError](FixtureReplay.load(missing))
      assert(e.getMessage.contains("record-fixture"), e.getMessage)
      assert(e.getMessage.contains(missing.toString), e.getMessage)
      assert(e.getMessage.contains("FAILED"), e.getMessage)
    }
  }

  test("replay: an existing vectors file is read, not skipped") {
    withTemp { dir =>
      val v = record(dir, identity)
      assertEquals(FixtureReplay.load(dir.resolve("vectors.jsonl")), v)
    }
  }

  test("replay: the recorded fixture vectors answer every hand-written expectation in the top 3") {
    val v = realFile()
    val (problems, ranks) =
      FixtureReplay.check(v, unitsBytes, expectBytes, RagTestConfig.defaultDimensionCfg)
    println(
      "replay ranks (1 = best, 0 = missing): " + ranks
        .map { case (i, r) => i + "=" + r }
        .mkString(", ")
    )
    assertEquals(problems, Nil)
  }

  test("replay: the recording was made from the current units.jsonl and expectations.json") {
    val v = realFile()
    assertEquals(v.unitsSha256, ContentHash.sha256(unitsBytes))
    assertEquals(v.expectationsSha256, ContentHash.sha256(expectBytes))
  }

  test("replay: the recorded model version is the configured one") {
    val v = realFile()
    assertEquals(v.modelVersion, RagTestConfig.defaultDimensionCfg.embedding.modelVersion)
    assertEquals(v.dimension, RagTestConfig.defaultDimensionCfg.embedding.dimension)
  }

  // ---------------------------------------------------------------- the harness itself

  private val Key = "sentinel-replay-key-77aa"

  private def withTemp[A](f: Path => A): A = {
    val dir = Files.createTempDirectory("replay-")
    try f(dir)
    finally TestFiles.deleteTree(dir)
  }

  /** Records the fixture through `EmbedMain` with a fake port. `queryVector` chooses the vector the
    * fake gives for each query, from the vector of the text of the unit that must be found.
    */
  private def record(
      dir: Path,
      queryVector: IndexedSeq[Float] => IndexedSeq[Float]
  ): FixtureVectors = {
    val cfg = RagTestConfig.defaultDimensionCfg
    val port = new FakeEmbeddingPort(cfg.embedding.dimension, cfg.embedding.modelVersion)
    val expect = ujson.read(new String(expectBytes, StandardCharsets.UTF_8)).obj
    val byKey =
      RagFiles.fixture.map(r => r.unit.vectorKey -> Templates.renderer(r).toOption.get.text).toMap
    val queryToText = expect("queries").arr.toList
      .map(_.obj)
      .map { q =>
        q("query").str -> byKey(q("mustContainInTop3").str)
      }
      .toMap
    port.respond = (_, ts) =>
      if (ts.nonEmpty && ts.forall(queryToText.contains))
        Some(
          Right(
            EmbeddingResult(
              ts.toVector.map(t => queryVector(port.vectorOf(queryToText(t)))),
              cfg.embedding.modelVersion,
              7L * ts.size,
              1
            )
          )
        )
      else None
    val out = dir.resolve("vectors.jsonl")
    val lines = scala.collection.mutable.ListBuffer.empty[String]
    val code = EmbedMain.run(
      List(
        "record-fixture",
        "--out",
        out.toString,
        "--fixture-dir",
        new java.io.File(RagFiles.repoRoot, EmbedMain.DefaultFixtureDir).getAbsolutePath
      ),
      Map(EmbedMain.KeyVariable -> Key),
      lines += _,
      (_, _) => port
    )
    assertEquals(code, 0, lines.mkString("\n"))
    FixtureVectors.parse(Files.readAllBytes(out))
  }

  test("harness: vectors that retrieve the expected units pass, each expected unit at rank 1") {
    withTemp { dir =>
      val v = record(dir, identity)
      val (problems, ranks) =
        FixtureReplay.check(v, unitsBytes, expectBytes, RagTestConfig.defaultDimensionCfg)
      assertEquals(problems, Nil)
      assertEquals(ranks.size, 10)
      assert(ranks.forall(_._2 == 1), ranks.toString)
    }
  }

  test("harness: vectors that retrieve the wrong units fail every expectation") {
    withTemp { dir =>
      val v = record(dir, _.map(f => -f))
      val (problems, _) =
        FixtureReplay.check(v, unitsBytes, expectBytes, RagTestConfig.defaultDimensionCfg)
      assertEquals(problems.count(_.contains("is not in the top 3")), 10, problems.toString)
    }
  }

  test("harness: an edited units file or expectations file is detected by the recorded sha256") {
    withTemp { dir =>
      val v = record(dir, identity)
      val cfg = RagTestConfig.defaultDimensionCfg
      val editedUnits =
        (new String(unitsBytes, StandardCharsets.UTF_8) + "\n").getBytes(StandardCharsets.UTF_8)
      val p1 = FixtureReplay.check(v, editedUnits, expectBytes, cfg)._1
      assert(p1.exists(_.contains("units.jsonl changed")), p1.toString)
      val tamperedExpect = new String(expectBytes, StandardCharsets.UTF_8)
        .replace("\"version\": 1", "\"version\": 1, \"x\": 0")
        .getBytes(StandardCharsets.UTF_8)
      assertNotEquals(tamperedExpect.toList, expectBytes.toList)
      val p2 = FixtureReplay.check(v, unitsBytes, tamperedExpect, cfg)._1
      assert(p2.exists(_.contains("expectations.json changed")), p2.toString)
    }
  }

  test("harness: another model version, a changed text hash or a missing unit is detected") {
    withTemp { dir =>
      val v = record(dir, identity)
      val cfg = RagTestConfig.defaultDimensionCfg
      val wrongModel = FixtureReplay
        .check(v.copy(modelVersion = "other@1024:float:v1"), unitsBytes, expectBytes, cfg)
        ._1
      assert(wrongModel.exists(_.contains("model version")), wrongModel.toString)
      val badHash = v.copy(units = v.units.head.copy(textHash = "0" * 64) :: v.units.tail)
      val p2 = FixtureReplay.check(badHash, unitsBytes, expectBytes, cfg)._1
      assert(p2.exists(_.contains("differs from the recorded text hash")), p2.toString)
      val missing = v.copy(units = v.units.tail)
      val p3 = FixtureReplay.check(missing, unitsBytes, expectBytes, cfg)._1
      assert(p3.exists(_.contains("recorded unit keys")), p3.toString)
    }
  }

  test("the vectors file round-trips exactly and rejects a header that disagrees with its lines") {
    withTemp { dir =>
      val v = record(dir, identity)
      val again = FixtureVectors.parse(v.toBytes)
      assertEquals(again, v)
      val lines = new String(v.toBytes, StandardCharsets.UTF_8).linesIterator.toList
      val cut = (lines.head :: lines.tail.tail).mkString("\n").getBytes(StandardCharsets.UTF_8)
      intercept[IllegalArgumentException](FixtureVectors.parse(cut))
      intercept[IllegalArgumentException](FixtureVectors.parse(Array.emptyByteArray))
    }
  }
}

object TestFiles {

  /** Deletes a directory tree (a test's own temporary directory). */
  def deleteTree(dir: Path): Unit =
    if (Files.exists(dir)) {
      val s = Files.walk(dir)
      try s.sorted(java.util.Comparator.reverseOrder[Path]()).forEach(p => Files.deleteIfExists(p))
      finally s.close()
    }

  /** Relative path to content hash, for every regular file under `dir/<sub>` for each `sub`. */
  def snapshot(dir: Path, subs: List[String]): Map[String, String] =
    subs.flatMap { sub =>
      val root = dir.resolve(sub)
      if (!Files.exists(root)) Nil
      else {
        val s = Files.walk(root)
        try {
          val it = s.iterator()
          val out = scala.collection.mutable.ListBuffer.empty[(String, String)]
          while (it.hasNext) {
            val p = it.next()
            if (Files.isRegularFile(p))
              out += (dir.relativize(p).toString -> ContentHash.sha256(Files.readAllBytes(p)))
          }
          out.toList
        } finally s.close()
      }
    }.toMap

  /** Every regular file under `dir`. */
  def allFiles(dir: Path): List[Path] = {
    val s = Files.walk(dir)
    try {
      val it = s.iterator()
      val out = scala.collection.mutable.ListBuffer.empty[Path]
      while (it.hasNext) { val p = it.next(); if (Files.isRegularFile(p)) out += p }
      out.toList
    } finally s.close()
  }

  def path(s: String): Path = Paths.get(s)
}
