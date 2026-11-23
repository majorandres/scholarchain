package org.scholarchain.rag

import org.scholarchain.storage.{
  InputType,
  MetaFilter,
  VectorHit,
  VectorMetadata,
  VectorRecord,
  VectorStore,
  MetaValue
}

/** Phase 11 repair round 1, D3: a vector whose embedding model is not the model of the question's
  * own embedding, or whose template version is not the current one of its document type, lives in
  * another vector space or renders another text. It is excluded from the semantic context and
  * counted, so nothing is dropped silently. Current hits next to it stay.
  */
class StaleVectorsSpec extends munit.FunSuite {

  private val question = "graph neural network researchers"

  /** Hits of the fixture store; `change` rewrites the metadata of the hits it selects. */
  private final class Rewriting(
      change: VectorHit => VectorHit
  ) extends VectorStore {
    def put(index: String, vectors: Seq[VectorRecord], replace: Option[String]) =
      RT.world.vectors.put(index, vectors, replace)
    def getMetadata(index: String, keys: Seq[String]) =
      RT.world.vectors.getMetadata(index, keys)
    def query(
        index: String,
        vector: IndexedSeq[Float],
        topK: Int,
        filter: Option[MetaFilter]
    ): List[VectorHit] = RT.world.vectors.query(index, vector, topK, filter).map(change)
  }

  private def set(h: VectorHit, k: String, v: String): VectorHit =
    h.copy(metadata =
      h.metadata.copy(filterable = h.metadata.filterable + (k -> MetaValue.Text(v)))
    )

  private def retrieve(v: VectorStore) =
    new SemanticRetrieval(
      Some(RT.world.embedder),
      Some(v),
      Some(RT.world.objects),
      RT.cfg,
      restrictToRun = false
    ).retrieve(question, "sc-run:v1:fixture") match {
      case r: SemanticOutcome.Retrieved => r
      case other                        => fail("semantic search did not run: " + other)
    }

  private lazy val current = retrieve(RT.world.vectors)

  test("the fixture's own vectors carry the current model and template versions: none excluded") {
    assert(current.context.entries.nonEmpty)
    assertEquals(current.staleExcluded, 0)
    val model = RT.world.embedder.embed(List(question), InputType.Query).toOption.get.modelVersion
    assertEquals(current.context.entries.map(_.hit.embeddingModel).distinct, List(model))
    current.context.entries.foreach(e =>
      assertEquals(Some(e.hit.templateVersion), Templates.versions.get(e.hit.documentType))
    )
  }

  test("a hit of another embedding model is excluded and counted") {
    val r = retrieve(new Rewriting(h => set(h, VectorMetadata.EmbeddingModel, "old-model@1")))
    assertEquals(r.context.entries, Nil)
    assert(r.staleExcluded > 0)
  }

  test("a hit of an old template version is excluded and counted") {
    val r =
      retrieve(new Rewriting(h => set(h, VectorMetadata.TemplateVersion, "researcher-profile@0")))
    assertEquals(r.context.entries, Nil)
    assert(r.staleExcluded > 0)
  }

  test("a hit with no model or template metadata is excluded and counted") {
    val r = retrieve(
      new Rewriting(h =>
        h.copy(metadata =
          h.metadata.copy(filterable =
            h.metadata.filterable - VectorMetadata.EmbeddingModel - VectorMetadata.TemplateVersion
          )
        )
      )
    )
    assertEquals(r.context.entries, Nil)
    assert(r.staleExcluded > 0)
  }

  test("current hits next to a stale one are kept") {
    val keys = current.context.entries.map(_.hit.key)
    assert(keys.size >= 2, keys.toString)
    val stale = keys.head
    val r = retrieve(
      new Rewriting(h => if (h.key == stale) set(h, VectorMetadata.EmbeddingModel, "old@1") else h)
    )
    val got = r.context.entries.map(_.hit.key).toSet
    // the cut may take one more current hit in place of the stale one
    assert((keys.toSet - stale).subsetOf(got), "a current hit was lost: " + got)
    assert(!got(stale), "the stale hit is still shown")
    assert(r.staleExcluded >= 1)
  }
}
