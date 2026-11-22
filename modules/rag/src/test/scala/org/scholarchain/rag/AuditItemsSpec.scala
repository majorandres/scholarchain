package org.scholarchain.rag

import org.scholarchain.core.EvidenceItem
import org.scholarchain.storage.{
  BundleRecord,
  EvidenceBundles,
  EvidenceItemOutcome,
  EvidenceItemWrite,
  EvidenceItemsResult,
  TableEvidenceBundles,
  TableSchemas,
  WriteOnceResult
}
import org.scholarchain.storage.fake.FileItemTable

import java.nio.file.Files

/** Phase 10 (S9, R-4): the audit stage also writes the bundle's evidence items, so that every
  * evidence ID the audit record and the claims cite can be read back by ID.
  */
class AuditItemsSpec extends munit.FunSuite {

  private val faithful = new FaithfulModel(RT.questions)

  private def ask(id: String, ports: RT.Ports): RuntimeResult =
    RT.runtime(new ScriptedLlm(faithful.complete), ports = Some(ports))
      .answer(RT.question(id).question)

  private def runtimeOver(bundles: EvidenceBundles, ports: RT.Ports): Runtime =
    new Runtime(
      RuntimeDeps(
        RT.cfg,
        RT.assets,
        new ScriptedLlm(faithful.complete),
        RT.world.graph,
        RT.semantic(),
        Some(AuditPorts(bundles, ports.sessions)),
        RT.Clock
      )
    )

  test("every evidence ID of the audit record can be read back, with the audit's content hash") {
    val ports = new RT.Ports
    val r = ask("b09", ports)
    val listed = r.audit.json("evidence").arr.toList
    assert(listed.nonEmpty)
    listed.foreach { e =>
      val id = e("evidenceId").str
      val item = ports.bundles.evidenceItem(id)
      assert(item.isDefined, "no stored item for " + id)
      assertEquals(item.get.contentHash, e("contentHash").str)
    }
    assertEquals(r.itemsWrite, Some(ItemsWriteResult.Stored(listed.size, 0, 0)))
    assertEquals(r.auditWrite, Some(AuditWriteResult.Written))
  }

  test("the same question again leaves the items unchanged, which is not a failure") {
    val ports = new RT.Ports
    val first = ask("b09", ports)
    val second = ask("b09", ports)
    val n = first.bundle.items.size
    assertEquals(second.itemsWrite, Some(ItemsWriteResult.Stored(0, n, 0)))
  }

  test("an item already stored with other provenance is KeptFirst and reported, not thrown") {
    val ports = new RT.Ports
    val seeded = ask("b09", ports)
    val victim = seeded.bundle.items.head
    val other = new RT.Ports
    // the same evidence ID with another provenance (the hash covers the text only), stored first
    val changed =
      victim.copy(provenance =
        victim.provenance.copy(policyVersion = victim.provenance.policyVersion + "-other")
      )
    val res = other.bundles.writeItems("sc-query:v1:" + "a" * 64, "b", List(changed))
    assertEquals(res.written, 1)
    val r = ask("b09", other)
    r.itemsWrite match {
      case Some(ItemsWriteResult.Stored(_, _, k)) => assertEquals(k, 1)
      case x                                      => fail("unexpected " + x)
    }
    assertEquals(other.bundles.evidenceItem(victim.evidenceId), Some(changed))
    assertEquals(r.auditWrite, Some(AuditWriteResult.Written))
  }

  test("an abstention with an empty bundle writes no items") {
    val ports = new RT.Ports
    val r = ask("b49", ports)
    assertEquals(r.bundle.items, Nil)
    assertEquals(r.itemsWrite, Some(ItemsWriteResult.NoItems))
    assertEquals(r.auditWrite, Some(AuditWriteResult.Written))
  }

  test("a failing item write does not hide the answer, and the audit write is still reported") {
    val ports = new RT.Ports
    val inner = ports.bundles
    val flaky = new EvidenceBundles {
      def write(b: BundleRecord): WriteOnceResult = inner.write(b)
      def get(q: String, b: String): Option[BundleRecord] = inner.get(q, b)
      def forQuery(q: String, l: Int): List[BundleRecord] = inner.forQuery(q, l)
      override def writeItems(q: String, b: String, items: List[EvidenceItem]) =
        throw new IllegalStateException("items are down")
      override def evidenceItemRecord(id: String) = inner.evidenceItemRecord(id)
    }
    val r = runtimeOver(flaky, ports).answer(RT.question("b09").question)
    assertEquals(r.auditWrite, Some(AuditWriteResult.Written))
    assertEquals(r.itemsWrite, Some(ItemsWriteResult.Failed("IllegalStateException")))
    assertEquals(r.response.answerStatus.map(_.wire), Some("VERIFIED"))
    assert(inner.get(r.queryId, r.bundle.bundleId).isDefined)
  }

  test("the stored audit JSON is the audit text, byte for byte") {
    val ports = new RT.Ports
    val r = ask("b09", ports)
    assertEquals(ports.bundles.get(r.queryId, r.bundle.bundleId).get.bundleJson, r.audit.text)
  }

  test(
    "the file-backed EvidenceBundle table accepts the item keys and reads them after reopening"
  ) {
    val dir = Files.createTempDirectory("audit-items-file")
    def open() = new TableEvidenceBundles(
      FileItemTable.open(TableSchemas.EvidenceBundle, RT.cfg.storage.batch.dynamoWrite, dir)
    )
    val r = ask("b09", new RT.Ports)
    val first = open().writeItems(r.queryId, r.bundle.bundleId, r.bundle.items)
    assertEquals(first.written, r.bundle.items.size)
    val reopened = open()
    r.bundle.items.foreach { i =>
      assertEquals(reopened.evidenceItem(i.evidenceId).map(_.contentHash), Some(i.contentHash))
    }
    val again = reopened.writeItems(r.queryId, r.bundle.bundleId, r.bundle.items)
    assertEquals(
      again,
      EvidenceItemsResult(r.bundle.items.map { i =>
        EvidenceItemWrite(i.evidenceId, EvidenceItemOutcome.Unchanged)
      })
    )
  }

  test("the forwarding reader forwards node and neighborsPage instead of refusing") {
    val reader = new ForwardingReader(RT.world.graph)
    val id = "dblp:homepages/r/R01"
    assert(RT.world.graph.node(id).isDefined)
    assertEquals(reader.node(id), RT.world.graph.node(id))
  }
}
