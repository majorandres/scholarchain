package org.scholarchain.services

import java.nio.charset.StandardCharsets
import java.nio.file.Files

/** The README's route table and status-code table are checked against the code (S7, S14). */
class ReadmeSpec extends munit.FunSuite {

  private val readme: String =
    Files.readString(TestKit.root.resolve("modules/services/README.md"), StandardCharsets.UTF_8)

  /** The data rows of the table between the two markers, as lists of trimmed cells. */
  private def table(name: String): List[List[String]] = {
    val begin = readme.indexOf("<!-- " + name + ":begin -->")
    val end = readme.indexOf("<!-- " + name + ":end -->")
    assert(begin >= 0 && end > begin, "markers of " + name)
    readme
      .substring(begin, end)
      .linesIterator
      .filter(l => l.startsWith("|") && !l.startsWith("|---"))
      .map(_.split("\\|", -1).toList.drop(1).dropRight(1).map(_.trim))
      .toList
      .drop(1) // the header row
  }

  private def unquote(s: String): String = s.stripPrefix("`").stripSuffix("`")

  test(
    "the status table lists exactly the error codes of the code, with its status and retryable"
  ) {
    val rows = table("status-table").map(r => (unquote(r(0)), r(1).toInt, r(2).toBoolean))
    assertEquals(rows.sortBy(_._1), ErrorCode.table.sortBy(_._1))
  }

  test("the route table lists exactly the routes of the service") {
    Harness.run() { h =>
      val rows = table("route-table").map(r => (r(0), unquote(r(1)))).toSet
      val routes = h.app.routes.map(r => (r.method, r.template)).toSet
      assertEquals(rows, routes)
    }
  }

  test("the README states the decisions it has to state") {
    List(
      "Idempotency-Key",
      "A POST without `Idempotency-Key` is allowed and gets",
      "fresh IDs every time",
      "weakest verification status over",
      "SQS query queue is a Phase 13 option",
      "one `api` ECS service",
      "x-scholarchain-caller",
      "overwrite:header.x-scholarchain-caller",
      "contracts/manifest.json"
    ).foreach(s => assert(readme.contains(s), "README lacks: " + s))
  }

  test("the README links the examples instead of copying them") {
    assert(readme.contains("src/test/resources/contracts/"))
    assert(!readme.contains("\"error\": {\"code\": \"INVALID_JSON\""))
  }
}
