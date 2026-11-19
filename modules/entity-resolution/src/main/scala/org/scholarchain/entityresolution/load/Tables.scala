package org.scholarchain.entityresolution.load

import java.nio.file.Path

import org.scholarchain.core._
import org.scholarchain.entityresolution.io.JsonLines
import org.scholarchain.entityresolution.model._

import scala.collection.mutable

/** Loaders for the Hadoop outputs. Lines that fail their core validator are counted
  * (`invalid.<what>`) and returned to the caller's `onInvalid`, never dropped silently.
  */
object Tables {

  type Invalid = (String, String, String) => Unit // what, line, reason

  val IgnoreInvalid: Invalid = (_, _, _) => ()

  def loadMentions(
      dirs: Iterable[Path],
      counters: Counters,
      onInvalid: Invalid = IgnoreInvalid
  ): mutable.HashMap[String, MentionRec] = {
    val out = mutable.HashMap.empty[String, MentionRec]
    JsonLines.foreachLine(dirs) { line =>
      Wire.read[AuthorMention](line) match {
        case Right(m) =>
          out.update(
            m.mentionId,
            MentionRec(
              m.mentionId,
              m.workId,
              m.position,
              m.rawName,
              m.provenance.sourceDataset,
              m.externalIds
            )
          )
          counters.inc("input.mentions")
        case Left(errs) =>
          counters.inc("invalid.author-mentions")
          onInvalid("author-mention", line, errs.mkString("; "))
      }
    }
    out
  }

  def loadWorks(
      dirs: Iterable[Path],
      counters: Counters,
      onInvalid: Invalid = IgnoreInvalid
  ): mutable.HashMap[String, WorkRec] = {
    val out = mutable.HashMap.empty[String, WorkRec]
    JsonLines.foreachLine(dirs) { line =>
      Wire.read[WorkRecord](line) match {
        case Right(w) =>
          out.update(w.workId, WorkRec(w.workId, w.provenance.sourceDataset, w.externalIds))
          counters.inc("input.works")
        case Left(errs) =>
          counters.inc("invalid.works")
          onInvalid("work", line, errs.mkString("; "))
      }
    }
    out
  }

  /** The author order of the wanted works (J07 publication teams): position and printed name. */
  def loadTeams(
      dirs: Iterable[Path],
      wanted: Set[String],
      counters: Counters
  ): Map[String, Vector[(Int, String)]] = {
    val out = mutable.HashMap.empty[String, Vector[(Int, String)]]
    if (wanted.nonEmpty)
      JsonLines.foreachLine(dirs) { line =>
        Wire.read[MentionTeam](line) match {
          case Right(t) =>
            if (wanted.contains(t.workId))
              out.update(t.workId, t.members.map(m => (m.position, m.rawName)).toVector)
          case Left(_) => counters.inc("invalid.publication-teams")
        }
      }
    out.toMap
  }
}
