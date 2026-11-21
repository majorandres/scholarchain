package org.scholarchain.rag

import java.text.Normalizer
import scala.collection.mutable.ListBuffer

/** The shared parts of the five semantic-unit templates (phase-08 V5).
  *
  * Everything here is a pure function of its input: no clock, no randomness, no locale. Text taken
  * from a unit is DATA. [[TemplateKit.clean]] is the only way a unit string reaches the output.
  */
object TemplateKit {

  /** The length limit of a rendered text, in characters (V5: "about 1,500", so one chunk). */
  val MaxChars: Int = 1500

  /** Longest person, topic, venue or institution name in a text, in characters. */
  val NameMax: Int = 80

  /** Longest paper title in a text, in characters. */
  val TitleMax: Int = 140

  /** Normalizes one string taken from a unit so that it cannot structure the text around it.
    *   - Unicode NFC;
    *   - every control character, line or paragraph break, format character (zero-width and
    *     direction marks), private-use or unassigned code point, and every kind of space becomes
    *     one space, and runs of spaces collapse to one, so a value is always one line;
    *   - a double quote becomes an apostrophe, so a value cannot close a quotation;
    *   - at most `max` code points: a longer value is cut and ends in `...`.
    */
  def clean(s: String, max: Int): String = {
    val n = Normalizer.normalize(s, Normalizer.Form.NFC)
    val sb = new java.lang.StringBuilder(n.length)
    var i = 0
    var lastBlank = true
    while (i < n.length) {
      val cp = n.codePointAt(i)
      i += Character.charCount(cp)
      val t = Character.getType(cp)
      val blank = Character.isWhitespace(cp) || Character.isSpaceChar(cp) ||
        t == Character.CONTROL || t == Character.FORMAT || t == Character.LINE_SEPARATOR ||
        t == Character.PARAGRAPH_SEPARATOR || t == Character.PRIVATE_USE ||
        t == Character.UNASSIGNED || t == Character.SURROGATE
      if (blank) {
        if (!lastBlank) sb.append(' ')
        lastBlank = true
      } else {
        sb.appendCodePoint(if (cp == '"') '\'' else cp)
        lastBlank = false
      }
    }
    val one = sb.toString.trim
    if (one.codePointCount(0, one.length) <= max) one
    else one.substring(0, one.offsetByCodePoints(0, max - 3)).trim + "..."
  }

  /** A number as text: a whole number without decimals or grouping, any other number with exactly
    * three decimals (half up). The locale never matters.
    */
  def fmt(d: Double): String =
    if (d.isWhole && math.abs(d) < 1e15) BigDecimal(d).toBigInt.toString
    else BigDecimal(d).setScale(3, BigDecimal.RoundingMode.HALF_UP).bigDecimal.toPlainString

  // ---- reading a unit's JSON. Anything of the wrong shape counts as absent.

  def text(o: ujson.Obj, key: String, max: Int): Option[String] = o.value.get(key) match {
    case Some(ujson.Str(s)) => Some(clean(s, max)).filter(_.nonEmpty)
    case _                  => None
  }

  def number(o: ujson.Obj, key: String): Option[Double] = o.value.get(key) match {
    case Some(ujson.Num(d)) => Some(d)
    case _                  => None
  }

  def flag(o: ujson.Obj, key: String): Option[Boolean] = o.value.get(key) match {
    case Some(ujson.Bool(b)) => Some(b)
    case _                   => None
  }

  def objs(o: ujson.Obj, key: String): List[ujson.Obj] = o.value.get(key) match {
    case Some(ujson.Arr(a)) => a.toList.collect { case x: ujson.Obj => x }
    case _                  => Nil
  }

  /** The `runId` of the text's disclaimer: the unit's own top-level `runId`. */
  def runIdOf(runId: Option[String]): Either[String, String] =
    runId.map(clean(_, 120)).filter(_.nonEmpty).toRight("unit has no runId")

  /** The statement that every text carries (V5). */
  def disclaimer(runId: String): String =
    "Counts and figures in this text are a snapshot from run " + runId +
      "; exact figures come from the graph and metric evidence, not from this text."

  /** The time window as words. */
  def windowLabel(window: String): String =
    if (window == "all") "all years" else clean(window, 40)

  // ---- ranked lists

  /** One entry of a list in a unit: a vertex ID (may be empty), a label and an optional count. */
  final case class Row(id: String, label: String, count: Option[Double]) {
    def text(unit: String): String = count match {
      case Some(n) => label + " (" + unit + " " + fmt(n) + ")"
      case None    => label
    }
  }

  /** Rows of a list, in ONE total order that does not depend on the order in the unit: count
    * descending (no count last), then label, then ID. A row with no label and no ID is skipped.
    */
  def rows(
      list: List[ujson.Obj],
      idKey: String,
      labelKeys: List[String],
      countKey: String,
      max: Int = NameMax
  ): List[Row] =
    list
      .flatMap { o =>
        val id = text(o, idKey, 200).getOrElse("")
        val label = labelKeys.flatMap(text(o, _, max)).headOption.getOrElse(id)
        if (label.isEmpty) None else Some(Row(id, label, number(o, countKey)))
      }
      .sortBy(r => (-r.count.getOrElse(-1e300), r.label, r.id))

  // ---- the budget

  /** One alternative of a section: the text, and the vertex IDs its facts came from. */
  final case class Variant(text: String, support: List[String] = Nil)

  /** One line of the text. `variants` are alternatives, the longest first. The first one that fits
    * the budget is used. An optional section with no fitting alternative is left out. A required
    * section uses its last (shortest) alternative when nothing fits.
    */
  final case class Section(variants: List[Variant], required: Boolean = false)

  def required(text: String, support: List[String] = Nil): Section =
    Section(List(Variant(text, support)), required = true)

  def optional(text: String, support: List[String] = Nil): Section =
    Section(List(Variant(text, support)))

  /** A section that lists the first `cap` rows, then one row fewer each time it does not fit. */
  def listSection(
      label: String,
      items: List[Row],
      unit: String,
      cap: Int
  ): Option[Section] = {
    val shown = items.take(cap)
    if (shown.isEmpty) None
    else
      Some(
        Section(
          (shown.size to 1 by -1).toList.map { k =>
            val use = shown.take(k)
            Variant(
              label + ": " + use.map(_.text(unit)).mkString("; ") + ".",
              use.map(_.id).filter(_.nonEmpty)
            )
          }
        )
      )
  }

  /** The sections in order, one per line, within [[MaxChars]]. Later required sections are reserved
    * first, so an optional section never pushes a required one out. Returns the text and the
    * support IDs (the `base` IDs, then those of the used alternatives, without repeats).
    */
  def assemble(sections: List[Section], base: List[String]): (String, List[String]) = {
    val lines = ListBuffer.empty[String]
    val support = ListBuffer.empty[String]
    support ++= base
    var used = 0
    val reserveAfter: List[Int] =
      sections
        .scanRight(0)((s, acc) => acc + (if (s.required) s.variants.last.text.length + 1 else 0))
        .tail
    def add(v: Variant): Unit = {
      used += v.text.length + (if (lines.isEmpty) 0 else 1)
      lines += v.text
      support ++= v.support
    }
    sections.zip(reserveAfter).foreach { case (s, reserve) =>
      val sep = if (lines.isEmpty) 0 else 1
      s.variants.find(v => used + sep + v.text.length + reserve <= MaxChars) match {
        case Some(v)            => add(v)
        case None if s.required => add(s.variants.last)
        case None               => ()
      }
    }
    (lines.mkString("\n"), support.toList.distinct)
  }
}
