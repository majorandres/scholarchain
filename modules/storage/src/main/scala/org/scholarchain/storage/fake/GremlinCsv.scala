package org.scholarchain.storage.fake

import org.scholarchain.storage._

/** One Gremlin CSV column: `~id`, or `name:Type`, `name:Type(single)` or `name:Type[]`. */
final case class Column(name: String, typeName: String, single: Boolean, array: Boolean) {
  def system: Boolean = name.startsWith("~")
}

object Column {
  def parse(spec: String): Column =
    if (spec.startsWith("~")) Column(spec, "String", single = false, array = false)
    else {
      val i = spec.indexOf(':')
      if (i <= 0) Column(spec, "String", single = false, array = false)
      else {
        val name = spec.take(i)
        var t = spec.drop(i + 1)
        val single = t.endsWith("(single)")
        if (single) t = t.dropRight("(single)".length)
        val array = t.endsWith("[]")
        if (array) t = t.dropRight(2)
        Column(name, t, single, array)
      }
    }
}

/** A load file that Neptune (or this fake) refuses. With `failOnError=TRUE` it stops the job. */
final class GremlinError(message: String) extends RuntimeException(message)

/** The rules of the Neptune Gremlin CSV format that the fakes check (phase-07 L14), written once so
  * the in-memory and the file-backed fake cannot drift:
  *   - vertex properties default to `set` cardinality, edge properties are always single, and an
  *     edge file with an array column (`Type[]`) or a `(single)` declaration is refused;
  *   - with `strictSingle` (the project rule of L6), a vertex property without `(single)` and a
  *     vertex array column are refused too, because a set property would grow on every reload;
  *   - typed cells must parse as their declared type, rows must have as many cells as the header.
  */
object GremlinCsv {

  def parseHeader(cells: Array[String]): List[Column] = cells.toList.map(Column.parse)

  def validateHeader(
      h: List[Column],
      kind: GraphLoadKind,
      file: String,
      strictSingle: Boolean
  ): Unit = {
    val names = h.map(_.name)
    if (names.distinct.size != names.size) throw new GremlinError(file + ": duplicate column")
    kind match {
      case GraphLoadKind.Vertices =>
        if (!names.contains("~id") || !names.contains("~label") || names.contains("~from"))
          throw new GremlinError(file + ": not a vertex file")
        if (strictSingle)
          h.find(c => !c.system && (!c.single || c.array))
            .foreach(c =>
              throw new GremlinError(
                file + ": vertex property " + c.name + " must be declared " + c.typeName +
                  "(single), not a set or an array"
              )
            )
      case GraphLoadKind.Edges =>
        if (Seq("~id", "~from", "~to", "~label").exists(c => !names.contains(c)))
          throw new GremlinError(file + ": not an edge file")
        h.find(_.array)
          .foreach(c =>
            throw new GremlinError(
              file + ": edge property " + c.name + " is an array, which edges cannot hold"
            )
          )
        h.find(c => c.single && !c.system)
          .foreach(c =>
            throw new GremlinError(file + ": edge property " + c.name + " declares a cardinality")
          )
    }
  }

  /** The cell must parse as the declared type. */
  def checkCell(c: Column, v: String, file: String): Unit =
    try
      c.typeName match {
        case "Int" | "Long" | "Short" | "Byte" => v.toLong; ()
        case "Double" | "Float"                => v.toDouble; ()
        case "Bool" | "Boolean"                =>
          if (v != "true" && v != "false") throw new NumberFormatException(v)
        case _ => ()
      }
    catch {
      case _: NumberFormatException =>
        throw new GremlinError(
          file + ": value '" + v + "' is not a " + c.typeName + " in " + c.name
        )
    }

  def checkRowWidth(cells: Array[String], header: List[Column], file: String, row: Long): Unit =
    if (cells.length != header.size)
      throw new GremlinError(
        file + " row " + row + " has " + cells.length + " cells, header has " + header.size
      )

  /** A `COAUTHORED_WITH` edge from its id, endpoints and string-valued properties. A missing or
    * non-numeric property is a [[MalformedItem]].
    */
  def coauthorEdge(
      id: String,
      from: String,
      to: String,
      prop: String => Option[String]
  ): CoauthorEdge = {
    def s(n: String): String =
      prop(n).getOrElse(throw new MalformedItem("coauthor edge " + id + " has no " + n))
    def l(n: String): Long =
      try s(n).toLong
      catch {
        case _: NumberFormatException =>
          throw new MalformedItem("coauthor edge property " + n + " is not a number")
      }
    CoauthorEdge(
      id,
      from,
      to,
      s("window"),
      l("jointPublicationCount"),
      l("firstCollaborationYear").toInt,
      l("lastCollaborationYear").toInt,
      prop("supportingWorkIds").getOrElse("").split(";").toList.filter(_.nonEmpty),
      l("supportingWorkCount"),
      s("evidencePointer")
    )
  }
}
