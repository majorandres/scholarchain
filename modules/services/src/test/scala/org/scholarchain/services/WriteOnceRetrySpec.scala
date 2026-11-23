package org.scholarchain.services

import java.io.IOException
import software.amazon.awssdk.core.exception.SdkClientException

/** Phase 13, N7 (Phase 10 G4): inside a job, the write-once audit put and the evidence-item puts
  * are retried within `services.retry.maxAttempts` attempts. A duplicate that already landed reads
  * as Unchanged, so the repeat is safe. No other write is retried.
  */
class WriteOnceRetrySpec extends munit.FunSuite {

  import TestKit.{query, Q}

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(120, "s")

  private val transient: () => Throwable = () =>
    SdkClientException.builder().message("throttled").cause(new IOException("reset")).build()

  private def withFaults[T](f: (Harness, FaultyBackends) => T): T = {
    var faults: FaultyBackends = null
    Harness.run(backends = Some { c =>
      faults = new FaultyBackends(new FixtureBackends(TestKit.world, TestKit.replay(), c))
      faults
    })(h => f(h, faults))
  }

  test("N7: an audit put that fails once is retried and the evidence is persisted") {
    withFaults { (h, faults) =>
      faults.bundlesFault.only = _ == "write"
      faults.bundlesFault.failFirst(1, transient)
      val r = h.post("/v1/query", query(Q.ByYear))
      assertEquals(r.status, 200, r.text)
      assert(r.json.obj.get("evidencePersisted").isEmpty, "the audit landed: " + r.text)
      assertEquals(faults.bundlesFault.calls.get(), 2, "one failure, one success")
      assertEquals(h.get("/v1/explain/" + r.json("queryId").str).status, 200)
    }
  }

  test("N7: an evidence-item put that fails once is retried and the items are persisted") {
    withFaults { (h, faults) =>
      faults.bundlesFault.only = _ == "writeItems"
      faults.bundlesFault.failFirst(1, transient)
      val r = h.post("/v1/query", query(Q.ByYear))
      assertEquals(r.status, 200, r.text)
      assert(r.json.obj.get("evidencePersisted").isEmpty, "the items landed: " + r.text)
      assertEquals(faults.bundlesFault.calls.get(), 2, "one failure, one success")
    }
  }

  test("N7: a put that always fails is attempted services.retry.maxAttempts times, no more") {
    withFaults { (h, faults) =>
      val max = h.app.cfg.services.retry.maxAttempts
      assert(max > 1, "the default policy retries")
      faults.bundlesFault.only = n => n == "write" || n == "writeItems"
      faults.bundlesFault.failure = Some(transient)
      val r = h.post("/v1/query", query(Q.ByYear))
      assertEquals(r.status, 200, r.text)
      assertEquals(r.json("evidencePersisted").bool, false)
      assertEquals(r.json("evidenceNotPersisted").arr.map(_.str).toList, List("audit", "items"))
      assertEquals(faults.bundlesFault.calls.get(), 2 * max, "write and writeItems, max each")
    }
  }

  test("N7: a failure that is not transient is not retried") {
    withFaults { (h, faults) =>
      faults.bundlesFault.only = _ == "write"
      faults.bundlesFault.failure = Some(() => new IllegalStateException("x"))
      val r = h.post("/v1/query", query(Q.ByYear))
      assertEquals(r.status, 200, r.text)
      assertEquals(faults.bundlesFault.calls.get(), 1)
    }
  }

  test("N7: the guard retries only through callWriteOnce, an ordinary write is one attempt") {
    val cfg = TestKit.cfg()
    val g = new Guards(cfg, new ManualClock, _ => (), () => 0.5)(Downstream.Tables)
    var n = 0
    intercept[SdkClientException](g.call(idempotentRead = false) { n += 1; throw transient() })
    assertEquals(n, 1, "an ordinary write is one attempt")
    n = 0
    intercept[SdkClientException](g.callWriteOnce { n += 1; throw transient() })
    assertEquals(n, cfg.services.retry.maxAttempts)
  }
}
