package org.scholarchain.services

import java.io.IOException
import java.net.{InetSocketAddress, Socket, SocketTimeoutException}
import java.nio.charset.StandardCharsets
import scala.collection.mutable.ListBuffer
import scala.util.Try

/** Phase 11 repair round 1, finding D4: a connection whose request line, headers and body are not
  * complete within `services.http.requestReadTimeoutMs` is closed, and stalled connections never
  * keep other callers away. The timeout here is the configured minimum (1000 ms), set through its
  * environment variable. Every wait is bounded and every socket is closed in a `finally`.
  */
class ReadTimeoutSpec extends munit.FunSuite {

  import TestKit.{Q, query}

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(60, "s")

  private val fast = Map("SCHOLARCHAIN_SERVICES_HTTP_REQUEST_READ_TIMEOUT_MS" -> "1000")

  private val client = java.net.http.HttpClient
    .newBuilder()
    .version(java.net.http.HttpClient.Version.HTTP_1_1)
    .connectTimeout(java.time.Duration.ofSeconds(3))
    .build()

  /** One call with a hard 4 s bound. Left is the failure, Right the status. */
  private def call(h: Harness, method: String, path: String, body: String): Either[String, Int] =
    Try {
      val b = java.net.http.HttpRequest
        .newBuilder(java.net.URI.create(h.base + path))
        .timeout(java.time.Duration.ofSeconds(4))
      val req =
        if (method == "POST")
          b.header("Content-Type", "application/json")
            .POST(java.net.http.HttpRequest.BodyPublishers.ofString(body))
        else b.GET()
      client.send(req.build(), java.net.http.HttpResponse.BodyHandlers.ofString()).statusCode()
    }.toEither.left.map(e => e.getClass.getSimpleName + ": " + String.valueOf(e.getMessage))

  private def open(h: Harness, text: String): Socket = {
    val s = new Socket()
    s.connect(new InetSocketAddress("127.0.0.1", h.api.boundPort), 3000)
    s.setSoTimeout(200)
    s.getOutputStream.write(text.getBytes(StandardCharsets.UTF_8))
    s.getOutputStream.flush()
    s
  }

  private val stalledPost =
    "POST /v1/query HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Type: application/json\r\n" +
      "Content-Length: 100\r\n\r\n{\"question\""

  /** True when the server closed the socket or wrote to it; false when it stays silent. */
  private def acted(s: Socket): Boolean =
    try s.getInputStream.read() != -2
    catch {
      case _: SocketTimeoutException => false
      case _: IOException            => true
    }

  private def actedWithin(s: Socket, ms: Long): Boolean = {
    val end = System.nanoTime() + ms * 1000000L
    var done = false
    while (!done && System.nanoTime() < end) done = acted(s)
    done
  }

  private def withSockets[T](h: Harness, texts: Seq[String])(f: Seq[Socket] => T): T = {
    val opened = ListBuffer.empty[Socket]
    try {
      texts.foreach(t => opened += open(h, t))
      f(opened.toList)
    } finally opened.foreach(s => Try(s.close()))
  }

  test("RT-1 a stalled body is closed within the configured read timeout") {
    Harness.run(env = fast) { h =>
      assertEquals(h.app.cfg.services.http.requestReadTimeoutMs, 1000)
      withSockets(h, List(stalledPost)) { socks =>
        assert(actedWithin(socks.head, 8000), "the stalled body was neither answered nor closed")
      }
    }
  }

  test("RT-2 an unfinished header is closed within the configured read timeout") {
    Harness.run(env = fast) { h =>
      withSockets(h, List("GET /healthz HTTP/1.1\r\nHost: 127.0.0.1\r\nX-Slow: a")) { socks =>
        assert(
          actedWithin(socks.head, 8000),
          "the unfinished header was neither answered nor closed"
        )
      }
    }
  }

  test("RT-3 stalled bodies and headers do not keep other callers away") {
    Harness.run(env = fast) { h =>
      val c = h.app.cfg.services
      val bodies = c.query.threads + c.evidence.threads + c.graph.threads + 1
      val texts = List.fill(bodies)(stalledPost) ++
        List.fill(40)("GET /healthz HTTP/1.1\r\nHost: 127.0.0.1\r\nX-Slow: a")
      withSockets(h, texts) { socks =>
        Thread.sleep(300)
        assertEquals(call(h, "GET", "/healthz", ""), Right(200))
        assertEquals(call(h, "GET", "/metrics", ""), Right(200))
        assertEquals(call(h, "POST", "/v1/query", query(Q.DirectCoauthors, "sync")), Right(200))
        assert(socks.forall(s => actedWithin(s, 8000)), "a stalled socket was left open")
      }
    }
  }

  test("RT-4 a complete request is not affected by the read timeout") {
    Harness.run(env = fast) { h =>
      Thread.sleep(1300) // idle longer than the timeout, then a normal call
      assertEquals(call(h, "GET", "/healthz", ""), Right(200))
    }
  }

  /** True when the server closes the connection (end of stream or a reset) within `ms`; bytes it
    * wrote before are read and ignored. False when the socket stays open and silent.
    */
  private def closedWithin(s: Socket, ms: Long): Boolean = {
    val end = System.nanoTime() + ms * 1000000L
    var closed = false
    while (!closed && System.nanoTime() < end) {
      try closed = s.getInputStream.read() == -1
      catch {
        case _: SocketTimeoutException => ()
        case _: IOException            => closed = true
      }
    }
    closed
  }

  private val bodilessGet = "GET /healthz HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: 1\r\n\r\n"

  private def stalledGraphGet: String =
    "GET /v1/graph/nodes/" + TestKit.enc(TestKit.Researcher) +
      " HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: 1\r\n\r\n"

  private val chunkedOverLimit: Int => String = max =>
    "POST /v1/query HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Type: application/json\r\n" +
      "Transfer-Encoding: chunked\r\n\r\n" + Integer.toHexString(max + 1) + "\r\n" +
      "a" * (max + 1) + "\r\n"

  test("RT-5 a GET that declares a body and never sends it is closed within the read timeout") {
    Harness.run(env = fast) { h =>
      withSockets(h, List(bodilessGet)) { socks =>
        assert(closedWithin(socks.head, 4000), "the connection stayed open on an unsent body")
      }
    }
  }

  test("RT-6 stalled GET bodies on graph routes do not hold the graph threads") {
    Harness.run(env = fast) { h =>
      val n = h.app.cfg.services.graph.threads + 1
      withSockets(h, List.fill(n)(stalledGraphGet)) { socks =>
        Thread.sleep(2500) // past the read timeout and the 400 ms graph timeout
        val r = call(h, "GET", "/v1/graph/nodes/" + TestKit.enc(TestKit.Researcher), "")
        assert(r == Right(200), "a normal graph read after the stalled GETs gave " + r)
      }
    }
  }

  test("RT-7 a chunked POST over the limit without a last chunk is closed within the timeout") {
    Harness.run(env = fast) { h =>
      val max = h.app.cfg.services.http.maxBodyBytes
      withSockets(h, List(chunkedOverLimit(max))) { socks =>
        assert(closedWithin(socks.head, 4000), "the connection stayed open on an unfinished body")
      }
    }
  }

  test("RT-7b an over-limit chunk that is only partly sent is closed within the timeout") {
    Harness.run(env = fast) { h =>
      val max = h.app.cfg.services.http.maxBodyBytes
      val partial =
        "POST /v1/query HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Type: application/json\r\n" +
          "Transfer-Encoding: chunked\r\n\r\n" + Integer.toHexString(max * 2) + "\r\n" +
          "a" * (max + 1)
      withSockets(h, List(partial)) { socks =>
        assert(closedWithin(socks.head, 4000), "the connection stayed open on a partial chunk")
      }
    }
  }

  test("RT-7c a POST declaring an over-limit length and sending nothing is closed in time") {
    Harness.run(env = fast) { h =>
      val max = h.app.cfg.services.http.maxBodyBytes
      val text =
        "POST /v1/query HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Type: application/json\r\n" +
          "Content-Length: " + (max + 1) + "\r\n\r\n"
      withSockets(h, List(text)) { socks =>
        assert(closedWithin(socks.head, 4000), "the connection stayed open on an unsent body")
      }
    }
  }

  test("RT-8 a late expiry after a complete body gives a deterministic 408, not a run query") {
    Harness.run(env = fast) { h =>
      h.api.afterBodyRead = () =>
        try Thread.sleep(3000) // the 1000 ms timer fires and interrupts this sleep
        catch { case _: InterruptedException => () }
      val before = System.nanoTime()
      val r = call(h, "POST", "/v1/query", TestKit.query(Q.DirectCoauthors, "sync"))
      h.api.afterBodyRead = () => ()
      assertEquals(r, Right(408))
      assert((System.nanoTime() - before) / 1000000L < 3000, "the timer did not fire")
      // the flag does not leak: the next request on the service is normal
      assertEquals(call(h, "GET", "/healthz", ""), Right(200))
      assertEquals(call(h, "POST", "/v1/query", query(Q.DirectCoauthors, "sync")), Right(200))
    }
  }

  /** The status line and headers of the reply, read until the blank line or `ms`. */
  private def head(s: Socket, ms: Long): String = {
    val end = System.nanoTime() + ms * 1000000L
    val sb = new StringBuilder
    var done = false
    while (!done && System.nanoTime() < end && !sb.toString.contains("\r\n\r\n")) {
      try {
        val c = s.getInputStream.read()
        if (c == -1) done = true else sb.append(c.toChar)
      } catch {
        case _: SocketTimeoutException => ()
        case _: IOException            => done = true
      }
    }
    sb.toString
  }

  test("N1 a late-expiry 408 carries the retryable REQUEST_TIMEOUT code of the error table") {
    Harness.run(env = fast) { h =>
      h.api.afterBodyRead = () =>
        try Thread.sleep(3000)
        catch { case _: InterruptedException => () }
      val req = java.net.http.HttpRequest
        .newBuilder(java.net.URI.create(h.base + "/v1/query"))
        .timeout(java.time.Duration.ofSeconds(4))
        .header("Content-Type", "application/json")
        .POST(
          java.net.http.HttpRequest.BodyPublishers
            .ofString(TestKit.query(Q.DirectCoauthors, "sync"))
        )
        .build()
      val r = client.send(req, java.net.http.HttpResponse.BodyHandlers.ofString())
      h.api.afterBodyRead = () => ()
      assertEquals(r.statusCode(), 408)
      val e = ujson.read(r.body())("error")
      assertEquals(e("code").str, "REQUEST_TIMEOUT")
      assertEquals(e("retryable").bool, true)
      val code = ErrorCode.fromWire("REQUEST_TIMEOUT").getOrElse(fail("not in the table"))
      assertEquals(code.status, 408)
    }
  }

  test("N2 a chunked POST over the limit gets 413 with Connection: close before the deadline") {
    Harness.run(env = fast) { h =>
      val max = h.app.cfg.services.http.maxBodyBytes
      // a chunk of 2 * max declared, max + 1 bytes sent: the 413 must not wait for the rest. (A
      // chunk that ends exactly at max + 1 makes the JDK stream wait for the next chunk header, so
      // that input is still closed at the deadline: RT-7.)
      val partial =
        "POST /v1/query HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Type: application/json\r\n" +
          "Transfer-Encoding: chunked\r\n\r\n" + Integer.toHexString(max * 2) + "\r\n" +
          "a" * (max + 1)
      withSockets(h, List(partial)) { socks =>
        val t0 = System.nanoTime()
        val reply = head(socks.head, 3000)
        assert(reply.startsWith("HTTP/1.1 413"), "no 413, got: " + reply)
        assert(reply.toLowerCase.contains("connection: close"), reply)
        assert((System.nanoTime() - t0) / 1000000L < 900, "the 413 came after the deadline")
      }
    }
  }

  test("N2 a GET that declares a huge body gets 413 with Connection: close, nothing read") {
    Harness.run(env = fast) { h =>
      val text =
        "GET /healthz HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: 1000000000\r\n\r\n"
      withSockets(h, List(text)) { socks =>
        val reply = head(socks.head, 3000)
        assert(reply.startsWith("HTTP/1.1 413"), "no 413, got: " + reply)
        assert(reply.toLowerCase.contains("connection: close"), reply)
      }
    }
  }

  test("N2 a POST that declares an over-limit length gets 413 with Connection: close") {
    Harness.run(env = fast) { h =>
      val max = h.app.cfg.services.http.maxBodyBytes
      val text =
        "POST /v1/query HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Type: application/json\r\n" +
          "Content-Length: " + (max + 1) + "\r\n\r\n"
      withSockets(h, List(text)) { socks =>
        val reply = head(socks.head, 3000)
        assert(reply.startsWith("HTTP/1.1 413"), "no 413, got: " + reply)
        assert(reply.toLowerCase.contains("connection: close"), reply)
      }
    }
  }

  test("RT-9 a connection closed by the read deadline is logged as closed, not as a sent 400") {
    Harness.run(env = fast) { h =>
      withSockets(h, List(stalledPost)) { socks =>
        assert(closedWithin(socks.head, 4000), "the stalled body was not closed")
      }
      val end = System.nanoTime() + 3000L * 1000000L
      def access = h.log.lines.filter(l => l.contains("\"event\":\"access\""))
      while (access.isEmpty && System.nanoTime() < end) Thread.sleep(25)
      val lines = access
      assert(lines.nonEmpty, "no access line for the stalled request")
      assert(lines.forall(l => !l.contains("\"status\":400")), lines.mkString("\n"))
      val l = lines.head
      assert(l.contains("\"status\":408"), l)
      assert(l.contains("\"outcome\":\"READ_TIMEOUT\""), l)
      assert(l.contains("\"delivered\":false"), l)
      val m = h.app.metricsLine()
      assert(!m.contains("\"status\":400"), m)
      assert(m.contains("\"status\":408"), m)
    }
  }
}
