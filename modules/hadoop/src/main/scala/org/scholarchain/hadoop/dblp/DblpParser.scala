package org.scholarchain.hadoop.dblp

import java.io.StringReader
import javax.xml.stream.{XMLInputFactory, XMLStreamConstants, XMLStreamException, XMLStreamReader}
import scala.collection.mutable.ListBuffer

/** The ten top-level record elements of the DBLP DTD (H2). */
object DblpRecordTypes {

  val All: List[String] = List(
    "article",
    "inproceedings",
    "proceedings",
    "book",
    "incollection",
    "phdthesis",
    "mastersthesis",
    "www",
    "person",
    "data"
  )

  val AllSet: Set[String] = All.toSet

  /** Record types that describe a person (a homepage), not a publication. */
  val PersonTypes: Set[String] = Set("www", "person")
}

/** One child element of a record: its name, its text (inline markup removed, white space collapsed)
  * and its attributes.
  */
final case class DblpField(name: String, text: String, attrs: Map[String, String])

/** A parsed record. */
final case class DblpRecord(
    recordType: String,
    key: String,
    mdate: Option[String],
    publtype: Option[String],
    fields: List[DblpField]
) {
  def authors: List[DblpField] = fields.filter(_.name == "author")
  def editors: List[DblpField] = fields.filter(_.name == "editor")
  def first(name: String): Option[String] = fields.find(_.name == name).map(_.text)
  def all(name: String): List[String] = fields.filter(_.name == name).map(_.text)
  def title: Option[String] = first("title").filter(_.nonEmpty)
}

/** Why a record could not be parsed. `reason` is a reject reason (a path segment). */
final case class DblpParseFailure(reason: String, detail: String)

/** Parses one record as a stand-alone XML fragment. The parser has DTD support and external
  * entities switched off. Entities that the DTD declares are substituted before parsing.
  */
object DblpParser {

  private def newFactory(): XMLInputFactory = {
    val f = XMLInputFactory.newFactory()
    f.setProperty(XMLInputFactory.SUPPORT_DTD, java.lang.Boolean.FALSE)
    f.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, java.lang.Boolean.FALSE)
    f.setProperty(XMLInputFactory.IS_COALESCING, java.lang.Boolean.TRUE)
    f.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, java.lang.Boolean.FALSE)
    f
  }

  /** `XMLInputFactory` is not thread-safe to configure, but creating a reader is. Each parser
    * object (one per task) owns its factory.
    */
  def apply(entities: DblpEntities): DblpParser = new DblpParser(entities, newFactory())

  /** Collapses runs of white space (including newlines) to one space and trims. */
  def collapse(s: String): String = {
    val sb = new java.lang.StringBuilder(s.length)
    var space = false
    var i = 0
    while (i < s.length) {
      val c = s.charAt(i)
      if (c == ' ' || c == '\t' || c == '\n' || c == '\r') space = true
      else {
        if (space && sb.length > 0) sb.append(' ')
        space = false
        sb.append(c)
      }
      i += 1
    }
    sb.toString
  }
}

final class DblpParser private (entities: DblpEntities, factory: XMLInputFactory) {

  def parse(xml: String): Either[DblpParseFailure, DblpRecord] =
    try {
      val reader = factory.createXMLStreamReader(new StringReader(entities.substitute(xml)))
      try parseRoot(reader)
      finally reader.close()
    } catch {
      case e: XMLStreamException =>
        Left(DblpParseFailure("malformed_xml", String.valueOf(e.getMessage).replace('\n', ' ')))
      // Woodstox reports some errors (an undeclared entity in text) as unchecked exceptions
      case scala.util.control.NonFatal(e) =>
        Left(DblpParseFailure("malformed_xml", String.valueOf(e.getMessage).replace('\n', ' ')))
    }

  private def nextElementStart(r: XMLStreamReader): Boolean = {
    var done = false
    var found = false
    while (!done && r.hasNext) {
      r.next() match {
        case XMLStreamConstants.START_ELEMENT =>
          found = true
          done = true
        case XMLStreamConstants.END_DOCUMENT => done = true
        case _                               => ()
      }
    }
    found
  }

  private def attrs(r: XMLStreamReader): Map[String, String] =
    (0 until r.getAttributeCount)
      .map(i => r.getAttributeLocalName(i) -> r.getAttributeValue(i))
      .toMap

  private def parseRoot(r: XMLStreamReader): Either[DblpParseFailure, DblpRecord] =
    if (!nextElementStart(r)) Left(DblpParseFailure("malformed_xml", "no element found"))
    else {
      val rootName = r.getLocalName
      val rootAttrs = attrs(r)
      if (!DblpRecordTypes.AllSet.contains(rootName))
        Left(DblpParseFailure("unsupported_record_type", "element " + rootName))
      else
        rootAttrs.get("key").map(_.trim).filter(_.nonEmpty) match {
          case None      => Left(DblpParseFailure("missing_key", "record has no key attribute"))
          case Some(key) =>
            val fields = ListBuffer.empty[DblpField]
            var depth = 1
            var failure: Option[DblpParseFailure] = None
            // Read children. Text of a child includes the text of inline markup (i, sub, sup, tt).
            while (depth > 0 && failure.isEmpty && r.hasNext) {
              r.next() match {
                case XMLStreamConstants.START_ELEMENT =>
                  val name = r.getLocalName
                  val a = attrs(r)
                  val text = new java.lang.StringBuilder()
                  var inner = 1
                  while (inner > 0 && r.hasNext) {
                    r.next() match {
                      case XMLStreamConstants.START_ELEMENT => inner += 1
                      case XMLStreamConstants.END_ELEMENT   => inner -= 1
                      case XMLStreamConstants.CHARACTERS | XMLStreamConstants.CDATA |
                          XMLStreamConstants.SPACE =>
                        text.append(r.getText)
                      case _ => ()
                    }
                  }
                  if (inner > 0)
                    failure = Some(DblpParseFailure("malformed_xml", "unterminated " + name))
                  else fields += DblpField(name, DblpParser.collapse(text.toString), a)
                case XMLStreamConstants.END_ELEMENT => depth -= 1
                case _                              => ()
              }
            }
            failure match {
              case Some(f)           => Left(f)
              case None if depth > 0 =>
                Left(DblpParseFailure("malformed_xml", "unterminated record " + rootName))
              case None =>
                Right(
                  DblpRecord(
                    rootName,
                    key,
                    rootAttrs.get("mdate"),
                    rootAttrs.get("publtype"),
                    fields.toList
                  )
                )
            }
        }
    }
}
