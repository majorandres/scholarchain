package org.scholarchain.rag

import org.scholarchain.core.{
  AbstentionReason,
  EvidenceType,
  QueryConstraints,
  QueryOperation,
  RagAuditRecord,
  StableIds,
  TimeWindow
}

import java.time.Instant
import scala.collection.mutable.ListBuffer

/** Phase 10 (R-1, R-3, P4): the service-facing entry point `Runtime.answer(RuntimeRequest)`.
  *
  * No test here calls a real model or reads a recording: the model is the deterministic
  * [[FaithfulModel]] (or a scripted wrapper of it), so no new recording exists (P7).
  */
class RuntimeRequestSpec extends munit.FunSuite {

  private val faithful = new FaithfulModel(RT.questions)
  private val Wang1 = "dblp:homepages/w/Wang0001"
  private val Wang2 = "dblp:homepages/w/Wang0002"
  private val QueryId = StableIds.newQueryId("nonce-1", 1763726400000L)

  private def req(
      id: String,
      c: QueryConstraints = QueryConstraints.empty,
      listener: String => Unit = _ => ()
  ) = RuntimeRequest(RT.question(id).question, QueryId, c, listener)

  /** A runtime with a clock of its own, so two runs in one test are comparable byte for byte. */
  private def fresh(llm: LlmPort): Runtime = {
    var n = 0L
    val clock =
      RuntimeClock(() => { n += 3000000L; n }, () => Instant.parse("2026-11-21T12:00:00Z"))
    new Runtime(RuntimeDeps(RT.cfg, RT.assets, llm, RT.world.graph, RT.semantic(), None, clock))
  }

  private def abstention(r: RuntimeResult): Option[AbstentionReason] =
    r.response.abstention.map(_.reason)

  private val allWindow: TimeWindow = RT.cfg.spark.windows("all")

  // ---------------------------------------------------------------- the entry point

  test("with no constraint the request gives the answer of answer(question), byte for byte") {
    val old = fresh(new ScriptedLlm(faithful.complete)).answer(RT.question("b06").question)
    val viaRequest = fresh(new ScriptedLlm(faithful.complete))
      .answer(RuntimeRequest(RT.question("b06").question, old.queryId))
    assertEquals(viaRequest.audit.text, old.audit.text)
    assertEquals(viaRequest.response, old.response)
    assertEquals(viaRequest.plans, old.plans)
  }

  test(
    "the query ID is the caller's: the result, the audit record and the session summary use it"
  ) {
    val ports = new RT.Ports
    val llm = new ScriptedLlm(faithful.complete)
    val r = RT.runtime(llm, ports = Some(ports)).answer(req("b06"))
    assertEquals(r.queryId, QueryId)
    assertEquals(r.audit.json("queryId").str, QueryId)
    assertEquals(r.audit.record.queryId, QueryId)
    assertEquals(r.auditWrite, Some(AuditWriteResult.Written))
    assert(ports.bundles.get(QueryId, r.bundle.bundleId).isDefined)
    assertEquals(ujson.read(ports.sessions.get(QueryId).get.payloadJson)("queryId").str, QueryId)
  }

  test("a query ID that is not a query ID is refused before any work") {
    val llm = new ScriptedLlm(faithful.complete)
    intercept[IllegalArgumentException](
      RT.runtime(llm).answer(RuntimeRequest(RT.question("b06").question, "not-an-id"))
    )
    assertEquals(llm.requests, Nil)
  }

  // ---------------------------------------------------------------- the stage listener

  test("the listener is called when each stage starts, before the stage's work, audit last") {
    val events = ListBuffer.empty[String]
    val llm = new ScriptedLlm(r => { events += "llm:" + r.stage; faithful.complete(r) })
    val r = RT.runtime(llm).answer(req("b06", listener = s => events += s))
    assertEquals(abstention(r), None)
    assertEquals(
      events.toList,
      List(
        "plan",
        "llm:planner",
        "resolve",
        "retrieve",
        "semantic",
        "evidence",
        "synthesis",
        "llm:synthesis",
        "verify",
        "audit"
      )
    )
  }

  test("an abstention reports only the stages that started, then audit") {
    val events = ListBuffer.empty[String]
    val r =
      RT.runtime(new ScriptedLlm(faithful.complete)).answer(req("b40", listener = events += _))
    assertEquals(abstention(r), Some(AbstentionReason.AmbiguousResearcher))
    assertEquals(events.toList, List("plan", "resolve", "audit"))
  }

  test("a listener that throws does not break the answer or change it") {
    val plain = fresh(new ScriptedLlm(faithful.complete)).answer(req("b06"))
    var calls = 0
    val boom = fresh(new ScriptedLlm(faithful.complete)).answer(
      req("b06", listener = _ => { calls += 1; throw new IllegalStateException("listener bug") })
    )
    assert(calls >= 8, calls)
    assertEquals(boom.response, plain.response)
    assertEquals(boom.audit.text, plain.audit.text)
  }

  // ---------------------------------------------------------------- researcherIds (P4)

  test(
    "P4: the ambiguous Wei Wang abstains without an ID, and resolves once one candidate is given"
  ) {
    val llm = new ScriptedLlm(faithful.complete)
    val without = RT.runtime(llm).answer(req("b40"))
    val a = without.response.abstention.get
    assertEquals(a.reason, AbstentionReason.AmbiguousResearcher)
    val ids = a.candidates.map(_.researcherId).sorted
    assertEquals(ids, List(Wang1, Wang2))

    val picked = RT
      .runtime(new ScriptedLlm(faithful.complete))
      .answer(req("b40", QueryConstraints(None, None, List(Wang1), Nil)))
    assertEquals(abstention(picked), None)
    assertEquals(picked.audit.json("resolvedResearcherIds").arr.map(_.str).toList, List(Wang1))
    assert(picked.bundle.items.nonEmpty)
    assertEquals(picked.response.answerStatus.map(_.wire), Some("VERIFIED"))
  }

  test("P4: the chosen ID settles the name even when a stated hint would narrow to another") {
    // b43 names the Graph Institute, which narrows "Wei Wang" to Wang0002 alone
    val d = RT.question("b43").plan
    val r = RT
      .runtime(new ScriptedLlm(faithful.complete))
      .answer(
        RuntimeRequest(
          RT.question("b43").question,
          QueryId,
          QueryConstraints(None, None, List(Wang1), Nil),
          _ => (),
          Some(d)
        )
      )
    assertEquals(r.audit.json("resolvedResearcherIds").arr.map(_.str).toList, List(Wang1))
  }

  test("P4: two chosen IDs for one name are still ambiguous, with those two as candidates") {
    val r = RT
      .runtime(new ScriptedLlm(faithful.complete))
      .answer(req("b40", QueryConstraints(None, None, List(Wang1, Wang2), Nil)))
    assertEquals(abstention(r), Some(AbstentionReason.AmbiguousResearcher))
    assertEquals(
      r.response.abstention.get.candidates.map(_.researcherId).sorted,
      List(Wang1, Wang2)
    )
  }

  test(
    "P4: an ID that is not in the graph abstains RESEARCHER_NOT_FOUND, never INSUFFICIENT_EVIDENCE"
  ) {
    val llm = new ScriptedLlm(faithful.complete)
    val r = RT
      .runtime(llm)
      .answer(req("b40", QueryConstraints(None, None, List("dblp:homepages/z/Nobody0099"), Nil)))
    assertEquals(abstention(r), Some(AbstentionReason.ResearcherNotFound))
    assert(r.response.abstention.get.message.contains("dblp:homepages/z/Nobody0099"))
    assert(r.response.abstention.get.message.contains("not in the graph"))
    assert(llm.requests.forall(_.stage == "planner"), "the synthesis is never called")
    assertEquals(r.response.claims, Nil)
  }

  test(
    "P4: an ID that is in the graph but matches no name in the question abstains RESEARCHER_NOT_FOUND"
  ) {
    val llm = new ScriptedLlm(faithful.complete)
    // b09 asks about Alice Archer (R01); Wang0001 exists but is not her
    val r = RT.runtime(llm).answer(req("b09", QueryConstraints(None, None, List(Wang1), Nil)))
    assertEquals(abstention(r), Some(AbstentionReason.ResearcherNotFound))
    assert(r.response.abstention.get.message.contains("matches no name in the question"))
    assert(llm.requests.forall(_.stage == "planner"))
  }

  test("P4: an ID for a question that names nobody matches no name either") {
    val r = RT
      .runtime(new ScriptedLlm(faithful.complete))
      .answer(req("b01", QueryConstraints(None, None, List(Wang1), Nil)))
    assertEquals(abstention(r), Some(AbstentionReason.ResearcherNotFound))
  }

  test("P4: the ID that does match the one name leaves that answer unchanged") {
    val R01 = "dblp:homepages/r/R01"
    val plain = fresh(new ScriptedLlm(faithful.complete)).answer(req("b09"))
    val chosen = fresh(new ScriptedLlm(faithful.complete))
      .answer(req("b09", QueryConstraints(None, None, List(R01), Nil)))
    assertEquals(chosen.response, plain.response)
    assertEquals(chosen.audit.text, plain.audit.text)
  }

  // ---------------------------------------------------------------- window

  test(
    "window forces the window of every plan, after planning (the plan ID follows the new window)"
  ) {
    val plain = RT.runtime(new ScriptedLlm(faithful.complete)).answer(req("b02"))
    assertEquals(plain.plans.head.parameters("windows"), "2023")
    val forced = RT
      .runtime(new ScriptedLlm(faithful.complete))
      .answer(req("b02", QueryConstraints(Some("all"), None, Nil, Nil)))
    assertEquals(forced.plans.head.parameters("windows"), "all")
    assertEquals(forced.plans.head.window, Some(allWindow))
    assertNotEquals(forced.plans.head.planId, plain.plans.head.planId)
    assertEquals(forced.response.windows, List(allWindow))
    assert(
      forced.bundle.items
        .filter(_.evidenceType == EvidenceType.Metric)
        .forall(_.window == Some(allWindow))
    )
    // the forced window is a stated window: no "the question named no window" note
    assert(!forced.response.answerText.contains("the question named no window"))
  }

  test("window on a question that named none is applied, and the default-window note goes away") {
    val plain = RT.runtime(new ScriptedLlm(faithful.complete)).answer(req("b32"))
    val forced = RT
      .runtime(new ScriptedLlm(faithful.complete))
      .answer(req("b32", QueryConstraints(Some("2024"), None, Nil, Nil)))
    assertEquals(forced.plans.head.parameters("windows"), "2024")
    assertEquals(plain.plans.head.parameters("windows"), "all")
  }

  test(
    "a window constraint removes a temporal comparison, which needs two windows: NO_VALID_PLAN"
  ) {
    val llm = new ScriptedLlm(faithful.complete)
    val r = RT.runtime(llm).answer(req("b28", QueryConstraints(Some("2023"), None, Nil, Nil)))
    assertEquals(abstention(r), Some(AbstentionReason.NoValidPlan))
    assert(llm.requests.forall(_.stage == "planner"))
  }

  test("a window label that is not configured is refused by the runtime too: NO_VALID_PLAN") {
    val r = RT
      .runtime(new ScriptedLlm(faithful.complete))
      .answer(req("b02", QueryConstraints(Some("1999"), None, Nil, Nil)))
    assertEquals(abstention(r), Some(AbstentionReason.NoValidPlan))
  }

  // ---------------------------------------------------------------- topK

  test("topK caps each plan's k, and a larger topK changes nothing") {
    val plain = RT.runtime(new ScriptedLlm(faithful.complete)).answer(req("b01"))
    assertEquals(plain.plans.head.parameters("limit"), "3")
    val capped = RT
      .runtime(new ScriptedLlm(faithful.complete))
      .answer(req("b01", QueryConstraints(None, Some(2), Nil, Nil)))
    assertEquals(capped.plans.head.parameters("limit"), "2")
    assertEquals(capped.bundle.items.count(_.evidenceType == EvidenceType.Metric), 2)
    assertEquals(plain.bundle.items.count(_.evidenceType == EvidenceType.Metric), 3)
    val loose = RT
      .runtime(new ScriptedLlm(faithful.complete))
      .answer(req("b01", QueryConstraints(None, Some(9), Nil, Nil)))
    assertEquals(loose.plans, plain.plans)
    assertEquals(loose.response.planIds, plain.response.planIds)
  }

  // ---------------------------------------------------------------- operations

  private val two = RT.question("b09").plan ++ RT.question("b01").plan

  private def withPlans(c: QueryConstraints, llm: ScriptedLlm): RuntimeResult =
    RT.runtime(llm)
      .answer(RuntimeRequest(RT.question("b09").question, QueryId, c, _ => (), Some(two)))

  test("operations keeps only the plans whose operation is listed") {
    val all = withPlans(QueryConstraints.empty, new ScriptedLlm(faithful.complete))
    assertEquals(
      all.plans.map(_.operation),
      List(QueryOperation.DirectCoauthors, QueryOperation.ResearcherRanking)
    )
    val kept = withPlans(
      QueryConstraints(None, None, Nil, List(QueryOperation.ResearcherRanking)),
      new ScriptedLlm(faithful.complete)
    )
    assertEquals(kept.plans.map(_.operation), List(QueryOperation.ResearcherRanking))
    assertEquals(kept.response.planIds, kept.plans.map(_.planId))
    // the plan that stays is the plan of the unconstrained run, untouched
    assertEquals(kept.plans.head, all.plans.last)
  }

  test("operations that leave no plan give the NO_VALID_PLAN abstention, and no model call") {
    val llm = new ScriptedLlm(faithful.complete)
    val r =
      withPlans(QueryConstraints(None, None, Nil, List(QueryOperation.ShortestPath)), llm)
    assertEquals(abstention(r), Some(AbstentionReason.NoValidPlan))
    assertEquals(llm.requests, Nil)
    assertEquals(r.plans, Nil)
    assertEquals(r.audit.json("abstention")("reason").str, "NO_VALID_PLAN")
  }

  test("operations also filter the plans of the model's planner") {
    val llm = new ScriptedLlm(faithful.complete)
    val r = RT
      .runtime(llm)
      .answer(req("b09", QueryConstraints(None, None, Nil, List(QueryOperation.ResearcherRanking))))
    assertEquals(abstention(r), Some(AbstentionReason.NoValidPlan))
    assertEquals(llm.requests.map(_.stage), List("planner"))
  }

  // ---------------------------------------------------------------- constraints stay out of the prompts

  test("constraints never reach the model: the planner request is the same with or without them") {
    val plain = new ScriptedLlm(faithful.complete)
    val constrained = new ScriptedLlm(faithful.complete)
    RT.runtime(plain).answer(req("b01"))
    RT.runtime(constrained)
      .answer(
        req(
          "b01",
          QueryConstraints(
            Some("all"),
            Some(2),
            List(Wang1),
            List(QueryOperation.ResearcherRanking)
          )
        )
      )
    val a = plain.requests.head
    val b = constrained.requests.head
    assertEquals(b.system, a.system)
    assertEquals(b.user, a.user)
    assertEquals(b.inputSha256, a.inputSha256)
    assertEquals(b.promptVersion, a.promptVersion)
  }

  test("the audit record of a constrained run still parses with the core reader") {
    val r = RT
      .runtime(new ScriptedLlm(faithful.complete))
      .answer(req("b01", QueryConstraints(Some("2024"), Some(1), Nil, Nil)))
    val rec = RagAuditRecord.parse(r.audit.text).toOption.get
    assertEquals(RagAuditRecord.validate(rec), Nil)
    assertEquals(rec.plans, r.plans)
  }
}
