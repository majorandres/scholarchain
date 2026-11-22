package org.scholarchain.storage

import org.scholarchain.core.{EvidenceItem, Hashing, StableIds}
import org.scholarchain.storage.fake.{FileItemTable, InMemoryItemTable}

import java.nio.file.Files
import java.time.Instant
import upickle.default.write

/** Phase 10 wave 1 (S9, R-4): evidence items by ID, written through the `EvidenceBundles` port into
  * the existing EvidenceBundle table (`query_id` HASH, `bundle_id` RANGE). Run over the in-memory
  * and the file-backed item table, which must behave alike.
  */
class Phase10EvidenceItemsSpec extends munit.FunSuite {

  private val Now = Instant.parse("2026-11-22T12:00:00Z")

  private def memory(): (ItemTable, EvidenceBundles) = {
    val t = new InMemoryItemTable(TableSchemas.EvidenceBundle, 25)
    (t, new TableEvidenceBundles(t, () => Now))
  }

  private def file(): (ItemTable, EvidenceBundles) = {
    val t = FileItemTable.open(
      TableSchemas.EvidenceBundle,
      25,
      Files.createTempDirectory("p10evidence-")
    )
    (t, new TableEvidenceBundles(t, () => Now))
  }

  private def both(body: (String, ItemTable, EvidenceBundles) => Unit): Unit = {
    val (mt, mb) = memory()
    body("in-memory", mt, mb)
    val (ft, fb) = file()
    body("file", ft, fb)
  }

  private val Q1 = P10.queryId(1)
  private val Q2 = P10.queryId(2)
  private val B1 = Hashing.hashedId("sc-bundle", List("b1"))
  private val B2 = Hashing.hashedId("sc-bundle", List("b2"))

  test("items are stored once under their evidence ID and read back whole") {
    both { (n, _, b) =>
      val a = P10.evidence("Alpha was published in 2023.")
      val c = P10.evidence("Gamma was published in 2024.")
      val r = b.writeItems(Q1, B1, List(a, c))
      assertEquals(
        r.writes,
        List(
          EvidenceItemWrite(a.evidenceId, EvidenceItemOutcome.Written),
          EvidenceItemWrite(c.evidenceId, EvidenceItemOutcome.Written)
        ),
        n
      )
      assertEquals(r.written, 2, n)
      assertEquals(b.evidenceItem(a.evidenceId), Some(a), n)
      assertEquals(b.evidenceItem(c.evidenceId), Some(c), n)
      val rec = b.evidenceItemRecord(a.evidenceId).getOrElse(fail(n + ": no record"))
      assertEquals(rec.item, a, n)
      assertEquals(rec.firstQueryId, Q1, n)
      assertEquals(rec.firstBundleId, B1, n)
      assertEquals(rec.createdAt, Now.toString, n)
      assertEquals(rec.sha256, Hashing.sha256Hex(write(a).getBytes("UTF-8")), n)
    }
  }

  test("key scheme: the evidence ID is the partition key, a fixed sort key marks the item") {
    both { (n, t, b) =>
      val a = P10.evidence("Alpha.")
      b.writeItems(Q1, B1, List(a))
      assertEquals(EvidenceItemKeys.SortKey, "item#v1")
      val item = t.get(Key(a.evidenceId, EvidenceItemKeys.SortKey)).getOrElse(fail(n + ": absent"))
      assertEquals(Items.str(item, "query_id"), Some(a.evidenceId), n)
      assertEquals(Items.str(item, "bundle_id"), Some("item#v1"), n)
      assertEquals(Items.str(item, "bundle_json"), Some(write(a)), n)
      assertEquals(Items.str(item, "first_query_id"), Some(Q1), n)
      assertEquals(Items.str(item, "first_bundle_id"), Some(B1), n)
      assertEquals(item.keySet.contains("expires_at"), false, n) // evidence is not disposable
    }
  }

  test("an item can never collide with an audit item: different key spaces, both readable") {
    both { (n, t, b) =>
      val a = P10.evidence("Alpha.")
      val audit =
        BundleRecord(Q1, B1, Hashing.sha256Hex("{}".getBytes("UTF-8")), Now.toString, "{}")
      assertEquals(b.write(audit), WriteOnceResult.Written, n)
      b.writeItems(Q1, B1, List(a))
      // the audit item is untouched, forQuery sees only audit items, the item is by ID
      assertEquals(b.get(Q1, B1), Some(audit), n)
      assertEquals(b.forQuery(Q1, 10), List(audit), n)
      assertEquals(b.forQuery(a.evidenceId, 10).size, 1, n)
      assertEquals(t.queryPartition(a.evidenceId, 10).size, 1, n)
      // a query ID is not an evidence ID, so the two partitions are disjoint by prefix
      assert(Q1.startsWith("sc-query:v1:") && a.evidenceId.startsWith("sc-evidence:v1:"))
      // and the bundle write refuses a "query" ID in the evidence key space
      intercept[MalformedItem](b.write(audit.copy(queryId = a.evidenceId)))
      assertEquals(b.evidenceItem(a.evidenceId), Some(a), n)
    }
  }

  test("the same evidence by another query, same content: Unchanged, first writer stays") {
    both { (n, t, b) =>
      val a = P10.evidence("Alpha.")
      assertEquals(b.writeItems(Q1, B1, List(a)).written, 1, n)
      val again = b.writeItems(Q2, B2, List(a))
      assertEquals(
        again.writes,
        List(EvidenceItemWrite(a.evidenceId, EvidenceItemOutcome.Unchanged)),
        n
      )
      assertEquals(again.unchanged, 1, n)
      val rec = b.evidenceItemRecord(a.evidenceId).get
      assertEquals(rec.firstQueryId, Q1, n)
      assertEquals(rec.firstBundleId, B1, n)
      assertEquals(t.queryPartition(a.evidenceId, 10).size, 1, n)
    }
  }

  test("the same evidence ID with different provenance keeps the first and reports it, no throw") {
    both { (n, _, b) =>
      val first = P10.evidence("Alpha.", run = "run-a")
      val other = P10.evidence("Alpha.", run = "run-b")
      assertEquals(first.evidenceId, other.evidenceId, n)
      assertNotEquals(first, other)
      b.writeItems(Q1, B1, List(first))
      val r = b.writeItems(Q2, B2, List(other, P10.evidence("Delta.")))
      assertEquals(r.written, 1, n)
      assertEquals(r.keptFirst.map(_.evidenceId), List(first.evidenceId), n)
      r.keptFirst.head.outcome match {
        case EvidenceItemOutcome.KeptFirst(existing, attempted) =>
          assertEquals(existing, Hashing.sha256Hex(write(first).getBytes("UTF-8")), n)
          assertEquals(attempted, Hashing.sha256Hex(write(other).getBytes("UTF-8")), n)
        case o => fail(n + ": expected KeptFirst, got " + o)
      }
      assertEquals(b.evidenceItem(first.evidenceId), Some(first), n)
    }
  }

  test("idempotent reload: the same items again change nothing") {
    both { (n, t, b) =>
      val items = List("one", "two", "three").map(P10.evidence(_))
      assertEquals(b.writeItems(Q1, B1, items).written, 3, n)
      val size = t.queryPartition(items.head.evidenceId, 10).size
      val r = b.writeItems(Q1, B1, items)
      assertEquals(r.written, 0, n)
      assertEquals(r.unchanged, 3, n)
      assertEquals(r.keptFirst, Nil, n)
      assertEquals(t.queryPartition(items.head.evidenceId, 10).size, size, n)
      // the same ID twice in one call: the second is Unchanged
      val dup = b.writeItems(Q2, B2, List(P10.evidence("new"), P10.evidence("new")))
      assertEquals(
        dup.writes.map(_.outcome),
        List(EvidenceItemOutcome.Written, EvidenceItemOutcome.Unchanged),
        n
      )
    }
  }

  test("an invalid item fails the whole call with nothing written") {
    both { (n, t, b) =>
      val good = P10.evidence("Good.")
      val badHash = P10.evidence("Bad.").copy(contentHash = Hashing.contentHash("other text"))
      val badId = P10.evidence("Worse.").copy(evidenceId = good.evidenceId)
      val e1 = intercept[MalformedItem](b.writeItems(Q1, B1, List(good, badHash)))
      assert(e1.getMessage.contains("contentHash"), e1.getMessage)
      assert(e1.getMessage.contains("items(1)") || e1.getMessage.contains("item 1"), e1.getMessage)
      intercept[MalformedItem](b.writeItems(Q1, B1, List(good, badId)))
      intercept[MalformedItem](b.writeItems(Q1, B1, List(good.copy(schemaVersion = 9))))
      intercept[MalformedItem](b.writeItems("", B1, List(good)))
      intercept[MalformedItem](b.writeItems(Q1, "", List(good)))
      intercept[MalformedItem](b.writeItems(good.evidenceId, B1, List(good)))
      assertEquals(b.evidenceItem(good.evidenceId), None, n)
      assertEquals(t.queryPartition(good.evidenceId, 10), Nil, n)
      assertEquals(b.writeItems(Q1, B1, Nil).writes, Nil, n)
    }
  }

  test("an item over the 400 KB item limit fails typed, before anything is written") {
    both { (n, t, b) =>
      val small = P10.evidence("Small.")
      val huge = P10.evidence("x" * (ItemLimits.MaxItemBytes.toInt + 10))
      val e = intercept[ItemTooLarge](b.writeItems(Q1, B1, List(small, huge)))
      assertEquals(e.limit, 400L * 1024L, n)
      assert(e.bytes > e.limit, n)
      assertEquals(e.key, huge.evidenceId, n)
      assertEquals(t.queryPartition(small.evidenceId, 10), Nil, n)
      // just under the limit is accepted
      val big = P10.evidence("y" * (ItemLimits.MaxItemBytes.toInt - 4096))
      assertEquals(b.writeItems(Q1, B1, List(big)).written, 1, n)
      assertEquals(b.evidenceItem(big.evidenceId), Some(big), n)
    }
  }

  test("reading: a malformed or unknown ID is None; the item is returned as written") {
    both { (n, _, b) =>
      assertEquals(b.evidenceItem("nope"), None, n)
      assertEquals(b.evidenceItem(""), None, n)
      assertEquals(b.evidenceItem(Q1), None, n)
      assertEquals(
        b.evidenceItem(
          StableIds.evidenceId(
            org.scholarchain.core.EvidenceType.Metric,
            Hashing.contentHash("z"),
            None,
            None,
            Nil
          )
        ),
        None,
        n
      )
      assertEquals(b.evidenceItemRecord("sc-evidence:v1:" + "0" * 64), None, n)
    }
  }

  test(
    "reading: a corrupt stored payload is a typed CorruptRecord, never a crash or a wrong item"
  ) {
    both { (n, t, b) =>
      val a = P10.evidence("Alpha.")
      val other = P10.evidence("Other.")
      def put(id: String, json: String, sha: Option[String] = None): Unit =
        t.put(
          Map(
            "query_id" -> Attr.S(id),
            "bundle_id" -> Attr.S(EvidenceItemKeys.SortKey),
            "sha256" -> Attr.S(sha.getOrElse(Hashing.sha256Hex(json.getBytes("UTF-8")))),
            "created_at" -> Attr.S(Now.toString),
            "bundle_json" -> Attr.S(json),
            "first_query_id" -> Attr.S(Q1),
            "first_bundle_id" -> Attr.S(B1)
          )
        )
      put(a.evidenceId, "not json at all")
      assertEquals(intercept[CorruptRecord](b.evidenceItem(a.evidenceId)).key, a.evidenceId, n)
      // valid JSON of another item stored under this ID
      put(a.evidenceId, write(other))
      val e = intercept[CorruptRecord](b.evidenceItem(a.evidenceId))
      assert(e.reasons.exists(_.contains("evidenceId")), e.reasons.toString)
      // JSON that fails core validation
      put(a.evidenceId, write(a.copy(text = "changed text")))
      intercept[CorruptRecord](b.evidenceItem(a.evidenceId))
      // a stored hash that is not the hash of the payload
      put(a.evidenceId, write(a), Some("00" * 32))
      intercept[CorruptRecord](b.evidenceItem(a.evidenceId))
      // the message never repeats the payload
      assert(!e.getMessage.contains("Other."), e.getMessage)
      // a missing attribute is also corrupt, not a crash
      t.put(
        Map(
          "query_id" -> Attr.S(other.evidenceId),
          "bundle_id" -> Attr.S(EvidenceItemKeys.SortKey)
        )
      )
      intercept[CorruptRecord](b.evidenceItem(other.evidenceId))
    }
  }

  test("an EvidenceBundles written before Phase 10 still compiles and refuses the new calls") {
    val old = new EvidenceBundles {
      def write(b: BundleRecord): WriteOnceResult = WriteOnceResult.Written
      def get(q: String, b: String): Option[BundleRecord] = None
      def forQuery(q: String, l: Int): List[BundleRecord] = Nil
    }
    intercept[UnsupportedOperationException](old.writeItems(Q1, B1, Nil))
    intercept[UnsupportedOperationException](old.evidenceItem("x"))
  }

  test("DynamoPorts.over passes the clock to the evidence port") {
    val ports = DynamoPorts.over(
      new InMemoryItemTable(TableSchemas.RunLedger, 25),
      new InMemoryItemTable(TableSchemas.EntityLinkCache, 25),
      new InMemoryItemTable(TableSchemas.QuerySession, 25),
      new InMemoryItemTable(TableSchemas.EvidenceBundle, 25),
      new InMemoryItemTable(TableSchemas.ArtifactRegistry, 25),
      () => Now
    )
    val a = P10.evidence("Alpha.")
    ports.evidenceBundles.writeItems(Q1, B1, List(a))
    assertEquals(
      ports.evidenceBundles.evidenceItemRecord(a.evidenceId).map(_.createdAt),
      Some(Now.toString)
    )
  }

  test("the item JSON is the core wire format: it parses back to the same item") {
    val a: EvidenceItem = P10.evidence("Alpha.")
    assertEquals(upickle.default.read[EvidenceItem](write(a)), a)
  }
}
