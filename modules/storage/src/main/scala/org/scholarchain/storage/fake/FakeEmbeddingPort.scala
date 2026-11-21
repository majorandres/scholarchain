package org.scholarchain.storage.fake

import org.scholarchain.storage._

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.concurrent.atomic.{AtomicInteger, AtomicLong}
import scala.collection.mutable.ListBuffer

/** A fake [[EmbeddingPort]] for tests: no network. It counts calls and texts, can be told to fail
  * or to answer wrongly, and returns deterministic vectors (the same text always gives the same
  * vector, derived from its SHA-256), so cosine similarity of equal texts is 1.
  *
  * It is a test double, so it does keep the texts it was given ([[embeddedTexts]]). Production code
  * never does.
  *
  * `respond` is the one hook: it gets the 1-based call number and the texts, and may return an
  * answer that replaces the normal one (a failure, a wrong count, another model version).
  * `failWhen` and `answerWith` are shortcuts.
  */
final class FakeEmbeddingPort(
    val dimension: Int,
    val modelVersion: String,
    val tokensPerText: Long = 10L,
    val delayMillis: Long = 0L
) extends EmbeddingPort {
  private val callCounter = new AtomicInteger(0)
  private val textCounter = new AtomicLong(0)
  private val inFlight = new AtomicInteger(0)
  private val peak = new AtomicInteger(0)
  private val seenTexts = ListBuffer.empty[String]
  private val seenTypes = ListBuffer.empty[InputType]
  private val batchSizes = ListBuffer.empty[Int]

  @volatile var respond: (Int, Seq[String]) => Option[Either[EmbeddingFailure, EmbeddingResult]] =
    (_, _) => None

  /** Fails the calls for which `pred(callNumber)` is true. */
  def failWhen(pred: Int => Boolean, failure: EmbeddingFailure): Unit =
    respond = (n, _) => if (pred(n)) Some(Left(failure)) else None

  /** Answers the calls for which `pred(callNumber)` is true with `f(texts)`. */
  def answerWith(
      pred: Int => Boolean
  )(f: Seq[String] => Either[EmbeddingFailure, EmbeddingResult]): Unit =
    respond = (n, ts) => if (pred(n)) Some(f(ts)) else None

  /** Calls made, failed ones included. */
  def calls: Int = callCounter.get()

  /** Texts received over all calls. */
  def texts: Long = textCounter.get()

  /** Most calls that were running at the same time. */
  def maxInFlight: Int = peak.get()
  def embeddedTexts: List[String] = synchronized(seenTexts.toList)
  def inputTypes: List[InputType] = synchronized(seenTypes.toList)
  def batches: List[Int] = synchronized(batchSizes.toList)

  /** The vector this fake gives for `text`. */
  def vectorOf(text: String): IndexedSeq[Float] = {
    val digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))
    val seed = java.nio.ByteBuffer.wrap(digest).getLong
    val rnd = new java.util.SplittableRandom(seed)
    val values = Array.fill(dimension)(((rnd.nextDouble() * 2.0) - 1.0).toFloat)
    scala.collection.immutable.ArraySeq.unsafeWrapArray(values)
  }

  def embed(texts: Seq[String], inputType: InputType): Either[EmbeddingFailure, EmbeddingResult] = {
    val n = callCounter.incrementAndGet()
    textCounter.addAndGet(texts.size.toLong)
    synchronized {
      seenTexts ++= texts
      seenTypes += inputType
      batchSizes += texts.size
    }
    val now = inFlight.incrementAndGet()
    peak.updateAndGet(p => math.max(p, now))
    try {
      if (delayMillis > 0) Thread.sleep(delayMillis)
      respond(n, texts).getOrElse(
        Right(
          EmbeddingResult(
            texts.toVector.map(vectorOf),
            modelVersion,
            tokensPerText * texts.size,
            1
          )
        )
      )
    } finally inFlight.decrementAndGet()
  }
}
