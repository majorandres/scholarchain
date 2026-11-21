package org.scholarchain.storage

import org.scholarchain.storage.fake.{FileVectorBackend, InMemoryVectorBackend}

import java.nio.charset.StandardCharsets
import java.nio.file.Files

class FileVectorBackendSpec extends munit.FunSuite {
  import MetaValue._

  private val Index = "researcher-profile-v1"

  private def md(hash: String, extra: Map[String, MetaValue] = Map.empty): VectorMetadata =
    VectorMetadata(
      Map[String, MetaValue](
        "documentType" -> Text("researcher-profile"),
        "runId" -> Text("run-1"),
        "embeddingModel" -> Text("m@4:float:v1"),
        "templateVersion" -> Text("researcher-profile@1"),
        "windowStartYear" -> Whole(1),
        "windowEndYear" -> Whole(9999)
      ) ++ extra,
      "s3://rag/semantic-context/" + hash + ".txt",
      hash
    )

  private def rec(id: String, e: Seq[Float], hash: String = "h"): VectorRecord =
    VectorRecord("researcher-profile:" + id + ":all", e.toVector, md(hash + id))

  private val records = List(
    rec("a", List(1f, 0f, 0f, 0f)),
    rec("b", List(0.9f, 0.1f, 0f, 0f)),
    rec("c", List(0f, 1f, 0f, 0f)),
    rec("d", List(0.1f, 0.2f, 0.3f, 0.123456789f))
  )

  test("vectors persist across instances over the same directory") {
    val dir = Files.createTempDirectory("filevectors-")
    val first = new FileVectorBackend(dir)
    first.putVectors(Index, records.take(2))
    first.putVectors(Index, records.drop(2))
    assertEquals(first.count(Index), 4)

    val second = FileVectorBackend.open(dir)
    assertEquals(second.count(Index), 4)
    val keys = records.map(_.key)
    val got = second.getVectors(Index, keys :+ "researcher-profile:zz:all")
    assertEquals(got.keySet, keys.toSet)
    assertEquals(got(keys(0)), records(0).metadata)
    assertEquals(got(keys(3)).filterable("windowEndYear"), Whole(9999))
    assertEquals(got(keys(3)).templateVersion, Some("researcher-profile@1"))
    // the embedding reads back exactly
    val hit = second.query(Index, records(3).embedding, 1, None).head
    assertEquals(hit.key, keys(3))
    assert(hit.distance < 1e-6f, hit.distance.toString)
    assert(Files.exists(dir.resolve("vectors").resolve(Index + ".jsonl")))
  }

  test("a later put of a key overwrites it, as the service does, and that survives a reopen") {
    val dir = Files.createTempDirectory("filevectors-")
    val a = new FileVectorBackend(dir)
    a.putVectors(Index, List(rec("a", List(1f, 0f, 0f, 0f), "old")))
    a.putVectors(Index, List(rec("a", List(0f, 1f, 0f, 0f), "new")))
    assertEquals(a.count(Index), 1)
    val b = new FileVectorBackend(dir)
    assertEquals(b.count(Index), 1)
    assertEquals(b.getVectors(Index, List("researcher-profile:a:all")).head._2.textHash, "newa")
  }

  test(
    "query gives the same answers as the in-memory fake: cosine distance, ties by key, filters"
  ) {
    val mem = new InMemoryVectorBackend()
    val file = new FileVectorBackend(Files.createTempDirectory("filevectors-"))
    val all = records :+ rec("e", List(1f, 0f, 0f, 0f))
    mem.putVectors(Index, all)
    file.putVectors(Index, all)
    val q = Vector(1f, 0.05f, 0f, 0f)
    val filters = List(
      None,
      Some(MetaFilter.Eq("documentType", Text("researcher-profile"))),
      Some(MetaFilter.In("researcherId", List(Text("a")))),
      Some(MetaFilter.Range("windowStartYear", Some(1L), Some(5L))),
      Some(MetaFilter.Range("windowStartYear", Some(2L), None)),
      Some(
        MetaFilter.And(
          List(
            MetaFilter.Eq("templateVersion", Text("researcher-profile@1")),
            MetaFilter.Range("windowEndYear", None, Some(9999L))
          )
        )
      )
    )
    filters.foreach { f =>
      assertEquals(file.query(Index, q, 10, f), mem.query(Index, q, 10, f), f.toString)
    }
    assertEquals(file.query(Index, q, 2, None).size, 2)
    // equal distances are ordered by key
    assertEquals(
      file.query(Index, Vector(1f, 0f, 0f, 0f), 5, None).take(2).map(_.key),
      List("researcher-profile:a:all", "researcher-profile:e:all")
    )
  }

  test("the batch limit and a safe index name are enforced like the other backends") {
    val dir = Files.createTempDirectory("filevectors-")
    val small = new FileVectorBackend(dir, maxBatchVectors = 2)
    intercept[IllegalArgumentException](small.putVectors(Index, records.take(3)))
    intercept[IllegalArgumentException](small.putVectors(Index, Nil))
    assertEquals(small.count(Index), 0, "a refused batch writes nothing")
    intercept[MalformedItem](small.getVectors("../escape", List("k")))
    intercept[MalformedItem](small.putVectors(".hidden", records.take(1)))
    assert(!Files.exists(dir.resolve("escape.jsonl")))
  }

  test("an unknown index is empty, and a corrupt file is refused with its line number") {
    val dir = Files.createTempDirectory("filevectors-")
    val b = new FileVectorBackend(dir)
    assertEquals(b.getVectors("collaboration-path-v1", List("k")), Map.empty)
    assertEquals(b.query("collaboration-path-v1", Vector(1f, 0f, 0f, 0f), 3, None), Nil)
    Files.createDirectories(dir.resolve("vectors"))
    Files.write(
      dir.resolve("vectors").resolve("paper-abstract-v1.jsonl"),
      "{not json\n".getBytes(StandardCharsets.UTF_8)
    )
    val e = intercept[MalformedItem](new FileVectorBackend(dir).count("paper-abstract-v1"))
    assert(e.getMessage.contains("line 1"), e.getMessage)
  }

  test("a BackedVectorStore over the file backend skips on a second process") {
    val dir = Files.createTempDirectory("filevectors-")
    def store() = new BackedVectorStore(
      new FileVectorBackend(dir),
      Set(Index),
      new VectorValidator(4),
      500,
      100,
      TestRetry.policy(new RecordingSleeper),
      _ => false
    )
    assertEquals(store().put(Index, records, None).written.size, 4)
    val again = store().put(Index, records, None)
    assertEquals(again.skipped.size, 4)
    assertEquals(again.written, Nil)
    val reuse = store().put(Index, List(rec("a", List(1f, 0f, 0f, 0f), "different")), None)
    assertEquals(reuse.rejected.map(_.reason), List("key reused with different text"))
  }
}
