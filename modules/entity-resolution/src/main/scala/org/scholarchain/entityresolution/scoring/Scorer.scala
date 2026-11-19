package org.scholarchain.entityresolution.scoring

import org.scholarchain.entityresolution.model.PairKind
import org.scholarchain.entityresolution.policy.{Policy, PolicyFile}

/** Where a path-3 score falls against the policy thresholds. */
sealed trait Band
object Band {
  case object Accept extends Band
  case object Reject extends Band

  /** Strictly between the thresholds: the only band that may go to adjudication. */
  case object Unresolved extends Band
}

/** Path 3 (probabilistic): the score of a candidate from its features, and its band. */
final class Scorer(val policy: PolicyFile) {

  def score(kind: PairKind, features: Map[String, Double]): Double = {
    val model = kind match {
      case PairKind.Researcher => policy.researcher
      case PairKind.Work       => policy.work
    }
    Policy.score(model, features)
  }

  def band(score: Double): Band = Scorer.band(score, policy.acceptThreshold, policy.rejectThreshold)
}

object Scorer {

  /** score >= accept is Accept, score <= reject is Reject, else Unresolved. */
  def band(score: Double, accept: Double, reject: Double): Band =
    if (score >= accept) Band.Accept
    else if (score <= reject) Band.Reject
    else Band.Unresolved
}
