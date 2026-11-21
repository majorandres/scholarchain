package org.scholarchain.storage

import org.scholarchain.core.Hashing

import java.nio.charset.StandardCharsets

/** The contract of the ObjectStore and the five DynamoDB ports. One body of tests, run over the
  * in-memory fakes, the file-backed fakes (in `sbt check`) and the AWS adapters (human-run, tag
  * `AwsIntegration`). Every test writes at most a handful of items and uses `h.id(...)` for every
  * key, so the AWS run stays under 20 items per store and under `it-` run IDs.
  */
abstract class StoresContract extends munit.FunSuite {

  def newHarness(): StoreHarness

  private def withHarness(body: StoreHarness => Unit): Unit = {
    val h = newHarness()
    try body(h)
    finally h.cleanup()
  }

  private def bytes(s: String): Array[Byte] = s.getBytes(StandardCharsets.UTF_8)

  private def contractTest(name: String)(body: StoreHarness => Unit): Unit =
    test(name)(withHarness(body))

  // ---------------------------------------------------------------- ObjectStore

  contractTest("object: a new key is written with sha256 and source-ref metadata") { h =>
    val key = ObjectKeys.runKey(h.purpose, h.id("o1"), "export/a.jsonl")
    val body = bytes("{\"a\":1}\n")
    val r = h.objects.putIfAbsent(h.bucket, key, body, "manifest-row-1")
    assertEquals(
      r,
      ObjectPutResult.Written(h.bucket, key, body.length.toLong, Hashing.sha256Hex(body))
    )
    val meta = h.objects.head(h.bucket, key).get
    assertEquals(meta.sha256, Some(Hashing.sha256Hex(body)))
    assertEquals(meta.sourceRef, Some("manifest-row-1"))
    assertEquals(meta.sizeBytes, body.length.toLong)
    assertEquals(h.objects.get(h.bucket, key).get.bytes.toList, body.toList)
  }

  contractTest("object: a second write of identical content is skipped") { h =>
    val key = ObjectKeys.runKey(h.purpose, h.id("o2"), "export/a.jsonl")
    val body = bytes("same")
    h.objects.putIfAbsent(h.bucket, key, body, "ref-1")
    val again = h.objects.putIfAbsent(h.bucket, key, body, "ref-2")
    assert(again.isInstanceOf[ObjectPutResult.Skipped], again.toString)
    // the first write's metadata stays
    assertEquals(h.objects.head(h.bucket, key).get.sourceRef, Some("ref-1"))
  }

  contractTest("object: different content under the same key is refused and not written") { h =>
    val key = ObjectKeys.runKey(h.purpose, h.id("o3"), "export/a.jsonl")
    h.objects.putIfAbsent(h.bucket, key, bytes("first"), "ref")
    val r = h.objects.putIfAbsent(h.bucket, key, bytes("second"), "ref")
    r match {
      case ObjectPutResult.Conflict(_, k, existing, attempted) =>
        assertEquals(k, key)
        assertEquals(existing, Hashing.sha256Hex(bytes("first")))
        assertEquals(attempted, Hashing.sha256Hex(bytes("second")))
      case other => fail("expected Conflict, got " + other)
    }
    assertEquals(new String(h.objects.get(h.bucket, key).get.bytes, "UTF-8"), "first")
  }

  contractTest("object: list returns the keys under a prefix in key order") { h =>
    val run = h.id("o4")
    val k2 = ObjectKeys.runKey(h.purpose, run, "export/b.csv")
    val k1 = ObjectKeys.runKey(h.purpose, run, "export/a.csv")
    h.objects.putIfAbsent(h.bucket, k2, bytes("b"), "r")
    h.objects.putIfAbsent(h.bucket, k1, bytes("a"), "r")
    val listed = h.objects.list(h.bucket, h.purpose + "/" + ObjectKeys.runSegment(run) + "/", 10)
    assertEquals(listed.map(_.key), List(k1, k2))
  }

  contractTest("object: a missing key is None, and a malformed key is refused before any call") {
    h =>
      assertEquals(h.objects.head(h.bucket, ObjectKeys.runKey(h.purpose, h.id("o5"), "nope")), None)
      intercept[MalformedItem](h.objects.putIfAbsent(h.bucket, "a//b", bytes("x"), "r"))
      intercept[MalformedItem](h.objects.putIfAbsent(h.bucket, "../b", bytes("x"), "r"))
  }

  contractTest(
    "object: the run manifest lists files with size and sha256, and reloading is a no-op"
  ) { h =>
    val run = h.id("o6")
    def load(): (RunObjectWriter, Either[List[ObjectPutResult.Conflict], ObjectPutResult]) = {
      val w = new RunObjectWriter(h.objects, h.bucket, h.purpose, run)
      w.write("export/b.jsonl", bytes("bb"), "src-b")
      w.write("export/a.jsonl", bytes("a"), "src-a")
      (w, w.writeManifest("load-" + run))
    }
    val (w1, m1) = load()
    assertEquals(w1.written, 2)
    assert(m1.exists(_.isInstanceOf[ObjectPutResult.Written]), m1.toString)
    assertEquals(w1.manifest.files.map(_.path), List("export/a.jsonl", "export/b.jsonl"))
    assertEquals(w1.manifest.files.map(_.bytes), List(1L, 2L))
    val (w2, m2) = load()
    assertEquals((w2.written, w2.skipped), (0, 2))
    assert(m2.exists(_.isInstanceOf[ObjectPutResult.Skipped]), m2.toString)
    val stored = h.objects
      .get(h.bucket, ObjectKeys.runKey(h.purpose, run, ObjectRunManifest.FileName))
      .get
    assertEquals(
      ObjectRunManifest.fromJson(new String(stored.bytes, "UTF-8")),
      w1.manifest
    )
  }

  contractTest("object: a hash conflict is counted and the run manifest is refused") { h =>
    val run = h.id("o7")
    new RunObjectWriter(h.objects, h.bucket, h.purpose, run).write("a.jsonl", bytes("one"), "r")
    val w = new RunObjectWriter(h.objects, h.bucket, h.purpose, run)
    w.write("a.jsonl", bytes("two"), "r")
    assertEquals(w.conflicts.size, 1)
    assertEquals(w.written, 0)
    assert(w.writeManifest("r").isLeft)
  }

  // ---------------------------------------------------------------- RunLedger

  contractTest("ledger: start creates RUNNING, a second start never overwrites") { h =>
    val run = h.id("l1")
    val first = h.ports.runLedger.start(run, "load#neptune#edges", Map("loadId" -> "L-1"))
    val rec = first match {
      case StartResult.Started(r) => r
      case other                  => fail("expected Started, got " + other)
    }
    assertEquals(rec.status, RunStatus.Running)
    h.ports.runLedger.start(run, "load#neptune#edges", Map("loadId" -> "OTHER")) match {
      case StartResult.AlreadyExists(existing) =>
        assertEquals(existing.attributes, Map("loadId" -> "L-1"))
        assertEquals(existing.status, RunStatus.Running)
      case other => fail("expected AlreadyExists, got " + other)
    }
  }

  contractTest("ledger: status moves only from RUNNING to a terminal status") { h =>
    val run = h.id("l2")
    val ledger = h.ports.runLedger
    ledger.start(run, "s", Map.empty)
    ledger.finish(run, "s", RunStatus.Succeeded, Map("rows" -> 7L), None) match {
      case FinishResult.Finished(r) =>
        assertEquals(r.status, RunStatus.Succeeded)
        assertEquals(r.counts, Map("rows" -> 7L))
        assert(r.finishedAt.isDefined)
      case other => fail("expected Finished, got " + other)
    }
    // SUCCEEDED is final: no second finish, no change to FAILED
    ledger.finish(run, "s", RunStatus.Failed, Map.empty, Some("late")) match {
      case FinishResult.IllegalTransition(Some(cur)) =>
        assertEquals(cur.status, RunStatus.Succeeded)
      case other => fail("expected IllegalTransition, got " + other)
    }
    assertEquals(ledger.get(run, "s").get.status, RunStatus.Succeeded)
    assertEquals(ledger.get(run, "s").get.error, None)
  }

  contractTest(
    "ledger: finishing a stage that was never started is illegal, and FAILED keeps the error"
  ) { h =>
    val run = h.id("l3")
    val ledger = h.ports.runLedger
    assertEquals(
      ledger.finish(run, "ghost", RunStatus.Succeeded, Map.empty, None),
      FinishResult.IllegalTransition(None)
    )
    ledger.start(run, "s", Map.empty)
    ledger.finish(run, "s", RunStatus.Failed, Map.empty, Some("boom"))
    assertEquals(ledger.get(run, "s").get.error, Some("boom"))
    intercept[MalformedItem](ledger.finish(run, "s", RunStatus.Running, Map.empty, None))
  }

  contractTest("ledger: stages of one run are listed in stage order") { h =>
    val run = h.id("l4")
    h.ports.runLedger.start(run, "b-stage", Map.empty)
    h.ports.runLedger.start(run, "a-stage", Map.empty)
    assertEquals(h.ports.runLedger.stages(run, 10).map(_.stage), List("a-stage", "b-stage"))
  }

  // ---------------------------------------------------------------- EntityLinkCache

  private def assignmentLine(mention: String, canonical: String, erRun: String): String =
    "{\"schemaVersion\":1,\"entityId\":\"" + mention + "\",\"canonicalId\":\"" + canonical +
      "\",\"matchPath\":\"exact_id\",\"clusterSize\":3,\"decisionIds\":[],\"reasons\":[]," +
      "\"policyVersion\":\"er-policy-v2\",\"provenance\":{\"runId\":\"" + erRun + "\"}}"

  contractTest(
    "entity link cache: a bulk write is readable, and a reload leaves identical content"
  ) { h =>
    val er = h.id("er")
    val entries = (1 to 3).map(i =>
      EntityLinkEntry.fromAssignmentLine(assignmentLine(h.id("m" + i), "dblp:x/" + i, er))
    )
    val r1 = h.ports.entityLinkCache.putAll(entries)
    assertEquals((r1.written, r1.rejected), (3, Nil))
    val r2 = h.ports.entityLinkCache.putAll(entries)
    assertEquals((r2.written, r2.rejected), (3, Nil))
    entries.foreach(e => assertEquals(h.ports.entityLinkCache.get(e.mentionKey), Some(e)))
    assertEquals(h.ports.entityLinkCache.get(h.id("absent")), None)
  }

  contractTest("entity link cache: a repeated key in one batch is rejected with a reason") { h =>
    val e = EntityLinkEntry.fromAssignmentLine(assignmentLine(h.id("m"), "dblp:x/1", h.id("er")))
    val r = h.ports.entityLinkCache.putAll(Seq(e, e))
    assertEquals(r.written, 0)
    assertEquals(r.rejected.size, 2)
    assert(r.rejected.head.reason.contains("duplicate"))
  }

  contractTest("entity link cache: a table holding a different ER run is refused") { h =>
    val ledgerRun = h.id("guard")
    val erA = h.id("erA")
    val erB = h.id("erB")
    val ledger = h.ports.runLedger
    assertEquals(EntityLinkCacheGuard.claim(ledger, erA, ledgerRun), GuardDecision.Claimed)
    assertEquals(
      EntityLinkCacheGuard.claim(ledger, erA, ledgerRun),
      GuardDecision.OwnedBySameRun(RunStatus.Running)
    )
    assertEquals(EntityLinkCacheGuard.claim(ledger, erB, ledgerRun), GuardDecision.Refused(erA))
    EntityLinkCacheGuard.complete(ledger, Map("entries" -> 3L), ledgerRun)
    assertEquals(
      EntityLinkCacheGuard.claim(ledger, erA, ledgerRun),
      GuardDecision.OwnedBySameRun(RunStatus.Succeeded)
    )
  }

  // ---------------------------------------------------------------- QuerySession

  contractTest("session: create is conditional, save replaces, get returns the latest") { h =>
    val sid = h.id("s1")
    val t = h.now.getEpochSecond
    val s1 = SessionRecord(sid, t, t + 600, "{\"turn\":1}")
    assertEquals(h.ports.querySessions.create(s1), CreateResult.Created)
    assertEquals(
      h.ports.querySessions.create(s1.copy(payloadJson = "{}")),
      CreateResult.AlreadyExists
    )
    assertEquals(h.ports.querySessions.get(sid), Some(s1))
    val s2 = s1.copy(payloadJson = "{\"turn\":2}")
    h.ports.querySessions.save(s2)
    assertEquals(h.ports.querySessions.get(sid), Some(s2))
  }

  contractTest("session: an expired session is not returned even if the item still exists") { h =>
    val sid = h.id("s2")
    val t = h.now.getEpochSecond
    h.ports.querySessions.save(SessionRecord(sid, t - 100, t - 10, "{}"))
    assertEquals(h.ports.querySessions.get(sid), None)
    intercept[MalformedItem](
      h.ports.querySessions.save(SessionRecord(h.id("s3"), t, t, "{}"))
    )
  }

  // ---------------------------------------------------------------- EvidenceBundle

  private def bundle(q: String, b: String, json: String): BundleRecord =
    BundleRecord(q, b, Hashing.sha256Hex(bytes(json)), "2026-11-20T12:00:00Z", json)

  contractTest(
    "evidence bundle: written once, identical write unchanged, different content refused"
  ) { h =>
    val q = h.id("q1")
    val b1 = bundle(q, "b1", "{\"claims\":[1]}")
    assertEquals(h.ports.evidenceBundles.write(b1), WriteOnceResult.Written)
    assertEquals(h.ports.evidenceBundles.write(b1), WriteOnceResult.Unchanged)
    h.ports.evidenceBundles.write(bundle(q, "b1", "{\"claims\":[2]}")) match {
      case WriteOnceResult.Conflict(existing, attempted) =>
        assertEquals(existing, b1.sha256)
        assertNotEquals(attempted, b1.sha256)
      case other => fail("expected Conflict, got " + other)
    }
    assertEquals(h.ports.evidenceBundles.get(q, "b1"), Some(b1))
    h.ports.evidenceBundles.write(bundle(q, "b0", "{}"))
    assertEquals(h.ports.evidenceBundles.forQuery(q, 10).map(_.bundleId), List("b0", "b1"))
  }

  contractTest("evidence bundle: a sha256 that does not match the JSON is malformed") { h =>
    val bad = bundle(h.id("q2"), "b", "{}").copy(sha256 = "00")
    intercept[MalformedItem](h.ports.evidenceBundles.write(bad))
  }

  // ---------------------------------------------------------------- ArtifactRegistry

  contractTest(
    "artifact registry: register once, same sha256 unchanged, different sha256 refused"
  ) { h =>
    val art = h.id("a1")
    val run = h.id("r1")
    val rec = ArtifactRecord(art, "v1", run, "aa" * 32, "s3://b/k", 10, "manifest")
    assertEquals(h.ports.artifactRegistry.register(rec), WriteOnceResult.Written)
    assertEquals(h.ports.artifactRegistry.register(rec), WriteOnceResult.Unchanged)
    assertEquals(
      h.ports.artifactRegistry.register(rec.copy(sha256 = "bb" * 32)),
      WriteOnceResult.Conflict("aa" * 32, "bb" * 32)
    )
    // another version of the same artifact is a new item
    assertEquals(
      h.ports.artifactRegistry.register(rec.copy(version = "v2", sha256 = "bb" * 32)),
      WriteOnceResult.Written
    )
    assertEquals(h.ports.artifactRegistry.get(art, "v1"), Some(rec))
  }

  contractTest("artifact registry: the by-run index finds the artifacts of a run") { h =>
    val run = h.id("r2")
    val a2 = ArtifactRecord(h.id("a2"), "v1", run, "cc" * 32, "s3://b/2", 1, "m")
    val a1 = ArtifactRecord(h.id("a1"), "v1", run, "dd" * 32, "s3://b/1", 2, "m")
    h.ports.artifactRegistry.register(a2)
    h.ports.artifactRegistry.register(a1)
    // a GSI is eventually consistent on AWS, so wait a bounded time
    var found = h.ports.artifactRegistry.byRun(run, 10)
    var tries = 0
    while (found.size < 2 && tries < 10) {
      Thread.sleep(500)
      found = h.ports.artifactRegistry.byRun(run, 10)
      tries += 1
    }
    assertEquals(found.map(_.artifactId).toSet, Set(a1.artifactId, a2.artifactId))
  }

  contractTest("artifact registry: missing and malformed fields are refused before any write") {
    h =>
      intercept[MalformedItem](
        h.ports.artifactRegistry.register(ArtifactRecord("", "v1", "r", "aa", "u", 1, "s"))
      )
      intercept[MalformedItem](
        h.ports.artifactRegistry.register(ArtifactRecord(h.id("a"), "v1", "r", "aa", "u", -1, "s"))
      )
      intercept[MalformedItem](EntityLinkEntry.fromAssignmentLine("{\"entityId\":\"m\"}"))
      intercept[MalformedItem](EntityLinkEntry.fromAssignmentLine("not json"))
  }

  // ---------------------------------------------------------------- graph (Neptune)

  /** Starts a load job and waits for it, at most about five minutes. */
  private def loadAndWait(h: StoreHarness, kind: GraphLoadKind, source: String): GraphLoadStatus = {
    val loadId = h.graphLoader.startLoad(GraphLoadRequest(kind, source))
    var st = h.graphLoader.status(loadId)
    var tries = 0
    while (
      (st.state == GraphLoadState.Queued || st.state == GraphLoadState.InProgress) && tries < 60
    ) {
      Thread.sleep(h.pollMillis)
      st = h.graphLoader.status(loadId)
      tries += 1
    }
    st
  }

  private val vertexHeader = "~id,~label,name:String(single),runId:String(single)\n"
  private val coauthorHeader =
    "~id,~from,~to,~label,window:String,jointPublicationCount:Long,firstCollaborationYear:Int," +
      "lastCollaborationYear:Int,supportingWorkIds:String,supportingWorkCount:Int,evidencePointer:String\n"

  /** Three researchers, two works, a snapshot; r1-r2 coauthored w1 and w2, r2-r3 coauthored w2. */
  private final case class Graph(run: String, vertices: String, edges: Map[String, String]) {
    def r(n: Int): String = run + "-r" + n
    def w(n: Int): String = run + "-w" + n
    def e12: String = run + "-e12"
    def e23: String = run + "-e23"
  }

  private def graphOf(h: StoreHarness): Graph = {
    val run = h.id("g")
    val g = Graph(run, "", Map.empty)
    val vs = vertexHeader +
      run + ",DatasetSnapshot,snapshot," + run + "\n" +
      (1 to 3).map(i => g.r(i) + ",Researcher,Researcher " + i + "," + run + "\n").mkString +
      (1 to 2).map(i => g.w(i) + ",Work,Work " + i + "," + run + "\n").mkString
    val authored = "~id,~from,~to,~label,position:Int\n" +
      List((1, 1), (1, 2), (2, 1), (2, 2), (3, 2)).map { case (r, w) =>
        run + "-a" + r + w + "," + g.r(r) + "," + g.w(w) + ",AUTHORED,0\n"
      }.mkString
    val co = coauthorHeader +
      g.e12 + "," + g.r(1) + "," + g.r(2) + ",COAUTHORED_WITH,all,2,2023,2024," + g.w(1) + ";" + g
        .w(2) + ",2,export/evidence/coauthor/shard=0000.jsonl#" + g.e12 + "\n" +
      g.e23 + "," + g.r(2) + "," + g.r(3) + ",COAUTHORED_WITH,all,1,2024,2024," + g.w(
        2
      ) + ",1,export/evidence/coauthor/shard=0000.jsonl#" + g.e23 + "\n"
    g.copy(
      vertices = vs,
      edges = Map("AUTHORED-00000.csv" -> authored, "COAUTHORED_WITH-00000.csv" -> co)
    )
  }

  contractTest(
    "graph: vertices then edges load, and the reader answers with parameterized queries"
  ) { h =>
    val g = graphOf(h)
    val (vs, es) = h.stageGraph(g.run, Map("vertices-00000.csv" -> g.vertices), g.edges)
    assertEquals(loadAndWait(h, GraphLoadKind.Vertices, vs).state, GraphLoadState.Succeeded)
    assertEquals(loadAndWait(h, GraphLoadKind.Edges, es).state, GraphLoadState.Succeeded)
    val r = h.graphReader
    assert(r.snapshotRunIds().contains(g.run))
    assert(r.countByLabel("Researcher") >= 3L && r.countByLabel("Work") >= 2L)
    assert(r.countByLabel("AUTHORED") >= 5L && r.countByLabel("COAUTHORED_WITH") >= 2L)
    val e = r.coauthorEdge(g.e12).get
    assertEquals((e.researcherA, e.researcherB, e.window), (g.r(1), g.r(2), "all"))
    assertEquals(
      (e.supportingWorkIds, e.supportingWorkCount, e.jointPublicationCount),
      (List(g.w(1), g.w(2)), 2L, 2L)
    )
    assertEquals((e.firstCollaborationYear, e.lastCollaborationYear), (2023, 2024))
    assertEquals(e.evidencePointer, "export/evidence/coauthor/shard=0000.jsonl#" + g.e12)
    assertEquals(r.coauthorEdge(g.run + "-absent"), None)
    assertEquals(r.neighbors(g.r(2), "all", 10).map(_.researcherId).toSet, Set(g.r(1), g.r(3)))
    assertEquals(r.neighbors(g.r(2), "2023", 10), Nil)
    assertEquals(r.authoredWorks(g.r(1)), Set(g.w(1), g.w(2)))
    assertEquals(
      r.authoredWorksOf(Set(g.r(2), g.r(3))),
      Map(g.r(2) -> Set(g.w(1), g.w(2)), g.r(3) -> Set(g.w(2)))
    )
    val path = r.boundedPath(g.r(1), g.r(3), "all", 2).get
    assertEquals(
      (path.researchers, path.edges.map(_.edgeId)),
      (List(g.r(1), g.r(2), g.r(3)), List(g.e12, g.e23))
    )
    assertEquals(r.boundedPath(g.r(1), g.r(3), "all", 1), None)
    // spec gate: the coauthor edges trace to supporting works through AUTHORED edges of both researchers
    val sample = List(
      EvidenceRecord(
        g.e12,
        "all",
        g.r(1),
        g.r(2),
        List(g.w(1), g.w(2)),
        "export/evidence/coauthor/shard=0000.jsonl"
      ),
      EvidenceRecord(
        g.e23,
        "all",
        g.r(2),
        g.r(3),
        List(g.w(2)),
        "export/evidence/coauthor/shard=0000.jsonl"
      )
    )
    val report = GraphVerifier.verify(r, Map.empty, sample, inlineK = 10)
    assertEquals(report.failures, Nil)
    // the run guard: this run passes, another run is refused
    val guard = new NeptuneLoadRunner(h.graphLoader, r, h.ports.runLedger, Sleeper.Real, 1, 1)
    assertEquals(guard.guard(g.run), None)
    assert(guard.guard(g.run + "-other").exists(_.contains("human action")))
    // a reload of the same files adds nothing
    val counts = r.countByLabel("COAUTHORED_WITH")
    assertEquals(loadAndWait(h, GraphLoadKind.Edges, es).state, GraphLoadState.Succeeded)
    assertEquals(r.countByLabel("COAUTHORED_WITH"), counts)
  }

  contractTest("graph: an edge whose endpoint vertex is missing fails the load job") { h =>
    val g = graphOf(h)
    val bad =
      "~id,~from,~to,~label\n" + g.run + "-bad," + g.r(1) + "," + g.run + "-ghost,AUTHORED\n"
    val (vs, es) =
      h.stageGraph(g.run, Map("vertices-00000.csv" -> g.vertices), Map("bad-00000.csv" -> bad))
    assertEquals(loadAndWait(h, GraphLoadKind.Vertices, vs).state, GraphLoadState.Succeeded)
    val st = loadAndWait(h, GraphLoadKind.Edges, es)
    assert(st.state.isInstanceOf[GraphLoadState.Failed], st.toString)
    assertEquals(h.graphReader.authoredWorks(g.r(1)), Set.empty[String])
  }

  // ---------------------------------------------------------------- vectors (S3 Vectors)

  private def embedding(dim: Int, seed: Int): Vector[Float] =
    Vector.tabulate(dim)(i => (((i * 31 + seed * 17) % 13) - 6) / 6f)

  private def vectorOf(
      h: StoreHarness,
      run: String,
      name: String,
      seed: Int,
      text: String
  ): VectorRecord = {
    val entity = run + "-" + name
    VectorRecord(
      VectorMetadata.vectorKey("researcher-profile", entity, "all"),
      embedding(h.dimension, seed),
      VectorMetadata(
        Map[String, MetaValue](
          "documentType" -> MetaValue.Text("researcher-profile"),
          "runId" -> MetaValue.Text(run),
          "embeddingModel" -> MetaValue.Text("it-fake-embedding"),
          "researcherId" -> MetaValue.Text(entity),
          "windowStartYear" -> MetaValue.Whole(1),
          "windowEndYear" -> MetaValue.Whole(9999)
        ),
        "s3://" + h.bucket + "/semantic-context/run=" + run + "/" + name + ".txt",
        Hashing.sha256Hex(bytes(text))
      )
    )
  }

  /** Reads again until the condition holds, at most about ten seconds (the service's consistency is
    * not assumed).
    */
  private def eventually[A](h: StoreHarness)(read: => A)(ok: A => Boolean): A = {
    var v = read
    var tries = 0
    while (!ok(v) && tries < 10) {
      Thread.sleep(math.min(h.pollMillis, 1000L))
      v = read
      tries += 1
    }
    v
  }

  contractTest(
    "vectors: put, skip the same text, reject a reused key, replace with a reason, query with a filter"
  ) { h =>
    val run = h.id("v")
    val a = vectorOf(h, run, "a", 1, "text a")
    val b = vectorOf(h, run, "b", 2, "text b")
    val c = vectorOf(h, run, "c", 3, "text c")
    val first = h.vectors.put(h.vectorIndex, Seq(a, b, c), None)
    assertEquals(first.written.toSet, Set(a.key, b.key, c.key))
    assertEquals((first.skipped, first.rejected), (Nil, Nil))
    // a reload is free: nothing is written
    val again = h.vectors.put(h.vectorIndex, Seq(a, b, c), None)
    assertEquals((again.written, again.skipped.toSet), (Nil, Set(a.key, b.key, c.key)))
    // the same key with other text is rejected, and the stored vector is unchanged
    val other =
      a.copy(metadata = a.metadata.copy(textHash = Hashing.sha256Hex(bytes("another text"))))
    val reuse = h.vectors.put(h.vectorIndex, Seq(other), None)
    assertEquals(reuse.rejected, List(RejectedVector(a.key, "key reused with different text")))
    intercept[MalformedItem](h.vectors.put(h.vectorIndex, Seq(other), Some(" ")))
    // with a reason it is replaced and recorded
    val replaced = h.vectors.put(h.vectorIndex, Seq(other), Some("template v2"))
    assertEquals(replaced.replaced, List(ReplacedVector(a.key, "template v2")))
    // the query: nearest first, filter on filterable keys, metadata and pointers returned
    val byRun = Some(MetaFilter.Eq("runId", MetaValue.Text(run)))
    val hits = eventually(h)(h.vectors.query(h.vectorIndex, a.embedding, 3, byRun))(_.size == 3)
    assertEquals(hits.map(_.key).toSet, Set(a.key, b.key, c.key))
    assertEquals(hits.head.key, a.key)
    assertEquals(hits.head.metadata.textHash, other.metadata.textHash)
    assertEquals(hits.head.metadata.textS3Uri, a.metadata.textS3Uri)
    assert(hits.head.distance < 0.01f, hits.head.distance.toString)
    val one = h.vectors.query(
      h.vectorIndex,
      a.embedding,
      3,
      Some(
        MetaFilter.And(
          List(
            byRun.get,
            MetaFilter.Eq("researcherId", MetaValue.Text(b.metadata.text("researcherId").get))
          )
        )
      )
    )
    assertEquals(one.map(_.key), List(b.key))
    val years = h.vectors.query(
      h.vectorIndex,
      a.embedding,
      3,
      Some(MetaFilter.And(List(byRun.get, MetaFilter.Range("windowStartYear", Some(2000L), None))))
    )
    assertEquals(years, Nil)
    assertEquals(
      h.vectors.query(
        h.vectorIndex,
        a.embedding,
        3,
        Some(MetaFilter.Eq("runId", MetaValue.Text(run + "-none")))
      ),
      Nil
    )
  }

  contractTest(
    "vectors: invalid vectors are rejected before any write, and a filter on a pointer key is refused"
  ) { h =>
    val run = h.id("v")
    val good = vectorOf(h, run, "a", 1, "text a")
    val badDim = good.copy(embedding = good.embedding.take(h.dimension - 1))
    val longValue = good.copy(metadata =
      good.metadata.copy(filterable =
        good.metadata.filterable + ("researcherId" -> MetaValue.Text("x" * 257))
      )
    )
    val noModel = good.copy(metadata =
      good.metadata.copy(filterable = good.metadata.filterable - "embeddingModel")
    )
    val r = h.vectors.put(h.vectorIndex, Seq(badDim, longValue, noModel), None)
    assertEquals((r.written, r.skipped), (Nil, Nil))
    assertEquals(r.rejected.size, 3)
    assert(
      r.rejected.exists(_.reason.contains("dimension")) && r.rejected.exists(
        _.reason.contains("over 256")
      ) && r.rejected.exists(_.reason.contains("embeddingModel"))
    )
    intercept[MalformedItem](
      h.vectors.query(
        h.vectorIndex,
        good.embedding,
        3,
        Some(MetaFilter.Eq("textS3Uri", MetaValue.Text("x")))
      )
    )
    assertEquals(
      h.vectors
        .query(h.vectorIndex, good.embedding, 3, Some(MetaFilter.Eq("runId", MetaValue.Text(run)))),
      Nil
    )
  }
}
