package org.scholarchain.rag

import org.scholarchain.core.{AuditPlanScores, AuditRankedScore, AuditScoreValue, RagAuditRecord}
import org.scholarchain.storage.RankedResearcher

/** Phase 10 (S11, R-5): the score components of a ranking, in the audit record. The values are the
  * stored metric facts of the evidence bundle; no model writes or alters one.
  */
class ScoreComponentsSpec extends munit.FunSuite {

  private val faithful = new FaithfulModel(RT.questions)
  private val allWindow = RT.cfg.spark.windows("all")

  private def ask(id: String, llm: LlmPort = new ScriptedLlm(faithful.complete)): RuntimeResult =
    RT.runtime(llm).answer(RT.question(id).question)

  private def scores(r: RuntimeResult): List[AuditPlanScores] =
    RagAuditRecord.parse(r.audit.text).toOption.get.scoreComponents.getOrElse(Nil)

  private val R01 = "dblp:homepages/r/R01"
  private val R02 = "dblp:homepages/r/R02"
  private val R03 = "dblp:homepages/r/R03"
  private val X03 = "dblp:homepages/x/X03"
  private val Y01 = "dblp:homepages/y/Y01"

  test(
    "a RESEARCHER_RANKING records the metric, window and stored value of each ranked researcher"
  ) {
    val r = ask("b01")
    val s = scores(r)
    assertEquals(s.size, 1)
    val p = s.head
    assertEquals(p.planId, r.plans.head.planId)
    assertEquals(p.metric, "C_r")
    assertEquals(p.window, Some(allWindow))
    assertEquals(p.weights, Nil)
    assertEquals(
      p.ranked.map(x => (x.rank, x.researcherId, x.value)),
      List((1, R03, 3.0), (2, X03, 3.0), (3, R01, 2.0))
    )
    assert(p.ranked.forall(_.components.isEmpty))
  }

  test("the record with score components still validates, and writes back byte for byte") {
    val r = ask("b01")
    val rec = RagAuditRecord.parse(r.audit.text).toOption.get
    assertEquals(RagAuditRecord.validate(rec), Nil)
    assertEquals(RagAuditRecord.write(rec), r.audit.text)
    assertEquals(r.audit.record.scoreComponents.map(_.size), Some(1))
  }

  test("another window and metric: B02 ranks C_r in 2023") {
    val p = scores(ask("b02")).head
    assertEquals(p.window, Some(RT.cfg.spark.windows("2023")))
    assertEquals(p.ranked.map(x => (x.researcherId, x.value)), List((R03, 3.0), (R01, 2.0)))
  }

  test(
    "a BRIDGE_RANKING records the bridge measure, with the stored C_r and W_r of each researcher"
  ) {
    val p = scores(ask("b25")).head
    assertEquals(p.metric, RT.cfg.rag.ranking.bridgeMetric)
    assertEquals(p.weights, Nil)
    assertEquals(
      p.ranked,
      List(
        AuditRankedScore(
          X03,
          1,
          1.0,
          List(AuditScoreValue("C_r", 3.0), AuditScoreValue("W_r", 3.0))
        ),
        AuditRankedScore(
          Y01,
          2,
          1.0,
          List(AuditScoreValue("C_r", 2.0), AuditScoreValue("W_r", 2.0))
        )
      )
    )
  }

  test("the participation coefficient keeps its stored decimal value") {
    val p = scores(ask("b26")).head
    assertEquals(p.metric, "participationCoefficient")
    assertEquals(
      p.ranked.map(x => (x.researcherId, x.value)),
      List((Y01, 0.5), (X03, 0.4444444444444444))
    )
  }

  test(
    "DIRECT_COAUTHORS records the strongest coauthors, ranked by the stored joint publication count"
  ) {
    val r = ask("b09")
    val p = scores(r).head
    assertEquals(p.planId, r.plans.head.planId)
    assertEquals(p.metric, "jointPublicationCount")
    assertEquals(p.window, Some(allWindow))
    assertEquals(
      p.ranked.map(x => (x.rank, x.researcherId, x.value)),
      List((1, R02, 2.0), (2, R03, 1.0))
    )
  }

  test("a plan that is not ordered by a stored metric adds no score components") {
    assertEquals(ask("b06").audit.record.scoreComponents, None)
    assert(!ask("b06").audit.text.contains("scoreComponents"))
    assertEquals(ask("b40").audit.record.scoreComponents, None)
    assertEquals(ask("b49").audit.record.scoreComponents, None)
  }

  test("two ranking plans give one entry each, keyed by plan ID") {
    val drafts = RT.question("b01").plan ++ RT.question("b02").plan
    val r = RT.runtime(new ScriptedLlm(faithful.complete)).answerWithPlans("both", drafts)
    val s = scores(r)
    assertEquals(s.map(_.planId), r.plans.map(_.planId))
    assertEquals(s.map(_.window.map(_.startYear)), r.plans.map(_.window.map(_.startYear)))
  }

  test("the values come from the store: a changed stored value changes the record") {
    val moved = new ForwardingReader(RT.world.graph) {
      override def topResearchers(m: String, w: String, k: Int) =
        List(RankedResearcher(1, R02, "Researcher Two", true, m, w, BigDecimal("7")))
    }
    val r = RT
      .runtime(new ScriptedLlm(faithful.complete), reader = moved)
      .answer(RT.question("b01").question)
    val p = scores(r).head
    assertEquals(p.ranked.map(x => (x.researcherId, x.value)), List((R02, 7.0)))
  }

  test("the values never come from the model: a model that states other numbers changes nothing") {
    val honest = scores(ask("b01"))
    val liar = new ScriptedLlm(r =>
      if (r.stage == "planner") faithful.complete(r)
      else
        Scripted.reply(
          faithful.claimsJson(
            faithful
              .synthesisClaims(r.user)
              .map(c => c.copy(text = "She has 99.", value = c.value.map(_ => "99"))),
            Nil
          ),
          2500,
          400
        )
    )
    val lied = ask("b01", liar)
    assertEquals(scores(lied), honest)
    assert(!lied.audit.text.contains("99.0"))
  }
}
