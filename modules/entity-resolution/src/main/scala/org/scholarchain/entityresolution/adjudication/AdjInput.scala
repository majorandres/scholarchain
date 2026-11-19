package org.scholarchain.entityresolution.adjudication

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

import org.scholarchain.entityresolution.model.{EntityDetail, PairKind}

/** The model input of one pair: the compared fields of the two records and the feature values, as
  * canonical JSON. `fields` is the set of field paths that a response may cite.
  */
final case class AdjInput(json: ujson.Obj, canonical: String, fields: Set[String])

object AdjInput {

  /** At most this many coauthors or authors are shown (E12 uses the same bound). */
  val MaxPeople = 8

  private def side(d: EntityDetail): ujson.Obj = {
    val o = ujson.Obj()
    d.kind match {
      case PairKind.Researcher =>
        o("name") = d.name
        d.position.foreach(p => o("position") = p)
        d.year.foreach(y => o("year") = y)
        d.venue.foreach(v => o("venue") = v)
        if (d.people.nonEmpty) o("coauthors") = ujson.Arr.from(d.people.take(MaxPeople))
        d.affiliation.foreach(a => o("affiliation") = a)
        d.title.foreach(t => o("workTitle") = t)
      case PairKind.Work =>
        o("title") = d.name
        d.year.foreach(y => o("year") = y)
        d.venue.foreach(v => o("venue") = v)
        if (d.people.nonEmpty) {
          o("authors") = ujson.Arr.from(d.people.take(MaxPeople))
          o("authorCount") = d.people.size
        }
    }
    o
  }

  /** The feature values the model may see: every `f1.` feature except the identifier ones, with the
    * version prefix removed, rounded to four decimals.
    */
  def featureView(features: Map[String, Double]): ujson.Obj = {
    val o = ujson.Obj()
    features.toList.sortBy(_._1).foreach { case (k, v) =>
      val name = k.substring(k.indexOf('.') + 1)
      if (!name.startsWith("id_"))
        o(name) = BigDecimal(v).setScale(4, BigDecimal.RoundingMode.HALF_UP).toDouble
    }
    o
  }

  def build(
      kind: PairKind,
      left: EntityDetail,
      right: EntityDetail,
      features: Map[String, Double]
  ): AdjInput = {
    val o = ujson.Obj(
      "kind" -> kind.label,
      "left" -> side(left),
      "right" -> side(right),
      "features" -> featureView(features)
    )
    AdjInput(o, Canonical.render(o), fieldPaths(o))
  }

  /** `left.name`, `right.coauthors`, `features.coauthor_jaccard`, ... for every present field. */
  def fieldPaths(o: ujson.Obj): Set[String] =
    o.value.toList.flatMap {
      case (k, ujson.Obj(inner)) => inner.keys.map(i => k + "." + i).toList
      case _                     => Nil
    }.toSet
}

/** Canonical JSON: sorted keys, no whitespace, one number format. Equal data gives equal text, so
  * the cache key is stable.
  */
object Canonical {

  def render(v: ujson.Value): String = {
    val sb = new StringBuilder
    write(v, sb)
    sb.toString
  }

  private def write(v: ujson.Value, sb: StringBuilder): Unit = v match {
    case ujson.Null   => sb.append("null")
    case ujson.True   => sb.append("true")
    case ujson.False  => sb.append("false")
    case ujson.Str(s) => sb.append(ujson.write(ujson.Str(s)))
    case ujson.Num(d) => sb.append(number(d))
    case ujson.Arr(a) =>
      sb.append('[')
      a.zipWithIndex.foreach { case (x, i) =>
        if (i > 0) sb.append(',')
        write(x, sb)
      }
      sb.append(']')
    case ujson.Obj(m) =>
      sb.append('{')
      m.toList.sortBy(_._1)(org.scholarchain.core.ByteOrder.ordering).zipWithIndex.foreach {
        case ((k, x), i) =>
          if (i > 0) sb.append(',')
          sb.append(ujson.write(ujson.Str(k))).append(':')
          write(x, sb)
      }
      sb.append('}')
  }

  private def number(d: Double): String =
    if (d == math.rint(d) && math.abs(d) < 1e15) d.toLong.toString
    else
      BigDecimal(d)
        .setScale(6, BigDecimal.RoundingMode.HALF_UP)
        .bigDecimal
        .stripTrailingZeros
        .toPlainString

  def sha256(s: String): String = {
    val h = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8))
    h.map(b => "%02x".format(b & 0xff)).mkString
  }
}
