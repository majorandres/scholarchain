package org.scholarchain.tests

import org.scholarchain.core.{EvidenceBundle, VerificationStatus}
import org.scholarchain.rag.RuntimeResult
import org.scholarchain.storage.{
  AffiliatedResearcher,
  GraphReader,
  NamedEntity,
  ResearcherProfile,
  TopicResearcher
}

/** Phase 11, row 10b: missing topic, institution, abstract or researcher-profile metadata at
  * runtime (spec category "Missing topic, institution, abstract, or researcher-profile metadata").
  *
  * The real `Runtime.answer` runs on the benchmark world with a deterministic scripted model (the
  * planner returns the recorded plan of the benchmark question; the synthesis writes the faithful
  * claims of the evidence it is shown). A wrapper around the graph reader removes profiles, topics
  * and institutions.
  *
  * Requirements covered:
  *   - MM-1 no exception: a researcher without a profile, a topic nobody has, or an institution
  *     without members is an answer or a typed abstention, never a crash;
  *   - MM-2 nothing is dropped silently: a missing profile of a coauthor or path member does not
  *     remove the coauthor edge or hop from the evidence (the non-metric facts are the same as with
  *     the profiles present);
  *   - MM-3 no invention: every kept claim cites evidence IDs of the bundle, and the answer text
  *     names no researcher that no evidence item of the bundle names;
  *   - MM-4 an absent topic or institution gives no claim that names a researcher.
  */
class MissingMetadataRuntimeSpec extends munit.FunSuite {

  import Q15._

  /** The benchmark researchers' display names, read from the unmodified world. */
  private lazy val allNames: Set[String] =
    world.graph.topResearchers("P_r", "all", 100).map(_.displayName).toSet

  private val KeepWords = Set("VERIFIED", "PARTIALLY_SUPPORTED")

  private def scripted(id: String): Script =
    new Script(
      _ => ok(draftsJson(planOf(id))),
      r => ok(claimsJson(faithfulFromRequest(r.user)))
    )

  /** Profiles kept only for the researchers whose display name is in `keep`. */
  private final class ProfileFilter(inner: GraphReader, keep: Set[String])
      extends Forwarding(inner) {
    override def researcherProfile(id: String, n: Int): Option[ResearcherProfile] =
      inner.researcherProfile(id, n).filter(p => keep.contains(p.displayName))
  }

  /** No topic and no institution anywhere. */
  private final class NoTopicsOrInstitutions(inner: GraphReader) extends Forwarding(inner) {
    override def findTopics(n: String, l: Int): List[NamedEntity] = Nil
    override def findInstitutions(n: String, l: Int): List[NamedEntity] = Nil
    override def researchersAtInstitution(id: String, l: Int): List[AffiliatedResearcher] = Nil
    override def researchersWithTopic(id: String, w: String, l: Int): List[TopicResearcher] = Nil
  }

  private def kinds(b: EvidenceBundle): Map[String, Int] =
    b.items.map(kindOf).filterNot(_ == "metric").groupBy(identity).view.mapValues(_.size).toMap

  private def namedInBundle(b: EvidenceBundle): String =
    b.items.map(_.text).mkString("\n")

  /** MM-1 and MM-3 for one result. */
  private def checkSound(what: String, r: RuntimeResult): Unit = {
    val ids = r.bundle.items.map(_.evidenceId).toSet
    r.response.abstention match {
      case Some(a) =>
        assert(a.message.trim.nonEmpty, what + ": an abstention has a message")
        assert(
          r.response.claims.forall(c => !KeepWords(c.status.wire)),
          what + ": an abstention keeps no claim"
        )
      case None =>
        assert(r.response.claims.nonEmpty, what + ": neither an answer nor an abstention")
    }
    r.response.claims.filter(c => KeepWords(c.status.wire)).foreach { c =>
      assert(c.evidenceIds.nonEmpty, what + ": a kept claim cites evidence: " + c.claimId)
      assert(c.evidenceIds.forall(ids), what + ": a kept claim cites an ID outside the bundle")
    }
    val text = r.response.answerText
    val evidenceText = namedInBundle(r.bundle)
    val invented = allNames.filter(n => text.contains(n) && !evidenceText.contains(n))
    assertEquals(
      invented,
      Set.empty[String],
      what + ": the answer names a researcher that no evidence names"
    )
  }

  // ---------------------------------------------------------------- researcher profiles

  private val ProfileQuestions = List("b09", "b10", "b11", "b01", "b06", "b19", "b23", "b28")

  test("MM-1 no profile for any researcher: every kind of question answers or abstains") {
    ProfileQuestions.foreach { id =>
      val reader = new ProfileFilter(world.graph, Set.empty)
      val r = runtime(scripted(id), reader = reader).answer(questionOf(id))
      checkSound(id + " (no profiles)", r)
    }
  }

  test("MM-2 a coauthor or path member without a profile is not dropped from the evidence") {
    // Only the asked researchers keep a profile; their coauthors and path members have none.
    val asked = Map(
      "b09" -> Set("Alice Archer"),
      "b10" -> Set("Carol Chen"),
      "b11" -> Set("Alice Archer", "Bob Baker"),
      "b35" -> Set("Alice Archer", "Bob Baker")
    )
    asked.foreach { case (id, keep) =>
      val baseline = bundleOf(id)
      val reader = new ProfileFilter(world.graph, keep)
      val r = runtime(scripted(id), reader = reader).answer(questionOf(id))
      checkSound(id + " (coauthors without profiles)", r)
      assert(r.response.abstention.isEmpty, id + ": abstained: " + r.response.abstention)
      assertEquals(
        kinds(r.bundle),
        kinds(baseline),
        id + ": the facts other than metrics differ when profiles are missing"
      )
    }
  }

  test("MM-1 a ranking whose researchers have no profile: answered or abstained, not a crash") {
    List("b01", "b02", "b04", "b05", "b25").foreach { id =>
      val reader = new ProfileFilter(world.graph, Set.empty)
      val r = runtime(scripted(id), reader = reader).answer(questionOf(id))
      checkSound(id + " (ranking without profiles)", r)
    }
  }

  // ---------------------------------------------------------------- topics and institutions

  test("MM-4 a graph without topics or institutions: a topic or institution question abstains") {
    List("b31", "b32", "b33", "b34").foreach { id =>
      val reader = new NoTopicsOrInstitutions(world.graph)
      val r = runtime(scripted(id), reader = reader).answer(questionOf(id))
      checkSound(id + " (no topics, no institutions)", r)
      val kept = r.response.claims.filter(c => KeepWords(c.status.wire))
      val named = kept.filter(c => allNames.exists(c.text.contains))
      assertEquals(
        named.map(_.text),
        Nil,
        id + ": a claim names a researcher with no topic or institution"
      )
      assert(r.response.abstention.isDefined, id + ": expected a typed abstention")
    }
  }

  test("MM-1 questions that do not need topics or institutions are unchanged without them") {
    List("b09", "b11", "b01").foreach { id =>
      val reader = new NoTopicsOrInstitutions(world.graph)
      val with0 = runtime(scripted(id), reader = reader).answer(questionOf(id))
      val base = runtime(scripted(id)).answer(questionOf(id))
      assertEquals(verdictsOf(with0), verdictsOf(base), id)
    }
  }

  private def verdictsOf(r: RuntimeResult): List[(String, String)] =
    r.response.claims.map(c => (c.claimType.wire, c.status.wire)).sorted

  test("MM-1 a Verified claim is never produced for a name the evidence lacks (control)") {
    // The control: with every profile present the same scripted run keeps at least one VERIFIED claim.
    val r = runtime(scripted("b09")).answer(questionOf("b09"))
    assert(
      r.response.claims.exists(_.status == VerificationStatus.Verified),
      "the control run has no VERIFIED claim: " + r.response.claims.map(_.status.wire)
    )
  }
}
