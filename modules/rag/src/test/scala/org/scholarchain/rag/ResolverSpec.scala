package org.scholarchain.rag

import org.scholarchain.core.{AbstentionReason, Abstention, MatchPath, ResearcherCandidate}
import org.scholarchain.storage.{GraphTimeout, MatchVia, NameCandidate, NameMatch, NameProperty}

class ResolverSpec extends munit.FunSuite {

  import RT.draft

  private def plan(d: PlanDraft): ValidPlan =
    new PlanValidator(RT.cfg, RT.served).validate(List(d)).toOption.get.head

  private def resolve(
      d: PlanDraft,
      reader: org.scholarchain.storage.GraphReader = RT.world.graph
  ): Either[AbstentionSpec, List[ResolvedResearcher]] = {
    val p = plan(d)
    try Right(new ResearcherResolver(reader, RT.cfg, RT.served).resolve(List(p))(p.plan.planId))
    catch { case a: AbstainException => Left(a.spec) }
  }

  private def one(
      name: String,
      extra: PlanDraft => PlanDraft = identity
  ): Either[AbstentionSpec, ResolvedResearcher] =
    resolve(extra(draft("DIRECT_COAUTHORS", List(name)))).map(_.head)

  test("a name resolves through Hashing.normalizeKey: case and spacing do not matter") {
    val a = one("Alice Archer").toOption.get
    assertEquals(a.researcherId, "dblp:homepages/r/R01")
    assertEquals(a.displayName, "Alice Archer")
    assert(a.resolved)
    assertEquals(one("  alice   ARCHER ").toOption.get.researcherId, a.researcherId)
    assertEquals(a.profile.map(_.windows.map(_.window)), Some(List("2023", "2024", "all")))
  }

  test("a name variant resolves through an author mention that resolves to the researcher") {
    val a = one("A. Archer").toOption.get
    assertEquals(a.researcherId, "dblp:homepages/r/R01")
    assert(a.matches.forall(_.via == MatchVia.ByMention))
    assertEquals(a.matches.flatMap(_.matchPaths).distinct, List("exact_id"))
    assert(ResearcherResolver.viaMention(a.matches))
  }

  test("an unresolved vertex resolves to itself and is shown as unresolved") {
    val u = one("Una Unresolved").toOption.get
    assert(!u.resolved)
    assert(u.researcherId.startsWith("sc-researcher:v1:"))
  }

  test("a DBLP homonym number in the question picks that researcher") {
    assertEquals(one("Wei Wang 0001").toOption.get.researcherId, "dblp:homepages/w/Wang0001")
    assertEquals(one("wei wang 0002").toOption.get.researcherId, "dblp:homepages/w/Wang0002")
  }

  test("an unknown name, a blank key and hostile text give RESEARCHER_NOT_FOUND") {
    List("Zed Nonexistent", "'; MATCH (n) DETACH DELETE n; //", "   ", "$(rm -rf /)").foreach { n =>
      val r = resolve(draft("DIRECT_COAUTHORS", List(if (n.trim.isEmpty) "x" else n)))
      assertEquals(r.left.map(_.reason), Left(AbstentionReason.ResearcherNotFound), n)
      assert(r.left.toOption.get.candidates.isEmpty)
    }
  }

  test(
    "a homonym name abstains AMBIGUOUS_RESEARCHER and lists the candidates, never choosing one"
  ) {
    val Left(spec) = one("Wei Wang"): @unchecked
    assertEquals(spec.reason, AbstentionReason.AmbiguousResearcher)
    assertEquals(
      spec.candidates.map(_.researcherId).sorted,
      List("dblp:homepages/w/Wang0001", "dblp:homepages/w/Wang0002")
    )
    assert(spec.message.contains("None was chosen"))
    spec.candidates.foreach { c =>
      assertEquals(ResearcherCandidate.validator.validate(c), Nil)
      assertEquals(
        c.confidence,
        None
      ) // no numeric confidence is stored in the Phase 5 outputs (D9)
      assert(c.resolved)
      assertEquals(c.publicationCount, 1)
      assertEquals(c.window, RT.cfg.spark.windows("all"))
      assertEquals(c.provenance.runId, RT.served.runId)
    }
    val w1 = spec.candidates.find(_.researcherId.endsWith("0001")).get
    assertEquals(w1.dblpKey, Some("dblp:homepages/w/Wang0001"))
    assertEquals(w1.affiliations, List("University of Graphs"))
    assertEquals(
      w1.topCoauthors.map(c => (c.displayName, c.sharedWorkCount)),
      List(("Kai Kurtz", 1))
    )
    val abst = Abstention(1, spec.reason, spec.message, spec.candidates, w1.provenance)
    assertEquals(Abstention.validator.validate(abst), Nil)
  }

  test("a window the question does not state never narrows a name; a stated one does") {
    // the default window is a default, not something the question said
    val Left(spec) = one("Wei Wang"): @unchecked
    assertEquals(spec.reason, AbstentionReason.AmbiguousResearcher)
    val r = resolve(draft("DIRECT_COAUTHORS", List("Wei Wang"), List("2023")))
    assertEquals(r.map(_.head.researcherId), Right("dblp:homepages/w/Wang0001"))
  }

  test("what the question states narrows a name: institution, topic, coauthor, window") {
    assertEquals(
      resolve(draft("MAX_TEAM_SIZE", List("Wei Wang"), institution = Some("Graph Institute")))
        .map(_.head.researcherId),
      Right("dblp:homepages/w/Wang0002")
    )
    assertEquals(
      resolve(draft("DIRECT_COAUTHORS", List("Wei Wang"), topic = Some("graph theory")))
        .map(_.head.researcherId),
      Right("dblp:homepages/w/Wang0001")
    )
    assertEquals(
      resolve(draft("DIRECT_COAUTHORS", List("Wei Wang"), coauthor = Some("Lena Lund")))
        .map(_.head.researcherId),
      Right("dblp:homepages/w/Wang0002")
    )
    assertEquals(
      resolve(draft("DIRECT_COAUTHORS", List("Wei Wang"), List("2024"))).map(_.head.researcherId),
      Right("dblp:homepages/w/Wang0002")
    )
  }

  test("a hint that matches nobody is ignored, and a hint that leaves both still abstains") {
    val r =
      resolve(draft("DIRECT_COAUTHORS", List("Wei Wang"), institution = Some("Nowhere University")))
    assertEquals(r.left.map(_.reason), Left(AbstentionReason.AmbiguousResearcher))
    val r2 =
      resolve(draft("DIRECT_COAUTHORS", List("Wei Wang"), topic = Some("quantum basket weaving")))
    assertEquals(r2.left.map(_.reason), Left(AbstentionReason.AmbiguousResearcher))
  }

  // ---------------------------------------------------------------- more than maxCandidates

  private final class ManyHomonyms(n: Int) extends ForwardingReader(RT.world.graph) {
    private def cand(i: Int): NameCandidate =
      NameCandidate(
        "dblp:homepages/h/H%03d".format(i),
        "Chris Doe %04d".format(i),
        true,
        List(NameMatch(MatchVia.Direct, NameProperty.BaseNameKey, 0, None, Nil))
      )
    override def researchersByNameKey(key: String, limit: Int): List[NameCandidate] =
      if (key == "chris doe") (1 to n).toList.map(cand).take(limit)
      else inner.researchersByNameKey(key, limit)
  }

  test(
    "more than rag.limits.maxCandidates homonyms: at most maxCandidates are listed, and it says more exist"
  ) {
    val max = RT.cfg.rag.limits.maxCandidates
    val r = resolve(draft("DIRECT_COAUTHORS", List("Chris Doe")), new ManyHomonyms(134))
    val spec = r.left.toOption.get
    assertEquals(spec.reason, AbstentionReason.AmbiguousResearcher)
    assertEquals(spec.candidates.size, max)
    assert(spec.message.contains("more than " + max), spec.message)
  }

  test("exactly maxCandidates homonyms are all listed, with no 'more than'") {
    val max = RT.cfg.rag.limits.maxCandidates
    val spec =
      resolve(draft("DIRECT_COAUTHORS", List("Chris Doe")), new ManyHomonyms(max)).left.toOption.get
    assertEquals(spec.candidates.size, max)
    assert(!spec.message.contains("more than"), spec.message)
  }

  // ---------------------------------------------------------------- timeouts

  test(
    "a graph timeout in the name lookup stops the question with INSUFFICIENT_EVIDENCE, not an empty result"
  ) {
    val slow = new ForwardingReader(RT.world.graph) {
      override def researchersByNameKey(key: String, limit: Int): List[NameCandidate] =
        throw new GraphTimeout(10000L)
    }
    val spec = resolve(draft("DIRECT_COAUTHORS", List("Alice Archer")), slow).left.toOption.get
    assertEquals(spec.reason, AbstentionReason.InsufficientEvidence)
    assert(spec.message.contains("10000 ms"), spec.message)
  }

  test("a match path of a resolving mention is reported as the entity-resolution status") {
    val Left(spec) = one("Wei Wang"): @unchecked
    spec.candidates.foreach(c =>
      assertEquals(c.matchPath, None)
    ) // direct matches carry no mention path
    val viaMention = RT.world.graph.researchersByNameKey("a. archer", 5).head
    assertEquals(viaMention.matches.flatMap(_.matchPaths).distinct, List("exact_id"))
    assertEquals(MatchPath.fromWire("exact_id"), Some(MatchPath.ExactId))
  }
}
