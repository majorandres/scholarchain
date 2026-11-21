package org.scholarchain.storage

import org.scholarchain.storage.fake.ItemJson

class RetryAndSerializationSpec extends munit.FunSuite {

  // ---------------------------------------------------------------- RetryPolicy

  test("backoff ceiling doubles from baseDelayMs and is capped at maxDelayMs") {
    val p = new RetryPolicy(10, 200, 1000, Sleeper.Real, _ => 0L)
    assertEquals((1 to 5).map(p.ceilingMs).toList, List(200L, 400L, 800L, 1000L, 1000L))
    assertEquals(p.ceilingMs(500), 1000L) // no overflow for a large attempt number
  }

  test("equal jitter keeps the delay between half the ceiling and the ceiling") {
    val low = new RetryPolicy(5, 200, 1000, Sleeper.Real, _ => 0L)
    val high = new RetryPolicy(5, 200, 1000, Sleeper.Real, b => b - 1)
    assertEquals((low.delayMs(2), high.delayMs(2)), (200L, 400L))
  }

  test("run retries only transient errors, at most maxAttempts times") {
    val sleeper = new RecordingSleeper
    val p = TestRetry.policy(sleeper, 4)
    var calls = 0
    val e = intercept[RetriesExhausted](p.run(_.isInstanceOf[IllegalStateException]) {
      calls += 1
      throw new IllegalStateException("transient")
    })
    assertEquals((calls, e.attempts, sleeper.waits.size), (4, 4, 3))

    calls = 0
    intercept[IllegalArgumentException](p.run(_.isInstanceOf[IllegalStateException]) {
      calls += 1
      throw new IllegalArgumentException("not transient")
    })
    assertEquals(calls, 1)
    assertEquals(sleeper.waits.size, 3) // no extra wait for the non-transient error
  }

  test("run returns the first success") {
    var calls = 0
    val v = TestRetry.policy(new RecordingSleeper).run(_ => true) {
      calls += 1
      if (calls < 3) throw new RuntimeException("again") else "ok"
    }
    assertEquals((v, calls), ("ok", 3))
  }

  test("a policy with no attempts or an inverted delay range is refused") {
    intercept[IllegalArgumentException](new RetryPolicy(0, 1, 1, Sleeper.Real, _ => 0L))
    intercept[IllegalArgumentException](new RetryPolicy(1, 10, 5, Sleeper.Real, _ => 0L))
  }

  test("the policy is built from storage.retry configuration") {
    val p = RetryPolicy(TestConfig.cfg.storage.retry)
    assertEquals(
      (p.maxAttempts, p.baseDelayMs, p.maxDelayMs),
      (
        TestConfig.cfg.storage.retry.maxAttempts,
        TestConfig.cfg.storage.retry.baseDelayMs,
        TestConfig.cfg.storage.retry.maxDelayMs
      )
    )
  }

  // ---------------------------------------------------------------- serialization

  test("a ledger record survives the item round trip") {
    val r = LedgerRecord(
      "run-1",
      "load#neptune#edges",
      RunStatus.Failed,
      "2026-11-20T12:00:00Z",
      Some("2026-11-20T12:05:00Z"),
      Map("loadId" -> "L-9", "er_run_id" -> "er"),
      Map("edges" -> 12L),
      Some("parse error")
    )
    assertEquals(RunLedgerItems.fromItem(RunLedgerItems.toItem(r)), r)
  }

  test("a ledger item with a missing or unknown field is malformed") {
    val good = RunLedgerItems.toItem(
      LedgerRecord("r", "s", RunStatus.Running, "t", None, Map.empty, Map.empty, None)
    )
    intercept[MalformedItem](RunLedgerItems.fromItem(good - "status"))
    intercept[MalformedItem](RunLedgerItems.fromItem(good.updated("status", Attr.S("DONE"))))
    intercept[MalformedItem](RunLedgerItems.fromItem(good.updated("run_id", Attr.N(3))))
    intercept[MalformedItem](RunLedgerItems.fromItem(good.updated("stage", Attr.S(""))))
  }

  test("items survive the JSON line round trip used by the file-backed fake") {
    val item: Items.Item = Map("k" -> Attr.S("with \"quotes\" and\nnewline"), "n" -> Attr.N(-5L))
    assertEquals(ItemJson.fromLine(ItemJson.toLine(item)), item)
    intercept[MalformedItem](ItemJson.fromLine("{\"a\":{\"X\":\"1\"}}"))
  }

  test("an assignment line is copied as it is, and projected to attributes") {
    val line =
      "{\"schemaVersion\":1,\"entityId\":\"sc-mention:v1:aa\",\"canonicalId\":\"dblp:x/1\"," +
        "\"matchPath\":\"exact_id\",\"clusterSize\":9,\"decisionIds\":[\"d1\"],\"reasons\":[]," +
        "\"policyVersion\":\"er-policy-v2\",\"provenance\":{\"sourceDataset\":\"dblp\",\"runId\":\"sc-run:v1:er\"}}"
    val e = EntityLinkEntry.fromAssignmentLine(line)
    assertEquals(e.mentionKey, "sc-mention:v1:aa")
    assertEquals(e.erRunId, "sc-run:v1:er")
    assertEquals(e.clusterSize, 9L)
    assertEquals(e.recordJson, line) // verbatim, A8 and L15
    assertEquals(EntityLinkEntry.fromItem(EntityLinkEntry.toItem(e)), e)
  }

  test("assignment lines with missing, empty or wrongly typed fields are malformed") {
    val ok =
      "{\"entityId\":\"m\",\"canonicalId\":\"c\",\"matchPath\":\"p\",\"clusterSize\":1,\"policyVersion\":\"v\",\"provenance\":{\"runId\":\"r\"}}"
    EntityLinkEntry.fromAssignmentLine(ok)
    List(
      ok.replace("\"entityId\":\"m\",", ""),
      ok.replace("\"canonicalId\":\"c\"", "\"canonicalId\":\"\""),
      ok.replace("\"clusterSize\":1", "\"clusterSize\":\"1\""),
      ok.replace("\"clusterSize\":1", "\"clusterSize\":1.5"),
      ok.replace("\"provenance\":{\"runId\":\"r\"}", "\"provenance\":{}"),
      "[1,2]",
      ""
    ).foreach(bad => intercept[MalformedItem](EntityLinkEntry.fromAssignmentLine(bad)))
  }

  test("the run manifest round trips, is deterministic, and rejects unknown versions") {
    val m = ObjectRunManifest(
      ObjectRunManifest.SchemaVersion,
      "run-1",
      "graph",
      List(ManifestFile("a", 1, "aa"), ManifestFile("b", 2, "bb"))
    )
    assertEquals(ObjectRunManifest.fromJson(ObjectRunManifest.toJson(m)), m)
    assertEquals(ObjectRunManifest.toJson(m), ObjectRunManifest.toJson(m))
    intercept[MalformedItem](
      ObjectRunManifest.fromJson(ObjectRunManifest.toJson(m.copy(schemaVersion = 99)))
    )
    intercept[MalformedItem](ObjectRunManifest.fromJson("{\"schemaVersion\":1}"))
    intercept[MalformedItem](ObjectRunManifest.fromJson("nope"))
  }

  test("object keys: <purpose>/run=<runId>/<path>, colons in run IDs become dashes") {
    assertEquals(
      ObjectKeys.runKey("graph", "sc-run:v1:0818", "export/x.csv"),
      "graph/run=sc-run-v1-0818/export/x.csv"
    )
    List("", "/a", "a//b", "a/../b", "a\\b", "./a").foreach(rel =>
      intercept[MalformedItem](ObjectKeys.runKey("graph", "r", rel))
    )
    intercept[MalformedItem](ObjectKeys.runKey("graph", "bad run id", "a"))
    intercept[MalformedItem](ObjectKeys.runKey("a/b", "r", "a"))
  }

  test("table schemas match the keys of infra/terraform/modules/dynamodb") {
    assertEquals(
      TableSchemas.all.map(s => (s.logicalName, s.hashKey, s.rangeKey, s.ttlAttribute)),
      List(
        ("RunLedger", "run_id", Some("stage"), None),
        ("EntityLinkCache", "mention_key", None, None),
        ("QuerySession", "session_id", None, Some("expires_at")),
        ("EvidenceBundle", "query_id", Some("bundle_id"), None),
        ("ArtifactRegistry", "artifact_id", Some("version"), None)
      )
    )
    assertEquals(
      TableSchemas.ArtifactRegistry.indexes,
      List(IndexSchema("by-run", "run_id", Some("artifact_id")))
    )
  }
}
