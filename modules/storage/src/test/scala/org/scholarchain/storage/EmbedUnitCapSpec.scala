package org.scholarchain.storage

/** The per-run unit cap `EmbedOptions.maxUnits` (phase-15 L4, the vector budget). The fake port
  * counts every call and every text, so each test shows what reached "Voyage".
  */
class EmbedUnitCapSpec extends munit.FunSuite {
  import EmbedFixture._

  private def accounted(o: EmbedOutcome): Unit = {
    val c = o.counts
    assertEquals(c.units, c.written + c.skipped + c.rejected + c.failedUnits + c.notReached)
    o.perIndex.values.foreach(p => assert(p.accounted, p.line))
  }

  private def ids(n: Int): List[String] = (1 to n).map("R" + _).toList

  test("a cap reached exactly at N makes no further embedding call") {
    val fx = new EmbedFixture(batchSize = 2, maxConcurrency = 1)
    val port = fx.newPort()
    val o = fx.run(port, researchers(ids(6)), maxUnits = Some(4))
    accounted(o)
    assertEquals(port.calls, 2, "two batches of 2 reach the cap; the third batch sends nothing")
    assertEquals(port.texts, 4L)
    assertEquals(o.counts.written, 4L)
    assertEquals(o.counts.notReached, 2L)
    assertEquals(o.maxUnits, Some(4))
    assert(o.stopReason.exists(_.contains("unit cap reached")), o.stopReason.toString)
    assert(o.ok, "a run stopped only by the unit cap is ok: " + o.toString)
    assertEquals(o.exitCode, 0)
    assert(o.unitCapOnly)
    assertEquals(port.embeddedTexts.sorted, ids(4).map(textOf).sorted, "the first 4 in file order")
    val run = fx.stages()("embed#run")
    assertEquals(run.status, RunStatus.Succeeded)
    assertEquals(run.attributes.get("maxUnits"), Some("4"))
    assert(run.attributes("stopReason").contains("unit cap reached"), run.attributes.toString)
    assertEquals(run.counts("notReached"), 2L)
  }

  test("the unit cap plus a failed batch is not ok") {
    val fx = new EmbedFixture(batchSize = 2, maxConcurrency = 1)
    val port = fx.newPort()
    port.failWhen(_ == 1, EmbeddingFailure.Permanent(None, 1, "boom"))
    val o = fx.run(port, researchers(ids(6)), maxUnits = Some(4))
    accounted(o)
    assertEquals(o.counts.failedUnits, 2L)
    assertEquals(o.counts.notReached, 2L)
    assert(o.stopReason.exists(_.contains("unit cap reached")), o.stopReason.toString)
    assert(!o.ok)
    assertEquals(o.exitCode, 1)
  }

  test("the unit cap plus the token cap is not ok") {
    val fx = new EmbedFixture(batchSize = 2, maxConcurrency = 1, maxTokens = 15L)
    val port = fx.newPort(tokensPerText = 10L)
    val o = fx.run(port, researchers(ids(8)), maxUnits = Some(6))
    accounted(o)
    assert(!o.ok, o.toString)
    assert(!o.unitCapOnly)
    assertEquals(o.exitCode, 1)
  }

  test("the unit cap first, the token cap crossed later: not ok, both recorded (review 1)") {
    val fx = new EmbedFixture(batchSize = 2, maxConcurrency = 1, maxTokens = 25L)
    val port = fx.newPort(tokensPerText = 10L)
    val o = fx.run(port, researchers(ids(6)), maxUnits = Some(3))
    accounted(o)
    assertEquals(port.texts, 3L)
    assert(o.stopReason.exists(_.startsWith("unit cap reached")), o.stopReason.toString)
    assert(o.furtherStops.exists(_.startsWith("token cap reached")), o.furtherStops.toString)
    assert(!o.unitCapOnly)
    assert(!o.ok)
    assertEquals(o.exitCode, 1)
    val run = fx.stages()("embed#run")
    assertEquals(run.status, RunStatus.Failed)
    assert(run.attributes("furtherStops").contains("token cap reached"), run.attributes.toString)
    assertEquals(run.attributes.get("maxUnits"), Some("3"))
  }

  test("the unit cap first, the token cap crossed later, in one concurrent group: not ok") {
    val fx = new EmbedFixture(batchSize = 2, maxConcurrency = 2, maxTokens = 25L)
    val port = fx.newPort(tokensPerText = 10L)
    val o = fx.run(port, researchers(ids(6)), maxUnits = Some(3))
    accounted(o)
    assertEquals(port.texts, 3L)
    assert(o.furtherStops.exists(_.startsWith("token cap reached")), o.furtherStops.toString)
    assert(!o.unitCapOnly)
    assertEquals(o.exitCode, 1)
  }

  test("after the stop no batch is looked up, and a later lookup failure cannot make exit 1") {
    // A lookup of any key of R5..R8 (batches 3 and 4) would fail. It must never happen.
    val late = (5 to 8).map(i => keyOf("R" + i)).toSet
    final class CountingGet extends fake.InMemoryVectorBackend {
      var gets = 0
      var lateGets = 0
      override def getVectors(index: String, keys: Seq[String]): Map[String, VectorMetadata] = {
        gets += 1
        if (keys.exists(late.contains)) {
          lateGets += 1
          throw new java.io.IOException("down")
        }
        super.getVectors(index, keys)
      }
    }
    val backend = new CountingGet
    val fx = new EmbedFixture(batchSize = 2, maxConcurrency = 1, inner = backend)
    val port = fx.newPort()
    val o = fx.run(port, researchers(ids(8)), maxUnits = Some(2))
    accounted(o)
    assertEquals(backend.lateGets, 0, "batches 3 and 4 come after the stop and are not looked up")
    // the same lookups as a run over only the first two batches
    val backend4 = new CountingGet
    val fx4 = new EmbedFixture(batchSize = 2, maxConcurrency = 1, inner = backend4)
    fx4.run(fx4.newPort(), researchers(ids(4)), maxUnits = Some(2))
    assertEquals(backend.gets, backend4.gets)
    assertEquals(port.texts, 2L)
    assertEquals(o.counts.failures, 0L)
    assertEquals(o.counts.notReached, 6L)
    assert(o.ok, o.toString)
    assertEquals(o.exitCode, 0)
    val st = fx.stages()
    assert(!st.contains("embed#researcher-profile-v1#00003"), st.keySet.toString)
    assertEquals(st("embed#researcher-profile-v1#00002").status, RunStatus.Succeeded)
  }

  test("a capped batch is Succeeded with a cap note; the status does not depend on later events") {
    val fx = new EmbedFixture(batchSize = 2, maxConcurrency = 1)
    val port = fx.newPort()
    val o = fx.run(port, researchers(ids(6)), maxUnits = Some(3))
    assert(o.ok, o.toString)
    val st = fx.stages()
    val b2 = st("embed#researcher-profile-v1#00002")
    assertEquals(b2.status, RunStatus.Succeeded)
    assertEquals(b2.counts("notReached"), 1L)
  }

  test("a cap of 0 makes zero embedding calls") {
    val fx = new EmbedFixture(batchSize = 2, maxConcurrency = 2)
    val port = fx.newPort()
    val o = fx.run(port, researchers(ids(5)), maxUnits = Some(0))
    accounted(o)
    assertEquals(port.calls, 0)
    assertEquals(port.texts, 0L)
    assertEquals(o.counts.written, 0L)
    assertEquals(o.counts.notReached, 5L)
    assertEquals(o.counts.calls, 0L)
    assert(o.stopReason.exists(_.contains("unit cap reached")), o.stopReason.toString)
    assert(o.ok)
    assertEquals(o.exitCode, 0)
  }

  test("an input below the cap is unaffected") {
    val fx = new EmbedFixture(batchSize = 2)
    val port = fx.newPort()
    val o = fx.run(port, researchers(ids(5)), maxUnits = Some(100))
    accounted(o)
    assertEquals(port.calls, 3)
    assertEquals(o.counts.written, 5L)
    assertEquals(o.counts.notReached, 0L)
    assertEquals(o.maxUnits, Some(100))
    assert(o.ok, o.toString)
  }

  test("an input of exactly N units is not a stop") {
    val fx = new EmbedFixture(batchSize = 2)
    val port = fx.newPort()
    val o = fx.run(port, researchers(ids(4)), maxUnits = Some(4))
    assert(o.ok, o.toString)
    assertEquals(o.stopReason, None)
    assertEquals(o.counts.written, 4L)
  }

  test("a batch of 128 is trimmed so the total never exceeds N") {
    val fx = new EmbedFixture(batchSize = 128, maxConcurrency = 1)
    val port = fx.newPort()
    val o = fx.run(port, researchers(ids(300)), maxUnits = Some(100))
    accounted(o)
    assertEquals(port.calls, 1, "the first batch is trimmed to 100 and the others are not sent")
    assertEquals(port.texts, 100L)
    assertEquals(port.batches, List(100))
    assertEquals(o.counts.written, 100L)
    assertEquals(o.counts.notReached, 200L)
  }

  test("a trimmed batch also holds in a concurrent group") {
    val fx = new EmbedFixture(batchSize = 3, maxConcurrency = 4)
    val port = fx.newPort()
    val o = fx.run(port, researchers(ids(12)), maxUnits = Some(5))
    accounted(o)
    assertEquals(port.texts, 5L)
    assertEquals(port.batches.sorted, List(2, 3))
    assertEquals(o.counts.notReached, 7L)
  }

  test("skipped units do not count against the cap, and a rerun resumes past the cap") {
    val fx = new EmbedFixture(batchSize = 2, maxConcurrency = 1)
    val units = researchers(ids(6))
    val first = fx.run(fx.newPort(), units, maxUnits = Some(2))
    assertEquals(first.counts.written, 2L)
    val port = fx.newPort()
    val second = fx.run(port, units, maxUnits = Some(2))
    accounted(second)
    assertEquals(second.counts.skipped, 2L, "R1 and R2 are already embedded")
    assertEquals(port.texts, 2L, "the cap of 2 applies to new embeddings only")
    assertEquals(port.embeddedTexts.sorted, List("R3", "R4").map(textOf).sorted)
    assertEquals(second.counts.written, 2L)
    assertEquals(second.counts.notReached, 2L)
  }

  test("a negative cap is refused before any call") {
    val fx = new EmbedFixture(batchSize = 2)
    val port = fx.newPort()
    intercept[MalformedItem](fx.run(port, researchers(ids(2)), maxUnits = Some(-1)))
    assertEquals(port.calls, 0)
  }

  test("no cap (None) leaves the run as before") {
    val fx = new EmbedFixture(batchSize = 2)
    val port = fx.newPort()
    val o = fx.run(port, researchers(ids(5)))
    assertEquals(o.maxUnits, None)
    assertEquals(o.counts.written, 5L)
    assert(o.ok, o.toString)
  }
}
