package org.scholarchain.tests

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.GZIPOutputStream
import org.scholarchain.core.WorkRecord
import org.scholarchain.hadoop.{C, DblpExtractJob, JobResult}
import org.scholarchain.tests.AdvSupport.*
import scala.util.{Failure, Success, Try}

/** Phase 11, row 1b: truncated or corrupt compressed DBLP input (spec category "Malformed and
  * truncated DBLP XML"). The real DBLP dump is `dblp.xml.gz`, so a cut download is the realistic
  * truncation. Everything runs J01 (`DblpExtractJob`) on Hadoop's LocalJobRunner.
  *
  * Requirement CMP-1 (provenance rule, "nothing is dropped silently"): a damaged archive must never
  * give a normal success with fewer works and no signal. Each case has exactly three acceptable
  * outcomes:
  *   - the job fails (a thrown error or `success = false`);
  *   - the job succeeds with every work that the intact file holds (a trailer after a complete
  *     stream loses nothing);
  *   - the job succeeds with fewer works and a signal that names the damage: a reject reason or a
  *     counter whose name says truncated, unterminated, corrupt or compressed.
  *
  * Requirement CMP-2: whatever outcome, on a success `INPUT_RECORDS = ACCEPTED_RECORDS + frame
  * rejects` (conservation over the readable frames), and no work appears that the intact file does
  * not hold.
  */
class CompressedInputSpec extends SerialSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(900, "s")

  private val N = 3000

  private def key(i: Int): String = "conf/cmp/R" + i

  /** Records with random hexadecimal titles, so that the compressed file is large enough to cut at
    * several places.
    */
  private val raw: Array[Byte] = {
    val rnd = new java.util.Random(2026L)
    val sb = new StringBuilder("<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>\n<dblp>\n")
    (1 to N).foreach { i =>
      val noise = (1 to 24).map(_ => Integer.toHexString(rnd.nextInt(1 << 20))).mkString
      sb.append(
        "<inproceedings mdate=\"2024-01-01\" key=\"" + key(i) + "\"><author>Author " + i +
          "</author><title>" + noise + "</title><booktitle>CMP</booktitle><year>2020</year>" +
          "</inproceedings>\n"
      )
    }
    sb.append("</dblp>\n")
    sb.toString.getBytes(StandardCharsets.ISO_8859_1)
  }

  private val gz: Array[Byte] = {
    val bos = new ByteArrayOutputStream()
    val g = new GZIPOutputStream(bos)
    g.write(raw)
    g.close()
    bos.toByteArray
  }

  private val bz: Array[Byte] = {
    val bos = new ByteArrayOutputStream()
    val b = new org.apache.hadoop.io.compress.bzip2.CBZip2OutputStream(bos, 1)
    b.write(raw)
    b.close()
    bos.toByteArray
  }

  private val garbage: Array[Byte] = {
    val rnd = new java.util.Random(99L)
    val a = new Array[Byte](257)
    rnd.nextBytes(a)
    a
  }

  private val expectedKeys: Set[String] = (1 to N).map(i => "dblp:" + key(i)).toSet

  private val SignalWords = List("truncat", "unterminated", "corrupt", "compress")

  private def signals(r: JobResult): List[String] =
    rejectReasons(r).filter(n => SignalWords.exists(w => n.toLowerCase.contains(w))) ++
      r.counters.collect {
        case (n, v) if v > 0 && SignalWords.exists(w => n.toLowerCase.contains(w)) => n
      }

  private def runCase(name: String, file: String, bytes: Array[Byte]): Unit = {
    val dir = tempDir("cmp-" + name)
    val in = writeBytes(dir.resolve("in").resolve(file), bytes)
    val c = localConf(dir)
    val outcome = Try(
      DblpExtractJob.run(
        c,
        params(dir, "cmp-" + name),
        List(in.toString),
        inputLabels = List(DblpFixtureLabel)
      )
    )
    outcome match {
      case Failure(_)               => () // the job failed loudly: acceptable
      case Success(r) if !r.success => () // acceptable
      case Success(r)               =>
        val works = read[WorkRecord](r, "works").map(_.workId)
        val got = works.toSet
        assert(got.subsetOf(expectedKeys), name + ": a work the intact file does not hold")
        assertEquals(works.size, got.size, name + ": a work emitted twice")
        val sig = signals(r)
        assert(
          got == expectedKeys || sig.nonEmpty,
          name + ": success with " + got.size + " of " + N + " works and no signal. counters=" +
            r.counters.filter(_._2 > 0).keys.toList.sorted + " rejects=" + rejectReasons(r)
        )
        // CMP-2 conservation over the frames that were read
        val frameRejects = rejectReasons(r)
          .filterNot(reason =>
            Set("duplicate_record", "conflicting_record", "invalid_value", "invalid_identifier")(
              reason
            )
          )
          .map(reason => lines(r, "rejects/" + reason).size.toLong)
          .sum
        assertEquals(
          r.counter(C.InputRecords),
          r.counter(C.AcceptedRecords) + frameRejects,
          name + ": INPUT_RECORDS = ACCEPTED + rejected frames"
        )
    }
  }

  private def cut(b: Array[Byte], percent: Int): Array[Byte] =
    java.util.Arrays.copyOf(b, math.max(1, (b.length.toLong * percent / 100).toInt))

  test("CMP-0 the control: the intact archives give every work, and a missing signal is a defect") {
    List("a.xml.gz" -> gz, "a.xml.bz2" -> bz).foreach { case (f, b) =>
      val dir = tempDir("cmp-control")
      val in = writeBytes(dir.resolve("in").resolve(f), b)
      val r = ok(
        DblpExtractJob.run(
          localConf(dir),
          params(dir, "cmp-control-" + f),
          List(in.toString),
          inputLabels = List(DblpFixtureLabel)
        )
      )
      assertEquals(read[WorkRecord](r, "works").map(_.workId).toSet, expectedKeys, f)
      assertEquals(r.counter(C.InputRecords), N.toLong, f)
    }
  }

  List(1, 25, 50, 75, 99).foreach { p =>
    test("CMP-1 gzip cut at " + p + " percent of its bytes") {
      runCase("gz" + p, "a.xml.gz", cut(gz, p))
    }
  }

  test("CMP-1 gzip with its 8-byte trailer cut off (the last bytes missing)") {
    runCase("gz-notrailer", "a.xml.gz", java.util.Arrays.copyOf(gz, gz.length - 8))
  }

  test("CMP-1 gzip with a garbage trailer after the complete stream") {
    runCase("gz-garbage", "a.xml.gz", gz ++ garbage)
  }

  test("CMP-1 gzip with a corrupted byte in the middle") {
    val b = gz.clone()
    b(b.length / 2) = (b(b.length / 2) ^ 0xff).toByte
    runCase("gz-flip", "a.xml.gz", b)
  }

  List(30, 50, 80).foreach { p =>
    test("CMP-1 bzip2 cut mid-block at " + p + " percent of its bytes") {
      runCase("bz" + p, "a.xml.bz2", cut(bz, p))
    }
  }

  test("CMP-1 bzip2 with a garbage trailer after the complete stream") {
    runCase("bz-garbage", "a.xml.bz2", bz ++ garbage)
  }
}
