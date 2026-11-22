package org.scholarchain.services

import org.scholarchain.core.{Ids, ScholarChainConfig}
import org.scholarchain.rag.Windows
import org.scholarchain.storage.{
  CypherTemplates,
  EvidenceBundles,
  EvidenceItemRecord,
  GraphNode,
  GraphReader,
  NeighborEdgeType,
  NeighborPage
}

import java.nio.ByteBuffer
import java.nio.charset.{CharacterCodingException, CodingErrorAction, StandardCharsets}
import java.util.Base64
import scala.util.control.NonFatal

/** The application service behind `GET /v1/evidence/{evidenceId}` (S9): the item is read by ID
  * alone through the `EvidenceBundles` port.
  */
final class EvidenceService(bundles: EvidenceBundles) {

  /** A malformed or unknown evidence ID is `404 NOT_FOUND`. */
  def item(evidenceId: String): EvidenceItemRecord = {
    if (!Ids.isEvidenceId(evidenceId))
      throw new ApiException(ErrorCode.NotFound, "no such evidence")
    bundles
      .evidenceItemRecord(evidenceId)
      .getOrElse(throw new ApiException(ErrorCode.NotFound, "no such evidence"))
  }
}

/** The opaque cursor of a neighbour page (S10): base64url of a JSON array `["v1", edgeType, window,
  * lastEdgeId]`. It is bound to the edge type and the window it was made for, so a cursor from one
  * page series cannot be replayed on another. Anything that does not decode to exactly that shape
  * is rejected.
  */
object Cursor {
  val Version: String = "v1"

  /** Longest cursor text accepted, before decoding. */
  val MaxEncodedChars: Int = 2048

  def encode(edgeType: NeighborEdgeType, window: String, lastEdgeId: String): String =
    Base64.getUrlEncoder
      .withoutPadding()
      .encodeToString(
        ujson
          .write(ujson.Arr(Version, edgeType.wire, window, lastEdgeId))
          .getBytes(StandardCharsets.UTF_8)
      )

  /** The last edge ID the cursor stands for, or `None` when the cursor is malformed or belongs to
    * another edge type or window.
    */
  def decode(cursor: String, edgeType: NeighborEdgeType, window: String): Option[String] =
    if (cursor.isEmpty || cursor.length > MaxEncodedChars) None
    else
      try {
        val bytes = Base64.getUrlDecoder.decode(cursor)
        val text = StandardCharsets.UTF_8
          .newDecoder()
          .onMalformedInput(CodingErrorAction.REPORT)
          .onUnmappableCharacter(CodingErrorAction.REPORT)
          .decode(ByteBuffer.wrap(bytes))
          .toString
        ujson.read(text) match {
          case ujson.Arr(items) if items.size == 4 && items.forall(_.strOpt.isDefined) =>
            val parts = items.toList.map(_.str)
            val (v, t, w, id) = (parts(0), parts(1), parts(2), parts(3))
            if (
              v == Version && t == edgeType.wire && w == window && id.nonEmpty &&
              id.length <= CypherTemplates.MaxParamChars && id
                .forall(c => c >= ' ' && c != '\u007f')
            ) Some(id)
            else None
          case _ => None
        }
      } catch {
        case _: IllegalArgumentException | _: CharacterCodingException => None
        case NonFatal(_)                                               => None
      }
}

/** The parsed query parameters of a neighbour request. */
final case class NeighborQuery(
    edgeType: NeighborEdgeType,
    window: String,
    limit: Int,
    afterEdgeId: Option[String]
)

/** The application service behind the graph routes (S10): one node, and the depth-1 neighbours of a
  * node in pages ordered by edge ID. Depth, edge types, window and page size are all bounded. The
  * templates and the timeout of the reads are in `storage`.
  */
final class GraphService(cfg: ScholarChainConfig, reader: GraphReader) {

  private val Allowed = Set("edgeType", "window", "limit", "cursor")
  private val maxPage = math.min(cfg.services.graph.maxPageSize, CypherTemplates.MaxLimit - 1)

  private def invalid(message: String): ApiException =
    new ApiException(ErrorCode.UnsupportedConstraint, message)

  private def notFound: ApiException = new ApiException(ErrorCode.NotFound, "no such node")

  def node(id: String): GraphNode = {
    if (!Ids.isAnyNodeId(id)) throw notFound
    reader.node(id).getOrElse(throw notFound)
  }

  /** Every bad parameter is `422 UNSUPPORTED_CONSTRAINT` naming the parameter. */
  def parse(query: Map[String, List[String]]): NeighborQuery = {
    query.keys.toList.sorted.foreach { k =>
      if (!Allowed.contains(k)) throw invalid("unknown query parameter '" + Safe.name(k) + "'")
      if (query(k).size != 1)
        throw invalid("query parameter '" + k + "' must be given once")
    }
    def one(k: String): Option[String] = query.get(k).map(_.head)

    val edgeType = one("edgeType") match {
      case None    => throw invalid("edgeType is required: COAUTHORED_WITH or AUTHORED")
      case Some(s) =>
        NeighborEdgeType
          .parse(s)
          .getOrElse(throw invalid("edgeType must be COAUTHORED_WITH or AUTHORED"))
    }
    val windows = cfg.spark.windows.keys.toList.sorted
    val window = one("window") match {
      case None    => Windows.widest(cfg.spark.windows)
      case Some(w) =>
        if (cfg.spark.windows.contains(w)) w
        else throw invalid("window must be one of: " + windows.mkString(", "))
    }
    val limit = one("limit") match {
      case None    => maxPage
      case Some(l) =>
        l.toIntOption.filter(n => n >= 1 && n <= maxPage).getOrElse {
          throw invalid("limit must be an integer between 1 and " + maxPage)
        }
    }
    val after = one("cursor").map { c =>
      Cursor
        .decode(c, edgeType, window)
        .getOrElse(throw invalid("cursor is not a valid cursor for this edgeType and window"))
    }
    NeighborQuery(edgeType, window, limit, after)
  }

  /** The page, and the cursor of the next one when there is more. An unknown node is `404`; a known
    * node with no such edge is an empty page.
    */
  def neighbors(id: String, q: NeighborQuery): (NeighborPage, Option[String]) = {
    if (!Ids.isAnyNodeId(id)) throw notFound
    val page = reader.neighborsPage(id, q.edgeType, q.window, q.afterEdgeId, q.limit)
    if (page.edges.isEmpty && q.afterEdgeId.isEmpty && reader.node(id).isEmpty) throw notFound
    (page, page.nextAfter.map(Cursor.encode(q.edgeType, q.window, _)))
  }
}
