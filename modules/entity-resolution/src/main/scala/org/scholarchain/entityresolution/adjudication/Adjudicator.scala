package org.scholarchain.entityresolution.adjudication

import org.scholarchain.core.MatchCandidate
import org.scholarchain.entityresolution.model.{EntityDetail, PairKind}
import org.scholarchain.entityresolution.policy.Pricing

import scala.collection.mutable

/** Chooses which unresolved-band candidates are adjudicated, within the bound (E9): the pairs that
  * are in `priority` (the review-queue pairs; the caller reads the queue, never the labels) come
  * first, then the others in order of the SHA-256 of the candidate ID. The rest stay UNRESOLVED and
  * are counted. Memory is bounded by `max`.
  */
final class BandSelector(max: Int, priority: Set[String]) {

  private final case class Sel(rank: Int, hash: String, candidate: MatchCandidate)

  private val ordering: Ordering[Sel] = new Ordering[Sel] {
    def compare(a: Sel, b: Sel): Int =
      if (a.rank != b.rank) Integer.compare(a.rank, b.rank)
      else {
        val h = a.hash.compareTo(b.hash)
        if (h != 0) h else a.candidate.candidateId.compareTo(b.candidate.candidateId)
      }
  }

  private val set = new java.util.TreeSet[Sel](ordering)
  private var seen = 0L
  private var seenPriority = 0L

  /** Offers one candidate that is in the unresolved band. */
  def offer(c: MatchCandidate): Unit = {
    seen += 1
    val isPriority = priority.contains(c.candidateId)
    if (isPriority) seenPriority += 1
    if (max > 0) {
      set.add(
        Sel(if (isPriority) 0 else 1, Canonical.sha256(c.candidateId), c)
      )
      if (set.size > max) set.pollLast()
    }
  }

  /** The selected candidates in adjudication order. */
  def selected: List[MatchCandidate] = {
    val b = List.newBuilder[MatchCandidate]
    val it = set.iterator()
    while (it.hasNext) b += it.next().candidate
    b.result()
  }

  def bandCount: Long = seen
  def priorityInBand: Long = seenPriority
}

/** A selected pair with its model input. */
final case class Prepared(candidate: MatchCandidate, kind: PairKind, input: AdjInput) {

  /** The cache key of this pair's input under one prompt, model and policy. */
  def key(promptVersion: String, model: String, policyVersion: String): String =
    CacheKey.of(input.canonical, promptVersion, model, policyVersion)
}

object Prepared {

  /** The one path from a candidate to its model input, shared by `adjudicate` (which selects and
    * calls) and `resolve` (which applies the cache): None when the details of either endpoint, or
    * the pair kind, are missing.
    */
  def of(details: Map[String, EntityDetail], c: MatchCandidate): Option[Prepared] =
    for {
      l <- details.get(c.leftId)
      r <- details.get(c.rightId)
      k <- PairKind.of(c.leftId)
    } yield Prepared(c, k, AdjInput.build(k, l, r, c.features))
}

/** The settings of one adjudication run. */
final case class AdjConfig(
    model: String,
    effort: String,
    promptVersion: String,
    policyVersion: String,
    maxCalls: Int,
    maxTokens: Long,
    maxOutputTokens: Int,
    pricing: Option[Pricing]
)

/** What an adjudication run did, measured. */
final case class AdjReport(
    selected: Int,
    cacheHits: Int,
    calls: Int,
    accept: Int,
    reject: Int,
    abstain: Int,
    invalid: Map[String, Int],
    errors: Int,
    skippedCallBound: Int,
    skippedTokenBound: Int,
    inputTokens: Long,
    outputTokens: Long,
    dollars: Option[Double]
) {
  def tokens: Long = inputTokens + outputTokens
}

/** Runs the adjudication of the selected pairs against a client and the cache. */
final class Adjudicator(
    client: AdjudicationClient,
    cache: AdjudicationCache,
    cfg: AdjConfig,
    systemPrompt: String
) {

  private val schemaText = DecisionSchema.schemaText()

  /** Number of failures in a row after which the run stops. */
  val MaxConsecutiveErrors = 3

  /** The validated entry for a response, or the invalid_response entry. */
  private[adjudication] def entryFor(
      p: Prepared,
      key: String,
      reply: ClientReply
  ): CacheEntry = {
    val base = CacheEntry(
      key,
      p.candidate.candidateId,
      p.candidate.leftId,
      p.candidate.rightId,
      p.kind.label,
      cfg.promptVersion,
      cfg.model,
      cfg.policyVersion,
      p.input.canonical,
      CacheEntry.Ok,
      "",
      "abstain",
      Nil,
      0.0,
      Nil,
      reply.stopReason,
      reply.inputTokens,
      reply.outputTokens
    )
    def invalid(detail: String): CacheEntry =
      base.copy(status = CacheEntry.InvalidResponse, detail = detail)
    if (reply.stopReason == "refusal") invalid("refusal")
    else if (reply.stopReason == "max_tokens") invalid("max_tokens")
    else
      DecisionSchema.validate(reply.text, p.input.fields) match {
        case Left(why) => invalid(why)
        case Right(o)  =>
          base.copy(
            decision = o.decision,
            citedFields = o.citedFields,
            confidence = o.confidence,
            reasonCodes = o.reasonCodes
          )
      }
  }

  def run(items: List[Prepared]): AdjReport = {
    var hits, calls, acc, rej, abs, errors, skipCalls, skipTokens = 0
    var consecutive = 0
    var inTok, outTok = 0L
    val invalid = mutable.TreeMap.empty[String, Int]
    var stop = false
    items.foreach { p =>
      val key = CacheKey.of(p.input.canonical, cfg.promptVersion, cfg.model, cfg.policyVersion)
      def tally(e: CacheEntry): Unit =
        if (e.status == CacheEntry.InvalidResponse) {
          abs += 1
          val code = e.detail.takeWhile(c => c != ':' && c != ' ')
          invalid.update(code, invalid.getOrElse(code, 0) + 1)
        } else
          e.decision match {
            case "accept" => acc += 1
            case "reject" => rej += 1
            case _        => abs += 1
          }
      cache.get(key) match {
        case Some(e) =>
          hits += 1
          tally(e)
        case None =>
          if (stop) ()
          else if (calls >= cfg.maxCalls) skipCalls += 1
          else {
            val user = p.input.canonical
            val estimate = (systemPrompt.length + user.length) / 3L + cfg.maxOutputTokens
            if (inTok + outTok + estimate > cfg.maxTokens) skipTokens += 1
            else
              try {
                val reply = client.complete(
                  ClientRequest(
                    systemPrompt,
                    user,
                    schemaText,
                    cfg.model,
                    cfg.effort,
                    cfg.maxOutputTokens
                  )
                )
                consecutive = 0
                calls += 1
                inTok += reply.inputTokens
                outTok += reply.outputTokens
                val e = entryFor(p, key, reply)
                cache.append(e)
                tally(e)
              } catch {
                case _: ClientError =>
                  errors += 1
                  consecutive += 1
                  if (consecutive >= MaxConsecutiveErrors) stop = true
              }
          }
      }
    }
    AdjReport(
      items.size,
      hits,
      calls,
      acc,
      rej,
      abs,
      invalid.toMap,
      errors,
      skipCalls,
      skipTokens,
      inTok,
      outTok,
      cfg.pricing.map(pr => (inTok * pr.input + outTok * pr.output) / 1.0e6)
    )
  }
}
