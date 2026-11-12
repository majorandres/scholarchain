package org.scholarchain.core

import java.util.Locale

/** Stable ID formulas (ID format v1). The hashing encoding is documented on [[Hashing]]. The
  * `parts` listed per function are exactly the fields hashed, in that order.
  *
  * External IDs, used as-is when validated (namespace plus identifier, no URL prefix):
  *   - `dblp:<record key>`, for example `dblp:conf/x/Y20` (a work). A researcher is the DBLP person
  *     key `dblp:homepages/...`; a work ID is never a `homepages/` key.
  *   - `doi:<lower-case DOI>`, for example `doi:10.1000/abc`
  *   - `openalex:<letter><digits>`, for example `openalex:W2741809807`
  *   - `orcid:<0000-0000-0000-000X>` (ISO 7064 mod 11-2 check character verified)
  *
  * Hashed IDs: `sc-<kind>:v1:<64 lowercase hex>`.
  */
object StableIds {

  // ----- external ID normalization -----------------------------------------------------------

  private val DoiUrlPrefixes: List[String] = List(
    "https://doi.org/",
    "http://doi.org/",
    "https://dx.doi.org/",
    "http://dx.doi.org/"
  )

  /** Normalizes a DOI to its lower-case bare form (no namespace).
    *
    * Percent-decoding rule: only the URL forms `http(s)://doi.org/` and `http(s)://dx.doi.org/`
    * (prefix matched case-insensitively) are percent-decoded, after the prefix is stripped. The
    * decoding is strict: each `%XX` is one byte, the bytes are decoded as UTF-8, and `+` stays `+`
    * (unlike `java.net.URLDecoder`). A malformed or truncated escape, or invalid UTF-8, throws
    * `IllegalArgumentException`. The result is then lower-cased with `Locale.ROOT`. A bare DOI and
    * the `doi:` form are not percent-decoded: a `%` in them is kept as is.
    */
  def normalizeDoi(raw: String): String = {
    val t = raw.trim
    DoiUrlPrefixes.find(p => t.regionMatches(true, 0, p, 0, p.length)) match {
      case Some(p) => percentDecodeStrict(t.substring(p.length)).toLowerCase(Locale.ROOT)
      case None    =>
        val l = t.toLowerCase(Locale.ROOT)
        if (l.startsWith("doi:")) l.substring("doi:".length) else l
    }
  }

  private def percentDecodeStrict(s: String): String = {
    val in = s.getBytes(java.nio.charset.StandardCharsets.UTF_8)
    val out = new java.io.ByteArrayOutputStream(in.length)
    def hex(b: Byte): Int = {
      val v = Character.digit(b.toInt, 16)
      if (b < 0 || v < 0)
        throw new IllegalArgumentException("malformed percent escape in DOI: " + s)
      v
    }
    var i = 0
    while (i < in.length) {
      if (in(i) == '%'.toByte) {
        if (i + 2 >= in.length)
          throw new IllegalArgumentException("truncated percent escape in DOI: " + s)
        out.write(hex(in(i + 1)) * 16 + hex(in(i + 2)))
        i += 3
      } else {
        out.write(in(i).toInt)
        i += 1
      }
    }
    val decoder = java.nio.charset.StandardCharsets.UTF_8
      .newDecoder()
      .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
      .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
    try decoder.decode(java.nio.ByteBuffer.wrap(out.toByteArray)).toString
    catch {
      case _: java.nio.charset.CharacterCodingException =>
        throw new IllegalArgumentException("invalid UTF-8 after percent-decoding DOI: " + s)
    }
  }

  def normalizeOpenAlex(raw: String): String = {
    val t = raw.trim
    val p = "https://openalex.org/"
    if (t.startsWith(p)) t.substring(p.length) else t
  }

  private val OrcidUrlPrefix = "(?i)^https?://(www\\.)?orcid\\.org/".r
  private val OrcidShape = "^[0-9]{4}-[0-9]{4}-[0-9]{4}-[0-9]{3}[0-9X]$"

  private def trimAsciiWhitespace(s: String): String = {
    def ws(c: Char): Boolean =
      c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\f' || c == '\u000B'
    var start = 0
    var end = s.length
    while (start < end && ws(s.charAt(start))) start += 1
    while (end > start && ws(s.charAt(end - 1))) end -= 1
    s.substring(start, end)
  }

  /** ORCID normalization (P3-4, one rule shared with the Python dataset tooling):
    *   1. trim ASCII whitespace only (space, tab, LF, CR, FF, VT; no Unicode whitespace);
    *   2. strip a case-insensitive `http://` or `https://` prefix, optionally followed by `www.`,
    *      then `orcid.org/`;
    *   3. upper-case a final `x`;
    *   4. require the shape `dddd-dddd-dddd-dddX` (X is a digit or `X`); otherwise throw
    *      `IllegalArgumentException`.
    * It does not verify the check digit; the ID builders do.
    */
  def normalizeOrcid(raw: String): String = {
    val t = trimAsciiWhitespace(raw)
    val stripped = OrcidUrlPrefix.findFirstIn(t) match {
      case Some(p) => t.substring(p.length)
      case None    => t
    }
    val upper = if (stripped.endsWith("x")) stripped.dropRight(1) + "X" else stripped
    if (!upper.matches(OrcidShape))
      throw new IllegalArgumentException("malformed ORCID: " + raw)
    upper
  }

  private def external(namespace: String, rawId: String): String =
    namespace match {
      case "doi"      => "doi:" + normalizeDoi(rawId)
      case "openalex" => "openalex:" + normalizeOpenAlex(rawId)
      case "orcid"    => "orcid:" + normalizeOrcid(rawId)
      case "dblp"     => "dblp:" + rawId.trim
      case other      => throw new IllegalArgumentException("unsupported ID namespace: " + other)
    }

  // ----- work, researcher ----------------------------------------------------------------------

  /** Work ID: namespace plus authoritative source ID (`dblp`, `doi`, `openalex`), used as-is. */
  def workIdFromSource(namespace: String, rawId: String): String = {
    val id = external(namespace, rawId)
    if (!Ids.isWorkId(id)) throw new IllegalArgumentException("malformed work ID: " + id)
    id
  }

  /** Fallback work ID when no authoritative ID exists. parts = normalizeKey(title), year ("" when
    * unknown), normalizeKey(firstAuthorKey). Prefix `sc-work`.
    */
  def workIdFallback(title: String, year: Option[Int], firstAuthorKey: String): String =
    Hashing.hashedId(
      "sc-work",
      List(
        Hashing.normalizeKey(title),
        year.map(_.toString).getOrElse(""),
        Hashing.normalizeKey(firstAuthorKey)
      )
    )

  /** Researcher ID from a validated canonical external ID (`orcid`, `openalex`, `dblp`), as-is. */
  def researcherIdFromExternal(namespace: String, rawId: String): String = {
    val id = external(namespace, rawId)
    if (!Ids.isResearcherId(id))
      throw new IllegalArgumentException("malformed researcher ID: " + id)
    id
  }

  /** Versioned ScholarChain identity ID for a researcher cluster without a validated external ID.
    * parts = policyVersion, then the byte-order-smallest member mention ID. Prefix `sc-researcher`.
    * The ID is stable while the smallest member stays the same.
    */
  def researcherIdFromIdentity(policyVersion: String, memberMentionIds: List[String]): String = {
    require(memberMentionIds.nonEmpty, "an identity cluster needs at least one member")
    Hashing.hashedId(
      "sc-researcher",
      List(policyVersion, ByteOrder.sortedDistinct(memberMentionIds).head)
    )
  }

  /** Author mention ID. parts = source type wire, snapshot, source record ID, position. Prefix
    * `sc-mention`.
    */
  def mentionId(
      source: SourceType,
      snapshot: String,
      sourceRecordId: String,
      position: Int
  ): String =
    Hashing.hashedId("sc-mention", List(source.wire, snapshot, sourceRecordId, position.toString))

  def venueId(name: String): String = Hashing.hashedId("sc-venue", List(Hashing.normalizeKey(name)))
  def institutionId(name: String): String =
    Hashing.hashedId("sc-institution", List(Hashing.normalizeKey(name)))
  def topicId(label: String): String =
    Hashing.hashedId("sc-topic", List(Hashing.normalizeKey(label)))

  // ----- edges ---------------------------------------------------------------------------------

  def windowKey(w: TimeWindow): String = w.startYear.toString + "-" + w.endYear.toString

  /** Coauthor edge ID: hash of the canonically ordered researcher IDs, graph window and policy
    * version. parts = researcherA, researcherB, "startYear-endYear", policyVersion. Prefix
    * `sc-edge`. Throws when (a, b) is not in canonical order.
    */
  def coauthorEdgeId(a: String, b: String, window: TimeWindow, policyVersion: String): String = {
    if (!UndirectedPair.isCanonical(a, b))
      throw new IllegalArgumentException(
        "coauthor pair must be canonically ordered and not a self-pair"
      )
    Hashing.hashedId("sc-edge", List(a, b, windowKey(window), policyVersion))
  }

  /** Graph edge ID. parts = edge type wire, "D" or "U", source, target, policy version, window key
    * ("startYear-endYear", or "" when the edge has no window), then the evidence IDs sorted by byte
    * order and de-duplicated. Prefix `sc-gedge`. An undirected edge must have canonically ordered
    * endpoints.
    *
    * Refinement of the specification (P3-1): the specification's graph edge ID principle names
    * type, endpoints, policy version and evidence. GraphEdge also carries a window, so the window
    * key is hashed too. Without it, two edges that differ only in window would collide.
    */
  def graphEdgeId(
      edgeType: EdgeType,
      directed: Boolean,
      source: String,
      target: String,
      policyVersion: String,
      window: Option[TimeWindow],
      evidenceIds: List[String]
  ): String = {
    if (!directed && !UndirectedPair.isCanonical(source, target))
      throw new IllegalArgumentException("undirected edge endpoints must be canonically ordered")
    Hashing.hashedId(
      "sc-gedge",
      List(
        edgeType.wire,
        if (directed) "D" else "U",
        source,
        target,
        policyVersion,
        window.map(windowKey).getOrElse("")
      ) ++ ByteOrder.sortedDistinct(evidenceIds)
    )
  }

  // ----- evidence, chunks, runs, plans ---------------------------------------------------------

  /** Evidence ID. parts = evidence type wire, content hash (`sha256:<hex>`), window key
    * ("startYear-endYear" or ""), metric version (or ""), then the subject IDs sorted by byte order
    * and de-duplicated. Prefix `sc-evidence`. Window and metric version are hashed because the same
    * text and subjects can be evidence for different windows or metric versions (P3-1).
    */
  def evidenceId(
      evidenceType: EvidenceType,
      contentHash: String,
      window: Option[TimeWindow],
      metricVersion: Option[String],
      subjectIds: List[String]
  ): String =
    Hashing.hashedId(
      "sc-evidence",
      List(
        evidenceType.wire,
        contentHash,
        window.map(windowKey).getOrElse(""),
        metricVersion.getOrElse("")
      ) ++ ByteOrder.sortedDistinct(subjectIds)
    )

  /** Chunk or profile ID. parts = entity ID, source version, document type, ordinal ("" when not
    * needed), text hash (`sha256:<hex>`). Prefix `sc-chunk`.
    */
  def chunkId(
      entityId: String,
      sourceVersion: String,
      documentType: String,
      ordinal: Option[Int],
      textHash: String
  ): String =
    Hashing.hashedId(
      "sc-chunk",
      List(entityId, sourceVersion, documentType, ordinal.map(_.toString).getOrElse(""), textHash)
    )

  /** Run ID, independent of any timestamp. parts = commit SHA, configuration hash, stage name,
    * attempt number, then the dataset snapshots as "source=snapshot" strings sorted by byte order.
    * Output locations are not hashed (they typically contain the run ID). Prefix `sc-run`.
    */
  def runId(
      commitSha: String,
      configHash: String,
      stage: String,
      attempt: Int,
      snapshots: List[DatasetSnapshot]
  ): String =
    Hashing.hashedId(
      "sc-run",
      List(commitSha, configHash, stage, attempt.toString) ++
        ByteOrder.sortedDistinct(snapshots.map(s => s.source.wire + "=" + s.snapshot))
    )

  /** Query plan ID. parts = operation wire, template ID, window key or "", then each parameter as
    * two parts, key then value, NFC-normalized, in byte order of (key, value). Parts cannot contain
    * the separator U+001F, so the encoding is unambiguous (a key or value containing `=` cannot
    * collide). Prefix `sc-plan`.
    */
  def queryPlanId(
      operation: QueryOperation,
      templateId: String,
      window: Option[TimeWindow],
      parameters: Map[String, String]
  ): String =
    Hashing.hashedId(
      "sc-plan",
      List(operation.wire, templateId, window.map(windowKey).getOrElse("")) ++
        parameters.toList
          .map { case (k, v) => (Hashing.nfc(k), Hashing.nfc(v)) }
          .distinct
          .sorted(Ordering.Tuple2(ByteOrder.ordering, ByteOrder.ordering))
          .flatMap { case (k, v) => List(k, v) }
    )

  /** Evidence bundle ID. parts = plan ID, then sorted evidence IDs. Prefix `sc-bundle`. */
  def bundleId(planId: String, evidenceIds: List[String]): String =
    Hashing.hashedId("sc-bundle", planId :: ByteOrder.sortedDistinct(evidenceIds))

  /** Claim ID. parts = NFC claim text, then sorted evidence IDs. Prefix `sc-claim`. */
  def claimId(text: String, evidenceIds: List[String]): String =
    Hashing.hashedId("sc-claim", text :: ByteOrder.sortedDistinct(evidenceIds))

  /** Answer response ID. parts = plan ID, bundle ID, then sorted claim IDs. Prefix `sc-response`.
    */
  def responseId(planId: String, bundleId: String, claimIds: List[String]): String =
    Hashing.hashedId("sc-response", planId :: bundleId :: ByteOrder.sortedDistinct(claimIds))

  /** Match candidate ID. parts = left, right (canonical order), blocking key. Prefix
    * `sc-candidate`.
    */
  def matchCandidateId(left: String, right: String, blockingKey: String): String =
    Hashing.hashedId("sc-candidate", List(left, right, blockingKey))

  /** Match decision ID. parts = left, right (canonical order), policy version. Prefix
    * `sc-decision`.
    */
  def matchDecisionId(left: String, right: String, policyVersion: String): String =
    Hashing.hashedId("sc-decision", List(left, right, policyVersion))
}

/** Format checks for stable IDs. */
object Ids {

  private val Hex64 = "[0-9a-f]{64}"
  private val OrcidRe = "^orcid:[0-9]{4}-[0-9]{4}-[0-9]{4}-[0-9]{3}[0-9X]$".r
  private val DoiRe = "^doi:10\\.[0-9]{4,9}/\\S+$".r
  private val DblpRe = "^dblp:[A-Za-z0-9_.:=+\\-]+(/[A-Za-z0-9_.:=+\\-]+)+$".r

  def isHashed(prefix: String, id: String): Boolean =
    id.matches(
      "^" + java.util.regex.Pattern.quote(prefix + ":" + Hashing.IdVersion + ":") + Hex64 + "$"
    )

  /** ISO 7064 mod 11-2 check character of the first 15 digits. */
  def orcidCheckChar(first15Digits: String): Char = {
    var total = 0
    first15Digits.foreach(c => total = (total + (c - '0')) * 2)
    val r = (12 - (total % 11)) % 11
    if (r == 10) 'X' else ('0' + r).toChar
  }

  def isOrcid(id: String): Boolean =
    OrcidRe.findFirstIn(id).isDefined && {
      val digits = id.substring("orcid:".length).replace("-", "")
      orcidCheckChar(digits.substring(0, 15)) == digits.charAt(15)
    }

  def isDoi(id: String): Boolean =
    DoiRe.findFirstIn(id).isDefined && id == id.toLowerCase(Locale.ROOT)

  def isDblp(id: String): Boolean = DblpRe.findFirstIn(id).isDefined

  private val DblpHomepagePrefix = "dblp:homepages/"

  /** A DBLP person key: `dblp:homepages/...`. */
  def isDblpResearcher(id: String): Boolean = isDblp(id) && id.startsWith(DblpHomepagePrefix)

  /** A DBLP record key that is not a person key, for example `dblp:conf/x/Y20`. */
  def isDblpWork(id: String): Boolean = isDblp(id) && !id.startsWith(DblpHomepagePrefix)

  private def openAlex(id: String, letters: String): Boolean =
    id.matches("^openalex:[" + letters + "][0-9]{1,15}$")

  def isWorkId(id: String): Boolean =
    isDblpWork(id) || isDoi(id) || openAlex(id, "W") || isHashed("sc-work", id)

  def isResearcherId(id: String): Boolean =
    isOrcid(id) || isDblpResearcher(id) || openAlex(id, "A") || isHashed("sc-researcher", id)

  def isMentionId(id: String): Boolean = isHashed("sc-mention", id)
  def isVenueId(id: String): Boolean = openAlex(id, "S") || isHashed("sc-venue", id)
  def isInstitutionId(id: String): Boolean = openAlex(id, "I") || isHashed("sc-institution", id)
  def isTopicId(id: String): Boolean = openAlex(id, "TC") || isHashed("sc-topic", id)

  /** The entity kind an ID names: work, mention or researcher. None for any other ID. The three ID
    * spaces are disjoint.
    */
  def entityKindOf(id: String): Option[EntityKind] =
    if (id == null) None
    else if (isMentionId(id)) Some(EntityKind.MentionEntity)
    else if (isWorkId(id)) Some(EntityKind.WorkEntity)
    else if (isResearcherId(id)) Some(EntityKind.ResearcherEntity)
    else None

  def isEntityId(kind: EntityKind, id: String): Boolean = entityKindOf(id).contains(kind)

  /** Namespaces of exact identifiers (the prefix of `dblp:`, `doi:`, `openalex:`, `orcid:`). */
  val IdentifierNamespaces: List[String] = List("dblp", "doi", "openalex", "orcid")

  def isNodeId(t: NodeType, id: String): Boolean = t match {
    case NodeType.ResearcherNode  => isResearcherId(id)
    case NodeType.WorkNode        => isWorkId(id)
    case NodeType.VenueNode       => isVenueId(id)
    case NodeType.InstitutionNode => isInstitutionId(id)
    case NodeType.TopicNode       => isTopicId(id)
  }

  def isAnyNodeId(id: String): Boolean = NodeType.values.exists(t => isNodeId(t, id))

  def isRunId(id: String): Boolean = isHashed("sc-run", id)
  def isEvidenceId(id: String): Boolean = isHashed("sc-evidence", id)
  def isContentHash(h: String): Boolean = h.matches("^sha256:" + Hex64 + "$")
}
