package org.scholarchain.storage

import org.scholarchain.core.Hashing
import org.scholarchain.storage.fake.FakeEmbeddingPort

import java.nio.charset.StandardCharsets
import java.nio.file.Files

class EmbeddingQueueSpec extends munit.FunSuite {
  import EmbedFixture._

  private def sha(s: String): String = Hashing.sha256Hex(s.getBytes(StandardCharsets.UTF_8))

  private def accounted(o: EmbedOutcome): Unit = {
    val c = o.counts
    assertEquals(
      c.units,
      c.written + c.skipped + c.rejected + c.failedUnits + c.notReached,
      "every unit ends in exactly one of written, skipped, rejected, failed, not reached"
    )
    o.perIndex.values.foreach(p => assert(p.accounted, p.line))
  }

  /** The text object of a unit, as the queue names it. */
  private def textObject(fx: EmbedFixture, id: String): Option[StoredObject] =
    objectOfKey(fx, keyOf(id))

  private def objectOfKey(fx: EmbedFixture, vectorKey: String): Option[StoredObject] =
    fx.objects.get(
      fx.cfg.storage.buckets.rag,
      "semantic-context/run=run-1/" + fx.researcherIndex + "/" + sha(vectorKey) + ".txt"
    )

  private def stored(fx: EmbedFixture, id: String): Option[VectorMetadata] =
    fx.store.getMetadata(fx.researcherIndex, List(keyOf(id))).get(keyOf(id))

  // ------------------------------------------------------------------ first run

  test("a first run renders, writes text objects first, then vectors, and records the ledger") {
    val fx = new EmbedFixture(batchSize = 2)
    val port = fx.newPort()
    val units = researchers(List("R1", "R2", "R3", "R4", "R5"))
    val o = fx.run(port, units)
    accounted(o)
    assertEquals(o.counts.units, 5L)
    assertEquals(o.counts.rendered, 5L)
    assertEquals(o.counts.embedded, 5L)
    assertEquals(o.counts.written, 5L)
    assertEquals(o.counts.textsWritten, 5L)
    assertEquals(o.counts.tokens, 50L)
    assert(o.ok, o.toString)
    assertEquals(port.calls, 3, "5 units in batches of 2 is 3 calls")
    assertEquals(port.batches.sorted, List(1, 2, 2))
    assertEquals(port.inputTypes.distinct, List(InputType.Document))
    // the text objects exist before their vector is put
    assertEquals(fx.backend.puts, 3)
    assertEquals(fx.backend.violations.toList, Nil)

    val md = stored(fx, "R3").get
    assertEquals(md.embeddingModel, Some(fx.model))
    assertEquals(md.templateVersion, Some("researcher-profile@1"))
    assertEquals(md.text("runId"), Some(Run))
    assertEquals(md.documentType, Some("researcher-profile"))
    assertEquals(md.text("researcherId"), Some("R3"))
    assertEquals(md.textHash, sha(textOf("R3")))
    assert(
      md.textS3Uri.startsWith(
        "s3://test-rag-bucket/semantic-context/run=run-1/researcher-profile-v1/"
      ),
      md.textS3Uri
    )
    // the pointer leads to the text, and the object's sha256 is the vector's textHash
    val obj = textObject(fx, "R3").get
    assertEquals(new String(obj.bytes, StandardCharsets.UTF_8), textOf("R3"))
    assertEquals(obj.meta.sha256, Some(md.textHash))

    // the ledger: one stage per batch and a run summary
    val st = fx.stages()
    assertEquals(
      st.keySet,
      Set(
        "embed#researcher-profile-v1#00001",
        "embed#researcher-profile-v1#00002",
        "embed#researcher-profile-v1#00003",
        "embed#run"
      )
    )
    val b1 = st("embed#researcher-profile-v1#00001")
    assertEquals(b1.status, RunStatus.Succeeded)
    assertEquals(b1.attributes.get("embeddingModel"), Some(fx.model))
    assertEquals(b1.counts("units"), 2L)
    assertEquals(b1.counts("embedded"), 2L)
    assertEquals(b1.counts("written"), 2L)
    assertEquals(b1.counts("tokens"), 20L)
    assertEquals(b1.counts("retries"), 0L)
    assertEquals(b1.counts("failures"), 0L)
    assertEquals(b1.attributes.get("templateVersions"), Some("researcher-profile@1"))
    val run = st("embed#run")
    assertEquals(run.status, RunStatus.Succeeded)
    assertEquals(run.counts("written"), 5L)
    assertEquals(run.counts("batches"), 3L)
    assertEquals(run.attributes.get("embeddingModel"), Some(fx.model))
    assertEquals(o.perIndex(fx.researcherIndex).written, 5L)
  }

  test("a second identical run makes 0 embedding calls and writes nothing new") {
    val fx = new EmbedFixture(batchSize = 2)
    val units = researchers(List("R1", "R2", "R3", "R4", "R5"))
    val first = fx.run(fx.newPort(), units)
    val before = fx.objectListing
    val vectorsBefore = fx.inner.asInstanceOf[fake.InMemoryVectorBackend].count(fx.researcherIndex)
    val port2 = fx.newPort()
    val second = fx.run(port2, units)
    accounted(second)
    assertEquals(port2.calls, 0)
    assertEquals(port2.texts, 0L)
    assertEquals(second.counts.skipped, 5L)
    assertEquals(second.counts.written, 0L)
    assertEquals(second.counts.textsWritten, 0L)
    assertEquals(second.counts.tokens, 0L)
    assert(second.ok, second.toString)
    assertEquals(fx.objectListing, before, "no text object, reject file or chunk file is new")
    assertEquals(
      fx.inner.asInstanceOf[fake.InMemoryVectorBackend].count(fx.researcherIndex),
      vectorsBefore
    )
    assertEquals(fx.backend.puts, 3, "the second run put no vector")
    // the same chunk set
    assertEquals(second.chunkSet.map(_.manifestUri), first.chunkSet.map(_.manifestUri))
    // the ledger keeps both runs: attempt suffixes, as the loader does
    val st = fx.stages()
    assert(st.contains("embed#run") && st.contains("embed#run#attempt2"), st.keySet.toString)
    assert(st.contains("embed#researcher-profile-v1#00001#attempt2"), st.keySet.toString)
    assertEquals(st("embed#run#attempt2").counts("skipped"), 5L)
    // a third run is attempt 3
    fx.run(fx.newPort(), units)
    assert(fx.stages().contains("embed#run#attempt3"))
  }

  // ------------------------------------------------------------------ refusal

  test("a reused key with different text is rejected: not embedded, not overwritten") {
    val fx = new EmbedFixture(batchSize = 2)
    val units = researchers(List("R1", "R2"))
    fx.run(fx.newPort(), units)
    val storedBefore = stored(fx, "R1").get
    val textBefore = textObject(fx, "R1").get.bytes.toList
    val port = fx.newPort()
    val changed: EmbeddingQueue.Renderer = rec =>
      if (rec.unit.entityId == "R1")
        Right(RenderedUnit("CHANGED text", "researcher-profile@2", List("R1")))
      else defaultRender(rec)
    val o = fx.run(port, units, changed)
    accounted(o)
    assertEquals(o.counts.rejected, 1L)
    assertEquals(o.counts.skipped, 1L)
    assertEquals(port.texts, 0L, "neither the changed nor the unchanged unit is embedded")
    assertEquals(port.calls, 0)
    assertEquals(stored(fx, "R1"), Some(storedBefore), "the stored vector is unchanged")
    assertEquals(textObject(fx, "R1").get.bytes.toList, textBefore, "the text object is unchanged")
    // the first run had no rejects, so the first reject file name is free for this run
    val lines = fx.rejectLines()
    assertEquals(lines.size, 1)
    assertEquals(lines.head("key").str, keyOf("R1"))
    assertEquals(lines.head("reason").str, "key reused with different text")
    assert(o.ok, "a unit-level reject is reported in the counts and the file, it is not a failure")
  }

  test("a reused key with another embedding model is rejected, not embedded") {
    val shared = new EmbedFixture(batchSize = 2, schemaVersion = 1)
    val units = researchers(List("R1"))
    shared.run(shared.newPort(), units)
    // schemaVersion 2 is another model version string over the same stores
    val v2 = new EmbedFixture(
      batchSize = 2,
      schemaVersion = 2,
      inner = shared.inner,
      objects = shared.objects,
      table = shared.table
    )
    assertNotEquals(v2.model, shared.model)
    val port = v2.newPort()
    val o = v2.run(port, units)
    assertEquals(port.calls, 0)
    assertEquals(o.counts.rejected, 1L)
    assertEquals(
      v2.rejectLines().head("reason").str,
      "key reused with a different embedding model"
    )
    assertEquals(stored(shared, "R1").flatMap(_.embeddingModel), Some(shared.model))
  }

  test("a text object that holds other text for the key is a conflict: rejected, no vector") {
    val fx = new EmbedFixture(batchSize = 2)
    val key = "semantic-context/run=run-1/" + fx.researcherIndex + "/" + sha(keyOf("R1")) + ".txt"
    fx.objects.putIfAbsent(fx.cfg.storage.buckets.rag, key, "other".getBytes("UTF-8"), "seed")
    val o = fx.run(fx.newPort(), researchers(List("R1", "R2")))
    accounted(o)
    assertEquals(o.counts.written, 1L)
    assertEquals(o.counts.rejected, 1L)
    assertEquals(stored(fx, "R1"), None)
    assertEquals(
      new String(objectOfKey(fx, keyOf("R1")).get.bytes, StandardCharsets.UTF_8),
      "other",
      "the existing object is not overwritten"
    )
    assert(fx.rejectLines().head("reason").str.contains("different text"))
  }

  // ------------------------------------------------------------------ resume and cap

  test("resume after a partial run embeds only the missing units") {
    val fx = new EmbedFixture(batchSize = 2, maxConcurrency = 1)
    val units = researchers(List("R1", "R2", "R3", "R4"))
    val broken = fx.newPort()
    broken.failWhen(_ == 2, EmbeddingFailure.Transient(Some(503), 5, "server error"))
    val first = fx.run(broken, units)
    accounted(first)
    assertEquals(first.counts.written, 2L)
    assertEquals(first.counts.failedUnits, 2L)
    assertEquals(first.counts.rejected, 0L)
    assertEquals(first.counts.failures, 1L)
    assert(!first.ok)
    assertEquals(stored(fx, "R3"), None)

    val healthy = fx.newPort()
    val second = fx.run(healthy, units)
    accounted(second)
    assertEquals(healthy.embeddedTexts.sorted, List(textOf("R3"), textOf("R4")))
    assertEquals(second.counts.skipped, 2L)
    assertEquals(second.counts.written, 2L)
    assert(second.ok, second.toString)
    // the chunk set of the resumed run covers all four units (skipped ones included)
    assertEquals(second.chunkSet.get.manifest.summary.chunks, 4)
    assertEquals(first.chunkSet.get.manifest.summary.chunks, 2)
    assertNotEquals(first.chunkSet.get.manifest.set, second.chunkSet.get.manifest.set)
  }

  test("the token cap stops embedding, records why, and counts the units not reached") {
    val fx = new EmbedFixture(batchSize = 2, maxConcurrency = 1, maxTokens = 25L)
    val units = researchers((1 to 6).map("R" + _))
    val port = fx.newPort(tokensPerText = 10L)
    val o = fx.run(port, units)
    accounted(o)
    assertEquals(port.calls, 2, "no call once the tokens used (40) reached the cap (25)")
    assertEquals(o.counts.written, 4L)
    assertEquals(o.counts.notReached, 2L)
    assertEquals(o.counts.tokens, 40L)
    assert(o.stopReason.exists(_.contains("token cap reached")), o.stopReason.toString)
    assert(!o.ok)
    val st = fx.stages()
    val run = st("embed#run")
    assertEquals(run.status, RunStatus.Failed)
    assert(run.attributes("stopReason").contains("token cap"), run.attributes.toString)
    assertEquals(run.counts("notReached"), 2L)
    val third = st("embed#researcher-profile-v1#00003")
    assertEquals(third.status, RunStatus.Failed)
    assertEquals(third.counts("notReached"), 2L)
    assert(third.error.exists(_.contains("not reached")), third.error.toString)

    // a run with a larger cap resumes: only the two units that were not reached are embedded
    val fx2 = new EmbedFixture(
      batchSize = 2,
      maxConcurrency = 1,
      maxTokens = 1000L,
      inner = fx.inner,
      objects = fx.objects,
      table = fx.table
    )
    val port2 = fx2.newPort()
    val o2 = fx2.run(port2, units)
    assertEquals(port2.embeddedTexts.sorted, List(textOf("R5"), textOf("R6")))
    assertEquals(o2.counts.skipped, 4L)
    assert(o2.ok, o2.toString)
  }

  test("a cap of 0 makes no embedding call at all") {
    val fx = new EmbedFixture(batchSize = 2, maxTokens = 0L)
    val port = fx.newPort()
    val o = fx.run(port, researchers(List("R1", "R2", "R3")))
    accounted(o)
    assertEquals(port.calls, 0)
    assertEquals(o.counts.notReached, 3L)
    assert(o.stopReason.isDefined)
  }

  test("at most embedding.maxConcurrency embedding calls run at once") {
    val fx = new EmbedFixture(batchSize = 1, maxConcurrency = 2)
    val port = fx.newPort(delayMillis = 40L)
    val o = fx.run(port, researchers((1 to 8).map("R" + _)))
    accounted(o)
    assertEquals(port.calls, 8)
    assertEquals(port.maxInFlight, 2)
    assertEquals(o.counts.written, 8L)
  }

  test("the run stops after maxConsecutiveFailures failed calls; the rest is not reached") {
    val fx = new EmbedFixture(batchSize = 2, maxConcurrency = 1)
    val port = fx.newPort()
    port.failWhen(_ => true, EmbeddingFailure.Permanent(Some(401), 1, "unauthorized"))
    val o = fx.run(port, researchers((1 to 8).map("R" + _)), maxConsecutiveFailures = 2)
    accounted(o)
    assertEquals(port.calls, 2)
    assertEquals(o.counts.failures, 2L)
    assertEquals(o.counts.failedUnits, 4L)
    assertEquals(o.counts.rejected, 0L)
    assertEquals(o.counts.notReached, 4L)
    assert(
      o.stopReason.exists(_.contains("2 embedding calls failed in a row")),
      o.stopReason.toString
    )
    assert(o.stopReason.exists(_.contains("http 401")), o.stopReason.toString)
  }

  // ------------------------------------------------------------------ rejects

  test("a rejected vector (invalid metadata) is listed, counted, not embedded and not written") {
    val fx = new EmbedFixture(batchSize = 3)
    val long = "w" * 300
    val lines = List(
      unitLine("researcher-profile", "R1"),
      unitLine("researcher-profile", "R2", extra = "\"workId\":\"" + long + "\","),
      unitLine("researcher-profile", "R3")
    )
    val port = fx.newPort()
    val o = fx.run(port, writeUnits(tmp(), "researcher-profile", lines))
    accounted(o)
    assertEquals(o.counts.written, 2L)
    assertEquals(o.counts.rejected, 1L)
    assertEquals(
      port.texts,
      2L,
      "the invalid unit is checked before embedding, so it costs no tokens"
    )
    assertEquals(textObject(fx, "R2"), None, "and no text object is left behind")
    assertEquals(stored(fx, "R2"), None)
    val rejected = fx.rejectLines()
    assertEquals(rejected.size, 1)
    assertEquals(rejected.head("key").str, keyOf("R2"))
    assert(rejected.head("reason").str.contains("over 256"), rejected.head.toString)
    assertEquals(
      o.rejectedUri,
      Some("s3://test-reports-bucket/reports/run=run-1/rejected-vectors.jsonl")
    )
    // the same input again: no embedding call, and the same reject file is not written twice
    val before = fx.objectListing
    val again = fx.newPort()
    fx.run(again, writeUnits(tmp(), "researcher-profile", lines))
    assertEquals(again.calls, 0)
    assertEquals(fx.objectListing, before)
  }

  test("a vector put that fails is a failure, not a plain reject (V-H13): the run is not ok") {
    final class FailingPut extends fake.InMemoryVectorBackend {
      override def putVectors(index: String, batch: Seq[VectorRecord]): Unit =
        throw new java.io.IOException("disk full: Profile of R1")
    }
    val fx = new EmbedFixture(batchSize = 2, inner = new FailingPut)
    val o = fx.run(fx.newPort(), researchers(List("R1", "R2")))
    accounted(o)
    assertEquals(o.counts.written, 0L)
    assertEquals(o.counts.rejected, 0L, "a store failure is not a reject (V-H17 rule)")
    assertEquals(o.counts.failedUnits, 2L, "the units are accounted as failed units")
    assertEquals(o.counts.failures, 1L, "one failed put call")
    assert(!o.ok)
    assertEquals(o.exitCode, 1)
    assertEquals(fx.rejectLines(), Nil, "failed units are not written to the reject file")
    assertEquals(o.rejectedUri, None)
    assertEquals(o.chunkSet, None)
    val b1 = fx.stages()(EmbeddingQueue.batchStage(fx.researcherIndex, 1))
    assertEquals(b1.counts("failedUnits"), 2L)
    assertEquals(b1.counts("rejected"), 0L)
    assert(b1.error.exists(_.contains("vector store failed")), b1.error.toString)
  }

  test("a vector lookup failure and an embedding failure are failed units, never rejects") {
    final class DeadGet extends fake.InMemoryVectorBackend {
      override def getVectors(index: String, keys: Seq[String]): Map[String, VectorMetadata] =
        throw new java.io.IOException("down")
    }
    val fx = new EmbedFixture(batchSize = 2, maxConcurrency = 1, inner = new DeadGet)
    val o = fx.run(fx.newPort(), researchers(List("R1", "R2")))
    accounted(o)
    assertEquals(o.counts.failedUnits, 2L)
    assertEquals(o.counts.rejected, 0L)
    assertEquals(fx.rejectLines(), Nil)

    val fx2 = new EmbedFixture(batchSize = 2, maxConcurrency = 1)
    val port = fx2.newPort()
    port.failWhen(_ => true, EmbeddingFailure.Transient(Some(503), 2, "server error"))
    val o2 = fx2.run(port, researchers(List("R1", "R2")))
    accounted(o2)
    assertEquals(o2.counts.failedUnits, 2L)
    assertEquals(o2.counts.rejected, 0L)
    assertEquals(o2.counts.failures, 1L)
    assertEquals(fx2.rejectLines(), Nil)
  }

  test("a data reject beside a store failure keeps both counts and only the reject is listed") {
    final class FailingPut extends fake.InMemoryVectorBackend {
      override def putVectors(index: String, batch: Seq[VectorRecord]): Unit =
        throw new java.io.IOException("down")
    }
    val fx = new EmbedFixture(batchSize = 3, maxConcurrency = 1, inner = new FailingPut)
    // R2 renders to nothing, so it is a data reject. R1 and R3 meet the failing store.
    val render: EmbeddingQueue.Renderer =
      rec => if (rec.unit.entityId == "R2") Left("no data") else defaultRender(rec)
    val o = fx.run(fx.newPort(), researchers(List("R1", "R2", "R3")), render)
    accounted(o)
    assertEquals(o.counts.rejected, 1L)
    assertEquals(o.counts.failedUnits, 2L)
    assertEquals(fx.rejectLines().map(_("key").str), List(keyOf("R2")))
  }

  test("max concurrency 2: failures are counted in batch order, S F, F F, S S stops at the third") {
    val fx = new EmbedFixture(batchSize = 1, maxConcurrency = 2)
    val port = fx.newPort()
    // batch order: R1 S, R2 F, R3 F, R4 F, R5 S, R6 S. Decided by text, not by call number,
    // because two calls of a group race for their numbers.
    port.respond = (_, ts) =>
      if (ts.exists(t => List("R2", "R3", "R4").exists(id => t.contains(id))))
        Some(Left(EmbeddingFailure.Transient(Some(503), 1, "server error")))
      else None
    val o = fx.run(port, researchers((1 to 6).map("R" + _)), maxConsecutiveFailures = 3)
    accounted(o)
    assertEquals(o.counts.failures, 3L, "R2, R3 and R4 failed in a row")
    assert(
      o.stopReason.exists(_.startsWith("3 embedding calls failed in a row")),
      "the streak R2 R3 R4 reaches 3 in batch order: " + o.stopReason
    )
    assertEquals(o.counts.written, 1L, "R1")
    assertEquals(o.counts.failedUnits, 3L)
    assertEquals(o.counts.notReached, 2L, "R5 and R6 are not embedded after the stop")
    assertEquals(o.counts.calls, 4L)
    assertEquals(o.exitCode, 1)
  }

  test("max concurrency 2: a success in the middle of a group resets only what came before it") {
    val fx = new EmbedFixture(batchSize = 1, maxConcurrency = 2)
    val port = fx.newPort()
    // batch order F S F F S F F: the longest streak is 2, so limit 3 never stops the run
    val failing = Set("R1", "R3", "R4", "R6", "R7")
    port.respond = (_, ts) =>
      if (ts.exists(t => failing.exists(id => t.contains("Profile of " + id + ","))))
        Some(Left(EmbeddingFailure.Transient(Some(503), 1, "server error")))
      else None
    val o = fx.run(port, researchers((1 to 7).map("R" + _)), maxConsecutiveFailures = 3)
    accounted(o)
    assertEquals(o.stopReason, None)
    assertEquals(o.counts.failures, 5L)
    assertEquals(o.counts.written, 2L)
  }

  test("a failed call that was billed adds its tokens to the cap and to unusableTokens") {
    val fx = new EmbedFixture(batchSize = 1, maxConcurrency = 1, maxTokens = 100L)
    val port = fx.newPort()
    port.respond = (_, _) =>
      Some(Left(EmbeddingFailure.Permanent(None, 1, "dimension mismatch", billedTokens = 60L)))
    val o = fx.run(port, researchers(List("R1", "R2", "R3", "R4")), maxConsecutiveFailures = 10)
    accounted(o)
    assertEquals(o.counts.unusableTokens, 120L, "two calls, 60 billed each, then the cap holds")
    assertEquals(o.counts.tokens, 0L)
    assertEquals(o.counts.calls, 2L)
    assert(o.stopReason.exists(_.startsWith("token cap reached")), o.stopReason.toString)
    assertEquals(o.counts.notReached, 2L)
    assertEquals(fx.stages()(EmbeddingQueue.RunStage).counts("unusableTokens"), 120L)
  }

  test("a TokenCapReached refusal is a token-cap stop: not a call, not a failure") {
    val fx = new EmbedFixture(batchSize = 1, maxConcurrency = 1)
    val port = fx.newPort()
    port.respond =
      (n, _) => if (n >= 2) Some(Left(EmbeddingFailure.TokenCapReached(500L, 400L))) else None
    val o = fx.run(port, researchers(List("R1", "R2", "R3")), maxConsecutiveFailures = 1)
    accounted(o)
    assertEquals(o.counts.failures, 0L, "a refusal is not a failed call")
    assertEquals(o.counts.failedUnits, 0L)
    assertEquals(o.counts.calls, 1L, "the refused call was never sent")
    assertEquals(o.counts.written, 1L)
    assertEquals(o.counts.notReached, 2L)
    assertEquals(o.stopReason, Some("token cap reached: 500 of 400 billed tokens"))
    assertEquals(o.exitCode, 1)
  }

  test("consecutive put failures stop the run before every batch is embedded") {
    final class FailingPut extends fake.InMemoryVectorBackend {
      override def putVectors(index: String, batch: Seq[VectorRecord]): Unit =
        throw new java.io.IOException("down")
    }
    val fx = new EmbedFixture(batchSize = 2, maxConcurrency = 1, inner = new FailingPut)
    val port = fx.newPort()
    val o = fx.run(port, researchers((1 to 8).map("R" + _)), maxConsecutiveFailures = 2)
    accounted(o)
    assertEquals(port.calls, 2, "4 batches, the run stopped after 2 failed puts")
    assertEquals(o.counts.failures, 2L)
    assertEquals(o.counts.failedUnits, 4L)
    assertEquals(o.counts.rejected, 0L)
    assertEquals(o.counts.notReached, 4L)
    assertEquals(o.counts.calls, 2L)
    assert(o.stopReason.exists(_.contains("2 operations failed in a row")), o.stopReason.toString)
    assertEquals(o.exitCode, 1)
  }

  test("a vector lookup that fails after retries is a failure and counts toward the stop") {
    final class DeadGet extends fake.InMemoryVectorBackend {
      override def getVectors(index: String, keys: Seq[String]): Map[String, VectorMetadata] =
        throw new java.io.IOException("down")
    }
    val fx = new EmbedFixture(batchSize = 2, maxConcurrency = 1, inner = new DeadGet)
    val port = fx.newPort()
    val o = fx.run(port, researchers((1 to 8).map("R" + _)), maxConsecutiveFailures = 2)
    accounted(o)
    assertEquals(port.calls, 0)
    assertEquals(o.counts.failures, 4L, "after the stop the remaining batches are still read")
    assert(
      o.stopReason.exists(_.contains("2 operations failed in a row")),
      "the stop applies to lookups too: " + o.stopReason
    )
    assertEquals(o.exitCode, 1)
  }

  test("the ledger records the embedding call count per batch and per run; batches count all") {
    val fx = new EmbedFixture(batchSize = 2, maxConcurrency = 1)
    val port = fx.newPort()
    val o = fx.run(port, researchers((1 to 5).map("R" + _)))
    assertEquals(port.calls, 3)
    assertEquals(o.counts.calls, 3L)
    val st = fx.stages()
    assertEquals(st(EmbeddingQueue.batchStage(fx.researcherIndex, 1)).counts("calls"), 1L)
    assertEquals(st(EmbeddingQueue.RunStage).counts("calls"), 3L)
    // a second run skips everything: 3 batches again, 0 calls
    val port2 = fx.newPort()
    val o2 = fx.run(port2, researchers((1 to 5).map("R" + _)))
    assertEquals(port2.calls, 0)
    assertEquals(o2.counts.calls, 0L)
    assertEquals(o2.batches, 3, "batches are input batches, skipped or not")
  }

  test("a malformed line is rejected with its line number and never dropped") {
    val fx = new EmbedFixture(batchSize = 4)
    val lines = List(
      unitLine("researcher-profile", "R1"),
      "{this is not json",
      unitLine("researcher-profile", "R2"),
      """{"documentType":"nope","entityId":"x","window":"all"}""",
      ""
    )
    val o = fx.run(fx.newPort(), writeUnits(tmp(), "researcher-profile", lines))
    accounted(o)
    assertEquals(o.counts.units, 4L)
    assertEquals(o.counts.written, 2L)
    assertEquals(o.counts.rejected, 2L)
    val rej = fx.rejectLines()
    assertEquals(
      rej.map(_("key").str),
      List("researcher-profile.jsonl:2", "researcher-profile.jsonl:4")
    )
    assert(rej.head("reason").str.contains("line 2"), rej.head.toString)
    assert(rej(1)("reason").str.contains("unknown documentType nope"), rej(1).toString)
    assertEquals(o.perIndex("(malformed)").rejected, 2L)
  }

  test("the renderer's refusal, a renderer that throws, and another run's unit are rejected") {
    val fx = new EmbedFixture(batchSize = 5)
    val lines = List(
      unitLine("researcher-profile", "R1"),
      unitLine("researcher-profile", "R2"),
      unitLine("researcher-profile", "R3"),
      unitLine("researcher-profile", "R4", runId = Some("other-run")),
      unitLine("researcher-profile", "R5")
    )
    val render: EmbeddingQueue.Renderer = rec =>
      rec.unit.entityId match {
        case "R2" => Left("no profile for this unit")
        case "R3" => throw new IllegalStateException("secret text should not be recorded")
        case "R5" => Right(RenderedUnit("text", "  ", Nil))
        case _    => defaultRender(rec)
      }
    val o = fx.run(fx.newPort(), writeUnits(tmp(), "researcher-profile", lines), render)
    accounted(o)
    assertEquals(o.counts.written, 1L)
    assertEquals(o.counts.rejected, 4L)
    assertEquals(o.counts.rendered, 1L, "only R1 passed the renderer")
    val reasons = fx.rejectLines().map(r => r("key").str -> r("reason").str).toMap
    assertEquals(reasons(keyOf("R2")), "renderer refused the unit: no profile for this unit")
    assertEquals(reasons(keyOf("R3")), "renderer failed (IllegalStateException)")
    assertEquals(reasons(keyOf("R4")), "unit runId differs from the run")
    assertEquals(reasons(keyOf("R5")), "renderer returned no templateVersion")
    assert(!fx.rejectLines().exists(_.toString.contains("secret text")))
  }

  test("a later run with other rejects writes its own reject file; the first is never replaced") {
    val fx = new EmbedFixture(batchSize = 4)
    val units = researchers(List("R1", "R2"))
    def refusing(id: String): EmbeddingQueue.Renderer =
      rec => if (rec.unit.entityId == id) Left("refused") else defaultRender(rec)
    fx.run(fx.newPort(), units, refusing("R1"))
    val first = fx.rejectLines()
    assertEquals(first.map(_("key").str), List(keyOf("R1")))
    fx.run(fx.newPort(), units, refusing("R2"))
    assertEquals(
      fx.rejectLines().map(_("key").str),
      List(keyOf("R1")),
      "the first file is unchanged"
    )
    assertEquals(
      fx.rejectLines(name = "rejected-vectors-attempt2.jsonl").map(_("key").str),
      List(keyOf("R2"))
    )
  }

  test("a repeated key in the input is rejected, never embedded twice") {
    val fx = new EmbedFixture(batchSize = 4)
    val lines = List(
      unitLine("researcher-profile", "R1"),
      unitLine("researcher-profile", "R1"),
      unitLine("researcher-profile", "R1", fields = """{"n":2}"""),
      unitLine("researcher-profile", "R2")
    )
    val port = fx.newPort()
    val o = fx.run(port, writeUnits(tmp(), "researcher-profile", lines))
    accounted(o)
    assertEquals(port.texts, 2L)
    assertEquals(o.counts.written, 2L)
    assertEquals(o.counts.rejected, 2L)
    assertEquals(
      fx.rejectLines().map(_("reason").str),
      List(
        "duplicate key in the input (same text)",
        "duplicate key in the input with different text"
      )
    )
  }

  test("an answer with the wrong count or another model version is a failure, not vectors") {
    val fx = new EmbedFixture(batchSize = 2, maxConcurrency = 1)
    val port = fx.newPort()
    port.answerWith(_ == 1)(_ =>
      Right(EmbeddingResult(Vector(Vector.fill(4)(1f)), fx.model, 10L, 1))
    )
    val o = fx.run(port, researchers(List("R1", "R2")))
    accounted(o)
    assertEquals(o.counts.failures, 1L)
    assertEquals(o.counts.written, 0L)
    assertEquals(o.counts.tokens, 10L, "billed tokens count even for an unusable answer")
    assertEquals(o.counts.failedUnits, 2L)
    assertEquals(fx.rejectLines(), Nil)
    assert(
      fx.stages()(EmbeddingQueue.batchStage(fx.researcherIndex, 1))
        .error
        .exists(_.contains("vector count differs"))
    )

    val fx2 = new EmbedFixture(batchSize = 2)
    val port2 = fx2.newPort()
    port2.answerWith(_ => true)(ts =>
      Right(EmbeddingResult(ts.map(_ => Vector.fill(4)(1f)).toVector, "some-other-model@1", 10L, 1))
    )
    val o2 = fx2.run(port2, researchers(List("R1", "R2")))
    assertEquals(o2.counts.written, 0L)
    assertEquals(fx2.rejectLines(), Nil)
    assert(
      fx2
        .stages()(EmbeddingQueue.batchStage(fx2.researcherIndex, 1))
        .error
        .exists(_.contains("model version differs"))
    )
  }

  test("a port that throws is a permanent failure and its message is not recorded") {
    val fx = new EmbedFixture(batchSize = 2)
    val port = new EmbeddingPort {
      def embed(texts: Seq[String], inputType: InputType) =
        throw new RuntimeException("body: " + texts.head)
    }
    val o = fx.run(port, researchers(List("R1", "R2")))
    assertEquals(o.counts.failures, 1L)
    val all = fx.stages().values.flatMap(r => r.error.toList ++ r.attributes.values).mkString(" ")
    assert(!all.contains("Profile of"), all)
    assert(!fx.rejectLines().exists(_.toString.contains("Profile of")))
  }

  // ------------------------------------------------------------------ retries and leaks

  test("retries and failures are counted in the ledger") {
    val fx = new EmbedFixture(batchSize = 2, maxConcurrency = 1)
    val port = fx.newPort()
    port.respond = (n, ts) =>
      if (n == 1)
        Some(Right(EmbeddingResult(ts.toVector.map(port.vectorOf), fx.model, 20L, 3)))
      else if (n == 2) Some(Left(EmbeddingFailure.Transient(Some(503), 5, "server error")))
      else None
    val o = fx.run(port, researchers(List("R1", "R2", "R3", "R4", "R5")))
    accounted(o)
    val st = fx.stages()
    val b1 = st("embed#researcher-profile-v1#00001")
    assertEquals(b1.status, RunStatus.Succeeded)
    assertEquals(b1.counts("retries"), 2L)
    val b2 = st("embed#researcher-profile-v1#00002")
    assertEquals(b2.status, RunStatus.Failed)
    assertEquals(b2.counts("retries"), 4L)
    assertEquals(b2.counts("failures"), 1L)
    assertEquals(b2.counts("failedUnits"), 2L)
    assertEquals(b2.counts("rejected"), 0L)
    assertEquals(
      b2.error,
      Some("transient embedding failure, http 503, 5 attempt(s): server error")
    )
    assertEquals(st("embed#run").counts("retries"), 6L)
    assertEquals(o.counts.retries, 6L)
    assertEquals(fx.rejectLines(), Nil, "an embedding failure is not a reject (V-H17)")
  }

  test("no text and no vector key appears in a log line, a ledger value or a problem") {
    val fx = new EmbedFixture(batchSize = 2, maxConcurrency = 1)
    val port = fx.newPort()
    port.failWhen(_ == 2, EmbeddingFailure.Permanent(Some(400), 1, "bad request"))
    val lines = List(
      unitLine("researcher-profile", "R1"),
      unitLine("researcher-profile", "R2"),
      unitLine("researcher-profile", "R3"),
      unitLine("researcher-profile", "R4", extra = "\"workId\":\"" + ("w" * 300) + "\",")
    )
    val o = fx.run(port, writeUnits(tmp(), "researcher-profile", lines))
    val records = fx.ledger.stages(Run, 500)
    val strings = records.flatMap(r =>
      List(r.runId, r.stage) ++ r.error.toList ++ r.attributes.values ++ r.attributes.keys ++
        r.counts.keys
    ) ++ fx.logs ++ o.problems ++ o.stopReason.toList
    val leaks = strings.filter(s => s.contains("Profile of") || s.contains("researcher-profile:R"))
    assertEquals(leaks, Nil)
    assert(fx.logs.nonEmpty)
  }

  test("a missing units location fails the run stage and is reported") {
    val fx = new EmbedFixture()
    intercept[MalformedItem](fx.run(fx.newPort(), tmp()))
    assertEquals(fx.stages()("embed#run").status, RunStatus.Failed)
  }

  test("units of several document types go to their own indexes, in batches per index") {
    val fx = new EmbedFixture(batchSize = 2)
    val dir = tmp()
    writeUnits(
      dir,
      "researcher-profile",
      List("R1", "R2", "R3").map(unitLine("researcher-profile", _))
    )
    writeUnits(
      dir,
      "collaboration-community",
      List("C1", "C2").map(unitLine("collaboration-community", _, extra = "\"communityId\":\"c\","))
    )
    val port = fx.newPort()
    val render: EmbeddingQueue.Renderer =
      rec => Right(RenderedUnit("t " + rec.unit.vectorKey, "v@1", List("R1", "R2")))
    val o = fx.run(port, dir, render)
    accounted(o)
    assertEquals(o.perIndex(fx.cfg.storage.vectorIndexes.researcherProfile).written, 3L)
    assertEquals(o.perIndex(fx.cfg.storage.vectorIndexes.community).written, 2L)
    val st = fx.stages().keySet
    assert(st.contains("embed#collaboration-community-v1#00001"), st.toString)
    assert(st.contains("embed#researcher-profile-v1#00002"), st.toString)
    assertEquals(port.calls, 3)
  }

  test("the embedding queue refuses vectors without a templateVersion of its renderer") {
    val fx = new EmbedFixture(batchSize = 2)
    val render: EmbeddingQueue.Renderer =
      rec => Right(RenderedUnit("x " + rec.unit.entityId, "", Nil))
    val port = fx.newPort()
    val o = fx.run(port, researchers(List("R1")), render)
    assertEquals(port.calls, 0)
    assertEquals(o.counts.rejected, 1L)
  }

  test("a FakeEmbeddingPort counts calls and texts, and equal texts give equal vectors") {
    val p = new FakeEmbeddingPort(4, "m", 7L)
    val r = p.embed(List("a", "b", "a"), InputType.Query).toOption.get
    assertEquals(p.calls, 1)
    assertEquals(p.texts, 3L)
    assertEquals(r.tokens, 21L)
    assertEquals(r.vectors(0), r.vectors(2))
    assertNotEquals(r.vectors(0), r.vectors(1))
    assertEquals(p.inputTypes, List(InputType.Query))
  }

  test("EmbeddingFailure.describe holds kind, status, attempts and reason only") {
    assertEquals(
      EmbeddingFailure.Permanent(Some(400), 1, "bad request").describe,
      "permanent embedding failure, http 400, 1 attempt(s): bad request"
    )
    assertEquals(
      EmbeddingFailure.Transient(None, 4, "timeout").describe,
      "transient embedding failure, 4 attempt(s): timeout"
    )
    assert(EmbeddingFailure.Transient(None, 4, "timeout").isTransient)
    assert(!EmbeddingFailure.Permanent(None, 1, "x").isTransient)
    assertEquals(InputType.parse("query"), InputType.Query)
    intercept[MalformedItem](InputType.parse("other"))
  }

  test("units are read from a directory or one file, streamed, with line numbers") {
    val dir = tmp()
    writeUnits(dir, "researcher-profile", List(unitLine("researcher-profile", "R1"), "{bad"))
    writeUnits(dir, "collaboration-community", List(unitLine("collaboration-community", "C1")))
    val src = new fake.UriFileSource(new fake.InMemoryObjectStore)
    val seen = scala.collection.mutable.ListBuffer.empty[String]
    SemanticUnitReader.stream(src, dir.toString) {
      case Right(r) => seen += ("ok " + r.source.file + ":" + r.source.line + " " + r.unit.entityId)
      case Left(b)  => seen += ("bad " + b.file + ":" + b.line)
    }
    assertEquals(
      seen.toList,
      List(
        "ok collaboration-community.jsonl:1 C1",
        "ok researcher-profile.jsonl:1 R1",
        "bad researcher-profile.jsonl:2"
      )
    )
    val one = scala.collection.mutable.ListBuffer.empty[String]
    SemanticUnitReader.stream(src, dir.resolve("researcher-profile.jsonl").toString)(x =>
      one += x.fold(_ => "bad", _ => "ok")
    )
    assertEquals(one.toList, List("ok", "bad"))
    intercept[MalformedItem](SemanticUnitReader.stream(src, tmp().toString)(_ => ()))
  }

  test("parseRecord hands the renderer fields and top-level values; parse is unchanged") {
    val line = unitLine("researcher-profile", "R1", fields = """{"n":3,"name":"A"}""")
    val rec = SemanticUnit.parseRecord(line, UnitSource("f.jsonl", 9))
    assertEquals(rec.fields("n").num, 3.0)
    assertEquals(rec.fields("name").str, "A")
    assertEquals(rec.runId, Some(Run))
    assertEquals(rec.graphVersion, Some("g1"))
    assertEquals(rec.metricVersion, Some("m1"))
    assertEquals(rec.source, UnitSource("f.jsonl", 9))
    assertEquals(rec.unit, SemanticUnit.parse(line))
    val noFields = SemanticUnit.parseRecord(
      """{"documentType":"paper-abstract","entityId":"w","window":"all"}"""
    )
    assertEquals(noFields.fields.value.size, 0)
    assertEquals(noFields.runId, None)
    intercept[MalformedItem](
      SemanticUnit.parseRecord(
        """{"documentType":"paper-abstract","entityId":"w","window":"all","fields":[1]}"""
      )
    )
    // Phase 7 callers: parse still accepts a unit whose fields value is not an object
    SemanticUnit.parse(
      """{"documentType":"paper-abstract","entityId":"w","window":"all","fields":[1]}"""
    )
  }

  test("VectorStore.getMetadata reads existing keys in getVectors-sized batches with retry") {
    final class Counting extends fake.InMemoryVectorBackend {
      var gets = 0
      var failFirst = true
      override def getVectors(index: String, keys: Seq[String]) = {
        gets += 1
        if (failFirst) { failFirst = false; throw new java.io.IOException("transient") }
        super.getVectors(index, keys)
      }
    }
    val backend = new Counting
    val store = new BackedVectorStore(
      backend,
      Set("researcher-profile-v1"),
      new VectorValidator(4),
      500,
      2,
      TestRetry.policy(new RecordingSleeper, 3),
      _.isInstanceOf[java.io.IOException]
    )
    def rec(id: String) = VectorRecord(
      keyOf(id),
      Vector(1f, 0f, 0f, 0f),
      VectorMetadata(
        Map(
          "documentType" -> MetaValue.Text("researcher-profile"),
          "runId" -> MetaValue.Text(Run),
          "embeddingModel" -> MetaValue.Text("m"),
          "templateVersion" -> MetaValue.Text("researcher-profile@1")
        ),
        "s3://b/k" + id,
        "h" + id
      )
    )
    assertEquals(store.put("researcher-profile-v1", List(rec("A"), rec("B")), None).written.size, 2)
    backend.gets = 0
    val got =
      store.getMetadata("researcher-profile-v1", List("A", "B", "C", "D", "E").map(keyOf))
    assertEquals(got.keySet, Set(keyOf("A"), keyOf("B")))
    assertEquals(got(keyOf("A")).templateVersion, Some("researcher-profile@1"))
    assertEquals(backend.gets, 3, "5 keys in batches of 2")
    intercept[MalformedItem](store.getMetadata("no-such-index", List("x")))
    // a failure the retries do not clear is thrown, never read as "absent"
    val dead = new BackedVectorStore(
      new fake.InMemoryVectorBackend {
        override def getVectors(index: String, keys: Seq[String]) =
          throw new java.io.IOException("x")
      },
      Set("researcher-profile-v1"),
      new VectorValidator(4),
      500,
      2,
      TestRetry.policy(new RecordingSleeper, 2),
      _ => true
    )
    intercept[RetriesExhausted](dead.getMetadata("researcher-profile-v1", List("k")))
  }

  test("templateVersion is a filterable text key, and not required for Phase 7 vectors") {
    assert(VectorMetadata.TextKeys.contains("templateVersion"))
    assert(!VectorMetadata.Required.contains("templateVersion"))
    assert(!VectorMetadata.NonFilterable.contains("templateVersion"))
    val v = new VectorValidator(4)
    val md = VectorMetadata(
      Map(
        "documentType" -> MetaValue.Text("researcher-profile"),
        "runId" -> MetaValue.Text(Run),
        "embeddingModel" -> MetaValue.Text("m"),
        "templateVersion" -> MetaValue.Text("researcher-profile@1")
      ),
      "s3://b/k",
      "h"
    )
    assertEquals(v.problems(VectorRecord(keyOf("A"), Vector(1f, 0f, 0f, 0f), md)), Nil)
    assertEquals(v.filterProblems(MetaFilter.Eq("templateVersion", MetaValue.Text("x"))), Nil)
  }

  test("an empty units file is a run of zero units and writes no object") {
    val fx = new EmbedFixture()
    val o = fx.run(fx.newPort(), writeUnits(tmp(), "researcher-profile", Nil))
    assertEquals(o.counts.units, 0L)
    assert(o.ok)
    assertEquals(o.chunkSet, None)
    assertEquals(fx.objectListing, Nil)
  }
}
