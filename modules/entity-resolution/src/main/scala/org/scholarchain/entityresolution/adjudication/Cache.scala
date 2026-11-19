package org.scholarchain.entityresolution.adjudication

import java.io.{BufferedWriter, OutputStreamWriter}
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, StandardOpenOption}

import upickle.default.{macroRW, read, write, ReadWriter}

import scala.collection.mutable

/** One cached adjudication: the key, the pair, the canonical input (public bibliographic fields and
  * feature values only) and the validated model output, or the `invalid_response` reason. `status`
  * is `ok` or `invalid_response`. For an invalid response `decision` is `abstain` and `detail` says
  * why. Hidden model reasoning is never stored.
  */
final case class CacheEntry(
    key: String,
    candidateId: String,
    leftId: String,
    rightId: String,
    kind: String,
    promptVersion: String,
    model: String,
    policyVersion: String,
    input: String,
    status: String,
    detail: String,
    decision: String,
    citedFields: List[String],
    confidence: Double,
    reasonCodes: List[String],
    stopReason: String,
    inputTokens: Long,
    outputTokens: Long
)

object CacheEntry {
  implicit val rw: ReadWriter[CacheEntry] = macroRW
  val Ok = "ok"
  val InvalidResponse = "invalid_response"
}

object CacheKey {

  /** SHA-256 over the canonical input JSON, the prompt version, the model ID and the policy version
    * (E10), each separated by U+001F, which canonical JSON cannot contain unescaped. A change in
    * any of the four parts changes the key.
    */
  def of(
      canonicalInput: String,
      promptVersion: String,
      model: String,
      policyVersion: String
  ): String =
    Canonical.sha256(
      List(canonicalInput, promptVersion, model, policyVersion).mkString("\u001F")
    )
}

/** The JSONL adjudication cache. Append-only; a hit makes no API call. */
final class AdjudicationCache(val path: Path) {
  private val byKey = mutable.LinkedHashMap.empty[String, CacheEntry]
  private val byCandidate = mutable.HashMap.empty[String, List[CacheEntry]]

  if (Files.exists(path))
    scala.util.Using.resource(Files.newBufferedReader(path, StandardCharsets.UTF_8)) { r =>
      var line = r.readLine()
      while (line != null) {
        if (line.trim.nonEmpty) index(read[CacheEntry](line))
        line = r.readLine()
      }
    }

  private def index(e: CacheEntry): Unit = {
    byKey.update(e.key, e)
    byCandidate.update(e.candidateId, e :: byCandidate.getOrElse(e.candidateId, Nil))
  }

  def size: Int = byKey.size

  def get(key: String): Option[CacheEntry] = byKey.get(key)

  def forCandidate(candidateId: String): List[CacheEntry] =
    byCandidate.getOrElse(candidateId, Nil)

  def entries: List[CacheEntry] = byKey.values.toList

  /** Appends one line and flushes it, so an interrupted run keeps what it paid for. */
  def append(e: CacheEntry): Unit = {
    val parent = path.getParent
    if (parent != null) Files.createDirectories(parent)
    val w: BufferedWriter = new BufferedWriter(
      new OutputStreamWriter(
        Files.newOutputStream(path, StandardOpenOption.CREATE, StandardOpenOption.APPEND),
        StandardCharsets.UTF_8
      )
    )
    try {
      w.write(write(e))
      w.write('\n')
    } finally w.close()
    index(e)
  }
}
