package org.scholarchain.tests

import org.scholarchain.core.{ClaimType, EvidenceType, VerificationStatus}
import org.scholarchain.rag.{SemanticOutcome, SemanticRetrieval}
import org.scholarchain.storage.{
  InputType,
  MetaFilter,
  MetaValue,
  VectorHit,
  VectorMetadata,
  VectorRecord,
  VectorStore
}
import scala.collection.mutable

/** Phase 11, row 11c: stale model or template versions on the read side (spec category "Duplicate
  * vector keys and stale model versions"; the write side is covered by the storage module tests).
  *
  * The vector store returns hits of the served run whose `embeddingModel` or `templateVersion` is
  * not the current one, the model that embedded the question and the template of the fixture. Their
  * vectors live in another vector space, so their similarity to the question is meaningless.
  *
  * Requirements covered:
  *   - STALE-1 a hit of another embedding model, or of an old template version, is excluded from
  *     the semantic context, or the context and the evidence say it is stale. It is never shown as
  *     a normal current hit;
  *   - STALE-2 a stale hit never verifies a typed claim (a number, an edge, a path, a team size):
  *     SEMANTIC evidence never proves one, current or not;
  *   - STALE-3 the current hits next to a stale one are not lost.
  *
  * The question is the recorded benchmark question b37 and the model is a deterministic fake.
  */
class StaleVectorSpec extends munit.FunSuite {

  import Q15._

  private val Question = questionOf("b37")

  private val OldModel = "old-embedding-model@512:float32:v0"
  private val OldTemplate = "researcher-profile@0"

  /** The embedding model of the question vector: the current one. */
  private lazy val currentModel: String =
    world.embedder.embed(List(Question), InputType.Query).toOption.get.modelVersion

  /** Hits of `inner`, with the keys that `stale` selects given another model and template. */
  private final class StaleVectors(
      inner: VectorStore,
      stale: String => Boolean,
      model: Option[String],
      template: Option[String]
  ) extends VectorStore {
    val served: mutable.LinkedHashSet[String] = mutable.LinkedHashSet.empty
    val staleKeys: mutable.LinkedHashSet[String] = mutable.LinkedHashSet.empty
    def put(index: String, vectors: Seq[VectorRecord], replace: Option[String]) =
      inner.put(index, vectors, replace)
    def getMetadata(index: String, keys: Seq[String]) = inner.getMetadata(index, keys)
    def query(
        index: String,
        vector: IndexedSeq[Float],
        topK: Int,
        filter: Option[MetaFilter]
    ): List[VectorHit] =
      // The fixture's vectors carry the run ID of their own recording, not the served run's. To have
      // "vectors of the served run" (what `restrictSemanticToRun` keeps), every hit is given the
      // served run ID here, and the run filter is applied on that.
      inner
        .query(index, vector, topK, None)
        .map { h =>
          val served1 =
            h.metadata.filterable + (VectorMetadata.RunId -> MetaValue.Text(world.runId))
          h.copy(metadata = h.metadata.copy(filterable = served1))
        }
        .filter { h =>
          filter match {
            case Some(MetaFilter.Eq(VectorMetadata.RunId, MetaValue.Text(r))) =>
              h.metadata.text(VectorMetadata.RunId).contains(r)
            case _ => true
          }
        }
        .map { h =>
          synchronized(served += h.key)
          if (!stale(h.key)) h
          else {
            synchronized(staleKeys += h.key)
            val f = h.metadata.filterable
            val f1 = model.fold(f)(m => f + (VectorMetadata.EmbeddingModel -> MetaValue.Text(m)))
            val f2 =
              template.fold(f1)(t => f1 + (VectorMetadata.TemplateVersion -> MetaValue.Text(t)))
            h.copy(metadata = h.metadata.copy(filterable = f2))
          }
        }
  }

  private def retriever(v: VectorStore, restrict: Boolean = true): SemanticRetrieval =
    // restrict = true: the default of `rag.runtime.restrictSemanticToRun`
    new SemanticRetrieval(Some(world.embedder), Some(v), Some(world.objects), defaultCfg, restrict)

  private def semanticItems(v: VectorStore) = {
    val g = runtime(NoModel, sem = Some(retriever(v))).gather(Question, planOf("b37"))
    g.toOption.get.bundle.items.filter(_.evidenceType == EvidenceType.Semantic)
  }

  /** The `key` of a semantic item's fact. */
  private def keyOf(i: org.scholarchain.core.EvidenceItem): String =
    fact(i).value.get("key").flatMap(_.strOpt).getOrElse("")

  /** STALE-1 on one store: a stale hit is absent, or marked stale in the context and the item. */
  private def assertStaleHandled(label: String, v: StaleVectors): Unit = {
    val ctx = retriever(v).retrieve(Question, world.runId) match {
      case SemanticOutcome.Retrieved(c, _, _) => c
      case other => fail(label + ": semantic search did not run: " + other)
    }
    assert(v.staleKeys.nonEmpty, label + ": the control did not serve any hit to make stale")
    val staleEntries = ctx.entries.filter(e => v.staleKeys.contains(e.hit.key))
    staleEntries.foreach { e =>
      val rendered = ctx.render.toLowerCase
      assert(
        rendered.contains("stale"),
        label + ": " + e.hit.key + " (model " + e.hit.embeddingModel + ", template " +
          e.hit.templateVersion + ") is shown in the context as a normal hit"
      )
    }
    semanticItems(v).filter(i => v.staleKeys.contains(keyOf(i))).foreach { i =>
      assert(
        i.text.toLowerCase.contains("stale"),
        label + ": the evidence item of " + keyOf(i) + " carries no stale label: " + i.text
          .take(200)
      )
    }
  }

  test("STALE-0 control: the fixture's hits carry the current embedding model") {
    val v = new StaleVectors(world.vectors, _ => false, None, None)
    retriever(v).retrieve(Question, world.runId) match {
      case SemanticOutcome.Retrieved(c, _, _) =>
        assert(c.entries.nonEmpty, "the question retrieves entries")
        assertEquals(c.entries.map(_.hit.embeddingModel).distinct, List(currentModel))
      case other => fail("semantic search did not run: " + other)
    }
  }

  test("STALE-1 hits of another embedding model are excluded or labelled stale") {
    assertStaleHandled("model", new StaleVectors(world.vectors, _ => true, Some(OldModel), None))
  }

  test("STALE-1 hits of an old template version are excluded or labelled stale") {
    assertStaleHandled(
      "template",
      new StaleVectors(world.vectors, _ => true, None, Some(OldTemplate))
    )
  }

  test("STALE-1 hits with no model or template metadata at all are excluded or labelled") {
    val v = new StaleVectors(world.vectors, _ => true, None, None)
    // Drop both keys: the metadata of an older load (Phase 7) has no templateVersion, and a hit
    // with no embeddingModel cannot be shown to be current.
    val dropping = new VectorStore {
      def put(index: String, vectors: Seq[VectorRecord], replace: Option[String]) =
        world.vectors.put(index, vectors, replace)
      def getMetadata(index: String, keys: Seq[String]) = world.vectors.getMetadata(index, keys)
      def query(
          index: String,
          vector: IndexedSeq[Float],
          topK: Int,
          filter: Option[MetaFilter]
      ): List[VectorHit] =
        world.vectors.query(index, vector, topK, filter).map { h =>
          v.staleKeys.synchronized(v.staleKeys += h.key)
          h.copy(metadata =
            h.metadata.copy(filterable =
              h.metadata.filterable - VectorMetadata.EmbeddingModel - VectorMetadata.TemplateVersion
            )
          )
        }
    }
    // m3 (review): the former assertion was vacuous, because SemanticHit.from renders a missing
    // model as "unknown", so `render.contains("unknown")` was always true. A hit with no model
    // cannot be shown to be current (D3, SemanticStage.isCurrent), so it must be absent from the
    // context and counted. Without the D3 filter the hit stays: its entry is listed with
    // embeddingModel=unknown, `staleExcluded` is 0, and the three checks below all fail.
    val served = v.staleKeys.synchronized(v.staleKeys.toList)
    assertEquals(served, Nil, "fresh StaleVectors instance: nothing recorded before the query")
    val r = retriever(dropping, restrict = false).retrieve(Question, world.runId) match {
      case rt: SemanticOutcome.Retrieved => rt
      case other                         => fail("semantic search did not run: " + other)
    }
    val servedKeys = v.staleKeys.synchronized(v.staleKeys.toList)
    assert(servedKeys.nonEmpty, "the control did not serve any hit without metadata")
    // 1. no entry of the context, rendered or structured, is a hit that has no model
    assertEquals(r.context.entries, Nil, "hits with no model metadata are shown in the context")
    servedKeys.foreach { k =>
      assert(!r.context.render.contains(k), "the hit " + k + " is in the rendered context")
    }
    // 2. the exclusion is counted, not silent
    assert(r.staleExcluded >= servedKeys.size, "excluded count: " + r.staleExcluded)
    // 3. through the runtime: no SEMANTIC evidence item for them, and the limits note says so
    val g = runtime(NoModel, sem = Some(retriever(dropping, restrict = false)))
      .gather(Question, planOf("b37"))
      .toOption
      .get
    val items = g.bundle.items.filter(_.evidenceType == EvidenceType.Semantic)
    assertEquals(items.map(keyOf).filter(servedKeys.contains), Nil)
    assert(
      g.semanticSkipped.exists(_.contains("left out")),
      "the answer does not say that vectors were left out: " + g.semanticSkipped
    )
  }

  test("STALE-3 the current hits next to a stale one are kept") {
    val first = new StaleVectors(world.vectors, _ => false, None, None)
    val keys = retriever(first).retrieve(Question, world.runId) match {
      case SemanticOutcome.Retrieved(c, _, _) => c.entries.map(_.hit.key)
      case other                              => fail("semantic search did not run: " + other)
    }
    assert(keys.size >= 2, "the control needs two hits: " + keys)
    val staleOne = keys.head
    val v = new StaleVectors(world.vectors, _ == staleOne, Some(OldModel), Some(OldTemplate))
    val ctx = retriever(v).retrieve(Question, world.runId) match {
      case SemanticOutcome.Retrieved(c, _, _) => c
      case other                              => fail("semantic search did not run: " + other)
    }
    val got = ctx.entries.map(_.hit.key).toSet
    (keys.toSet - staleOne).foreach(k => assert(got(k), "the current hit " + k + " was lost"))
    assertStaleHandled(
      "one stale",
      new StaleVectors(world.vectors, _ == staleOne, Some(OldModel), Some(OldTemplate))
    )
  }

  test("STALE-2 a stale hit never verifies a typed claim") {
    val v = new StaleVectors(world.vectors, _ => true, Some(OldModel), Some(OldTemplate))
    val items = semanticItems(v)
    assert(items.nonEmpty || v.staleKeys.nonEmpty, "the control produced no stale hit")
    // excluded entirely is fine; otherwise no typed claim may cite one
    val subject = items.flatMap(_.subjectIds).headOption.getOrElse("dblp:homepages/fx/gnn1")
    val claims = items.headOption.toList.flatMap { first =>
      val id = first.evidenceId
      List(
        claim(
          "stale number",
          ClaimType.MetricClaim,
          List(id),
          List(subject),
          Some("C_r"),
          Some("all"),
          Some("7")
        ),
        claim(
          "stale team",
          ClaimType.TeamSizeClaim,
          List(id),
          List(subject),
          None,
          Some("all"),
          Some("7")
        ),
        claim("stale identity", ClaimType.IdentityClaim, List(id), List(subject))
      )
    }
    val script = new Script(_ => ok(draftsJson(planOf("b37"))), _ => ok(claimsJson(claims)))
    val r = runtime(script, sem = Some(retriever(v))).answer(Question)
    r.claims.foreach { case (c, verdict) =>
      assert(
        verdict.status != VerificationStatus.Verified &&
          verdict.status != VerificationStatus.PartiallySupported,
        "a typed claim '" + c.text + "' kept on stale semantic evidence: " + verdict.status.wire
      )
    }
  }
}
