package org.scholarchain.rag

import org.scholarchain.core.{AbstentionReason, ClaimType, EvidenceItem, VerificationStatus}

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

/** One question of `benchmark-v1` (phase-09 Q13): the question and its category, the plan the graph
  * layer feeds directly, what a planner should choose, the expected resolution or abstention, the
  * expected evidence kinds, and the hand-computed expected facts. See the header line of
  * `benchmark-v1.jsonl`.
  */
final case class BenchmarkQuestion(
    id: String,
    category: String,
    question: String,
    plan: List[PlanDraft],
    expectedOperations: List[String],
    expectedResolved: List[String],
    expectedAbstention: Option[String],
    expectedCandidates: List[String],
    expectedEvidenceKinds: List[String],
    expect: List[ujson.Value],
    semanticQueryId: Option[String],
    expectedSemanticKeys: List[String]
)

object BenchmarkQuestions {

  def parse(lines: List[String]): List[BenchmarkQuestion] =
    lines
      .filter(_.trim.nonEmpty)
      .map(l => ujson.read(l).obj)
      .filterNot(_.get("kind").exists(_.strOpt.contains("header")))
      .map { o =>
        def strs(k: String): List[String] =
          o.get(k).map(_.arr.toList.map(_.str)).getOrElse(Nil)
        BenchmarkQuestion(
          o("id").str,
          o("category").str,
          o("question").str,
          o("plan").arr.toList.map(PlanDraft.fromJson),
          strs("expectedOperations"),
          strs("expectedResolved"),
          o.get("expectedAbstention").flatMap(_.strOpt),
          strs("expectedCandidates"),
          strs("expectedEvidenceKinds"),
          o("expect").arr.toList,
          o.get("semanticQueryId").flatMap(_.strOpt),
          strs("expectedSemanticKeys")
        )
      }

  def load(path: Path): List[BenchmarkQuestion] =
    parse(new String(Files.readAllBytes(path), StandardCharsets.UTF_8).linesIterator.toList)

  def sha256(path: Path): String = ContentHashes.sha256(Files.readAllBytes(path))
}

object ContentHashes {
  def sha256(b: Array[Byte]): String = org.scholarchain.core.Hashing.sha256Hex(b)
}

/** The result of the graph layer for one question: deterministic retrieval, the bundle and the
  * verifier, with the plan fed directly (no model call).
  */
final case class GraphLayerResult(
    id: String,
    failures: List[String],
    factsExpected: Int,
    factsMatched: Int,
    referenceClaims: Int,
    referenceVerified: Int
) {
  def passed: Boolean = failures.isEmpty
}

/** The graph layer of `benchmark-v1` (the deterministic graph retrieval evaluation): the expected
  * plan goes through the validator, the resolver, the graph stages and the evidence builder; every
  * expected value must be in the bundle; then claims written from the expected values, citing the
  * matching items, must all verify as VERIFIED.
  */
object GraphLayer {

  private def parsed(i: EvidenceItem): ujson.Value =
    try ujson.read(i.text)
    catch { case _: Exception => ujson.Obj() }

  /** The typed reference claims for one fact: the values come from `expected` (the hand-computed
    * expectation) where it states them, else from the `actual` fact, and each claim cites the item
    * that holds the fact. With `expected == actual` it writes the claims a faithful model would.
    */
  def referenceClaims(
      expected: ujson.Value,
      actual: ujson.Value,
      evidenceId: String
  ): List[RawClaim] = {
    val o = ujson.Obj.from(actual.obj.toList ++ expected.obj.toList)
    def s(k: String): Option[String] = o.value.get(k).flatMap(_.strOpt)
    def n(k: String): Option[String] =
      o.value.get(k).collect {
        case ujson.Num(d) => if (d == math.rint(d)) d.toLong.toString else d.toString
        case ujson.Str(x) => x
      }
    val cite = List(evidenceId)
    def claim(
        text: String,
        t: ClaimType,
        subjects: List[String] = Nil,
        metric: Option[String] = None,
        window: Option[String] = None,
        value: Option[String] = None,
        from: Option[String] = None,
        to: Option[String] = None,
        work: Option[String] = None
    ): RawClaim = RawClaim(text, t, subjects, metric, window, value, from, to, work, cite)
    o("kind").str match {
      case "metric" =>
        List(
          claim(
            "metric",
            ClaimType.MetricClaim,
            s("researcherId").toList,
            s("metric"),
            s("window"),
            n("value")
          )
        )
      case "bridge" =>
        List(
          claim(
            "bridge",
            ClaimType.BridgeClaim,
            s("researcherId").toList,
            s("metric"),
            s("window"),
            n("value")
          )
        )
      case "work" if o.value.get("teamSize").exists(_ != ujson.Null) =>
        List(
          claim(
            "team size",
            ClaimType.TeamSizeClaim,
            s("subject").toList ++ s("workId").toList,
            None,
            s("window"),
            n("teamSize"),
            work = s("workId")
          )
        )
      case "path" if o.value.get("found").contains(ujson.True) =>
        val rs = o("researchers").arr.toList.map(_.str)
        rs.zip(rs.drop(1)).map { case (a, b) =>
          claim("hop", ClaimType.PathHopClaim, Nil, None, s("window"), None, Some(a), Some(b))
        } ++ (for { f <- s("from"); t <- s("to") } yield claim(
          "path found",
          ClaimType.PathHopClaim,
          Nil,
          Some(ClaimMetricNames.PathLength),
          s("window"),
          n("hops"),
          Some(f),
          Some(t)
        )).toList
      case "path" =>
        (for { f <- s("from"); t <- s("to") } yield claim(
          "no path found",
          ClaimType.PathHopClaim,
          Nil,
          Some(ClaimMetricNames.NoPathWithin),
          s("window"),
          n("maxHops"),
          Some(f),
          Some(t)
        )).toList
      case "edge" =>
        List(
          claim("hop", ClaimType.PathHopClaim, Nil, None, s("window"), None, s("a"), s("b")),
          claim(
            "joint publications",
            ClaimType.MetricClaim,
            s("a").toList ++ s("b").toList,
            Some(ClaimMetricNames.JointPublicationCount),
            s("window"),
            n("jointPublicationCount")
          )
        )
      case "topicResearcher" =>
        val subjects = s("researcherId").toList ++ s("topicId").toList
        List(
          claim(
            "topic works",
            ClaimType.MetricClaim,
            subjects,
            Some(ClaimMetricNames.TopicWorkCount),
            s("window"),
            n("workCount")
          ),
          claim(
            "topic rank",
            ClaimType.MetricClaim,
            subjects,
            Some(ClaimMetricNames.TopicRank),
            s("window"),
            n("rank")
          )
        )
      case "metricAbsent" =>
        List(claim("no metric", ClaimType.WindowClaim, s("researcherId").toList, None, s("window")))
      case "neighbors" if o.value.get("neighbors").exists(_.arr.nonEmpty) =>
        o("neighbors").arr.toList.flatMap { nb =>
          val other = nb.obj.get("communityId").flatMap(_.strOpt)
          s("communityId").zip(other).map { case (a, b) =>
            claim(
              "cross edges",
              ClaimType.CommunityClaim,
              List(a, b),
              Some("crossCommunityEdgeCount"),
              s("window"),
              nb.obj.get("edgeCount").collect { case ujson.Num(d) => d.toLong.toString }
            )
          }
        }
      case "membership" =>
        val scope = s("scope").getOrElse("community")
        List(
          claim(
            "size",
            ClaimType.CommunityClaim,
            s("researcherId").toList ++ s("groupId").toList,
            Some(scope + "Size"),
            s("window"),
            n("groupSize")
          ),
          claim(
            "id",
            ClaimType.CommunityClaim,
            s("researcherId").toList ++ s("groupId").toList,
            Some(scope + "Id"),
            s("window")
          )
        )
      case "group" =>
        List(
          claim(
            "size",
            ClaimType.CommunityClaim,
            s("groupId").toList,
            Some(s("scope").getOrElse("community") + "Size"),
            s("window"),
            n("size")
          )
        )
      case "crossEdges" =>
        List(
          claim(
            "cross",
            ClaimType.CommunityClaim,
            s("communityA").toList ++ s("communityB").toList,
            Some("crossCommunityEdgeCount"),
            s("window"),
            n("edgeCount")
          )
        )
      case "identity" | "affiliation" =>
        List(claim("identity", ClaimType.IdentityClaim, s("researcherId").toList))
      case _ => List(claim("fact", ClaimType.DescriptiveClaim))
    }
  }

  def evaluate(q: BenchmarkQuestion, runtime: Runtime): GraphLayerResult = {
    val failures = scala.collection.mutable.ListBuffer.empty[String]
    runtime.gather(q.question, q.plan) match {
      case Left(spec) =>
        q.expectedAbstention match {
          case None      => failures += "unexpected abstention " + spec.reason.wire
          case Some(exp) =>
            if (spec.reason.wire != exp)
              failures += "abstention " + spec.reason.wire + ", expected " + exp
            if (exp == "AMBIGUOUS_RESEARCHER") {
              val got = spec.candidates.map(_.researcherId).sorted
              if (got != q.expectedCandidates.sorted)
                failures += "candidates " + got.mkString(
                  ","
                ) + ", expected " + q.expectedCandidates.sorted.mkString(",")
            }
        }
        GraphLayerResult(q.id, failures.toList, 0, 0, 0, 0)
      case Right(g) =>
        q.expectedAbstention.foreach(e =>
          failures += "expected abstention " + e + " but evidence was gathered"
        )
        val resolved =
          g.plans.flatMap(p => g.researchers(p.plan.planId)).map(_.researcherId).distinct
        if (resolved != q.expectedResolved)
          failures += "resolved " + resolved.mkString(",") + ", expected " + q.expectedResolved
            .mkString(",")
        val kinds = g.bundle.items.map(_.evidenceType.wire).toSet
        q.expectedEvidenceKinds
          .filterNot(kinds.contains)
          .foreach(k => failures += "missing evidence kind " + k)
        val facts = g.bundle.items.map(i => i -> parsed(i))
        var matched = 0
        var refs = List.empty[(RawClaim, EvidenceItem)]
        q.expect.zipWithIndex.foreach { case (e, i) =>
          facts.find { case (_, f) => Facts.matches(e, f) } match {
            case Some((item, _)) =>
              matched += 1
              refs = refs ++ referenceClaims(e, parsed(item), item.evidenceId).map(_ -> item)
            case None =>
              failures += "expected fact " + (i + 1) + " is not in the bundle: " + ujson.write(e)
          }
        }
        if (q.expectedSemanticKeys.nonEmpty) {
          val got = g.bundle.items
            .filter(_.evidenceType == org.scholarchain.core.EvidenceType.Semantic)
            .flatMap(i => parsed(i).obj.get("key").flatMap(_.strOpt))
            .take(3)
          q.expectedSemanticKeys
            .filterNot(got.contains)
            .foreach(k => failures += "semantic key not in the top 3: " + k)
        }
        val verdicts = new ClaimVerifier(runtime.config).verify(refs.map(_._1), g.bundle)
        val ok = verdicts.count(_.status == VerificationStatus.Verified)
        verdicts.zip(refs).filterNot(_._1.status == VerificationStatus.Verified).foreach {
          case (v, (c, _)) =>
            failures += "reference claim " + c.claimType.wire + " verified as " + v.status.wire + " (" + v.reason + ")"
        }
        GraphLayerResult(q.id, failures.toList, q.expect.size, matched, refs.size, ok)
    }
  }
}

/** The result of the model layer for one question. */
final case class ModelLayerResult(
    id: String,
    operations: List[String],
    operationsOk: Boolean,
    outcomeOk: Boolean,
    claims: Int,
    verified: Int,
    replayRefused: Boolean,
    result: RuntimeResult
)

/** The model layer (replay): the recorded planner and synthesis replies go through a fake
  * [[LlmPort]] and the whole `Runtime.answer` runs. It reports planner operation accuracy,
  * resolution and abstention accuracy, and the share of claims VERIFIED.
  */
object ModelLayer {

  def evaluate(q: BenchmarkQuestion, runtime: Runtime): ModelLayerResult = {
    val r = runtime.answer(q.question)
    val ops = r.plans.map(_.operation.wire)
    val opsOk = ops.sorted == q.expectedOperations.sorted
    val abst = r.response.abstention.map(_.reason.wire)
    val resolvedIds = r.audit.json("resolvedResearcherIds").arr.toList.map(_.str)
    val outcomeOk = q.expectedAbstention match {
      case Some(e) =>
        abst.contains(e) &&
        (e != "AMBIGUOUS_RESEARCHER" ||
          r.response.abstention.get.candidates
            .map(_.researcherId)
            .sorted == q.expectedCandidates.sorted)
      case None => abst.isEmpty && resolvedIds.sorted == q.expectedResolved.sorted
    }
    val refused = r.response.abstention.exists(a =>
      a.reason == AbstentionReason.ModelFailure && a.message.contains("replay refused")
    )
    ModelLayerResult(
      q.id,
      ops,
      opsOk,
      outcomeOk,
      r.response.claims.size,
      r.response.claims.count(_.status == VerificationStatus.Verified),
      refused,
      r
    )
  }
}

/** The summary of a benchmark run, printed by `AskMain` and the tests. */
object BenchmarkSummary {

  private def pct(a: Int, b: Int): String =
    if (b == 0) "n/a" else f"${100.0 * a / b}%.1f%% ($a/$b)"

  def graph(rs: List[GraphLayerResult]): List[String] =
    List(
      "benchmark graph layer: questions=" + rs.size + " passed=" + rs.count(_.passed) +
        " failed=" + rs.count(!_.passed),
      "  expected-value matches: " + pct(rs.map(_.factsMatched).sum, rs.map(_.factsExpected).sum),
      "  reference claims VERIFIED: " + pct(
        rs.map(_.referenceVerified).sum,
        rs.map(_.referenceClaims).sum
      )
    ) ++ rs.filterNot(_.passed).flatMap(r => ("  FAIL " + r.id) :: r.failures.map("    " + _))

  def model(rs: List[ModelLayerResult]): List[String] = {
    val claims = rs.map(_.claims).sum
    val verified = rs.map(_.verified).sum
    List(
      "benchmark model layer (replay): questions=" + rs.size,
      "  planner operation accuracy: " + pct(rs.count(_.operationsOk), rs.size),
      "  resolution and abstention accuracy: " + pct(rs.count(_.outcomeOk), rs.size),
      "  claims VERIFIED: " + pct(verified, claims),
      "  replay refused: " + rs.count(_.replayRefused)
    )
  }

  /** Recall@k of the expected SEMANTIC keys, from the ranks of `FixtureReplay.check`-style results
    * (1-based rank of each expected key, 0 when beyond the search depth).
    */
  def semantic(ranks: List[Int], k: Int): String =
    "semantic retrieval recall@" + k + ": " + pct(ranks.count(r => r >= 1 && r <= k), ranks.size)
}
