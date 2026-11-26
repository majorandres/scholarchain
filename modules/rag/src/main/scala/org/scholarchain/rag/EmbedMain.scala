package org.scholarchain.rag

import org.scholarchain.core.{ConfigLoader, ScholarChainConfig}
import org.scholarchain.storage.{
  BackedVectorStore,
  ContentHash,
  EmbedOptions,
  EmbedOutcome,
  EmbeddingFailure,
  EmbeddingPort,
  EmbeddingQueue,
  EmbeddingResult,
  InputType,
  LoadMain,
  MalformedItem,
  ObjectStore,
  RetryPolicy,
  RunLedger,
  SemanticUnit,
  SemanticUnitReader,
  VectorIndexBackend,
  VectorIndexNames,
  VectorStore,
  VectorValidator
}
import org.scholarchain.storage.aws.{AwsClients, AwsErrors, S3ObjectStore, S3VectorsBackend}
import org.scholarchain.storage.fake.{FileObjectStore, FileVectorBackend, UriFileSource}

import java.nio.file.{FileAlreadyExistsException, Files, Path, Paths, StandardOpenOption}
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import scala.util.control.{ControlThrowable, NonFatal}

/** The embedding command line (phase-08 V2, V10, V14). It wires storage's embedding queue to rag's
  * templates and the Voyage client.
  *
  * {{{
  * EmbedMain record-fixture [--out <path>] [--fixture-dir <dir>]
  * EmbedMain run --units <uri|path> --max-units <N> [--fake-store <dir>] [--progress]
  * EmbedMain query --text <q> --index <name> [--top-k N] [--fake-store <dir>] [--json]
  * }}}
  *
  * `record-fixture` renders the fixture units, embeds them (`document`) and the fixture queries
  * (`query`), and writes ONE vectors file ([[FixtureVectors]]). It refuses to overwrite a file. It
  * is the human's command (wave 3).
  *
  * `run` embeds a semantic-units directory or file through the manifest-driven queue.
  * `--max-units N` is required (phase-15 L4 vector budget): the most units this run may send to
  * Voyage, enforced by storage's queue before any request is built. A missing or bad value is exit
  * 2 before any client is built. A run stopped only by the cap exits 0, or 3 when units were also
  * rejected. With `--fake-store <dir>` the object store, the RunLedger and the vector index are the
  * file-backed fakes under `<dir>`, so nothing touches AWS. Without it the AWS adapters are used
  * with the default credential chain, which is a human step (Phase 14). The run ID is the `runId`
  * of the units: the first unit that has one gives it, and the queue rejects a unit of another run,
  * so no `--run-id` option exists.
  *
  * `query` embeds the text as a `query`, searches one index, and prints the hits as a
  * `semantic-context@1` (the only command whose output holds unit text, which is its purpose).
  *
  * The key: the Voyage API key is read from the `VOYAGE_API_KEY` environment variable, here and
  * nowhere else, for these three commands. It is never printed, logged or written, and no value
  * derived from it is.
  *
  * Exit codes:
  *   - 0: done, nothing rejected and nothing failed (for `run`: every unit was written or skipped,
  *     or the run was stopped only by the `--max-units` cap);
  *   - 1: a failure. For `run`: an embedding call failed, a vector lookup or put still failed after
  *     its retries (it counts as a failure and toward the consecutive-failure limit; the unit is
  *     also listed in the reject file), the failure limit or the token cap stopped the run, or a
  *     ledger, reject-file or manifest write had a problem (units not reached are counted). For
  *     `record-fixture`: an embedding call failed, a unit did not render, or the output file
  *     already exists. For `query`: the embedding call failed;
  *   - 2: usage, configuration or key problem, found before any embedding call: a bad argument, an
  *     invalid configuration, `VOYAGE_API_KEY` missing or malformed, an unknown index, units that
  *     cannot be read;
  *   - 3: `run` finished and nothing failed, but one or more units were rejected (a reused key with
  *     other text, an invalid vector, a malformed line, a renderer refusal). The rejected keys and
  *     reasons are in the reject file named in the summary.
  */
object EmbedMain {

  val KeyVariable: String = "VOYAGE_API_KEY"

  /** Variables that are removed from the environment before the configuration is read. */
  private val SecretVariables: Set[String] = Set(KeyVariable, "ANTHROPIC_API_KEY")

  val DefaultFixtureDir: String = "modules/rag/src/test/resources/fixture"
  val DefaultVectorsFile: String = "vectors.jsonl"

  object ExitCode {
    val Ok = 0
    val Failed = 1
    val Usage = 2
    val Rejects = 3
  }

  /** The usage lines, with the exit codes (phase-08 repair R2). */
  val UsageText: List[String] = List(
    "usage: EmbedMain record-fixture [--out <path>] [--fixture-dir <dir>]",
    "       EmbedMain run --units <uri|path> --max-units <N> [--fake-store <dir>] [--progress]",
    "       EmbedMain query --text <q> --index <name> [--top-k N] [--fake-store <dir>] [--json]",
    "exit codes: 0 done, or run stopped only by the --max-units cap with nothing rejected; " +
      "1 failure or any other stop (an embedding call failed, or a vector lookup or put still " +
      "failed after retries, or the consecutive-failure limit or token cap stopped the run, " +
      "or a ledger, reject-file or manifest write failed); " +
      "2 usage, configuration or key problem; " +
      "3 run finished with no failure (a cap-only stop counts as none) but some units rejected"
  )

  /** Placeholders for the settings that a local run lacks (region, buckets, tables, vector bucket,
    * Neptune endpoint and role, secret IDs as names). They are storage's fake placeholders, WITHOUT
    * any `SCHOLARCHAIN_EMBEDDING_*` entry (phase-08 D12): the embedding model ID and dimension come
    * from the defaults or the real environment only, so a local run can never store a false model
    * version. A real `SCHOLARCHAIN_*` variable wins over a placeholder.
    */
  val Placeholders: Map[String, String] =
    LoadMain.FakeEnv.filterNot(_._1.startsWith("SCHOLARCHAIN_EMBEDDING_"))

  /** Builds the embedding port from the configuration and the API key. */
  type PortFactory = (ScholarChainConfig, String) => EmbeddingPort

  val voyagePort: PortFactory = (cfg, key) => VoyageEmbeddingPort(cfg, key)

  def main(args: Array[String]): Unit = {
    val code = run(args.toList, sys.env, s => println(s), voyagePort)
    println("exit code: " + code)
    if (code != 0) sys.exit(code)
  }

  private final class Usage(msg: String) extends RuntimeException(msg)

  private val Commands = List("record-fixture", "run", "query")

  private val Valued: Map[String, Set[String]] = Map(
    "record-fixture" -> Set("--out", "--fixture-dir"),
    "run" -> Set("--units", "--fake-store", "--max-units"),
    "query" -> Set("--text", "--index", "--top-k", "--fake-store")
  )

  /** The per-run unit cap (phase-15 L4: at most 10,000 real vectors in total). REQUIRED for every
    * `run`, fake store or real, so the behaviour is one and is tested. A flag only: there is no
    * environment variable, so the manifest or the command line records the cap. Digits only (no
    * sign, no space), at most `Int.MaxValue`. `0` is allowed and makes no embedding call.
    */
  private def parseMaxUnits(opts: Map[String, String]): Int = {
    val raw = opts.getOrElse(
      "--max-units",
      throw new Usage(
        "--max-units N is required for run (N is the most units to embed in this run; 0 or more)"
      )
    )
    if (!raw.nonEmpty || !raw.forall(c => c >= '0' && c <= '9'))
      throw new Usage("--max-units must be a whole number of 0 or more, with digits only")
    raw.toIntOption.getOrElse(throw new Usage("--max-units is too large (at most 2147483647)"))
  }

  private val Flags: Map[String, Set[String]] = Map(
    "record-fixture" -> Set.empty[String],
    "run" -> Set("--progress"),
    "query" -> Set("--json")
  )

  private def parse(cmd: String, args: List[String]): (Map[String, String], Set[String]) = {
    var opts = Map.empty[String, String]
    var fl = Set.empty[String]
    var r = args
    while (r.nonEmpty) {
      r match {
        case f :: tail if Flags(cmd).contains(f)       => fl += f; r = tail
        case o :: v :: tail if Valued(cmd).contains(o) =>
          if (opts.contains(o)) throw new Usage(o + " given twice")
          opts += (o -> v); r = tail
        case other :: _ => throw new Usage("unknown or incomplete option " + other)
        case Nil        => ()
      }
    }
    (opts, fl)
  }

  /** The configuration. With `placeholders`, the fake values fill what the environment lacks. The
    * secret variables never reach the configuration loader.
    */
  def configFor(
      environment: Map[String, String],
      placeholders: Boolean
  ): Either[List[String], ScholarChainConfig] = {
    val clean = environment.filterNot(e => SecretVariables.contains(e._1))
    val env =
      if (placeholders) Placeholders ++ clean.filter(_._1.startsWith("SCHOLARCHAIN_")) else clean
    ConfigLoader.load(env)
  }

  /** One embedding port call counter around the real port: calls to `embed` and HTTP retries. */
  private final class CountingPort(inner: EmbeddingPort) extends EmbeddingPort {
    val calls = new AtomicLong(0)
    val retries = new AtomicLong(0)

    def embed(
        texts: Seq[String],
        inputType: InputType
    ): Either[EmbeddingFailure, EmbeddingResult] = {
      calls.incrementAndGet()
      val r = inner.embed(texts, inputType)
      r match {
        case Right(x) => retries.addAndGet(math.max(0, x.attempts - 1))
        case Left(f)  => retries.addAndGet(math.max(0, f.attempts - 1))
      }
      r
    }
  }

  private final case class Stores(
      objects: ObjectStore,
      files: UriFileSource,
      vectors: VectorStore,
      ledger: () => RunLedger
  )

  private def backedStore(
      cfg: ScholarChainConfig,
      backend: VectorIndexBackend,
      isTransient: Throwable => Boolean
  ): VectorStore =
    new BackedVectorStore(
      backend,
      VectorIndexNames.all(cfg.storage.vectorIndexes),
      new VectorValidator(cfg.embedding.dimension),
      cfg.storage.batch.s3VectorsPut,
      cfg.storage.batch.getVectors,
      RetryPolicy(cfg.storage.retry),
      isTransient
    )

  private def fakeStores(cfg: ScholarChainConfig, dir: Path): Stores = {
    val env = LoadMain.fakeEnv(cfg, dir)
    Stores(
      env.objects,
      env.files,
      backedStore(cfg, new FileVectorBackend(dir), _ => false),
      () => env.ports.runLedger
    )
  }

  private def awsStores(cfg: ScholarChainConfig): Stores = {
    val objects =
      new S3ObjectStore(AwsClients.s3(cfg.storage.region), RetryPolicy(cfg.storage.retry))
    val backend =
      new S3VectorsBackend(AwsClients.s3Vectors(cfg.storage.region), cfg.storage.vectorBucket)
    Stores(
      objects,
      new UriFileSource(objects),
      backedStore(cfg, backend, AwsErrors.isTransient),
      () => LoadMain.awsEnv(cfg).ports.runLedger
    )
  }

  private def storesFor(cfg: ScholarChainConfig, fakeDir: Option[Path]): Stores =
    fakeDir.map(fakeStores(cfg, _)).getOrElse(awsStores(cfg))

  /** Runs one command and returns the exit code. `out` receives every line. `portFactory` is the
    * seam for tests: no test reaches the network.
    */
  def run(
      args: List[String],
      environment: Map[String, String],
      out: String => Unit,
      portFactory: PortFactory = voyagePort
  ): Int = {
    val key: String = environment.getOrElse(KeyVariable, "")
    def scrub(s: String): String = if (key.nonEmpty) s.replace(key, "<redacted>") else s
    try {
      val cmd = args.headOption.getOrElse(throw new Usage("missing command"))
      if (!Commands.contains(cmd))
        throw new Usage("unknown command " + cmd + ": " + Commands.mkString(", "))
      // The key is checked before any other work, with a message that names only the variable.
      if (key.isEmpty) {
        out(
          "error: " + KeyVariable + " is not set. The Voyage API key is read only from this " +
            "environment variable."
        )
        return ExitCode.Usage
      }
      if (!key.forall(c => c > ' ' && c != '\u007f')) {
        out("error: " + KeyVariable + " has white space or control characters.")
        return ExitCode.Usage
      }
      val (opts, flags) = parse(cmd, args.tail)
      // The cap is checked here, before the configuration is read and before any port, AWS client
      // or store is built, so a refusal costs nothing.
      val maxUnits: Option[Int] = if (cmd == "run") Some(parseMaxUnits(opts)) else None
      val fakeDir = opts.get("--fake-store").map(d => Paths.get(d).toAbsolutePath.normalize())
      val cfg =
        configFor(environment, placeholders = cmd == "record-fixture" || fakeDir.isDefined) match {
          case Right(c) => c
          case Left(es) => throw new MalformedItem("configuration: " + es.mkString("; "))
        }
      val port = new CountingPort(portFactory(cfg, key))
      cmd match {
        case "record-fixture" => recordFixture(opts, cfg, port, out)
        case "run"            => runUnits(opts, flags, cfg, port, fakeDir, maxUnits.get, out)
        case _                => queryIndex(opts, flags, cfg, port, fakeDir, out)
      }
    } catch {
      case u: Usage =>
        out("error: " + scrub(u.getMessage))
        UsageText.foreach(out)
        ExitCode.Usage
      case e: MalformedItem =>
        out("refused: " + scrub(e.getMessage))
        ExitCode.Usage
      case NonFatal(e) =>
        out("failed: " + e.getClass.getSimpleName + ": " + scrub(String.valueOf(e.getMessage)))
        ExitCode.Failed
    }
  }

  // ------------------------------------------------------------------ helpers

  private def rate(n: Long, seconds: Double): String =
    if (seconds <= 0) "0.0" else String.format(Locale.ROOT, "%.1f", Double.box(n / seconds))

  private def seconds3(nanos: Long): String =
    String.format(Locale.ROOT, "%.3f", Double.box(nanos / 1e9))

  private def millis(nanos: Long): Long = nanos / 1000000L

  /** A path or URI of the units: a relative path is made absolute against the working directory. */
  private def unitsUri(s: String): String =
    if (s.startsWith("s3://") || s.startsWith("file:")) s
    else Paths.get(s).toAbsolutePath.normalize().toString

  private final class Found extends ControlThrowable

  /** The `runId` of the first unit that has one. */
  private def firstRunId(files: UriFileSource, uri: String): Option[String] = {
    var found: Option[String] = None
    try
      SemanticUnitReader.stream(files, uri) {
        case Right(rec) if rec.runId.isDefined =>
          found = rec.runId
          throw new Found
        case _ => ()
      }
    catch { case _: Found => () }
    found
  }

  // ------------------------------------------------------------------ run

  private def runUnits(
      opts: Map[String, String],
      flags: Set[String],
      cfg: ScholarChainConfig,
      port: CountingPort,
      fakeDir: Option[Path],
      maxUnits: Int,
      out: String => Unit
  ): Int = {
    val units = unitsUri(opts.getOrElse("--units", throw new Usage("--units is required")))
    val stores = storesFor(cfg, fakeDir)
    val runId = firstRunId(stores.files, units).getOrElse(
      throw new MalformedItem("no unit at " + units + " has a runId")
    )
    val queue = new EmbeddingQueue(
      cfg,
      stores.objects,
      stores.files,
      stores.vectors,
      stores.ledger(),
      port,
      Templates.renderer,
      log = if (flags.contains("--progress")) (s: String) => out("progress: " + s) else _ => ()
    )
    val t0 = System.nanoTime()
    val outcome =
      queue.run(
        EmbedOptions(
          runId,
          units,
          maxConsecutiveFailures = cfg.embedding.maxConsecutiveFailures,
          maxUnits = Some(maxUnits)
        )
      )
    val elapsed = System.nanoTime() - t0
    summary(out, cfg, outcome, units, fakeDir.isDefined, port, elapsed)
    if (outcome.exitCode != 0) ExitCode.Failed
    else if (outcome.counts.rejected > 0) ExitCode.Rejects
    else ExitCode.Ok
  }

  /** The summary of a run. It holds counts, names, URIs and safe reasons, never a unit's text or a
    * vector key.
    */
  private def summary(
      out: String => Unit,
      cfg: ScholarChainConfig,
      o: EmbedOutcome,
      units: String,
      fake: Boolean,
      port: CountingPort,
      elapsedNanos: Long
  ): Unit = {
    val secs = elapsedNanos / 1e9
    val c = o.counts
    def counts(e: org.scholarchain.storage.EmbedCounts): String =
      "units=" + e.units + " skipped=" + e.skipped + " embedded=" + e.embedded + " written=" +
        e.written + " rejected=" + e.rejected + " failedUnits=" + e.failedUnits + " notReached=" +
        e.notReached + " tokens=" + e.tokens
    out("embed run summary")
    out("runId: " + o.runId)
    out("units: " + units)
    out("store: " + (if (fake) "file-backed fake" else "AWS"))
    out("modelVersion: " + o.embeddingModel)
    o.perIndex.toList.sortBy(_._1).foreach { case (index, e) =>
      out("index " + index + ": " + counts(e))
    }
    out("total: " + counts(c))
    out(
      "voyageCalls=" + c.calls + " retries=" + c.retries + " failures=" + c.failures +
        " batches=" + o.batches + " tokens=" + c.tokens
    )
    // Billed tokens of answers that were refused as unusable are not in `tokens`. The queue counts
    // them from the failures (`EmbeddingFailure.billedTokens`), so this line, `failedUnits` and the
    // ledger agree. The cost is `billedTokens` (finding 4; Phase 13, V-H17 item 3).
    out("unusableTokens=" + c.unusableTokens + " billedTokens=" + (c.tokens + c.unusableTokens))
    out(
      "batchesMeans: input batches of up to " + cfg.embedding.batchSize +
        " units of one index, counted whether skipped or not; it is not the call count " +
        "(voyageCalls is)"
    )
    out(
      "elapsedSeconds=" + seconds3(elapsedNanos) + " unitsPerSecond=" + rate(c.units, secs) +
        " tokensPerSecond=" + rate(c.tokens, secs)
    )
    out(
      "rateMeans: " + (
        if (c.embedded == 0)
          "no unit was embedded, so unitsPerSecond is the speed of skipping, not embedding " +
            "throughput"
        else if (c.skipped > 0)
          "unitsPerSecond counts skipped units too, so it is not embedding throughput; use " +
            "tokensPerSecond or a run with skipped=0"
        else if (c.embedded != c.units)
          "not every unit was embedded (" + (c.units - c.embedded) + " failed, rejected or not " +
            "reached), so unitsPerSecond is not embedding throughput; use tokensPerSecond, or " +
            "embedded divided by elapsedSeconds"
        else "every unit was embedded, so unitsPerSecond is embedding throughput"
      )
    )
    out(
      "maxUnits=" + o.maxUnits.map(_.toString).getOrElse("none") + " notReached=" + c.notReached +
        " unitCapOnly=" + o.unitCapOnly
    )
    o.stopReason.foreach(r => out("stopReason=" + r))
    if (o.furtherStops.nonEmpty) out("furtherStops=" + o.furtherStops.mkString("; "))
    out("stopReason: " + o.stopReason.getOrElse("none"))
    out("rejectedVectors: " + o.rejectedUri.getOrElse("none"))
    out("chunkManifest: " + o.chunkSet.map(_.manifestUri).getOrElse("none"))
    out("problems: " + (if (o.problems.isEmpty) "none" else o.problems.mkString("; ")))
    out(
      "result: " + (
        if (o.exitCode != 0) "FAILED (exit 1)"
        else if (c.rejected > 0) "REJECTS (exit 3)"
        else "OK (exit 0)"
      )
    )
  }

  // ------------------------------------------------------------------ query

  private def queryIndex(
      opts: Map[String, String],
      flags: Set[String],
      cfg: ScholarChainConfig,
      port: CountingPort,
      fakeDir: Option[Path],
      out: String => Unit
  ): Int = {
    val text = opts.getOrElse("--text", throw new Usage("--text is required"))
    val index = opts.getOrElse("--index", throw new Usage("--index is required"))
    val topK = opts.get("--top-k").map(_.toInt).getOrElse(5)
    if (topK < 1 || topK > 100) throw new Usage("--top-k must be 1 to 100")
    if (text.trim.isEmpty) throw new Usage("--text is empty")
    val known = VectorIndexNames.all(cfg.storage.vectorIndexes)
    if (!known.contains(index))
      throw new MalformedItem("unknown index " + index + ": " + known.toList.sorted.mkString(", "))
    val stores = storesFor(cfg, fakeDir)
    val t0 = System.nanoTime()
    port.embed(List(text), InputType.Query) match {
      case Left(f) =>
        out("query failed: " + f.describe)
        ExitCode.Failed
      case Right(r) =>
        val t1 = System.nanoTime()
        val hits = stores.vectors.query(index, r.vectors.head, topK, None)
        val t2 = System.nanoTime()
        val builder = new SemanticContextBuilder(stores.objects, cfg.rag.semanticContext.maxChars)
        val ctx = builder.build(hits.map(h => SemanticHit.from(h, 1.0 - h.distance.toDouble)))
        val t3 = System.nanoTime()
        out(
          "query: index=" + index + " topK=" + topK + " hits=" + hits.size + " model=" +
            cfg.embedding.modelVersion + " tokens=" + r.tokens
        )
        out(
          "latencyMs: embed=" + millis(t1 - t0) + " search=" + millis(t2 - t1) + " context=" +
            millis(t3 - t2) + " total=" + millis(t3 - t0)
        )
        out(if (flags.contains("--json")) ujson.write(ctx.toJson, indent = 2) else ctx.render)
        ExitCode.Ok
    }
  }

  // ------------------------------------------------------------------ record-fixture

  private def recordFixture(
      opts: Map[String, String],
      cfg: ScholarChainConfig,
      port: CountingPort,
      out: String => Unit
  ): Int = {
    val dir =
      Paths.get(opts.getOrElse("--fixture-dir", DefaultFixtureDir)).toAbsolutePath.normalize()
    val target = opts
      .get("--out")
      .map(p => Paths.get(p).toAbsolutePath.normalize())
      .getOrElse(dir.resolve(DefaultVectorsFile))
    // refuse before any embedding call, so a refusal costs no tokens
    if (Files.exists(target)) {
      out(
        "refused: " + target + " already exists. The recorded vectors are never overwritten. " +
          "To record again, move or delete that file yourself."
      )
      return ExitCode.Failed
    }
    val unitsBytes = Files.readAllBytes(dir.resolve("units.jsonl"))
    val expectBytes = Files.readAllBytes(dir.resolve("expectations.json"))
    val lines = new String(unitsBytes, java.nio.charset.StandardCharsets.UTF_8).linesIterator
      .filter(_.trim.nonEmpty)
      .toList
    val recs = lines.map(l => SemanticUnit.parseRecord(l))
    val rendered = recs.map(r => r -> Templates.renderer(r))
    val refused = rendered.collect { case (r, Left(why)) => r.unit.documentType + ": " + why }
    if (refused.nonEmpty) {
      out(
        "failed: " + refused.size + " fixture unit(s) did not render: " + refused.distinct
          .take(3)
          .mkString("; ")
      )
      return ExitCode.Failed
    }
    val expect = ujson.read(new String(expectBytes, java.nio.charset.StandardCharsets.UTF_8)).obj
    val queries = expect("queries").arr.toList.map(_.obj).map(q => q("id").str -> q("query").str)

    val texts = rendered.collect { case (_, Right(r)) => r.text }
    val model = cfg.embedding.modelVersion
    def embedAll(
        ts: List[String],
        t: InputType
    ): Either[EmbeddingFailure, (List[IndexedSeq[Float]], Long)] = {
      var tokens = 0L
      val vecs = scala.collection.mutable.ListBuffer.empty[IndexedSeq[Float]]
      val it = ts.grouped(cfg.embedding.batchSize)
      var failure: Option[EmbeddingFailure] = None
      while (failure.isEmpty && it.hasNext) {
        port.embed(it.next(), t) match {
          case Left(f)                             => failure = Some(f)
          case Right(r) if r.modelVersion != model =>
            failure = Some(EmbeddingFailure.Permanent(None, r.attempts, "model version differs"))
          case Right(r) => vecs ++= r.vectors; tokens += r.tokens
        }
      }
      failure.map(Left(_)).getOrElse(Right((vecs.toList, tokens)))
    }
    val result = for {
      d <- embedAll(texts, InputType.Document)
      q <- embedAll(queries.map(_._2), InputType.Query)
    } yield (d, q)
    result match {
      case Left(f) =>
        out("failed: embedding call failed: " + f.describe + ". No file was written.")
        ExitCode.Failed
      case Right(((docVecs, docTokens), (queryVecs, queryTokens))) =>
        val units = rendered.zip(docVecs).map {
          case ((rec, Right(r)), v) =>
            FixtureUnitVector(
              rec.unit.vectorKey,
              VectorIndexNames.forDocumentType(rec.unit.documentType, cfg.storage.vectorIndexes),
              r.templateVersion,
              ContentHash.sha256(r.text.getBytes(java.nio.charset.StandardCharsets.UTF_8)),
              v
            )
          case _ => throw new IllegalStateException("unreachable: every unit rendered")
        }
        val file = FixtureVectors(
          model,
          cfg.embedding.dimension,
          ContentHash.sha256(unitsBytes),
          ContentHash.sha256(expectBytes),
          docTokens,
          queryTokens,
          units,
          queries.map(_._1).zip(queryVecs).map { case (id, v) => FixtureQueryVector(id, v) }
        )
        try {
          Files.createDirectories(target.getParent)
          Files.write(target, file.toBytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
        } catch {
          case _: FileAlreadyExistsException =>
            out(
              "refused: " + target + " already exists. The recorded vectors are never overwritten."
            )
            return ExitCode.Failed
        }
        out("fixture vectors recorded")
        out("file: " + target)
        out("modelVersion: " + model)
        out(
          "units: " + units.size + " queries: " + file.queries.size + " dimension: " + file.dimension
        )
        out("unitsSha256: " + file.unitsSha256)
        out("expectationsSha256: " + file.expectationsSha256)
        out(
          "tokens: documents=" + docTokens + " queries=" + queryTokens + " total=" + file.totalTokens
        )
        out("voyageCalls=" + port.calls.get + " retries=" + port.retries.get)
        ExitCode.Ok
    }
  }
}
