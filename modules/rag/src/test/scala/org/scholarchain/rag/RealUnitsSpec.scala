package org.scholarchain.rag

import org.scholarchain.storage.{SemanticUnit, SemanticUnitRecord}

import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files

/** The templates over the real Phase 7 r4 units (read only). The test is skipped, with a clear
  * message, when the directory is not on this machine.
  */
class RealUnitsSpec extends munit.FunSuite {

  private lazy val dir = new File(RagFiles.repoRoot, RagFiles.RealUnitsDir)

  private def skipUnlessThere(): Unit = {
    val msg = "SKIPPED: the real r4 semantic units are not at " + dir
    if (!dir.isDirectory) println(msg)
    assume(dir.isDirectory, msg)
  }

  private def records(file: String): List[SemanticUnitRecord] = {
    val br = Files.newBufferedReader(new File(dir, file).toPath, StandardCharsets.UTF_8)
    try
      Iterator
        .continually(br.readLine())
        .takeWhile(_ != null)
        .filter(_.trim.nonEmpty)
        .map(SemanticUnit.parseRecord(_))
        .toList
    finally br.close()
  }

  private val Files5 = List(
    "researcher-profile.jsonl" -> 4000,
    "paper-abstract.jsonl" -> 4000,
    "topic-institution-summary.jsonl" -> 1000,
    "collaboration-community.jsonl" -> 500,
    "collaboration-path.jsonl" -> 50
  )

  Files5.foreach { case (file, expected) =>
    test(
      "real units of " + file + " render: no Left, within 1,500 characters, only numbers of the unit"
    ) {
      skipUnlessThere()
      val recs = records(file)
      assertEquals(recs.size, expected)
      var lefts = Map.empty[String, Int]
      var longest = 0
      var unexplained = List.empty[String]
      var shortest = Int.MaxValue
      recs.zipWithIndex.foreach { case (rec, i) =>
        Templates.renderer(rec) match {
          case Left(why) => lefts = lefts.updated(why, lefts.getOrElse(why, 0) + 1)
          case Right(r)  =>
            longest = math.max(longest, r.text.length)
            shortest = math.min(shortest, r.text.length)
            assert(r.text.length <= TemplateKit.MaxChars, rec.unit.vectorKey)
            assert(r.supportIds.nonEmpty, rec.unit.vectorKey)
            assert(r.text.contains("snapshot from run " + rec.runId.get))
            if (i % 5 == 0) {
              val bad = TextChecks.unexplainedDigitRuns(rec, r.text)
              if (bad.nonEmpty) unexplained ::= (rec.unit.vectorKey + " " + bad)
            }
            // rendering twice gives the same text
            assertEquals(Templates.renderer(rec).toOption.get.text, r.text)
        }
      }
      println(
        s"$file: ${recs.size} units, Left ${lefts.values.sum} ${lefts}, text length $shortest to $longest"
      )
      assertEquals(lefts, Map.empty[String, Int])
      assertEquals(unexplained.take(3), Nil)
    }
  }
}
