package org.scholarchain.entityresolution.tools

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Paths}

import org.scholarchain.entityresolution.keys.Names

/** Read-only helper for the P5-6 measurement. Reads a TSV (`orcid`, `rawName`, `source`) and
  * prints, for each ORCID, the distinct family-name keys of its member names (`Names.parse`, which
  * drops the dblp four-digit suffix) with a count. It writes nothing. Run with
  * `sbt "entityResolution/Test/runMain org.scholarchain.entityresolution.tools.FamilyKeyReport <tsv>"`.
  */
object FamilyKeyReport {
  def main(args: Array[String]): Unit = {
    val rows = new String(Files.readAllBytes(Paths.get(args(0))), StandardCharsets.UTF_8)
      .split("\n")
      .toList
      .filter(_.nonEmpty)
      .map(_.split("\t", -1).toList)
    rows.groupBy(_.head).toList.sortBy(_._1).foreach { case (orcid, rs) =>
      val keys = rs
        .map(r => Names.parse(r(1)).familyKey)
        .groupBy(identity)
        .map { case (k, v) => k -> v.size }
        .toList
        .sortBy(-_._2)
      println(orcid + ": " + rs.size + " mentions, " + keys.size + " distinct family-name keys")
      keys.take(12).foreach { case (k, n) => println("    '" + k + "' x" + n) }
    }
  }
}
