package org.scholarchain.entityresolution.policy

import org.scholarchain.entityresolution.config.ErSettings
import org.scholarchain.entityresolution.keys.MatchFeatures
import upickle.default.{macroRW, read, ReadWriter}

/** One term of a score model. `kind` is `linear` (weight * x) or `capped` (weight * min(x, cap)).
  */
final case class Term(
    feature: String,
    kind: String,
    weight: Double,
    cap: Option[Double] = None,
    why: String = ""
)

object Term {
  implicit val rw: ReadWriter[Term] = macroRW
}

final case class ScoreModel(bias: Double, terms: List[Term])

object ScoreModel {
  implicit val rw: ReadWriter[ScoreModel] = macroRW
}

final case class Pricing(input: Double, output: Double)

object Pricing {
  implicit val rw: ReadWriter[Pricing] = macroRW
}

final case class AdjudicationPolicy(pricingUsdPerMillionTokens: Map[String, Pricing])

object AdjudicationPolicy {
  implicit val rw: ReadWriter[AdjudicationPolicy] = macroRW
}

/** The review-queue sampling definition (E12): the seed and the size of every stratum. `name` is
  * the base name of the queue files. When `featuresSeparate` is true (queue v2, P5-8) the labeler
  * files hold raw fields only and every `f1.*` feature goes to `<name>-features.csv`.
  */
final case class QueuePolicy(
    seed: String,
    note: String,
    quotas: Map[String, Int],
    name: String = "review-queue-v1",
    featuresSeparate: Boolean = false
)

object QueuePolicy {
  implicit val rw: ReadWriter[QueuePolicy] = macroRW
}

/** The decision rules that differ between policy versions. Every flag is false in policy v1, so the
  * v1 behavior stays reproducible from the v1 file.
  *
  * @param idDiffersRejects
  *   P5-4: a candidate whose two sides carry different ORCIDs (researcher) or different DOIs (work)
  *   is REJECTED on path 1 with reason `id_differs:orcid` or `id_differs:doi`, and is not scored
  * @param openAlexCannotLinkWithinWorkOnly
  *   P5-5: two different OpenAlex author IDs block a merge only inside one work; elsewhere they may
  *   join one cluster through stronger evidence
  * @param suspectIdentifierGuard
  *   P5-6: a complete ORCID or OpenAlex-author exact group that spans more than the configured
  *   number of family-name keys is not trusted
  * @param openAlexOnlyConflictIsComplete
  *   P5-10: a non-truncated J04 conflict group whose `conflictNamespaces` are all `openalex` is
  *   read as a complete exact group (must-links, and the P5-6 guard applies). Any other conflict
  *   group stays CONFLICT.
  */
final case class Rules(
    idDiffersRejects: Boolean = false,
    openAlexCannotLinkWithinWorkOnly: Boolean = false,
    suspectIdentifierGuard: Boolean = false,
    openAlexOnlyConflictIsComplete: Boolean = false
)

object Rules {
  implicit val rw: ReadWriter[Rules] = macroRW
}

/** The versioned policy file (`policy/er-policy-v1.json`): the version, the score formula, every
  * weight, and the thresholds. The weights are hand-set; they are never fitted on human labels.
  */
final case class PolicyFile(
    policyVersion: String,
    featureVersion: String,
    acceptThreshold: Double,
    rejectThreshold: Double,
    scoreFormula: String,
    weightsOrigin: String,
    bands: String,
    researcher: ScoreModel,
    work: ScoreModel,
    adjudication: AdjudicationPolicy,
    reviewQueue: QueuePolicy,
    rules: Rules = Rules()
)

object PolicyFile {
  implicit val rw: ReadWriter[PolicyFile] = macroRW
}

object Policy {

  /** Classpath location of policy v1. */
  val ResourceV1: String = "policy/er-policy-v1.json"

  /** Classpath location of policy v2 (P5-4 to P5-8). */
  val ResourceV2: String = "policy/er-policy-v2.json"

  /** The classpath location of a policy version, `policy/<version>.json`. The version must be a
    * plain name, so the configured value cannot point anywhere else on the classpath.
    */
  def resourceFor(version: String): String = {
    require(version.matches("^[A-Za-z0-9._-]+$"), "invalid policy version: " + version)
    "policy/" + version + ".json"
  }

  def loadResource(path: String = ResourceV1): PolicyFile = {
    val in = getClass.getClassLoader.getResourceAsStream(path)
    if (in == null) throw new IllegalStateException("policy resource not found: " + path)
    val text =
      try new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)
      finally in.close()
    parse(text)
  }

  /** Parses and validates a policy file. Throws IllegalArgumentException listing the problems. */
  def parse(json: String): PolicyFile = {
    val p = read[PolicyFile](json)
    val errs = validate(p)
    if (errs.nonEmpty) throw new IllegalArgumentException("invalid policy: " + errs.mkString("; "))
    p
  }

  def validate(p: PolicyFile): List[String] = {
    def terms(label: String, m: ScoreModel, allowed: Set[String]): List[String] =
      m.terms.flatMap { t =>
        List(
          if (allowed.contains(t.feature)) Nil
          else List(label + ": unknown feature " + t.feature),
          if (t.feature.startsWith(p.featureVersion + ".id_"))
            List(label + ": identifier feature " + t.feature + " may not be a score term")
          else Nil,
          if (t.kind == "linear" || t.kind == "capped") Nil
          else List(label + ": term kind must be linear or capped, got " + t.kind),
          if (t.kind == "capped" && t.cap.isEmpty) List(label + ": capped term needs a cap")
          else Nil,
          if (t.weight.isNaN || t.weight.isInfinity) List(label + ": weight is not finite")
          else Nil
        ).flatten
      } ++ (if (m.bias.isNaN || m.bias.isInfinity) List(label + ": bias is not finite") else Nil)
    List(
      if (p.policyVersion.trim.nonEmpty) Nil else List("policyVersion is blank"),
      if (p.featureVersion == MatchFeatures.FeatureVersion) Nil
      else List("featureVersion " + p.featureVersion + " is not " + MatchFeatures.FeatureVersion),
      if (
        p.acceptThreshold <= 1.0 && p.rejectThreshold >= 0.0 && p.rejectThreshold < p.acceptThreshold
      )
        Nil
      else List("thresholds must satisfy 0 <= reject < accept <= 1"),
      terms("researcher", p.researcher, MatchFeatures.ResearcherFeatureNames.toSet),
      terms("work", p.work, MatchFeatures.WorkFeatureNames.toSet)
    ).flatten
  }

  /** Fails closed: the run's configured policy version and thresholds must equal the policy file's.
    * Returns the differences. A run that gets Left must not resolve anything.
    */
  def verify(p: PolicyFile, s: ErSettings): Either[List[String], Unit] = {
    val errs = List(
      if (s.policyVersion == p.policyVersion) Nil
      else
        List(
          "configured entityResolution.policyVersion '" + s.policyVersion +
            "' differs from the policy file's '" + p.policyVersion + "'"
        ),
      if (s.acceptThreshold == p.acceptThreshold) Nil
      else
        List(
          "configured acceptThreshold " + s.acceptThreshold + " differs from the policy file's " +
            p.acceptThreshold
        ),
      if (s.rejectThreshold == p.rejectThreshold) Nil
      else
        List(
          "configured rejectThreshold " + s.rejectThreshold + " differs from the policy file's " +
            p.rejectThreshold
        )
    ).flatten
    if (errs.isEmpty) Right(()) else Left(errs)
  }

  /** The contribution of every present term, in the order of the policy file. */
  def contributions(m: ScoreModel, features: Map[String, Double]): List[(String, Double)] =
    m.terms.flatMap { t =>
      features.get(t.feature).map { x =>
        val v = if (t.kind == "capped") math.min(x, t.cap.getOrElse(Double.PositiveInfinity)) else x
        (t.feature, t.weight * v)
      }
    }

  /** `1 / (1 + exp(-(bias + sum of contributions)))`, in [0, 1]. */
  def score(m: ScoreModel, features: Map[String, Double]): Double = {
    val z = m.bias + contributions(m, features).map(_._2).sum
    1.0 / (1.0 + math.exp(-z))
  }
}
