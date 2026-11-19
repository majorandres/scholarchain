package org.scholarchain.entityresolution.load

import org.scholarchain.core.{Ids, Venue, WorkRecord, Wire}
import org.scholarchain.entityresolution.io.{Chain, JsonLines}
import org.scholarchain.entityresolution.model._

import scala.collection.mutable

/** Targeted loading of the compared fields for a small set of entities (the adjudication inputs and
  * the review queue). The J07 blocking inputs carry names, years, coauthors and affiliations;
  * titles come from the works, venue names from the venues. Streams the files and keeps only the
  * wanted records. The J07 files are read as untyped JSON, because their records are Hadoop-local.
  */
object Details {

  private def opt(v: ujson.Value): Option[ujson.Value] = v match {
    case ujson.Null => None
    case x          => Some(x)
  }

  private def strOpt(o: ujson.Obj, k: String): Option[String] =
    o.value.get(k).flatMap(opt).collect { case ujson.Str(s) => s }

  private def intOpt(o: ujson.Obj, k: String): Option[Int] =
    o.value.get(k).flatMap(opt).collect { case ujson.Num(d) => d.toInt }

  private def strList(o: ujson.Obj, k: String): List[String] =
    o.value.get(k).flatMap(opt) match {
      case Some(ujson.Arr(xs)) => xs.toList.collect { case ujson.Str(s) => s }
      case _                   => Nil
    }

  def load(
      chain: Chain,
      ids: Set[String],
      mentions: scala.collection.Map[String, MentionRec]
  ): Map[String, EntityDetail] = {
    val out = mutable.HashMap.empty[String, EntityDetail]
    val venueIds = mutable.HashSet.empty[String]
    val workIdsForTitles = mutable.HashSet.empty[String]
    // mentions
    val wantedMentions = ids.filter(Ids.isMentionId)
    if (wantedMentions.nonEmpty)
      JsonLines.foreachLine(chain.mentionInputs) { line =>
        val o = ujson.read(line).obj
        val id = o("mentionId").str
        if (wantedMentions.contains(id)) {
          val prov = o("provenance").obj
          val rec = mentions.get(id)
          strOpt(o, "venueId").foreach(venueIds += _)
          val wid = o("workId").str
          workIdsForTitles += wid
          out.update(
            id,
            EntityDetail(
              id,
              PairKind.Researcher,
              prov("sourceDataset").str,
              prov("snapshot").str,
              prov("sourceRecordId").str,
              o("name").str,
              intOpt(o, "year"),
              strOpt(o, "venueId"), // replaced by the venue name below
              strList(o, "coauthors"),
              strOpt(o, "affiliation"),
              None,
              strList(o, "externalIds"),
              rec.map(_.position),
              Some(wid)
            )
          )
        }
      }
    // works
    val wantedWorks = ids.filter(Ids.isWorkId)
    if (wantedWorks.nonEmpty)
      JsonLines.foreachLine(chain.workInputs) { line =>
        val o = ujson.read(line).obj
        val id = o("workId").str
        if (wantedWorks.contains(id)) {
          val prov = o("provenance").obj
          strOpt(o, "venueId").foreach(venueIds += _)
          out.update(
            id,
            EntityDetail(
              id,
              PairKind.Work,
              prov("sourceDataset").str,
              prov("snapshot").str,
              prov("sourceRecordId").str,
              o("title").str,
              intOpt(o, "year"),
              strOpt(o, "venueId"),
              strList(o, "authors"),
              None,
              Some(o("title").str),
              strList(o, "externalIds"),
              None,
              Some(id)
            )
          )
        }
      }
    // titles of the mentions' works
    val titles = mutable.HashMap.empty[String, String]
    if (workIdsForTitles.nonEmpty)
      JsonLines.foreachLine(chain.workInputs) { line =>
        val o = ujson.read(line).obj
        val id = o("workId").str
        if (workIdsForTitles.contains(id)) titles.update(id, o("title").str)
      }
    // venue names
    val venueNames = mutable.HashMap.empty[String, String]
    if (venueIds.nonEmpty)
      JsonLines.foreachLine(chain.venueDirs) { line =>
        Wire.read[Venue](line) match {
          case Right(v) => if (venueIds.contains(v.venueId)) venueNames.update(v.venueId, v.name)
          case Left(_)  => ()
        }
      }
    out.iterator.map { case (id, d) =>
      id -> d.copy(
        venue = d.venue.flatMap(venueNames.get),
        title = d.kind match {
          case PairKind.Researcher => d.workId.flatMap(titles.get)
          case PairKind.Work       => d.title
        }
      )
    }.toMap
  }
}
