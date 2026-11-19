package org.scholarchain.entityresolution

import java.nio.file.Files

import org.scholarchain.entityresolution.config.ErSettings
import org.scholarchain.entityresolution.io.Chain
import org.scholarchain.entityresolution.policy.{Policy, ScoreModel, Term}
import org.scholarchain.entityresolution.resolve.{ResolveOptions, Resolver}
import org.scholarchain.entityresolution.scoring.{Band, Scorer}

class PolicySpec extends munit.FunSuite {

  private val policy = Policy.loadResource()
  private val settings = ErSettings
    .fromEnv(Map("SCHOLARCHAIN_ER_POLICY_VERSION" -> "er-policy-v1"))
    .fold(e => fail(e.mkString), identity)

  test("policy v1 loads, validates and states its version, formula and thresholds") {
    assertEquals(policy.policyVersion, "er-policy-v1")
    assertEquals(policy.featureVersion, "f1")
    assertEquals(policy.acceptThreshold, 0.90)
    assertEquals(policy.rejectThreshold, 0.40)
    assert(policy.scoreFormula.contains("exp"))
    assert(policy.weightsOrigin.contains("Hand-set"))
    assert(policy.researcher.terms.nonEmpty && policy.work.terms.nonEmpty)
  }

  test("the core configuration matches the policy file, so a default run is allowed") {
    assertEquals(settings.policyVersion, policy.policyVersion)
    assertEquals(settings.acceptThreshold, policy.acceptThreshold)
    assertEquals(settings.rejectThreshold, policy.rejectThreshold)
    assertEquals(settings.adjudicationModel, "claude-haiku-5-5")
    assertEquals(settings.adjudicationEffort, "low")
    assertEquals(settings.promptVersion, "prompt-v1")
    assert(Policy.verify(policy, settings).isRight)
  }

  test("resolve fails closed when the configured policy version differs") {
    val other = ErSettings
      .fromEnv(Map("SCHOLARCHAIN_ER_POLICY_VERSION" -> "er-policy-v2"))
      .fold(e => fail(e.mkString), identity)
    val v = Policy.verify(policy, other)
    assert(v.isLeft)
    assert(v.left.toOption.get.exists(_.contains("policyVersion")))
  }

  test("resolve fails closed when a configured threshold differs") {
    val acc = ErSettings
      .fromEnv(Map("SCHOLARCHAIN_ER_ACCEPT_THRESHOLD" -> "0.85"))
      .fold(e => fail(e.mkString), identity)
    val rej = ErSettings
      .fromEnv(Map("SCHOLARCHAIN_ER_REJECT_THRESHOLD" -> "0.30"))
      .fold(e => fail(e.mkString), identity)
    assert(Policy.verify(policy, acc).left.toOption.exists(_.exists(_.contains("acceptThreshold"))))
    assert(Policy.verify(policy, rej).left.toOption.exists(_.exists(_.contains("rejectThreshold"))))
  }

  test("a run with a mismatched configuration resolves nothing and creates no output") {
    val bad = settings.copy(acceptThreshold = 0.85)
    val out = Files.createTempDirectory("er-failclosed").resolve("out")
    val chain = Chain(Nil, Nil, None, None, None, None)
    val r = Resolver.run(ResolveOptions(chain, out, None, None), bad, policy)
    assert(r.isLeft)
    assert(!Files.exists(out))
  }

  test("invalid threshold configuration is refused by the settings loader") {
    assert(ErSettings.fromEnv(Map("SCHOLARCHAIN_ER_REJECT_THRESHOLD" -> "0.95")).isLeft)
    assert(ErSettings.fromEnv(Map("SCHOLARCHAIN_LLM_ADJUDICATION_EFFORT" -> "extreme")).isLeft)
  }

  test("a policy that uses an identifier feature, an unknown feature or a bad kind is invalid") {
    def bad(t: Term): Boolean =
      Policy.validate(policy.copy(researcher = ScoreModel(0.0, List(t)))).nonEmpty
    assert(bad(Term("f1.id_orcid_agree", "linear", 1.0, None, "")))
    assert(bad(Term("f1.no_such_feature", "linear", 1.0, None, "")))
    assert(bad(Term("f1.name_exact", "cubic", 1.0, None, "")))
    assert(bad(Term("f1.name_exact", "capped", 1.0, None, "")))
    assert(Policy.validate(policy).isEmpty)
    assert(!policy.researcher.terms.exists(_.feature.contains("id_")))
    assert(!policy.work.terms.exists(_.feature.contains("id_")))
  }

  test("a score is within [0, 1] and an absent feature adds nothing") {
    val s = new Scorer(policy)
    assertEquals(
      s.score(org.scholarchain.entityresolution.model.PairKind.Researcher, Map.empty),
      1.0 / (1.0 + math.exp(4.0))
    )
    val big = Map("f1.coauthor_overlap_count" -> 1.0e9, "f1.coauthor_jaccard" -> 1.0e9)
    val v = s.score(org.scholarchain.entityresolution.model.PairKind.Researcher, big)
    assert(v >= 0.0 && v <= 1.0)
  }

  test("the bands follow the thresholds: name only is rejected, shared coauthors are accepted") {
    import org.scholarchain.entityresolution.model.PairKind
    val s = new Scorer(policy)
    val nameOnly = TestData.feats()
    assertEquals(s.band(s.score(PairKind.Researcher, nameOnly)), Band.Reject)
    val one = TestData.feats("f1.coauthor_overlap_count" -> 1.0, "f1.coauthor_jaccard" -> 0.1)
    assertEquals(s.band(s.score(PairKind.Researcher, one)), Band.Unresolved)
    val three = TestData.feats("f1.coauthor_overlap_count" -> 3.0, "f1.coauthor_jaccard" -> 0.6)
    assertEquals(s.band(s.score(PairKind.Researcher, three)), Band.Accept)
    val fullConflict =
      TestData.feats("f1.given_full_conflict" -> 1.0, "f1.coauthor_overlap_count" -> 1.0)
    assertEquals(s.band(s.score(PairKind.Researcher, fullConflict)), Band.Reject)
  }

  test("the boundaries are inclusive on the safe side") {
    assertEquals(Scorer.band(0.90, 0.90, 0.40), Band.Accept)
    assertEquals(Scorer.band(0.40, 0.90, 0.40), Band.Reject)
    assertEquals(Scorer.band(0.6, 0.90, 0.40), Band.Unresolved)
  }

  test("the policy file is frozen: a change needs a new policy version") {
    val in = getClass.getClassLoader.getResourceAsStream("policy/er-policy-v1.json")
    val bytes = try in.readAllBytes()
    finally in.close()
    val sha = java.security.MessageDigest
      .getInstance("SHA-256")
      .digest(bytes)
      .map(b => "%02x".format(b & 0xff))
      .mkString
    assertEquals(sha, PolicySpec.FrozenPolicySha256)
  }
}

object PolicySpec {

  /** SHA-256 of `policy/er-policy-v1.json`. Update only together with a new policy version. */
  val FrozenPolicySha256: String =
    "f2b956887feddba50d1648d5de9d497e01aebe8667964cc0bbea00b337a1ba84"
}
