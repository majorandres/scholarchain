package org.scholarchain.rag

import org.scholarchain.core.{ClaimType, EvidenceType, VerificationStatus}

/** Phase 9, wave 3R, defect 3 through the whole workflow and the graph layer: the typed reference
  * claims, the answer to a "no path" question, and the claim type as the model stated it in the
  * audit record.
  */
class ClaimFormsRuntimeSpec extends munit.FunSuite {

  private val faithful = new FaithfulModel(RT.questions)

  private def ask(id: String, llm: LlmPort): RuntimeResult =
    RT.runtime(llm).answer(RT.question(id).question)

  test("the graph-layer reference claims of these fact kinds are typed, not DESCRIPTIVE") {
    def types(fact: ujson.Value): List[(ClaimType, Option[String])] =
      GraphLayer.referenceClaims(fact, fact, "sc-evidence:v1:" + "ab" * 32).map { c =>
        (c.claimType, c.metricName)
      }
    val R01 = "dblp:homepages/r/R01"
    assertEquals(
      types(
        ujson.Obj(
          "kind" -> "topicResearcher",
          "researcherId" -> R01,
          "topicId" -> "openalex:T102",
          "window" -> "2024",
          "workCount" -> 3,
          "rank" -> 1
        )
      ),
      List(
        (ClaimType.MetricClaim, Some("topicWorkCount")),
        (ClaimType.MetricClaim, Some("topicRank"))
      )
    )
    assertEquals(
      types(ujson.Obj("kind" -> "metricAbsent", "researcherId" -> R01, "window" -> "2023")),
      List((ClaimType.WindowClaim, None))
    )
    assertEquals(
      types(
        ujson.Obj(
          "kind" -> "neighbors",
          "communityId" -> "dblp:homepages/x/X01",
          "window" -> "all",
          "neighbors" -> ujson.Arr(
            ujson.Obj("communityId" -> "dblp:homepages/y/Y01", "edgeCount" -> 1)
          )
        )
      ),
      List((ClaimType.CommunityClaim, Some("crossCommunityEdgeCount")))
    )
    assertEquals(
      types(
        ujson.Obj(
          "kind" -> "path",
          "from" -> R01,
          "to" -> "dblp:homepages/r/R06",
          "window" -> "all",
          "found" -> false,
          "maxHops" -> 4
        )
      ),
      List((ClaimType.PathHopClaim, Some("noPathWithin")))
    )
    assert(
      types(
        ujson.Obj(
          "kind" -> "path",
          "from" -> R01,
          "to" -> "dblp:homepages/r/R02",
          "window" -> "all",
          "found" -> true,
          "hops" -> 1,
          "researchers" -> ujson.Arr(R01, "dblp:homepages/r/R02")
        )
      ).contains((ClaimType.PathHopClaim, Some("pathLength")))
    )
    assert(
      types(
        ujson.Obj(
          "kind" -> "edge",
          "a" -> R01,
          "b" -> "dblp:homepages/r/R02",
          "window" -> "all",
          "jointPublicationCount" -> 2
        )
      ).contains((ClaimType.MetricClaim, Some("jointPublicationCount")))
    )
  }

  test("the graph layer no longer gives a DESCRIPTIVE stand-in for the facts of the typed kinds") {
    val kinds = Set("topicResearcher", "metricAbsent", "edge", "path")
    val results = RT.questions.flatMap { q =>
      RT.runtime(RT.NoLlm).gather(q.question, q.plan).toOption.toList.flatMap { g =>
        g.bundle.items.flatMap { i =>
          val f = ujson.read(i.text)
          if (f.obj.get("kind").exists(k => kinds.contains(k.str)))
            GraphLayer.referenceClaims(f, f, i.evidenceId).map(c => f("kind").str -> c.claimType)
          else Nil
        }
      }
    }
    assert(results.nonEmpty)
    assert(results.forall(_._2 != ClaimType.DescriptiveClaim), results.toString)
  }

  test("a 'no path within the bound' answer (b15) is VERIFIED end to end") {
    val r = ask("b15", new ScriptedLlm(faithful.complete))
    assertEquals(r.response.abstention, None)
    assertEquals(r.response.answerStatus, Some(VerificationStatus.Verified))
    val types = r.response.claims.map(c => (c.claimType, c.metricName))
    assert(types.contains((ClaimType.PathHopClaim, Some("noPathWithin"))), types.toString)
  }

  test("a topic answer (b31) is VERIFIED: the counts and ranks are typed METRIC claims") {
    val r = ask("b31", new ScriptedLlm(faithful.complete))
    assertEquals(r.response.abstention, None)
    assertEquals(r.response.answerStatus, Some(VerificationStatus.Verified))
    val names = r.response.claims.flatMap(_.metricName).toSet
    assert(names.contains("topicWorkCount") && names.contains("topicRank"), names.toString)
    assert(r.bundle.items.exists(_.evidenceType == EvidenceType.Publication))
  }

  test("the audit record keeps the claim type the model stated, next to the final type") {
    // PUBLICATION with no workId fails the core validator: the claim becomes an unsupported
    // DESCRIPTIVE record, but the audit still says what the model wrote
    val llm = new ScriptedLlm(r =>
      if (r.stage == "planner") faithful.complete(r)
      else {
        val good = faithful.synthesisClaims(r.user)
        val bad = good.head.copy(
          text = "Works on the topic",
          claimType = ClaimType.PublicationClaim,
          subjectIds = Nil,
          metricName = None,
          window = None,
          value = None,
          hopFrom = None,
          hopTo = None,
          workId = None
        )
        Scripted.reply(faithful.claimsJson(good :+ bad, Nil), 2500, 400)
      }
    )
    val r = ask("b09", llm)
    val v = r.audit.json("verification").arr.toList
    val last = v.last
    assertEquals(last("claimType").str, "DESCRIPTIVE")
    assertEquals(last("statedClaimType").str, "PUBLICATION")
    // finding 4: the verifier had already rejected it, so its own reason stays
    assertEquals(last("reason").str, "missing-field")
    // a claim that kept its type states the same one
    assert(v.init.forall(c => c("statedClaimType").str == c("claimType").str))
    assertEquals(v.size, r.response.claims.size)
  }
}
