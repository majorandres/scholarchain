package org.scholarchain.tests

import java.io.IOException
import java.net.{InetSocketAddress, Socket, SocketTimeoutException, URI}
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.nio.charset.StandardCharsets
import java.time.Duration
import org.scholarchain.tests.ServiceFx.{queryBody, Q, Service}
import scala.collection.mutable.ListBuffer
import scala.util.Try

/** Phase 11, row 19e: slow or stalled clients (spec category "API authentication, authorization,
  * malformed bodies, and timeouts").
  *
  * Requirement SLOW-1 (availability): request bodies that declare a valid length and then stall
  * must not take the service away from other callers. After the stalled sockets are open, a normal
  * `GET /healthz` and a normal `POST /v1/query` must be answered within a bounded wait, either
  * because the server never lets a stalled body hold its workers, or because it closes the stalled
  * sockets (a configured read timeout).
  *
  * Time bound (the test never hangs `sbt check`): every socket has a connect and a read timeout of
  * under a second, every client call has an explicit timeout of a few seconds, all sockets are
  * closed in a `finally` before the server is stopped, and the whole test is capped by a munit
  * timeout. A defect makes the test red, never a hang.
  *
  * Everything stays on 127.0.0.1 (the fixture service of [[ServiceFx]]).
  */
class SlowClientSpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(90, "s")

  private val CallTimeout = Duration.ofSeconds(5)

  private val client = HttpClient
    .newBuilder()
    .version(HttpClient.Version.HTTP_1_1)
    .connectTimeout(Duration.ofSeconds(3))
    .build()

  private def port(svc: Service): Int = svc.server.boundPort

  /** One bounded call. Left is the failure (timeout, connection error), Right the status. */
  private def call(svc: Service, method: String, path: String, body: String): Either[String, Int] =
    Try {
      val b = HttpRequest.newBuilder(URI.create(svc.base + path)).timeout(CallTimeout)
      val req =
        if (method == "POST")
          b.header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
        else b.GET()
      client.send(req.build(), HttpResponse.BodyHandlers.ofString()).statusCode()
    }.toEither.left.map(e => e.getClass.getSimpleName + ": " + String.valueOf(e.getMessage))

  private def open(svc: Service, head: String, sent: String): Socket = {
    val s = new Socket()
    s.connect(new InetSocketAddress("127.0.0.1", port(svc)), 3000)
    s.setSoTimeout(300)
    val out = s.getOutputStream
    out.write((head + sent).getBytes(StandardCharsets.UTF_8))
    out.flush()
    s
  }

  private def stalledPost(svc: Service): Socket =
    open(
      svc,
      "POST /v1/query HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Type: application/json\r\n" +
        "Content-Length: 100\r\n\r\n",
      "{\"question\""
    )

  /** True when the server acted on the socket: it closed it or wrote a reply. */
  private def serverActed(s: Socket): Boolean =
    try s.getInputStream.read() != -2 // any byte or -1 (EOF) is an action; timeout is thrown
    catch {
      case _: SocketTimeoutException => false
      case _: IOException            => true // reset by the server
    }

  private def withSockets[T](svc: Service)(mk: Service => Seq[Socket])(f: Seq[Socket] => T): T = {
    val opened = ListBuffer.empty[Socket]
    try {
      mk(svc).foreach(s => opened += s)
      f(opened.toList)
    } finally opened.foreach(s => Try(s.close()))
  }

  /** The bounded wait: until `deadlineMs` after now, retry the call every 500 ms. */
  private def answeredWithin(
      deadlineMs: Long
  )(attempt: () => Either[String, Int]): Either[String, Int] = {
    val end = System.nanoTime() + deadlineMs * 1000000L
    var last: Either[String, Int] = attempt()
    while (last.isLeft && System.nanoTime() < end) {
      Thread.sleep(500)
      last = attempt()
    }
    last
  }

  test("SLOW-1 stalled request bodies do not take the service away from other callers") {
    ServiceFx.withService { svc =>
      val cfg = svc.app.cfg.services
      // One more stalled body than the front pool has threads: the whole pool could be held.
      val n = cfg.query.threads + cfg.evidence.threads + cfg.graph.threads + 1
      withSockets(svc)(s => (1 to n).map(_ => stalledPost(s))) { socks =>
        Thread.sleep(1000) // let the server pick the partial requests up
        val health = answeredWithin(15000)(() => call(svc, "GET", "/healthz", ""))
        val reaped = socks.count(serverActed)
        assertEquals(
          health,
          Right(200),
          "GET /healthz while " + n + " bodies stall (declared 100 bytes, 11 sent); " +
            "sockets the server closed or answered: " + reaped + " of " + n
        )
        val query = answeredWithin(15000)(() =>
          call(svc, "POST", "/v1/query", queryBody(Q.DirectCoauthors, "sync"))
        )
        assertEquals(query, Right(200), "POST /v1/query while " + n + " bodies stall")
      }
    }
  }

  test("SLOW-2 a stalled body does not stay open forever: the server answers or closes it") {
    ServiceFx.withService { svc =>
      withSockets(svc)(s => List(stalledPost(s))) { socks =>
        // Bounded wait: 20 seconds, polled every 300 ms by the socket read timeout.
        val end = System.nanoTime() + 20L * 1000000000L
        var acted = false
        while (!acted && System.nanoTime() < end) acted = serverActed(socks.head)
        assert(
          acted,
          "the server neither answered nor closed a body that stalled for 20 seconds " +
            "(no read timeout; the request holds a worker for as long as the client likes)"
        )
      }
    }
  }

  test("SLOW-3 many connections with an unfinished header do not block a normal call") {
    ServiceFx.withService { svc =>
      withSockets(svc)(s =>
        (1 to 40).map(_ => open(s, "GET /healthz HTTP/1.1\r\nHost: 127.0.0.1\r\nX-Slow: ", "a"))
      ) { _ =>
        Thread.sleep(500)
        val health = answeredWithin(10000)(() => call(svc, "GET", "/healthz", ""))
        assertEquals(health, Right(200), "GET /healthz with 40 half-sent headers open")
      }
    }
  }

  test(
    "SLOW-4 a body shorter than declared, then a closed socket, is an error for that caller only"
  ) {
    ServiceFx.withService { svc =>
      val s = stalledPost(svc)
      s.close()
      val health = answeredWithin(10000)(() => call(svc, "GET", "/healthz", ""))
      assertEquals(health, Right(200))
      val query = answeredWithin(15000)(() =>
        call(svc, "POST", "/v1/query", queryBody(Q.DirectCoauthors, "sync"))
      )
      assertEquals(query, Right(200))
    }
  }
}
