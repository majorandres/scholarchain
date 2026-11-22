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

  // ----- identifier-index namespaces added in Phase 5 (E5) -------------------------------------
  // One normalizer per namespace. Each throws IllegalArgumentException on input it rejects.

  /** `dblpname` normalization (E1): the exact decoded dblp person name, with any four-digit
    * disambiguation suffix (`Wei Wang 0003`). dblp gives each person one unique name string, and
    * exact equality is the identity rule, so the only changes are: trim ASCII whitespace (space,
    * tab, LF, CR, FF, VT), reject a blank result, and reject any control character (U+0000 to
    * U+001F, U+007F), which would corrupt the line-oriented hand-off files. No case folding, no
    * accent folding, no Unicode normalization, no whitespace collapsing: `Wei Wang 0003` and
    * `wei wang 0003` are different keys. A name made of Unicode whitespace is not blank here.
    */
  def normalizeDblpName(raw: String): String = {
    if (raw == null) throw new IllegalArgumentException("dblp name is null")
    val t = trimAsciiWhitespace(raw)
    if (t.isEmpty) throw new IllegalArgumentException("blank dblp name")
    if (t.exists(c => c < ' ' || c == '\u007f'))
      throw new IllegalArgumentException("dblp name contains a control character: " + raw)
    t
  }

  private val ArxivUrlPrefix = "(?i)^https?://(www\\.|export\\.)?arxiv\\.org/(abs|pdf)/".r
  private val ArxivPrefix = "(?i)^arxiv:".r
  private val ArxivVersionSuffix = "(?i)v[0-9]+$".r
  private val ArxivNew = "^([0-9]{2})(0[1-9]|1[0-2])\\.([0-9]{4,5})$".r
  private val ArxivOld =
    "^([a-z]+(?:-[a-z]+)*)(?:\\.([a-z]{2}))?/([0-9]{2})(0[1-9]|1[0-2])([0-9]{3})$".r

  /** arXiv identifier normalization, to the bare canonical form (no namespace):
    *   1. trim ASCII whitespace;
    *   2. strip a case-insensitive `http(s)://[www.|export.]arxiv.org/abs/` or `/pdf/` prefix (and
    *      then a trailing `.pdf`, case-insensitive), or else a case-insensitive `arXiv:` prefix;
    *   3. strip a trailing version suffix `vN`;
    *   4. require one of the two shapes: new style `YYMM.NNNN` (months 0704 to 1412) or
    *      `YYMM.NNNNN` (from 1501), the month 01 to 12; or old style `archive/YYMMNNN` with an
    *      optional subject class, `math/0309136` or `math.GT/0309136`. The archive is lower-cased,
    *      the two-letter subject class is upper-cased. Anything else throws.
    */
  def normalizeArxiv(raw: String): String = {
    if (raw == null) throw new IllegalArgumentException("arXiv ID is null")
    val t = trimAsciiWhitespace(raw)
    val body0 = ArxivUrlPrefix.findFirstIn(t) match {
      case Some(p) =>
        val rest = t.substring(p.length)
        if (rest.length > 4 && rest.regionMatches(true, rest.length - 4, ".pdf", 0, 4))
          rest.substring(0, rest.length - 4)
        else rest
      case None =>
        ArxivPrefix.findFirstIn(t) match {
          case Some(p) => t.substring(p.length)
          case None    => t
        }
    }
    val body = ArxivVersionSuffix.findFirstIn(body0) match {
      case Some(v) => body0.substring(0, body0.length - v.length)
      case None    => body0
    }
    body match {
      case ArxivNew(yy, mm, digits) =>
        val yymm = yy.toInt * 100 + mm.toInt
        val ok = (digits.length == 4 && yymm >= 704 && yymm <= 1412) ||
          (digits.length == 5 && yymm >= 1501)
        if (!ok) throw new IllegalArgumentException("malformed arXiv ID: " + raw)
        body
      case _ =>
        ArxivOld.findFirstMatchIn(body.toLowerCase(Locale.ROOT)) match {
          case Some(m) =>
            val cls = Option(m.group(2)).map(c => "." + c.toUpperCase(Locale.ROOT)).getOrElse("")
            m.group(1) + cls + "/" + m.group(3) + m.group(4) + m.group(5)
          case None => throw new IllegalArgumentException("malformed arXiv ID: " + raw)
        }
    }
  }

  private val S2Hex = "^[0-9a-f]{40}$"
  private val S2Corpus = "^[0-9]{1,12}$"

  /** Semantic Scholar paper ID normalization, to the bare canonical form (no namespace). Two forms:
    *   - a 40-character hexadecimal paper ID, lower-cased (`s2:` then 40 hex);
    *   - a CorpusId, canonical form `corpusid:<digits>` (1 to 12 digits, the prefix accepted in any
    *     case, so `CorpusId:215416146` becomes `corpusid:215416146`); the key is then
    *     `s2:corpusid:215416146`. Leading zeros are kept. A leading `s2:` is accepted and stripped,
    *     so the function is idempotent on its own output.
    */
  def normalizeS2(raw: String): String = {
    if (raw == null) throw new IllegalArgumentException("S2 ID is null")
    val t0 = trimAsciiWhitespace(raw)
    val t = if (t0.regionMatches(true, 0, "s2:", 0, 3)) t0.substring(3) else t0
    val lower = t.toLowerCase(Locale.ROOT)
    if (lower.matches(S2Hex)) lower
    else if (lower.startsWith("corpusid:") && lower.substring("corpusid:".length).matches(S2Corpus))
      lower
    else throw new IllegalArgumentException("malformed Semantic Scholar ID: " + raw)
  }

  private val RepoHosts: Set[String] = Set("github.com", "gitlab.com", "bitbucket.org")
  private val RepoScheme = "(?i)^https?://".r
  private val RepoSegment = "^[a-z0-9._\\-]+$"

  /** Repository URL normalization, to the bare canonical form `host/path` (no namespace):
    * lower-case, no scheme (`http://` or `https://` stripped, or none given), no `www.`, no
    * trailing slashes, no trailing `.git`. Only `github.com`, `gitlab.com` and `bitbucket.org`. The
    * path must be `owner/repo` (exactly two segments) for GitHub and Bitbucket, and two or more
    * segments for GitLab (subgroups). A segment is `[a-z0-9._-]+` and is not `.` or `..`. A port,
    * user info, query or fragment is rejected, as is any other host or a deeper GitHub path such as
    * `/tree/main`.
    */
  def normalizeRepo(raw: String): String = {
    if (raw == null) throw new IllegalArgumentException("repository URL is null")
    val t = trimAsciiWhitespace(raw)
    val noScheme = RepoScheme.findFirstIn(t) match {
      case Some(p) => t.substring(p.length)
      case None    => t
    }
    val lower = noScheme.toLowerCase(Locale.ROOT)
    val noWww = if (lower.startsWith("www.")) lower.substring(4) else lower
    var path = noWww
    while (path.endsWith("/")) path = path.substring(0, path.length - 1)
    if (path.endsWith(".git")) path = path.substring(0, path.length - 4)
    while (path.endsWith("/")) path = path.substring(0, path.length - 1)
    val parts = path.split("/", -1).toList
    val host = parts.head
    val segs = parts.tail
    val ok = RepoHosts.contains(host) && segs.forall(s =>
      s.matches(RepoSegment) && s != "." && s != ".."
    ) && (if (host == "gitlab.com") segs.size >= 2 else segs.size == 2)
    if (!ok) throw new IllegalArgumentException("not a supported repository URL: " + raw)
    path
  }

  /** The canonical identifier-index key `<namespace>:<value>` for every namespace in
    * [[Ids.IdentifierNamespaces]]: the single entry point to the per-namespace normalizers. The
    * four original namespaces behave as before (`dblp` is trimmed, `doi`, `openalex` and `orcid`
    * use their normalizers, with no further validation). Throws for an unknown namespace or input a
    * normalizer rejects.
    */
  def identifierKey(namespace: String, raw: String): String =
    namespace match {
      case "dblpname" => "dblpname:" + normalizeDblpName(raw)
      case "arxiv"    => "arxiv:" + normalizeArxiv(raw)
      case "s2"       => "s2:" + normalizeS2(raw)
      case "repo"     => "repo:" + normalizeRepo(raw)
      case other      => external(other, raw)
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

  /** Evidence bundle ID (ID formula changed in Phase 9, D1). parts = the number of plan IDs, the
    * plan IDs in their given order (the order is part of the answer), then the evidence IDs sorted
    * by byte order and de-duplicated. The plan list may be empty (an abstaining answer with no
    * valid plan). Prefix `sc-bundle`.
    */
  def bundleId(planIds: List[String], evidenceIds: List[String]): String =
    Hashing.hashedId(
      "sc-bundle",
      planIds.size.toString :: planIds ++ ByteOrder.sortedDistinct(evidenceIds)
    )

  /** Claim ID (ID formula changed in Phase 9, D2). parts = NFC claim text, claim type wire, window
    * key or "", metric name or "", value or "", hop start or "", hop end or "", work ID or "", the
    * number of subject IDs, the subject IDs sorted by byte order and de-duplicated, then the
    * evidence IDs sorted by byte order and de-duplicated. The subject count separates the two
    * lists. Prefix `sc-claim`.
    */
  def claimId(
      text: String,
      claimType: ClaimType,
      subjectIds: List[String],
      metricName: Option[String],
      window: Option[TimeWindow],
      value: Option[String],
      hopFrom: Option[String],
      hopTo: Option[String],
      workId: Option[String],
      evidenceIds: List[String]
  ): String = {
    val subjects = ByteOrder.sortedDistinct(subjectIds)
    Hashing.hashedId(
      "sc-claim",
      List(
        text,
        claimType.wire,
        window.map(windowKey).getOrElse(""),
        metricName.getOrElse(""),
        value.getOrElse(""),
        hopFrom.getOrElse(""),
        hopTo.getOrElse(""),
        workId.getOrElse(""),
        subjects.size.toString
      ) ++ subjects ++ ByteOrder.sortedDistinct(evidenceIds)
    )
  }

  /** Answer response ID (ID formula changed in Phase 9, D1 and D3). parts = the number of plan IDs,
    * the plan IDs in their given order, bundle ID, NFC answer text, the abstention reason wire or
    * "", then the claim IDs sorted by byte order and de-duplicated. The text and the reason are
    * hashed so that two abstentions over an empty plan list and an empty bundle do not share an ID.
    * Prefix `sc-response`.
    */
  def responseId(
      planIds: List[String],
      bundleId: String,
      answerText: String,
      abstentionReason: Option[AbstentionReason],
      claimIds: List[String]
  ): String =
    Hashing.hashedId(
      "sc-response",
      List(planIds.size.toString) ++ planIds ++
        List(bundleId, answerText, abstentionReason.map(_.wire).getOrElse("")) ++
        ByteOrder.sortedDistinct(claimIds)
    )

  /** Query ID of a fresh request (Phase 10, S4). Same prefix and shape as the Phase 9 runtime ID
    * (`Hashing.hashedId("sc-query", question, startMillis)` there); here the caller supplies the
    * entropy so the function stays pure and testable: parts = nonce (non-empty, for example a
    * random UUID), createdAtMillis (decimal). Prefix `sc-query`.
    */
  def newQueryId(nonce: String, createdAtMillis: Long): String = {
    if (nonce == null || nonce.isEmpty)
      throw new IllegalArgumentException("a query ID nonce must be non-empty")
    Hashing.hashedId("sc-query", List(nonce, createdAtMillis.toString))
  }

  /** Job ID, derived 1:1 from a query ID (Phase 10, S3). parts = query ID. Prefix `sc-job`. */
  def jobId(queryId: String): String = {
    if (!Ids.isQueryId(queryId))
      throw new IllegalArgumentException("malformed query ID: " + queryId)
    Hashing.hashedId("sc-job", List(queryId))
  }

  /** Key of an idempotency record (Phase 10, S4). parts = caller hash (`sha256:<hex>`, see
    * [[Hashing.callerHash]]), the `Idempotency-Key` header value. Prefix `sc-idem`.
    */
  def idempotencyRecordKey(callerHash: String, idempotencyKey: String): String = {
    if (!Ids.isContentHash(callerHash))
      throw new IllegalArgumentException("caller hash must be sha256:<64 hex>")
    if (!Ids.isIdempotencyKey(idempotencyKey))
      throw new IllegalArgumentException("malformed Idempotency-Key")
    Hashing.hashedId("sc-idem", List(callerHash, idempotencyKey))
  }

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

  /** Namespaces of exact identifiers (the prefix of `dblp:`, `doi:`, `openalex:`, `orcid:`, and
    * from Phase 5 `dblpname:`, `arxiv:`, `s2:`, `repo:`, E5). The four Phase 5 namespaces are
    * identifier-index keys only: they are not work or researcher IDs.
    */
  val IdentifierNamespaces: List[String] =
    List("dblp", "doi", "openalex", "orcid", "dblpname", "arxiv", "s2", "repo")

  /** The namespaces added in Phase 5. Their index keys must be in canonical form. */
  val Phase5Namespaces: List[String] = List("dblpname", "arxiv", "s2", "repo")

  /** True when `key` is `<ns>:<value>` for a Phase 5 namespace and is already canonical, i.e.
    * [[StableIds.identifierKey]] returns it unchanged.
    */
  def isCanonicalPhase5Key(key: String): Boolean =
    key != null && {
      val i = key.indexOf(':')
      i > 0 && Phase5Namespaces.contains(key.substring(0, i)) &&
      (try StableIds.identifierKey(key.substring(0, i), key.substring(i + 1)) == key
      catch { case _: IllegalArgumentException => false })
    }

  def isNodeId(t: NodeType, id: String): Boolean = t match {
    case NodeType.ResearcherNode      => isResearcherId(id)
    case NodeType.WorkNode            => isWorkId(id)
    case NodeType.VenueNode           => isVenueId(id)
    case NodeType.InstitutionNode     => isInstitutionId(id)
    case NodeType.TopicNode           => isTopicId(id)
    case NodeType.AuthorMentionNode   => isMentionId(id)
    case NodeType.DatasetSnapshotNode => isRunId(id)
  }

  def isAnyNodeId(id: String): Boolean = NodeType.values.exists(t => isNodeId(t, id))

  def isRunId(id: String): Boolean = isHashed("sc-run", id)
  def isEvidenceId(id: String): Boolean = isHashed("sc-evidence", id)
  def isQueryId(id: String): Boolean = id != null && isHashed("sc-query", id)
  def isJobId(id: String): Boolean = id != null && isHashed("sc-job", id)
  def isIdempotencyRecordKey(id: String): Boolean = id != null && isHashed("sc-idem", id)

  private val SafeToken = "^[A-Za-z0-9._~:=\\-]{1,128}$"

  /** A caller-supplied token that is safe to store and log: 1 to 128 characters from
    * `A-Za-z0-9._~:=-`. Used for the `X-Request-Id` and `Idempotency-Key` headers (Phase 10, S4,
    * S8).
    */
  def isSafeToken(s: String): Boolean = s != null && s.matches(SafeToken)
  def isRequestId(s: String): Boolean = isSafeToken(s)
  def isIdempotencyKey(s: String): Boolean = isSafeToken(s)
  def isContentHash(h: String): Boolean = h.matches("^sha256:" + Hex64 + "$")
}
