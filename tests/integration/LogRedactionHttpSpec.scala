package org.scholarchain.tests

import java.io.ByteArrayOutputStream
import java.net.{InetSocketAddress, Socket, SocketTimeoutException}
import java.nio.charset.StandardCharsets
import org.scholarchain.tests.ServiceFx.{queryBody, Service}
import scala.util.Try

/** Phase 11, row 20: logging redaction through the real HTTP API (spec category "Logging
  * redaction"). The module test (`AuthHealthSpec`) covers the caller identity and one question;
  * here the inputs are hostile headers and a question that carries a key-shaped string.
  *
  * Requirements covered:
  *   - LOG-1 a key-shaped string in the question text (and the question text itself) appears in no
  *     log line, whatever the mode and whatever the answer;
  *   - LOG-2 an `X-Request-Id` with a lone CR, a lone LF, an obs-fold, a forged JSON line or an
  *     oversized value is never logged raw and never echoed in a response header: the request gets
  *     a generated ID of the valid shape, or is refused;
  *   - LOG-3 no log line holds a CR or an LF, so no injected text can begin a log line of its own;
  *   - LOG-4 a hostile `Idempotency-Key` is refused with 400 and is not logged raw;
  *   - LOG-5 a hostile path or query string is not logged raw.
  *
  * Raw sockets on 127.0.0.1 send the header bytes (the JDK client refuses CR and LF in a header).
  * Every socket has a connect timeout and a read timeout, and is closed in a `finally`. The key is
  * fake and named as such.
  */
class LogRedactionHttpSpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(120, "s")

  private val FakeKey = "sk-ant-SENTINEL-log-FAKE-91acd3f7"
  private val QuestionMarker = "QUESTION-MARKER-LOG-7f3a"
  private val Forged = "FORGED-LOG-LINE-4c1e"

  private val Valid = "^[A-Za-z0-9._~:=-]{1,128}$".r

  private final case class Raw(status: Int, headers: Map[String, String], body: String)

  /** One request, byte for byte, with a read timeout; the socket is always closed. */
  private def raw(svc: Service, bytes: Array[Byte]): Option[Raw] = {
    val s = new Socket()
    try {
      s.connect(new InetSocketAddress("127.0.0.1", svc.server.boundPort), 3000)
      s.setSoTimeout(5000)
      s.getOutputStream.write(bytes)
      s.getOutputStream.flush()
      val buf = new ByteArrayOutputStream()
      val chunk = new Array[Byte](4096)
      var done = false
      val end = System.nanoTime() + 10L * 1000000000L
      while (!done && buf.size() < 200000 && System.nanoTime() < end) {
        val n =
          try s.getInputStream.read(chunk)
          catch { case _: SocketTimeoutException => -1 }
        if (n < 0) done = true else buf.write(chunk, 0, n)
      }
      val text = new String(buf.toByteArray, StandardCharsets.ISO_8859_1)
      val parts = text.split("\r\n\r\n", 2)
      val lines = parts.head.split("\r\n").toList
      lines.headOption.flatMap(_.split(" ").lift(1)).flatMap(_.toIntOption).map { st =>
        val hs = lines.tail
          .flatMap(l =>
            l.indexOf(':') match {
              case -1 => None; case i => Some(l.take(i).toLowerCase -> l.drop(i + 1).trim)
            }
          )
          .toMap
        Raw(st, hs, parts.lift(1).getOrElse(""))
      }
    } catch { case _: java.io.IOException => None }
    finally Try(s.close())
  }

  private def request(
      method: String,
      path: String,
      headers: List[String],
      body: String = ""
  ): Array[Byte] = {
    val b = body.getBytes(StandardCharsets.UTF_8)
    val head =
      method + " " + path + " HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n" +
        (if (method == "POST")
           "Content-Type: application/json\r\nContent-Length: " + b.length + "\r\n"
         else "") +
        headers.map(_ + "\r\n").mkString + "\r\n"
    head.getBytes(StandardCharsets.ISO_8859_1) ++ b
  }

  private def assertLogClean(lines: List[String], forbidden: List[String], what: String): Unit = {
    forbidden.foreach { f =>
      val hit = lines.filter(_.contains(f))
      assertEquals(hit, Nil, what + ": a log line holds " + f.take(30))
    }
    val split = lines.filter(l => l.contains('\r') || l.contains('\n'))
    assertEquals(split, Nil, what + ": a log line holds a CR or LF")
  }

  private def settle(): Unit = Thread.sleep(300) // access lines are written after the response

  // ---------------------------------------------------------------- LOG-1

  test("LOG-1 a key-shaped string and the question text are in no log line, sync or async") {
    ServiceFx.withService { svc =>
      val q =
        "My key is " + FakeKey + ". " + QuestionMarker + " Who are Alice Archer's direct coauthors?"
      val sync = svc.post("/v1/query", queryBody(q, "sync"))
      val asy = svc.post("/v1/query", queryBody(q, "async"))
      assert(sync.status < 500, "sync: " + sync.status + " " + sync.text.take(200))
      assert(asy.status < 500, "async: " + asy.status + " " + asy.text.take(200))
      // the same question with the model refusing: still nothing in the log
      Thread.sleep(1500) // let the async job finish and write its lines
      val lines = svc.logLines()
      assert(lines.nonEmpty, "no log line at all: the check would pass vacuously")
      assertLogClean(lines, List(FakeKey, QuestionMarker, "sk-ant"), "question text")
    }
  }

  test("LOG-1 a key-shaped string in a header or in the path is in no log line") {
    ServiceFx.withService { svc =>
      svc.get("/v1/jobs/" + FakeKey)
      svc.get("/v1/queries/" + FakeKey)
      svc.get("/v1/evidence/" + FakeKey)
      svc.get("/healthz?token=" + FakeKey)
      svc.get("/healthz", "X-Api-Key" -> FakeKey, "Authorization" -> ("Bearer " + FakeKey))
      settle()
      val lines = svc.logLines()
      assert(lines.nonEmpty)
      assertLogClean(lines, List(FakeKey), "key in path, query or header")
    }
  }

  // ---------------------------------------------------------------- LOG-2, LOG-3

  private val hostileIds: List[(String, String)] = List(
    "lone CR" -> ("abc\r" + Forged),
    "lone LF" -> ("abc\n" + Forged),
    "obs-fold" -> ("abc\r\n " + Forged),
    "forged JSON" -> ("x\"}\\n{\"event\":\"" + Forged + "\""),
    "oversized" -> ("a" * 5000),
    "oversized with marker" -> (Forged + ("b" * 400)),
    "space and braces" -> ("{" + Forged + "}"),
    "NUL" -> ("abc\u0000" + Forged),
    "non-ASCII" -> ("id-éè-" + Forged)
  )

  test("LOG-2 a hostile X-Request-Id is never logged raw and never echoed in a response") {
    ServiceFx.withService { svc =>
      val seen = hostileIds.map { case (label, value) =>
        val bytes =
          ("GET /healthz HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\nX-Request-Id: " + value + "\r\n\r\n")
            .getBytes(StandardCharsets.ISO_8859_1)
        label -> raw(svc, bytes)
      }
      settle()
      seen.foreach { case (label, r) =>
        r.foreach { resp =>
          resp.headers.get("x-request-id").foreach { id =>
            assert(
              Valid.matches(id),
              label + ": the response request ID is not of the valid shape: " + id.take(60)
            )
            assert(!id.contains(Forged), label + ": the hostile value is echoed")
          }
          assert(!resp.body.contains(Forged), label + ": the hostile value is in the body")
        }
      }
      val lines = svc.logLines()
      assertLogClean(lines, List(Forged), "hostile X-Request-Id")
      // not vacuous: the server did handle at least one of them
      assert(
        seen.exists(_._2.exists(r => r.status == 200 || r.status == 400)),
        seen.map(x => x._1 -> x._2.map(_.status)).toString
      )
    }
  }

  test(
    "LOG-2 a valid X-Request-Id is kept, so the check above can tell a replaced ID from a kept one"
  ) {
    ServiceFx.withService { svc =>
      val r = svc.get("/healthz", "X-Request-Id" -> "caller-request-id-0001")
      assertEquals(r.header("X-Request-Id"), Some("caller-request-id-0001"))
      settle()
      assert(svc.logLines().exists(_.contains("caller-request-id-0001")), "the valid ID is logged")
    }
  }

  test("LOG-3 every log line of a run with hostile input is one line") {
    ServiceFx.withService { svc =>
      hostileIds.foreach { case (_, v) =>
        raw(
          svc,
          ("POST /v1/query HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\nContent-Type: application/json\r\n" +
            "X-Request-Id: " + v + "\r\nContent-Length: 2\r\n\r\n{}")
            .getBytes(StandardCharsets.ISO_8859_1)
        )
      }
      settle()
      val lines = svc.logLines()
      assertLogClean(lines, List(Forged), "hostile headers on POST")
    }
  }

  // ---------------------------------------------------------------- LOG-4

  test("LOG-4 a hostile Idempotency-Key is refused with 400 and is not logged raw") {
    ServiceFx.withService { svc =>
      val keys = List(
        "x\"}{\"event\":\"" + Forged + "\"",
        "k" * 129,
        "has space " + Forged,
        "semi;colon" + Forged,
        "uni-é-" + Forged
      )
      val body = queryBody("Who are Alice Archer's direct coauthors?", "async")
      keys.foreach { k =>
        val r = Try(svc.post("/v1/query", body, "Idempotency-Key" -> k))
        // the JDK client may refuse a header value itself; a raw request covers that case
        val status = r.toOption.map(_.status).orElse {
          raw(
            svc,
            request("POST", "/v1/query", List("Idempotency-Key: " + k), body)
          ).map(_.status)
        }
        assert(status.contains(400), "Idempotency-Key " + k.take(30) + " gave " + status)
      }
      settle()
      assertLogClean(svc.logLines(), List(Forged), "hostile Idempotency-Key")
    }
  }

  // ---------------------------------------------------------------- LOG-5

  test("LOG-5 a hostile path and query string are not logged raw") {
    ServiceFx.withService { svc =>
      List(
        "/v1/jobs/" + Forged,
        "/no-such-route/" + Forged,
        "/healthz?x=" + Forged,
        "/v1/query/" + Forged + "/%0d%0a" + Forged
      ).foreach(p => svc.get(p))
      settle()
      assertLogClean(svc.logLines(), List(Forged), "hostile path")
    }
  }
}
