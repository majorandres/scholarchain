package org.scholarchain.hadoop.dblp

import java.io.InputStream
import java.nio.charset.StandardCharsets

/** The general entities that the DBLP DTD declares (for example `&uuml;` as `&#252;`), loaded from
  * the DTD itself and never fetched from a network (H2). The table is immutable, so tasks may read
  * the same instance.
  *
  * Substitution turns every declared entity into the character data it stands for, so that a record
  * can be parsed as a stand-alone XML fragment with a parser that has the DTD disabled (external
  * DTD access is off, which is also what keeps the parser safe).
  */
final class DblpEntities private (val table: Map[String, String]) {

  def size: Int = table.size

  /** Replaces `&name;` for every entity in the table by its numeric character reference. The five
    * predefined XML entities and numeric references are left to the XML parser. An undefined entity
    * is left as it is, so the parser reports it and the record is rejected, not silently altered.
    *
    * A CDATA section (`<![CDATA[ ... ]]>`) is literal text in XML: an entity reference inside it is
    * not expanded, so the section is copied unchanged. An unterminated section is copied to the
    * end.
    */
  def substitute(xml: String): String = {
    if (xml.indexOf('&') < 0) xml
    else {
      val sb = new java.lang.StringBuilder(xml.length + 16)
      var i = 0
      val n = xml.length
      while (i < n) {
        val c = xml.charAt(i)
        if (c == '<' && xml.startsWith(DblpEntities.CdataOpen, i)) {
          val close = xml.indexOf(DblpEntities.CdataClose, i + DblpEntities.CdataOpen.length)
          val end = if (close < 0) n else close + DblpEntities.CdataClose.length
          sb.append(xml, i, end)
          i = end
        } else if (c == '&' && i + 1 < n && xml.charAt(i + 1) != '#') {
          val semi = xml.indexOf(';', i + 1)
          if (semi > i + 1 && semi - i <= DblpEntities.MaxNameLength + 1) {
            val name = xml.substring(i + 1, semi)
            if (DblpEntities.Predefined.contains(name)) {
              sb.append(xml, i, semi + 1)
              i = semi + 1
            } else
              table.get(name) match {
                case Some(replacement) =>
                  sb.append(replacement)
                  i = semi + 1
                case None =>
                  sb.append(c)
                  i += 1
              }
          } else {
            sb.append(c)
            i += 1
          }
        } else {
          sb.append(c)
          i += 1
        }
      }
      sb.toString
    }
  }
}

object DblpEntities {

  /** The resource that holds the DTD (CC0, byte-for-byte except trailing whitespace; see README).
    */
  val DtdResource: String = "/dblp/dblp-2023-06-28.dtd"

  private val CdataOpen = "<![CDATA["
  private val CdataClose = "]]>"
  private val MaxNameLength = 32
  private val Predefined = Set("amp", "lt", "gt", "quot", "apos")

  private val Comment = "(?s)<!--.*?-->".r
  private val Declaration = "<!ENTITY\\s+([A-Za-z][A-Za-z0-9._-]*)\\s+\"([^\"]*)\"\\s*>".r

  /** Parses the general entity declarations of a DTD text. Parameter entities (`<!ENTITY % ...>`)
    * and declarations inside comments are ignored. A value of a reference to another general entity
    * is rejected, because the DBLP DTD has none, and recursion would need a guard.
    */
  def fromDtd(dtd: String): DblpEntities = {
    val withoutComments = Comment.replaceAllIn(dtd, " ")
    val table = Declaration
      .findAllMatchIn(withoutComments)
      .map(m => m.group(1) -> m.group(2))
      .filter { case (_, v) => !v.exists(_ == '%') }
      .map { case (name, value) =>
        if (value.matches("(?s)(&#(x[0-9A-Fa-f]+|[0-9]+);|[^&<])*")) name -> value
        else throw new IllegalArgumentException("unsupported entity value for " + name)
      }
      .toMap
    new DblpEntities(table)
  }

  def fromStream(in: InputStream): DblpEntities =
    try fromDtd(new String(in.readAllBytes(), StandardCharsets.ISO_8859_1))
    finally in.close()

  /** The entities of the DTD bundled as a resource of this module. */
  def bundled(): DblpEntities = {
    val in = classOf[DblpEntities].getResourceAsStream(DtdResource)
    if (in == null) throw new IllegalStateException("missing resource " + DtdResource)
    fromStream(in)
  }
}
