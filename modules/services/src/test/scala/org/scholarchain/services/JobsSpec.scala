package org.scholarchain.services

import org.scholarchain.rag.{LlmFailure, LlmPort, LlmReply, LlmRequest}

import java.util.concurrent.CountDownLatch

/** Job state: stale jobs, failed jobs and their typed errors (S3, S7). */
class JobsSpec extends munit.FunSuite {

  import TestKit.{query, Q}

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(120, "s")

  test("a job whose heartbeat is older than staleAfterMs reads as FAILED JOB_ABANDONED") {
    val clock = new ManualClock
    val llm = new ControlledLlm(TestKit.replay())
    llm.gate = Some(new CountDownLatch(1))
    Harness.run(clock = clock, llm = llm) { h =>
      val ref = h.post("/v1/query", query(Q.ByYear, "async")).json
      val jobId = ref("jobId").str
      assert(Harness.eventually()(h.get("/v1/jobs/" + jobId).json("state").str == "RUNNING"))
      // RUNNING is stored before the planning stage. Every stage write stamps `updatedAt` with the
      // clock, so wait until the job is held inside the model call: no stage write can follow
      // (the callback runs before the call), and the clock may be moved without a race (m1).
      assert(Harness.eventually()(llm.calls.get() >= 1), "the job reached the held model call")

      clock.advance(h.app.cfg.services.jobs.staleAfterMs.toLong) // exactly the limit: not yet
      assertEquals(h.get("/v1/jobs/" + jobId).json("state").str, "RUNNING")
      clock.advance(1)
      val job = h.get("/v1/jobs/" + jobId)
      assertEquals(job.status, 200)
      assertEquals(job.json("state").str, "FAILED")
      assertEquals(job.json("error")("code").str, "JOB_ABANDONED")

      val result = h.get("/v1/jobs/" + jobId + "/result")
      assertEquals(result.status, 503)
      assertEquals(result.code, "JOB_ABANDONED")
      assertEquals(result.error("retryable").bool, true)
      assertEquals(result.error("requestId").str, result.header("X-Request-Id").get)
      assertEquals(result.error("traceId").str, result.header("X-Trace-Id").get)

      // the task was alive after all: it finishes and its result is stored
      llm.gate.foreach(_.countDown())
      assert(Harness.eventually()(h.get("/v1/jobs/" + jobId).json("state").str == "SUCCEEDED"))
    }
  }

  test(
    "a job that fails because the graph cannot be read: FAILED DEPENDENCY_UNAVAILABLE, 503 for a sync caller"
  ) {
    var faults: FaultyBackends = null
    Harness.run(backends = Some { c =>
      faults = new FaultyBackends(new FixtureBackends(TestKit.world, TestKit.replay(), c))
      faults
    }) { h =>
      assertEquals(h.get("/readyz").status, 200) // the startup check has passed
      faults.graphFault.failure = Some(() => new IllegalStateException("the snapshot is gone"))

      val ref = h.post("/v1/query", query(Q.ByYear, "async")).json
      val jobId = ref("jobId").str
      assert(Harness.eventually()(h.get("/v1/jobs/" + jobId).json("state").str == "FAILED"))
      val job = h.get("/v1/jobs/" + jobId).json
      assertEquals(job("error")("code").str, "DEPENDENCY_UNAVAILABLE")
      assert(!job.render().contains("the snapshot is gone"), "no exception text in a job")
      val result = h.get("/v1/jobs/" + jobId + "/result")
      assertEquals(result.status, 503)
      assertEquals(result.code, "DEPENDENCY_UNAVAILABLE")

      val sync = h.post("/v1/query", query(Q.CoauthorBreadth, "sync"))
      assertEquals(sync.status, 503, sync.text)
      assertEquals(sync.code, "DEPENDENCY_UNAVAILABLE")
      assertEquals(sync.error("requestId").str, sync.header("X-Request-Id").get)
      assertEquals(
        h.get("/v1/explain/" + ref("queryId").str).status,
        404,
        "a failed job has no audit"
      )
    }
  }

  test("a wall clock that steps backwards does not stop a job from finishing") {
    // seen on a VM: the clock moved back while a job ran, so `updatedAt` came before `createdAt`
    // and every later write of the job was invalid. Job times never go backwards.
    val clock = new ManualClock
    val llm = new ControlledLlm(TestKit.replay())
    llm.gate = Some(new CountDownLatch(1))
    Harness.run(clock = clock, llm = llm) { h =>
      val jobId = h.post("/v1/query", query(Q.ByYear, "async")).json("jobId").str
      assert(Harness.eventually()(h.get("/v1/jobs/" + jobId).json("state").str == "RUNNING"))
      clock.advance(-60000)
      llm.gate.foreach(_.countDown())
      assert(
        Harness.eventually()(h.get("/v1/jobs/" + jobId).json("state").str == "SUCCEEDED"),
        h.log.lines.filter(_.contains("job-")).mkString("\n")
      )
      val job = h.get("/v1/jobs/" + jobId).json
      assert(
        java.time.Instant
          .parse(job("updatedAt").str)
          .compareTo(java.time.Instant.parse(job("createdAt").str)) >= 0
      )
    }
  }

  test("an unexpected failure of the workflow is FAILED INTERNAL with a fixed message") {
    val boom = new LlmPort {
      def complete(r: LlmRequest): Either[LlmFailure, LlmReply] =
        throw new IllegalStateException("boom-secret-detail")
    }
    Harness.run(llm = boom) { h =>
      val ref = h.post("/v1/query", query(Q.ByYear, "async")).json
      val jobId = ref("jobId").str
      assert(Harness.eventually()(h.get("/v1/jobs/" + jobId).json("state").str == "FAILED"))
      val job = h.get("/v1/jobs/" + jobId)
      assertEquals(job.json("error")("code").str, "INTERNAL")
      assert(!job.text.contains("boom-secret-detail"))
      val result = h.get("/v1/jobs/" + jobId + "/result")
      assertEquals(result.status, 500)
      assertEquals(result.code, "INTERNAL")

      val sync = h.post("/v1/query", query(Q.CoauthorBreadth, "sync"))
      assertEquals(sync.status, 500, sync.text)
      assertEquals(sync.code, "INTERNAL")
      assert(!sync.text.contains("boom-secret-detail"))
      assert(h.log.lines.exists(_.contains("job-failed")), "the failure is logged by class name")
      assert(!h.log.lines.exists(_.contains("boom-secret-detail")), "never by message")
    }
  }
}
