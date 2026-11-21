package org.scholarchain.storage

import org.scholarchain.storage.fake.{
  Column,
  Csv,
  CsvReader,
  GremlinCsv,
  GremlinError,
  Hash64,
  LongLongMap
}

import java.io.StringReader

class CsvAndRulesSpec extends munit.FunSuite {

  test("the streaming CSV reader agrees with the old whole-text behaviour") {
    val rows = Csv.rows("a,\"b,c\",\"d\"\"e\"\r\n\n1,\"x\ny\",\n")
    assertEquals(rows.map(_.toList), List(List("a", "b,c", "d\"e"), List("1", "x\ny", "")))
    intercept[MalformedItem](Csv.rows("a,\"unterminated"))
    assertEquals(Csv.rows("").size, 0)
    assertEquals(Csv.rows("only,one").map(_.toList), List(List("only", "one")))
  }

  test("the streaming reader is lazy and handles rows and quotes that cross its 64 KiB buffer") {
    val long = "x" * 70000
    val text = "id,v\n" + "1,\"" + long + "\"\n2,\"" + "q\"\"" * 40000 + "\"\n3,end\n"
    val it = new CsvReader(new StringReader(text))
    assertEquals(it.next().toList, List("id", "v"))
    assertEquals(it.next()(1).length, 70000)
    assertEquals(it.next()(1), "q\"" * 40000)
    assertEquals(it.next().toList, List("3", "end"))
    assert(!it.hasNext)
    intercept[NoSuchElementException](it.next())
  }

  test("a malformed quote is raised when the reader reaches that row, not before") {
    val it = new CsvReader(new StringReader("a,b\nc,\"open"))
    assertEquals(it.next().toList, List("a", "b"))
    intercept[MalformedItem](it.next())
  }

  test("column specs: types, (single) and arrays") {
    assertEquals(Column.parse("~id"), Column("~id", "String", single = false, array = false))
    assertEquals(Column.parse("n:Long(single)"), Column("n", "Long", single = true, array = false))
    assertEquals(Column.parse("s:String[]"), Column("s", "String", single = false, array = true))
    assertEquals(Column.parse("plain"), Column("plain", "String", single = false, array = false))
  }

  test(
    "edge files: arrays and declared cardinality are refused, vertex sets only when not strict"
  ) {
    def edge(h: String) = GremlinCsv.parseHeader(h.split(","))
    intercept[GremlinError](
      GremlinCsv.validateHeader(
        edge("~id,~from,~to,~label,w:String[]"),
        GraphLoadKind.Edges,
        "f",
        false
      )
    )
    intercept[GremlinError](
      GremlinCsv.validateHeader(
        edge("~id,~from,~to,~label,w:String(single)"),
        GraphLoadKind.Edges,
        "f",
        false
      )
    )
    val setVertex = edge("~id,~label,tag:String")
    GremlinCsv.validateHeader(setVertex, GraphLoadKind.Vertices, "f", strictSingle = false)
    val e = intercept[GremlinError](
      GremlinCsv.validateHeader(setVertex, GraphLoadKind.Vertices, "f", strictSingle = true)
    )
    assert(e.getMessage.contains("(single)"), e.getMessage)
    intercept[GremlinError](
      GremlinCsv.validateHeader(edge("~id,~label,t:String[]"), GraphLoadKind.Vertices, "f", true)
    )
    intercept[GremlinError](
      GremlinCsv.validateHeader(
        edge("~id,~label,a:String(single),a:String(single)"),
        GraphLoadKind.Vertices,
        "f",
        true
      )
    )
  }

  test("typed cells must parse, and Bool takes only true or false") {
    GremlinCsv.checkCell(Column.parse("n:Long"), "12", "f")
    GremlinCsv.checkCell(Column.parse("d:Double"), "1.5", "f")
    GremlinCsv.checkCell(Column.parse("b:Bool"), "true", "f")
    intercept[GremlinError](GremlinCsv.checkCell(Column.parse("n:Long"), "x", "f"))
    intercept[GremlinError](GremlinCsv.checkCell(Column.parse("b:Bool"), "yes", "f"))
    intercept[GremlinError](GremlinCsv.checkCell(Column.parse("d:Double"), "1,5", "f"))
  }

  test("LongLongMap grows, overwrites, and never confuses keys; Hash64 is never 0") {
    val m = new LongLongMap(16)
    (1L to 5000L).foreach(i => m.put(Hash64.of("k" + i), i))
    assertEquals(m.size, 5000)
    assertEquals(m.get(Hash64.of("k4321")), Some(4321L))
    assertEquals(m.get(Hash64.of("absent")), None)
    m.put(Hash64.of("k4321"), 7L)
    assertEquals(m.get(Hash64.of("k4321")), Some(7L))
    assertEquals(m.size, 5000)
    assertNotEquals(Hash64.of(""), 0L)
    intercept[IllegalArgumentException](m.put(0L, 1L))
  }
}
