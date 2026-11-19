package org.scholarchain.entityresolution.resolve

import org.scholarchain.core.{MatchCandidate, MatchOutcome, Wire}
import org.scholarchain.entityresolution.io.{Chain, JsonLines}

/** The unresolved band, defined once. `adjudicate` selects its pairs from it and `resolve` loads
  * the details of every pair in it before it applies the cache, so the two cannot disagree on which
  * candidates have a key (E9, E10).
  *
  * A band candidate is one that the decider leaves UNRESOLVED with `in_unresolved_band`, when no
  * cache is applied. The `decider` passed in must therefore have no applier.
  */
object UnresolvedBand {

  /** The band predicate. */
  def isBand(d: Decision): Boolean =
    d.outcome == MatchOutcome.Unresolved && d.reasons.contains("in_unresolved_band")

  /** Streams the candidates and calls `f` for each one in the band. */
  def foreach(chain: Chain, decider: Decider)(f: MatchCandidate => Unit): Unit =
    JsonLines.foreachLine(chain.candidates) { line =>
      Wire.read[MatchCandidate](line).foreach { c =>
        if (isBand(decider.decide(c))) f(c)
      }
    }

  /** The IDs of both endpoints of every band candidate. Bounded by the band, not by the input. */
  def endpointIds(chain: Chain, decider: Decider): Set[String] = {
    val ids = scala.collection.mutable.HashSet.empty[String]
    foreach(chain, decider) { c =>
      ids += c.leftId
      ids += c.rightId
    }
    ids.toSet
  }
}
