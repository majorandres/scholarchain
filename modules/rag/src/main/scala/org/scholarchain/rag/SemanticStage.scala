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
    * not be searched.
    */
  final case class Retrieved(
      context: SemanticContext,
      queryTokens: Long,
      failedIndexes: Int
  ) extends SemanticOutcome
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
              val best = hits
                .sortBy(h => (h.distance, h.key))
                .take(limits.maxCandidates * 2)
                .map(h => SemanticHit.from(h, 1.0 - h.distance.toDouble))
              val ctx = new SemanticContextBuilder(o, cfg.rag.semanticContext.maxChars).build(best)
              SemanticOutcome.Retrieved(ctx, r.tokens, failed)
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
