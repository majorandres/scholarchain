package org.scholarchain.rag

import org.scholarchain.core.ScholarChainConfig
import org.scholarchain.storage.{
  EmbeddingPort,
  InputType,
  MetaFilter,
  MetaValue,
  ObjectStore,
  VectorHit,
  VectorMetadata,
  VectorStore
}

import scala.util.control.NonFatal

/** The result of the SemanticContext stage. `Skipped` says why no semantic context was made (no
  * embedding port, an embedding failure, no vector store); the answer is then built from graph
  * evidence alone.
  */
sealed trait SemanticOutcome
object SemanticOutcome {

  /** `queryTokens` are the embedding tokens of the question, `failedIndexes` the indexes that could
    * not be searched. `staleExcluded` counts the hits left out because their embedding model or
    * template version is not the current one (Phase 11, D3). It is in a second parameter list so
    * that the three-field pattern `Retrieved(ctx, tokens, failed)` keeps matching.
    */
  final case class Retrieved(
      context: SemanticContext,
      queryTokens: Long,
      failedIndexes: Int
  )(val staleExcluded: Int = 0)
      extends SemanticOutcome
  final case class Skipped(reason: String) extends SemanticOutcome
}

object SemanticRetrieval {

  /** The semantic stage of the runtime: it restricts the search to the served run as
    * `cfg.rag.runtime.restrictSemanticToRun` says (Phase 9, H3).
    */
  def forRuntime(
      cfg: ScholarChainConfig,
      embedder: Option[EmbeddingPort],
      vectors: Option[VectorStore],
      objects: Option[ObjectStore]
  ): SemanticRetrieval =
    new SemanticRetrieval(
      embedder,
      vectors,
      objects,
      cfg,
      RuntimeOptions.fromConfig(cfg).restrictSemanticToRun
    )
}

/** SemanticContext (stage 6, phase-09 Q6): embeds the question with the Phase 8 `EmbeddingPort`
  * (`input_type = query`), searches the five S3 Vectors indexes through the `VectorStore` port, and
  * builds the `semantic-context@1` that the Phase 8 builder renders (its text comes from ordinary
  * S3 through the `ObjectStore` port, checked against its hash, within
  * `rag.semanticContext.maxChars`).
  *
  * The result is descriptive context. It is turned into SEMANTIC evidence, kept apart from graph
  * evidence by type, and a similarity score is never evidence for a number or an edge. With
  * `restrictToRun` the search is filtered to vectors of the served run, so text of another run is
  * never shown as evidence of this one.
  */
final class SemanticRetrieval(
    embedder: Option[EmbeddingPort],
    vectors: Option[VectorStore],
    objects: Option[ObjectStore],
    cfg: ScholarChainConfig,
    val restrictToRun: Boolean
) {

  private val limits = cfg.rag.limits
  private val indexes: List[String] = {
    val ix = cfg.storage.vectorIndexes
    List(
      ix.researcherProfile,
      ix.community,
      ix.paperAbstract,
      ix.path,
      ix.topicInstitution
    ).distinct
  }

  /** A hit is current when its `embeddingModel` equals the model version of the question's own
    * embedding and its `templateVersion` equals the current version of its document type
    * (`Templates.versions`). Missing metadata is not current: it cannot be shown to be.
    */
  private def isCurrent(h: VectorHit, queryModel: String): Boolean = {
    val m = h.metadata
    m.embeddingModel.contains(queryModel) &&
    m.documentType.flatMap(Templates.versions.get).exists(v => m.templateVersion.contains(v))
  }

  def retrieve(question: String, runId: String): SemanticOutcome =
    (embedder, vectors, objects) match {
      case (Some(e), Some(v), Some(o)) =>
        try
          e.embed(List(question), InputType.Query) match {
            case Left(f) =>
              SemanticOutcome.Skipped("the question could not be embedded (" + f.describe + ")")
            case Right(r) =>
              val q = r.vectors.head
              val filter =
                if (restrictToRun) Some(MetaFilter.Eq(VectorMetadata.RunId, MetaValue.Text(runId)))
                else None
              var failed = 0
              val hits: List[VectorHit] = indexes.flatMap { ix =>
                try v.query(ix, q, limits.maxCandidates, filter)
                catch {
                  case NonFatal(_) =>
                    failed += 1
                    Nil
                }
              }
              // Phase 11, D3: similarity across two embedding spaces is meaningless, and an old
              // template renders another text. A hit is current only when its embedding model is the
              // question's own and its template version is the current one of its document type.
              // Stale hits are left out before the cut, so the cut still takes current hits, and
              // they are counted.
              val (current, stale) = hits.partition(h => isCurrent(h, r.modelVersion))
              val best = current
                .sortBy(h => (h.distance, h.key))
                .take(limits.maxCandidates * 2)
                .map(h => SemanticHit.from(h, 1.0 - h.distance.toDouble))
              val ctx = new SemanticContextBuilder(o, cfg.rag.semanticContext.maxChars).build(best)
              SemanticOutcome.Retrieved(ctx, r.tokens, failed)(stale.size)
          }
        catch {
          case NonFatal(ex) =>
            SemanticOutcome.Skipped("semantic search failed (" + ex.getClass.getSimpleName + ")")
        }
      case _ => SemanticOutcome.Skipped("no embedding port or vector store is configured")
    }

  /** The semantic entries as evidence drafts, in rank order. An entry whose text is unavailable is
    * still listed, with its status, so nothing is dropped silently.
    */
  def drafts(ctx: SemanticContext): List[EvidenceDraft] =
    ctx.entries.map { e =>
      val h = e.hit
      EvidenceDraft(
        org.scholarchain.core.EvidenceType.Semantic,
        h.subjectIds,
        None,
        ujson.Obj(
          "kind" -> "semantic",
          "key" -> h.key,
          "documentType" -> Facts.clean(h.documentType, 60),
          "score" -> BigDecimal(h.score)
            .setScale(4, BigDecimal.RoundingMode.HALF_UP)
            .bigDecimal
            .toPlainString,
          "textStatus" -> e.textStatus,
          "text" -> e.text
        ),
        Some(h.textS3Uri).filter(_.nonEmpty),
        h.key
      )
    }
}
