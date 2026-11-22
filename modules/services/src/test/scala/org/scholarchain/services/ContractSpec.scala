package org.scholarchain.services

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

/** The request and response examples under `src/test/resources/contracts/` (S14). Every example is
  * parsed, every example that can run against a fixture service is run, and its status and the
  * shape of its body are compared. The error examples are checked against the one mapping table
  * ([[ErrorCode.table]]) that the code and the README use.
  *
  * Shape: objects must have the same keys, a string, number, boolean or array must be one too,
  * every element of an array has the shape of the example's first element, and a `null` on either
  * side matches anything (an optional field). Values are never compared.
  */
class ContractSpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(180, "s")

  private val dir: Path =
    TestKit.root.resolve("modules/services/src/test/resources/contracts")

  private case class Example(
      name: String,
      route: String,
      method: String,
      path: String,
      status: Int,
      harness: String,
      run: Boolean,
      request: Option[String],
      requestBody: Option[String],
      padBytes: Int,
      requestHeaders: Map[String, String],
      response: String,
      responseHeaders: Map[String, String]
  )

  private def text(name: String): String = {
    val f = dir.resolve(name)
    if (!Files.isRegularFile(f)) fail("missing example file " + name)
    Files.readString(f, StandardCharsets.UTF_8)
  }

  private lazy val manifest: List[Example] =
    ujson.read(text("manifest.json"))("examples").arr.toList.map { e =>
      def opt(k: String): Option[String] = e.obj.get(k).flatMap(_.strOpt)
      def map(k: String): Map[String, String] =
        e.obj.get(k).map(_.obj.map { case (a, b) => a -> b.str }.toMap).getOrElse(Map.empty)
      Example(
        e("name").str,
        e("route").str,
        e("method").str,
        e("path").str,
        e("status").num.toInt,
        opt("harness").getOrElse("default"),
        e.obj.get("run").forall(_.bool),
        opt("request"),
        opt("requestBody"),
        e.obj.get("padBytes").map(_.num.toInt).getOrElse(0),
        map("requestHeaders"),
        e("response").str,
        map("responseHeaders")
      )
    }

  private def kind(v: ujson.Value): String = v match {
    case _: ujson.Obj => "object"
    case _: ujson.Arr => "array"
    case _: ujson.Str => "string"
    case _: ujson.Num => "number"
    case ujson.Null   => "null"
    case _            => "boolean"
  }

  /** The differences between an example and an actual body, as described in the class comment. */
  private def shapeDiff(example: ujson.Value, actual: ujson.Value, at: String): List[String] =
    (example, actual) match {
      case (ujson.Null, _) | (_, ujson.Null) => Nil
      case (e: ujson.Obj, a: ujson.Obj)      =>
        val ek = e.value.keySet.toSet
        val ak = a.value.keySet.toSet
        (ek -- ak).toList.sorted.map(k => at + "." + k + ": in the example, not in the response") ++
          (ak -- ek).toList.sorted.map(k =>
            at + "." + k + ": in the response, not in the example"
          ) ++
          (ek & ak).toList.sorted.flatMap(k => shapeDiff(e.value(k), a.value(k), at + "." + k))
      case (e: ujson.Arr, a: ujson.Arr) =>
        e.value.headOption match {
          case None       => Nil
          case Some(head) =>
            a.value.toList.zipWithIndex.flatMap { case (x, i) =>
              shapeDiff(head, x, at + "[" + i + "]")
            }
        }
      case (e, a) if kind(e) == kind(a) => Nil
      case (e, a) => List(at + ": example is " + kind(e) + ", response is " + kind(a))
    }

  private def checkErrorShape(body: ujson.Value, label: String): Unit = {
    assertEquals(body.obj.keySet.toList, List("error"), label)
    assertEquals(
      body("error").obj.keySet.toList.sorted,
      List("code", "message", "requestId", "retryable", "traceId"),
      label
    )
    assert(body("error")("retryable").boolOpt.isDefined, label)
  }

  // ------------------------------------------------------------------------------ the files

  test("the manifest lists every file of the contracts directory, and every file parses") {
    val onDisk =
      Files.list(dir).iterator().asScala.map(_.getFileName.toString).toSet - "manifest.json"
    val listed = manifest.flatMap(e => e.request.toList ++ List(e.response)).toSet
    assertEquals(onDisk -- listed, Set.empty[String], "files that no example uses")
    assertEquals(listed -- onDisk, Set.empty[String], "files the manifest names that do not exist")
    onDisk.foreach(f => ujson.read(text(f))) // every request and response example is valid JSON
    assertEquals(manifest.map(_.name).distinct.size, manifest.size, "example names are unique")
  }

  test("every route of the service has a request/response example") {
    Harness.run() { h =>
      val covered = manifest.map(_.route).toSet
      assertEquals(h.app.routes.map(_.name).filterNot(covered.contains), Nil)
      manifest.foreach { e =>
        // an example names a route of the table (the 404 and 405 examples name the route they hit)
        assert(h.app.routes.exists(_.name == e.route), e.name + " names no route: " + e.route)
        if (e.status != 405)
          assertEquals(
            e.method,
            e.route.takeWhile(_ != ' '),
            e.name + ": the method is the route's"
          )
      }
    }
  }

  test("the error examples match the one mapping table: code, status, retryable, five fields") {
    val errors = manifest.filter(_.name.startsWith("error-"))
    val codes = errors.map(e => ujson.read(text(e.response))("error")("code").str)
    assertEquals(codes.sorted, ErrorCode.all.map(_.wire).sorted, "one error example per code")
    errors.foreach { e =>
      val body = ujson.read(text(e.response))
      checkErrorShape(body, e.name)
      val code = ErrorCode.fromWire(body("error")("code").str).get
      assertEquals(e.status, code.status, e.name + " status")
      assertEquals(body("error")("retryable").bool, code.retryable, e.name + " retryable")
    }
  }

  test("the accepted request examples pass the request validation; the refused ones are refused") {
    val cfg = TestKit.cfg()
    manifest.filter(e => e.route == "POST /v1/query").foreach { e =>
      val body = e.requestBody.orElse(e.request.map(text)).getOrElse("")
      val parsed = scala.util.Try(QueryInput.parse(body.getBytes(StandardCharsets.UTF_8), cfg))
      if (e.status == 200 || e.status == 202 || e.status == 409)
        assert(parsed.isSuccess, e.name + ": " + parsed)
      else if (e.status == 400 || e.status == 422)
        assert(
          parsed.failed.toOption.exists {
            case a: ApiException => a.code.status == e.status
            case _               => false
          },
          e.name + ": " + parsed
        )
    }
  }

  // ------------------------------------------------------------------------------ against the server

  private val Researcher = TestKit.Researcher

  /** Runs one example. Returns the problems found (none when status, headers and shape match). */
  private def run(
      h: Harness,
      e: Example,
      ids: scala.collection.mutable.Map[String, String]
  ): List[String] = {
    val path = ids.foldLeft(e.path) { case (p, (k, v)) => p.replace("{" + k + "}", TestKit.enc(v)) }
    val headers = e.requestHeaders.toList
    val r =
      if (e.method == "GET") h.get(path, headers*)
      else if (e.method == "DELETE") h.delete(path, headers*)
      else {
        val raw = e.requestBody.orElse(e.request.map(text)).getOrElse("")
        val body =
          if (e.padBytes > 0) raw.dropRight(1) + (" " * e.padBytes) + raw.takeRight(1) else raw
        h.post(path, body, headers*)
      }
    val actual = r.json
    val problems = scala.collection.mutable.ListBuffer.empty[String]
    if (r.status != e.status)
      problems += e.name + ": status " + r.status + ", example says " + e.status + ": " + r.text
    if (e.name.startsWith("error-") && actual.objOpt.isDefined) checkErrorShape(actual, e.name)
    e.responseHeaders.foreach { case (k, v) =>
      if (!r.header(k).contains(v))
        problems += e.name + ": header " + k + " is " + r.header(k) + ", example says " + v
    }
    if (r.header("X-Request-Id").isEmpty || r.header("X-Trace-Id").isEmpty)
      problems += e.name + ": a response ID header is missing"
    if (!Files.isRegularFile(dir.resolve(e.response)))
      problems += e.name + ": no example file " + e.response + "; the response was:\n" + actual
        .render(2)
    else {
      val diffs = shapeDiff(ujson.read(text(e.response)), actual, "$")
      if (diffs.nonEmpty)
        problems += e.name + " does not match " + e.response + ":\n" + diffs.mkString(
          "\n"
        ) + "\nactual:\n" + actual.render(2)
    }
    // remember the IDs later examples need
    if (e.name == "query-sync" && r.status == 200) {
      ids("queryId") = actual("queryId").str
      ids("jobId") = actual("jobId").str
      ids("evidenceId") = actual("answer")("claims").arr.head("evidenceIds").arr.head.str
    }
    problems.toList
  }

  private def runAll(h: Harness, harness: String): Unit = {
    val ids = scala.collection.mutable.Map("nodeId" -> Researcher)
    val problems = manifest.filter(e => e.run && e.harness == harness).flatMap(run(h, _, ids))
    assert(problems.isEmpty, problems.mkString("\n----\n"))
  }

  test("examples run against the service: status and shape match (default fixture)") {
    Harness.run()(h => runAll(h, "default"))
  }

  test("examples run against the service: gateway authentication") {
    val keys = Map("ANTHROPIC_API_KEY" -> "x", "VOYAGE_API_KEY" -> "x")
    Harness.run(
      env = Map("SCHOLARCHAIN_SERVICES_AUTH_MODE" -> "gateway"),
      backends = Some(c =>
        new Retagged(
          new FixtureBackends(TestKit.world, TestKit.replay(), c, false),
          "aws-like",
          false
        )
      ),
      appEnv = keys
    )(h => runAll(h, "gateway"))
  }

  test("examples run against the service: a prompt file is missing") {
    val missing = Files.createTempDirectory("contract-prompts")
    Harness.run(prompts = Some(missing))(h => runAll(h, "noprompts"))
  }
}
