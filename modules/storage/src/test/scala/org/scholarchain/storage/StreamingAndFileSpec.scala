package org.scholarchain.storage

import org.scholarchain.storage.aws.S3ObjectStore
import org.scholarchain.storage.fake.{
  FileGraph,
  FileItemTable,
  FileObjectStore,
  InMemoryObjectStore,
  UriFileSource
}
import software.amazon.awssdk.core.ResponseInputStream
import software.amazon.awssdk.http.AbortableInputStream
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.{GetObjectRequest, GetObjectResponse, S3Exception}

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

class StreamingAndFileSpec extends munit.FunSuite {

  private def tmp(): Path = Files.createTempDirectory("streaming-")
  private def bytes(s: String): Array[Byte] = s.getBytes(StandardCharsets.UTF_8)

  // ------------------------------------------------------------------ openStream

  test(
    "openStream: the default reads the object, the file store streams the file, a miss is None"
  ) {
    val mem = new InMemoryObjectStore
    mem.putIfAbsent("b", "p/run=r/a.csv", bytes("x,y\n1,2\n"), "t")
    assertEquals(
      new String(mem.openStream("b", "p/run=r/a.csv").get.readAllBytes(), "UTF-8"),
      "x,y\n1,2\n"
    )
    assertEquals(mem.openStream("b", "p/run=r/none"), None)
    val files = new FileObjectStore(tmp())
    files.putIfAbsent("b", "p/run=r/a.csv", bytes("x,y\n1,2\n"), "t")
    assertEquals(
      new String(files.openStream("b", "p/run=r/a.csv").get.readAllBytes(), "UTF-8"),
      "x,y\n1,2\n"
    )
    assertEquals(files.openStream("b", "p/run=r/none"), None)
    intercept[MalformedItem](files.openStream("b", "../escape"))
  }

  private final class S3Get(onGet: Int => GetObjectResponse) extends S3Client {
    var calls = 0
    override def serviceName(): String = "s3"
    override def close(): Unit = ()
    override def getObject(r: GetObjectRequest): ResponseInputStream[GetObjectResponse] = {
      calls += 1
      val resp = onGet(calls)
      new ResponseInputStream(
        resp,
        AbortableInputStream.create(new ByteArrayInputStream(bytes("body")))
      )
    }
  }

  test("S3 openStream: GetObject as a stream, a 404 is None, a throttled open is retried") {
    val ok = new S3Get(_ => GetObjectResponse.builder().build())
    val store = new S3ObjectStore(ok, TestRetry.policy(new RecordingSleeper))
    assertEquals(new String(store.openStream("b", "k").get.readAllBytes(), "UTF-8"), "body")
    val missing = new S3Get(_ => throw S3Exception.builder().statusCode(404).message("nf").build())
    assertEquals(
      new S3ObjectStore(missing, TestRetry.policy(new RecordingSleeper)).openStream("b", "k"),
      None
    )
    val sleeper = new RecordingSleeper
    val flaky = new S3Get(n =>
      if (n < 2) throw AwsTestErrors.service(503, "SlowDown")
      else GetObjectResponse.builder().build()
    )
    assert(new S3ObjectStore(flaky, TestRetry.policy(sleeper)).openStream("b", "k").isDefined)
    assertEquals((flaky.calls, sleeper.waits.toList), (2, List(100L)))
  }

  // ------------------------------------------------------------------ URIs

  test(
    "UriFileSource reads file:// and absolute paths locally and s3:// through the object store"
  ) {
    val dir = tmp()
    Files.writeString(Files.createDirectories(dir.resolve("d")).resolve("a.csv"), "a\n")
    Files.writeString(dir.resolve("d").resolve("b.txt"), "b\n")
    val mem = new InMemoryObjectStore
    mem.putIfAbsent("bk", "pre/x/1.csv", bytes("one\n"), "t")
    mem.putIfAbsent("bk", "pre/x/2.csv", bytes("two\n"), "t")
    val src = new UriFileSource(mem)
    assertEquals(
      src.list(dir.resolve("d").toUri.toString).map(_.split("/").last),
      List("a.csv", "b.txt")
    )
    assertEquals(src.list(dir.resolve("d").toString).size, 2)
    assertEquals(src.list(dir.resolve("none").toString), Nil)
    assertEquals(src.readText(dir.resolve("d/a.csv").toUri.toString), "a\n")
    assertEquals(src.list("s3://bk/pre/x/"), List("s3://bk/pre/x/1.csv", "s3://bk/pre/x/2.csv"))
    assertEquals(src.readText("s3://bk/pre/x/2.csv"), "two\n")
    assert(src.exists("s3://bk/pre/x/1.csv") && !src.exists("s3://bk/pre/x/9.csv"))
    intercept[MalformedItem](src.open("s3://bk/pre/x/9.csv"))
    intercept[MalformedItem](src.open(dir.resolve("none").toString))
    intercept[MalformedItem](src.list("ftp://x/y"))
    intercept[MalformedItem](src.list("relative/path"))
    intercept[MalformedItem](src.list("s3://nokey"))
  }

  test("URI helpers: child, parent and normalize") {
    assertEquals(
      UriFileSource.child("s3://b/graph/run=r/", "export/a.csv"),
      "s3://b/graph/run=r/export/a.csv"
    )
    assertEquals(
      UriFileSource.child("s3://b/graph/run=r", "export/a.csv"),
      "s3://b/graph/run=r/export/a.csv"
    )
    assert(UriFileSource.child("file:///tmp/r/", "export/a.csv").endsWith("/tmp/r/export/a.csv"))
    assertEquals(
      UriFileSource.parent("s3://b/graph/run=r/load-manifest.json"),
      "s3://b/graph/run=r/"
    )
    assertEquals(UriFileSource.normalize("s3://b/k"), "s3://b/k")
    assert(UriFileSource.normalize("/tmp/../tmp/x.json") == "file:///tmp/x.json")
  }

  // ------------------------------------------------------------------ file-backed table

  test(
    "the file-backed table keeps an index, not the items: thousands of items, updates and reopen"
  ) {
    val dir = tmp()
    val t = FileItemTable.open(TableSchemas.EntityLinkCache, 25, dir)
    val items = (1 to 5000).map(i =>
      Map[String, Attr](
        "mention_key" -> Attr.S("m" + i),
        "n" -> Attr.N(i.toLong),
        "record_json" -> Attr.S("é" * (i % 50))
      )
    )
    items.grouped(1000).foreach(c => assertEquals(t.batchPut(c).written, 1000))
    assertEquals(t.size, 5000)
    assertEquals(t.get(Key("m4321")), Some(items(4320)))
    t.put(items(10).updated("n", Attr.N(-1)))
    val t2 = FileItemTable.open(TableSchemas.EntityLinkCache, 25, dir)
    assertEquals(t2.size, 5000)
    assertEquals(t2.get(Key("m11")).get("n"), Attr.N(-1))
    assertEquals(t2.get(Key("m4999")), Some(items(4998)))
    assertEquals(t2.get(Key("absent")), None)
    assertEquals(t2.putIfAbsent(items(0)), PutOutcome.Exists(Some(items(0))))
    // a non-ASCII value survives the byte offsets
    assertEquals(t2.get(Key("m49")), Some(items(48)))
  }

  test("the file-backed table behaves like the in-memory one: conditions, partitions, indexes") {
    val dir = tmp()
    val ledger = FileItemTable.open(TableSchemas.RunLedger, 25, dir)
    ledger.putIfAbsent(
      Map("run_id" -> Attr.S("r"), "stage" -> Attr.S("b"), "status" -> Attr.S("RUNNING"))
    )
    ledger.putIfAbsent(
      Map("run_id" -> Attr.S("r"), "stage" -> Attr.S("a"), "status" -> Attr.S("RUNNING"))
    )
    assertEquals(ledger.queryPartition("r", 10).map(i => Items.str(i, "stage").get), List("a", "b"))
    assertEquals(
      ledger.update(
        Key("r", "a"),
        Map("status" -> Attr.S("SUCCEEDED")),
        Map("status" -> Attr.S("RUNNING"))
      ),
      UpdateOutcome.Updated
    )
    assert(
      ledger
        .update(
          Key("r", "a"),
          Map("status" -> Attr.S("FAILED")),
          Map("status" -> Attr.S("RUNNING"))
        )
        .isInstanceOf[UpdateOutcome.ConditionFailed]
    )
    intercept[MalformedItem](ledger.update(Key("r", "a"), Map("run_id" -> Attr.S("x")), Map.empty))
    intercept[MalformedItem](ledger.get(Key("r")))
    val reg = FileItemTable.open(TableSchemas.ArtifactRegistry, 25, dir)
    reg.putIfAbsent(
      Map("artifact_id" -> Attr.S("a2"), "version" -> Attr.S("v"), "run_id" -> Attr.S("run"))
    )
    reg.putIfAbsent(
      Map("artifact_id" -> Attr.S("a1"), "version" -> Attr.S("v"), "run_id" -> Attr.S("run"))
    )
    reg.putIfAbsent(
      Map("artifact_id" -> Attr.S("a3"), "version" -> Attr.S("v"), "run_id" -> Attr.S("other"))
    )
    assertEquals(
      reg.queryIndex("by-run", "run", 10).map(i => Items.str(i, "artifact_id").get),
      List("a1", "a2")
    )
    intercept[MalformedItem](reg.queryIndex("nope", "run", 10))
    val dup = Map[String, Attr](
      "artifact_id" -> Attr.S("d"),
      "version" -> Attr.S("v"),
      "run_id" -> Attr.S("run")
    )
    val r = reg.batchPut(Seq(dup, dup))
    assertEquals((r.written, r.rejected.size), (0, 2))
  }

  // ------------------------------------------------------------------ scale

  test(
    "scale smoke: 150k vertices and 400k edges load through the streaming reader, a reload adds nothing"
  ) {
    val dir = tmp()
    val src = Files.createDirectories(dir.resolve("export"))
    val vFile = src.resolve("v").resolve("Researcher-00000.csv")
    Files.createDirectories(vFile.getParent)
    val vw = Files.newBufferedWriter(vFile)
    vw.write("~id,~label,displayName:String(single),runId:String(single)\n")
    (1 to 150000).foreach(i =>
      vw.write("R" + i + ",Researcher,\"Name, " + i + "\",sc-run:v1:big\n")
    )
    vw.close()
    val eFile = src.resolve("e").resolve("COAUTHORED_WITH-00000.csv")
    Files.createDirectories(eFile.getParent)
    val ew = Files.newBufferedWriter(eFile)
    ew.write("~id,~from,~to,~label,window:String,jointPublicationCount:Long\n")
    (1 to 400000).foreach(i =>
      ew.write(
        "E" + i + ",R" + (1 + i % 150000) + ",R" + (1 + (i * 7) % 150000) + ",COAUTHORED_WITH,all,1\n"
      )
    )
    ew.close()
    val g = FileGraph.open(dir.resolve("state"), 4, new UriFileSource(new InMemoryObjectStore))
    val t0 = System.nanoTime()
    val v = g.loader.status(
      g.loader.startLoad(GraphLoadRequest(GraphLoadKind.Vertices, vFile.getParent.toUri.toString))
    )
    val e = g.loader.status(
      g.loader.startLoad(GraphLoadRequest(GraphLoadKind.Edges, eFile.getParent.toUri.toString))
    )
    val secs = (System.nanoTime() - t0) / 1e9
    assertEquals((v.state, v.totalRecords), (GraphLoadState.Succeeded, 150000L))
    assertEquals((e.state, e.totalRecords), (GraphLoadState.Succeeded, 400000L))
    assertEquals(g.reader.countByLabel("Researcher"), 150000L)
    assertEquals(g.reader.countByLabel("COAUTHORED_WITH"), 400000L)
    println(f"scale smoke: 550000 rows in $secs%.1f s")
    assert(secs < 120.0, "took " + secs)
    g.loader.startLoad(GraphLoadRequest(GraphLoadKind.Edges, eFile.getParent.toUri.toString))
    assert(g.history.last.added.isEmpty)
    // reopened: counts come from the state file
    assertEquals(
      FileGraph
        .open(dir.resolve("state"), 4, new UriFileSource(new InMemoryObjectStore))
        .reader
        .countByLabel("COAUTHORED_WITH"),
      400000L
    )
    // a lookup scans the file once and finds the edge. This file has no evidence columns, so the
    // row is found and then refused as a coauthor edge, which shows the scan reached it.
    intercept[MalformedItem](g.reader.coauthorEdges(Set("E399999")))
    assertEquals(g.reader.authoredWorksOf(Set("R1")), Map("R1" -> Set.empty[String]))
  }
}
