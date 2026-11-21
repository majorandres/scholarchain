package org.scholarchain.rag

import java.nio.charset.StandardCharsets

/** The recorded vectors of the retrieval fixture (phase-08 V10): what `EmbedMain record-fixture`
  * writes once, and what the replay smoke test reads. No text is in the file: only keys, query IDs,
  * hashes and numbers.
  *
  * Format (`fixture-vectors@1`), JSON Lines, UTF-8:
  *   - line 1, the header: `kind=header`, `format=fixture-vectors@1`, `modelVersion`, `dimension`,
  *     `unitsSha256` and `expectationsSha256` (the sha256 of `units.jsonl` and `expectations.json`
  *     the vectors were made from), `documentTokens`, `queryTokens`, `totalTokens` (Voyage's
  *     `usage.total_tokens`), `units` and `queries` (the number of lines that follow of each);
  *   - one line per unit: `kind=unit`, `key`, `index`, `templateVersion`, `textHash` (sha256 of the
  *     rendered text), `vector`;
  *   - one line per query: `kind=query`, `id`, `vector`.
  *
  * Floats are written in their shortest decimal form, which reads back to the same float.
  */
final case class FixtureUnitVector(
    key: String,
    index: String,
    templateVersion: String,
    textHash: String,
    vector: IndexedSeq[Float]
)

final case class FixtureQueryVector(id: String, vector: IndexedSeq[Float])

final case class FixtureVectors(
    modelVersion: String,
    dimension: Int,
    unitsSha256: String,
    expectationsSha256: String,
    documentTokens: Long,
    queryTokens: Long,
    units: List[FixtureUnitVector],
    queries: List[FixtureQueryVector]
) {
  def totalTokens: Long = documentTokens + queryTokens

  /** The file's bytes. */
  def toBytes: Array[Byte] = {
    def vec(v: IndexedSeq[Float]): String =
      v.map(f => java.lang.Float.toString(f)).mkString("[", ",", "]")
    def str(s: String): String = ujson.write(ujson.Str(s))
    val header = ujson.write(
      ujson.Obj(
        "kind" -> "header",
        "format" -> FixtureVectors.Format,
        "modelVersion" -> modelVersion,
        "dimension" -> dimension,
        "unitsSha256" -> unitsSha256,
        "expectationsSha256" -> expectationsSha256,
        // a Long converts to a JSON string in upickle, so the numbers are written as doubles
        "documentTokens" -> documentTokens.toDouble,
        "queryTokens" -> queryTokens.toDouble,
        "totalTokens" -> totalTokens.toDouble,
        "units" -> units.size,
        "queries" -> queries.size
      )
    )
    val lines =
      header ::
        units.map { u =>
          "{\"kind\":\"unit\",\"key\":" + str(u.key) + ",\"index\":" + str(u.index) +
            ",\"templateVersion\":" + str(u.templateVersion) + ",\"textHash\":" + str(u.textHash) +
            ",\"vector\":" + vec(u.vector) + "}"
        } ++
        queries.map { q =>
          "{\"kind\":\"query\",\"id\":" + str(q.id) + ",\"vector\":" + vec(q.vector) + "}"
        }
    (lines.mkString("", "\n", "\n")).getBytes(StandardCharsets.UTF_8)
  }
}

object FixtureVectors {
  val Format: String = "fixture-vectors@1"

  /** Parses a file. Throws `IllegalArgumentException` with a short message when it is malformed or
    * its counts do not match its header.
    */
  def parse(bytes: Array[Byte]): FixtureVectors = {
    def bad(why: String): Nothing = throw new IllegalArgumentException("fixture vectors: " + why)
    val lines =
      new String(bytes, StandardCharsets.UTF_8).linesIterator.filter(_.trim.nonEmpty).toList
    if (lines.isEmpty) bad("the file is empty")
    val parsed =
      try lines.map(l => ujson.read(l).obj)
      catch { case _: Exception => bad("a line is not a JSON object") }
    val h = parsed.head
    if (h.get("kind").map(_.str) != Some("header")) bad("the first line is not the header")
    if (h.get("format").map(_.str) != Some(Format)) bad("unknown format")
    def vec(o: ujson.Obj): IndexedSeq[Float] = o("vector").arr.map(_.num.toFloat).toVector
    val rest = parsed.tail
    val units = rest.filter(_.get("kind").map(_.str) == Some("unit")).map { o =>
      FixtureUnitVector(
        o("key").str,
        o("index").str,
        o("templateVersion").str,
        o("textHash").str,
        vec(o)
      )
    }
    val queries = rest.filter(_.get("kind").map(_.str) == Some("query")).map { o =>
      FixtureQueryVector(o("id").str, vec(o))
    }
    if (units.size + queries.size != rest.size) bad("a line has an unknown kind")
    if (h("units").num.toInt != units.size) bad("the unit count differs from the header")
    if (h("queries").num.toInt != queries.size) bad("the query count differs from the header")
    FixtureVectors(
      h("modelVersion").str,
      h("dimension").num.toInt,
      h("unitsSha256").str,
      h("expectationsSha256").str,
      h("documentTokens").num.toLong,
      h("queryTokens").num.toLong,
      units,
      queries
    )
  }
}
