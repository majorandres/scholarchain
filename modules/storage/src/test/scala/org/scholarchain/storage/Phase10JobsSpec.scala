package org.scholarchain.storage

import org.scholarchain.core.{Hashing, IdempotencyRecord, JobRecord, JobState, StableIds}
import org.scholarchain.storage.fake.{FileItemTable, InMemoryItemTable}

import java.nio.file.Files
import java.time.{Duration, Instant}
import java.util.concurrent.{CountDownLatch, Executors, TimeUnit}
import java.util.concurrent.atomic.AtomicReference
import upickle.default.write

/** Phase 10 wave 1 (S3, S4, R-7): job and idempotency records through the `QuerySessions` port. */
class Phase10JobsSpec extends munit.FunSuite {

  private val JobTtl = 7200L
  private val IdemTtl = 86400L
  private val OtherBody = Hashing.contentHash("{\"question\":\"Another?\"}")

  /** A movable clock, so expiry needs no sleeping. */
  private final class Env(table: ItemTable) {
    val now = new AtomicReference[Instant](P10.T0)
    val sessions = new TableQuerySessions(table, () => now.get())
    val jobs = new QueryJobs(sessions, JobTtl)
    val idem = new IdempotencyClaims(sessions, IdemTtl)
    def raw(id: String): Option[Items.Item] = table.get(Key(id))
  }

  private def memory(): (String, Env) =
    "in-memory" -> new Env(new InMemoryItemTable(TableSchemas.QuerySession, 25))

  private def file(): (String, Env) =
    "file" -> new Env(
      FileItemTable.open(TableSchemas.QuerySession, 25, Files.createTempDirectory("p10jobs-"))
    )

  private def both(body: (String, Env) => Unit): Unit =
    List(memory(), file()).foreach { case (n, e) => body(n, e) }

  // ------------------------------------------------------------------------- jobs

  test("job: create is conditional, the payload is the core JSON, the TTL runs from createdAt") {
    both { (n, e) =>
      val job = P10.queued(1)
      assertEquals(e.jobs.create(job), CreateResult.Created, n)
      assertEquals(e.jobs.create(job.copy(stage = Some("other"))), CreateResult.AlreadyExists, n)
      assertEquals(e.jobs.get(job.jobId), Some(job), n)
      val item = e.raw(job.jobId).getOrElse(fail(n + ": absent"))
      assertEquals(Items.str(item, "session_id"), Some(job.jobId), n)
      assertEquals(Items.str(item, "payload"), Some(write(job)), n)
      assertEquals(Items.num(item, "created_at"), Some(P10.T0.getEpochSecond), n)
      assertEquals(Items.num(item, "expires_at"), Some(P10.T0.getEpochSecond + JobTtl), n)
    }
  }

  test("job: update replaces; an unknown job is NotFound; createdAt and queryId cannot change") {
    both { (n, e) =>
      val job = P10.queued(1)
      assertEquals(e.jobs.update(job), JobUpdateResult.NotFound, n)
      e.jobs.create(job)
      val running = JobRecord.running(job, Some("plan"), P10.T0.plusSeconds(1))
      assertEquals(e.jobs.update(running), JobUpdateResult.Updated, n)
      assertEquals(e.jobs.get(job.jobId), Some(running), n)
      val later = JobRecord.running(running, Some("retrieve"), P10.T0.plusSeconds(2))
      assertEquals(e.jobs.update(later), JobUpdateResult.Updated, n)
      assertEquals(e.jobs.get(job.jobId).flatMap(_.stage), Some("retrieve"), n)
      // the expiry is still from createdAt, not from the update
      assertEquals(
        Items.num(e.raw(job.jobId).get, "expires_at"),
        Some(P10.T0.getEpochSecond + JobTtl),
        n
      )
      intercept[MalformedItem](
        e.jobs.update(later.copy(createdAt = P10.T0.plusSeconds(1).toString))
      )
      assertEquals(e.jobs.get(job.jobId), Some(later), n)
    }
  }

  test("job: a finished job is never replaced by a different record") {
    both { (n, e) =>
      val job = P10.queued(1)
      e.jobs.create(job)
      val done = P10.succeeded(job)
      assertEquals(e.jobs.update(done), JobUpdateResult.Updated, n)
      // back to RUNNING or QUEUED, or on to FAILED: refused, the stored job is reported
      List(
        JobRecord.running(job, Some("late"), P10.T0.plusSeconds(9)),
        job,
        P10.failed(job, P10.T0.plusSeconds(9))
      ).foreach(r =>
        assertEquals(e.jobs.update(r), JobUpdateResult.TerminalKept(done), n + " " + r.state)
      )
      assertEquals(e.jobs.get(job.jobId), Some(done), n)
      // the same record again is accepted (a retried final write)
      assertEquals(e.jobs.update(done), JobUpdateResult.Updated, n)
      // FAILED is final too
      val j2 = P10.queued(2)
      e.jobs.create(j2)
      val f = P10.failed(j2)
      e.jobs.update(f)
      assertEquals(e.jobs.update(P10.succeeded(j2)), JobUpdateResult.TerminalKept(f), n)
      assertEquals(e.jobs.get(j2.jobId).map(_.state), Some(JobState.Failed), n)
    }
  }

  test("job: an invalid record is refused before any write") {
    both { (n, e) =>
      val job = P10.queued(1)
      intercept[MalformedItem](e.jobs.create(job.copy(jobId = StableIds.jobId(P10.queryId(2)))))
      intercept[MalformedItem](e.jobs.create(job.copy(state = JobState.Succeeded)))
      intercept[MalformedItem](e.jobs.create(job.copy(requestId = "")))
      assertEquals(e.jobs.get(job.jobId), None, n)
      assertEquals(e.raw(job.jobId), None, n)
      assertEquals(e.jobs.get(StableIds.jobId(P10.queryId(7))), None, n)
    }
  }

  test("job: a result larger than the item limit fails typed on create and on update") {
    both { (n, e) =>
      val job = P10.queued(1)
      e.jobs.create(job)
      val huge = P10.succeeded(job, "z" * (ItemLimits.MaxItemBytes.toInt + 100))
      val t = intercept[ItemTooLarge](e.jobs.update(huge))
      assertEquals(t.key, job.jobId, n)
      assertEquals(e.jobs.get(job.jobId), Some(job), n)
      val j2 = P10.queued(2)
      intercept[ItemTooLarge](
        e.jobs.create(P10.succeeded(j2, "z" * (ItemLimits.MaxItemBytes.toInt + 100)))
      )
      assertEquals(e.jobs.get(j2.jobId), None, n)
      // an answer of about 300 KB fits
      val ok = P10.succeeded(job, "q" * 300000)
      assertEquals(e.jobs.update(ok), JobUpdateResult.Updated, n)
      assertEquals(e.jobs.get(job.jobId), Some(ok), n)
    }
  }

  test("job: an expired job is gone for reads and updates") {
    both { (n, e) =>
      val job = P10.queued(1)
      e.jobs.create(job)
      e.now.set(P10.T0.plusSeconds(JobTtl - 1))
      assertEquals(e.jobs.get(job.jobId), Some(job), n)
      e.now.set(P10.T0.plusSeconds(JobTtl))
      assertEquals(e.jobs.get(job.jobId), None, n)
      assertEquals(e.jobs.lookup(job.jobId), RecordLookup.Absent, n)
      assertEquals(
        e.jobs.update(JobRecord.running(job, None, P10.T0.plusSeconds(1))),
        JobUpdateResult.NotFound,
        n
      )
    }
  }

  test("job: a corrupt payload is a typed error, by lookup and by get") {
    both { (n, e) =>
      val job = P10.queued(1)
      val ts = P10.T0.getEpochSecond
      def put(payload: String): Unit =
        e.sessions.save(SessionRecord(job.jobId, ts, ts + JobTtl, payload))
      put("{ not json")
      assert(e.jobs.lookup(job.jobId).isInstanceOf[RecordLookup.Corrupt], n)
      assertEquals(intercept[CorruptRecord](e.jobs.get(job.jobId)).key, job.jobId, n)
      // a valid job of another ID under this key
      put(write(P10.queued(2)))
      val c = e.jobs.lookup(job.jobId)
      assert(c.isInstanceOf[RecordLookup.Corrupt], n)
      assert(c.asInstanceOf[RecordLookup.Corrupt].reasons.exists(_.contains("jobId")), n)
      // JSON that fails core validation
      put(write(job.copy(state = JobState.Succeeded)))
      intercept[CorruptRecord](e.jobs.get(job.jobId))
      // an update over a corrupt job is the same typed error, and writes nothing
      intercept[CorruptRecord](e.jobs.update(JobRecord.running(job, None, P10.T0.plusSeconds(1))))
      // a payload of another kind of record (an audit summary) is corrupt as a job
      put("{\"queryId\":\"x\",\"auditVersion\":\"rag-audit@1\"}")
      intercept[CorruptRecord](e.jobs.get(job.jobId))
    }
  }

  test("namespacing: job, idempotency and audit-summary keys never collide with each other") {
    both { (n, e) =>
      val job = P10.queued(1)
      val rec = P10.idem(1)
      // the audit stage keys its summary by the query ID
      val summary = "{\"summary\":true}"
      e.sessions.save(
        SessionRecord(job.queryId, P10.T0.getEpochSecond, P10.T0.getEpochSecond + 600, summary)
      )
      assertEquals(e.jobs.create(job), CreateResult.Created, n)
      assertEquals(e.idem.claim(rec), ClaimResult.Claimed, n)
      val keys = List(job.queryId, job.jobId, rec.recordKey)
      assertEquals(keys.distinct.size, 3, n)
      assert(job.queryId.startsWith("sc-query:v1:"), n)
      assert(job.jobId.startsWith("sc-job:v1:"), n)
      assert(rec.recordKey.startsWith("sc-idem:v1:"), n)
      assertEquals(e.sessions.get(job.queryId).map(_.payloadJson), Some(summary), n)
      assertEquals(e.jobs.get(job.jobId), Some(job), n)
      assertEquals(e.idem.get(rec.recordKey), Some(rec), n)
      // the three reads are scoped by prefix: a key of one kind is not found as another kind
      assertEquals(e.jobs.get(job.queryId), None, n)
      assertEquals(e.jobs.get(rec.recordKey), None, n)
      assertEquals(e.idem.get(job.jobId), None, n)
      assertEquals(e.idem.get(job.queryId), None, n)
      // and the summary was not changed by the job writes
      assertEquals(e.sessions.get(job.queryId).map(_.payloadJson), Some(summary), n)
    }
  }

  test(
    "TTL sources: the job uses rag.runtime.sessionTtlSeconds, the claim services.idempotency.ttlSeconds"
  ) {
    val table = new InMemoryItemTable(TableSchemas.QuerySession, 25)
    val sessions = new TableQuerySessions(table, () => P10.T0)
    // two different values, so each adapter can only get its own
    val cfg = org.scholarchain.core.ConfigLoader.load(
      TestConfig.env ++ Map(
        "SCHOLARCHAIN_RAG_RUNTIME_SESSION_TTL_SECONDS" -> "1234",
        "SCHOLARCHAIN_SERVICES_IDEMPOTENCY_TTL_SECONDS" -> "5678"
      )
    ) match {
      case Right(c) => c
      case Left(es) => fail(es.mkString("; "))
    }
    assertEquals(cfg.rag.runtime.sessionTtlSeconds, 1234L)
    assertEquals(cfg.services.idempotency.ttlSeconds, 5678L)
    val jobs = QueryJobs.fromConfig(sessions, cfg)
    val idem = IdempotencyClaims.fromConfig(sessions, cfg)
    val job = P10.queued(1)
    val rec = P10.idem(1)
    jobs.create(job)
    idem.claim(rec)
    assertEquals(
      Items.num(table.get(Key(job.jobId)).get, "expires_at"),
      Some(P10.T0.getEpochSecond + cfg.rag.runtime.sessionTtlSeconds)
    )
    assertEquals(
      Items.num(table.get(Key(rec.recordKey)).get, "expires_at"),
      Some(P10.T0.getEpochSecond + cfg.services.idempotency.ttlSeconds)
    )
    intercept[IllegalArgumentException](new QueryJobs(sessions, 0L))
    intercept[IllegalArgumentException](new IdempotencyClaims(sessions, -1L))
  }

  // ------------------------------------------------------------------------- idempotency

  test("claim: the first call claims, the second sees the first record") {
    both { (n, e) =>
      val first = P10.idem(1)
      assertEquals(e.idem.claim(first), ClaimResult.Claimed, n)
      assertEquals(e.idem.claim(first), ClaimResult.Existing(first), n)
      // a second request with the same key and another query ID (and another body) sees the first
      val second = P10.idem(2, body = OtherBody)
      assertEquals(e.idem.claim(second), ClaimResult.Existing(first), n)
      assert(IdempotencyRecord.sameBody(first, P10.BodyHash))
      assert(!IdempotencyRecord.sameBody(first, OtherBody))
      assertEquals(e.idem.get(first.recordKey), Some(first), n)
      assertEquals(e.idem.get(second.queryId), None, n)
      val item = e.raw(first.recordKey).get
      assertEquals(Items.str(item, "payload"), Some(write(first)), n)
      assertEquals(Items.num(item, "expires_at"), Some(P10.T0.getEpochSecond + IdemTtl), n)
    }
  }

  test("claim: another caller or another key is another record") {
    both { (n, e) =>
      assertEquals(e.idem.claim(P10.idem(1)), ClaimResult.Claimed, n)
      assertEquals(e.idem.claim(P10.idem(2, caller = P10.CallerB)), ClaimResult.Claimed, n)
      assertEquals(e.idem.claim(P10.idem(3, key = "key-2")), ClaimResult.Claimed, n)
    }
  }

  test("claim: an invalid record is refused, and no raw caller identity is stored") {
    both { (n, e) =>
      val rec = P10.idem(1)
      intercept[MalformedItem](
        e.idem.claim(rec.copy(recordKey = P10.idem(2, key = "key-2").recordKey))
      )
      intercept[MalformedItem](e.idem.claim(rec.copy(status = 500)))
      intercept[MalformedItem](e.idem.claim(rec.copy(bodyHash = "nothash")))
      assertEquals(e.raw(rec.recordKey), None, n)
      e.idem.claim(rec)
      val stored = Items.str(e.raw(rec.recordKey).get, "payload").get
      assert(!stored.contains("caller-a"), n)
      assert(stored.contains(P10.CallerA), n)
    }
  }

  test("claim: a corrupt existing record is a typed error") {
    both { (n, e) =>
      val rec = P10.idem(1)
      val ts = P10.T0.getEpochSecond
      e.sessions.save(SessionRecord(rec.recordKey, ts, ts + IdemTtl, "garbage"))
      assertEquals(intercept[CorruptRecord](e.idem.claim(rec)).key, rec.recordKey, n)
      assert(e.idem.lookup(rec.recordKey).isInstanceOf[RecordLookup.Corrupt], n)
      intercept[CorruptRecord](e.idem.get(rec.recordKey))
      // the record of another key under this key
      e.sessions.save(
        SessionRecord(rec.recordKey, ts, ts + IdemTtl, write(P10.idem(2, key = "key-9")))
      )
      intercept[CorruptRecord](e.idem.claim(rec))
    }
  }

  test("claim: N threads claim the same record, exactly one Claimed, all others see it") {
    both { (n, e) =>
      val rec = P10.idem(1)
      val results = raceOf(24)(_ => e.idem.claim(rec))
      assertEquals(results.count(_ == ClaimResult.Claimed), 1, n)
      assertEquals(results.count(_ == ClaimResult.Existing(rec)), 23, n)
      assertEquals(e.idem.get(rec.recordKey), Some(rec), n)
    }
  }

  test("claim: N concurrent requests with the same key but their own query IDs make one claim") {
    both { (n, e) =>
      val recs = (1 to 24).map(i => P10.idem(i)).toVector
      val results = raceOf(24)(i => e.idem.claim(recs(i)))
      assertEquals(results.count(_ == ClaimResult.Claimed), 1, n)
      val winnerIdx = results.indexOf(ClaimResult.Claimed)
      val winner = recs(winnerIdx)
      results.zipWithIndex.foreach { case (r, i) =>
        if (i != winnerIdx) assertEquals(r, ClaimResult.Existing(winner), n + " " + i)
      }
      assertEquals(e.idem.get(winner.recordKey), Some(winner), n)
    }
  }

  test("claim: a record that has expired but is not purged yet can be claimed again, once") {
    both { (n, e) =>
      val old = P10.idem(1)
      assertEquals(e.idem.claim(old), ClaimResult.Claimed, n)
      e.now.set(P10.T0.plusSeconds(IdemTtl - 1))
      assertEquals(e.idem.claim(P10.idem(2, at = e.now.get())), ClaimResult.Existing(old), n)
      e.now.set(P10.T0.plusSeconds(IdemTtl + 1))
      assertEquals(e.idem.get(old.recordKey), None, n) // expired for reads, item still stored
      assert(e.raw(old.recordKey).isDefined, n)
      val fresh = P10.idem(3, at = e.now.get())
      assertEquals(e.idem.claim(fresh), ClaimResult.Claimed, n)
      assertEquals(e.idem.get(fresh.recordKey), Some(fresh), n)
      assertEquals(
        Items.num(e.raw(fresh.recordKey).get, "expires_at"),
        Some(e.now.get().getEpochSecond + IdemTtl),
        n
      )
      assertEquals(e.idem.claim(P10.idem(4, at = e.now.get())), ClaimResult.Existing(fresh), n)
    }
  }

  test("claim: concurrent claims of an expired record make exactly one claim") {
    both { (n, e) =>
      assertEquals(e.idem.claim(P10.idem(1)), ClaimResult.Claimed, n)
      e.now.set(P10.T0.plus(Duration.ofSeconds(IdemTtl + 10)))
      val recs = (10 to 33).map(i => P10.idem(i, at = e.now.get())).toVector
      val results = raceOf(24)(i => e.idem.claim(recs(i)))
      assertEquals(results.count(_ == ClaimResult.Claimed), 1, n)
      val winner = recs(results.indexOf(ClaimResult.Claimed))
      results.foreach {
        case ClaimResult.Claimed     => ()
        case ClaimResult.Existing(r) => assertEquals(r, winner, n)
      }
    }
  }

  test("replaceIfExpired: only an expired item, only once, and never a live one") {
    both { (n, e) =>
      val ts = P10.T0.getEpochSecond
      val s = SessionRecord("k1", ts, ts + 100, "{\"a\":1}")
      assertEquals(e.sessions.replaceIfExpired(s), false, n) // absent
      assertEquals(e.sessions.create(s), CreateResult.Created, n)
      assertEquals(e.sessions.replaceIfExpired(s.copy(payloadJson = "{}")), false, n) // live
      assertEquals(e.sessions.get("k1").map(_.payloadJson), Some("{\"a\":1}"), n)
      e.now.set(P10.T0.plusSeconds(101))
      val next = SessionRecord("k1", ts + 101, ts + 500, "{\"a\":2}")
      assertEquals(e.sessions.replaceIfExpired(next), true, n)
      assertEquals(e.sessions.replaceIfExpired(next.copy(payloadJson = "{\"a\":3}")), false, n)
      assertEquals(e.sessions.get("k1"), Some(next), n)
    }
  }

  // ------------------------------------------------------------------------- helpers

  /** Runs `n` calls at the same moment on `n` threads and returns their results in thread order. */
  private def raceOf[A](n: Int)(f: Int => A): Vector[A] = {
    val pool = Executors.newFixedThreadPool(n)
    try {
      val ready = new CountDownLatch(n)
      val go = new CountDownLatch(1)
      val futures = (0 until n).map { i =>
        pool.submit(new java.util.concurrent.Callable[A] {
          def call(): A = {
            ready.countDown()
            go.await()
            f(i)
          }
        })
      }
      assert(ready.await(10, TimeUnit.SECONDS), "threads did not start")
      go.countDown()
      futures.map(_.get(30, TimeUnit.SECONDS)).toVector
    } finally pool.shutdownNow()
  }
}
