package org.scholarchain.rag

import org.scholarchain.core.{ConfigLoader, ScholarChainConfig, VerificationStatus}
import org.scholarchain.storage.{
  BackedVectorStore,
  RetryPolicy,
  TableEvidenceBundles,
  TableQuerySessions,
  TableSchemas,
  VectorIndexNames,
  VectorValidator
}
import org.scholarchain.storage.fake.{
  FileGraph,
  FileItemTable,
  FileObjectStore,
  FileVectorBackend,
  InMemoryItemTable,
  UriFileSource
}

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths, StandardOpenOption}
import scala.util.control.NonFatal

/** The runtime command line (phase-09 Q14, K8, D18). It is the human's tool: `ask` and
  * `record-benchmark` call the model, and `ask` also calls Voyage. No agent and no test runs them.
  *
  * {{{
  * AskMain ask --question <q> [--fake <graph dir>] [--vectors <dir>] [--audit <dir>] [--prompts <dir>]
  * AskMain record-benchmark --out <file> [--questions <file>] [--prompts <dir>]
  *                          [--price-in <usd per million>] [--price-out <usd per million>]
  * AskMain replay-benchmark --in <file> [--questions <file>] [--prompts <dir>]
  * }}}
  *
  * `ask` answers one question on the r4 run. The graph, the tables and the objects come from
  * `--fake` (default `modules/storage/target/w3-fake-r1`, the Phase 7 repair rerun), opened through
  * `FileGraph` read only. The vectors and the semantic text come from `--vectors` (default
  * `modules/rag/target/w3-store`, the Phase 8 wave 3 store), read only. The audit record goes to
  * `--audit` (default `modules/rag/target/ask-audit`). It embeds the question with Voyage, so it
  * needs `ANTHROPIC_API_KEY` and `VOYAGE_API_KEY`. FileGraph is opened WITHOUT the graph timeout
  * (D18): it streams a 2 GB CSV export per call, which cannot meet a Neptune query budget; the
  * output says so and reports the latency of each stage.
  *
  * `record-benchmark` runs the 52 questions of `benchmark-v1` on the fixture fakes (no Voyage call:
  * the semantic stage uses the recorded Phase 8 query vectors) and writes the model's planner and
  * synthesis replies, with tokens and latency, to `--out`. It refuses to overwrite a file. It needs
  * only `ANTHROPIC_API_KEY`.
  *
  * `replay-benchmark` replays such a file through a fake model: no network, no key. It refuses a
  * recording whose prompt version, schema sha256 or input hash differs from the current ones.
  *
  * The keys: `ANTHROPIC_API_KEY` is read only by the SDK, from the process environment. Here only
  * whether it is set is checked, in the injected environment map. `VOYAGE_API_KEY` is read from the
  * map and passed to the Voyage port, as `EmbedMain` does. Neither is printed, logged or stored.
  */
object AskMain {

  val AnthropicKey: String = AnthropicLlm.KeyVariable
  val VoyageKey: String = EmbedMain.KeyVariable

  val DefaultGraphDir = "modules/storage/target/w3-fake-r1"
  val DefaultVectorsDir = "modules/rag/target/w3-store"
  val DefaultAuditDir = "modules/rag/target/ask-audit"

  object ExitCode {
    val Ok = 0
    val Failed = 1
    val Usage = 2
  }

  val UsageText: List[String] = List(
    "usage: AskMain ask --question <q> [--fake <graph dir>] [--vectors <dir>] [--audit <dir>] [--prompts <dir>]",
    "       AskMain record-benchmark --out <file> [--questions <file>] [--prompts <dir>] [--price-in <usd/Mtok>] [--price-out <usd/Mtok>]",
    "       AskMain replay-benchmark --in <file> [--questions <file>] [--prompts <dir>]",
    "exit codes: 0 done (an abstention is an answer, not a failure; a replay found no refused request " +
      "and every graph-layer question passed); " +
      "1 failure (a model call failed, a replay request was refused, a graph-layer question failed, " +
      "the graph holds no run, or an unexpected error); " +
      "2 usage, configuration or key problem, or a file that must not be overwritten"
  )

  /** The placeholders of storage's fake environment, WITHOUT the model ID (so `claude-haiku-5-5`
    * from the defaults applies, not `fake-synthesis-model`) and without the embedding settings
    * (phase-08 D12). A real `SCHOLARCHAIN_*` variable wins over a placeholder.
    */
  val Placeholders: Map[String, String] =
    EmbedMain.Placeholders - "SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID"

  private val SecretVariables: Set[String] = Set(AnthropicKey, VoyageKey)

  /** The configuration. The secret variables never reach the loader. */
  def configFor(environment: Map[String, String]): Either[List[String], ScholarChainConfig] =
    ConfigLoader.load(
      Placeholders ++ environment
        .filterNot(e => SecretVariables.contains(e._1))
        .filter(_._1.startsWith("SCHOLARCHAIN_"))
    )

  type LlmFactory = (ScholarChainConfig, Map[String, String]) => Either[String, LlmPort]
  type EmbedderFactory = (ScholarChainConfig, String) => org.scholarchain.storage.EmbeddingPort

  /** The real model client for the configured provider. `anthropic` reads the key from the
    * environment (checked here, never printed); `bedrock` uses the AWS credential chain.
    */
  val realLlm: LlmFactory = (cfg, env) =>
    cfg.llm.provider match {
      case org.scholarchain.core.LlmProvider.AnthropicLlm => AnthropicLlm.fromEnvironment(env)
      case org.scholarchain.core.LlmProvider.BedrockLlm   =>
        try Right(BedrockLlm.port(cfg.storage.region))
        catch {
          case NonFatal(e) => Left("cannot build the Bedrock client: " + e.getClass.getSimpleName)
        }
    }

  val voyage: EmbedderFactory = (cfg, key) => VoyageEmbeddingPort(cfg, key)

  def main(args: Array[String]): Unit = {
    val code = run(args.toList, sys.env, s => println(s))
    println("exit code: " + code)
    if (code != 0) sys.exit(code)
  }

  private final class Usage(msg: String) extends RuntimeException(msg)

  private val Valued: Map[String, Set[String]] = Map(
    "ask" -> Set("--question", "--fake", "--vectors", "--audit", "--prompts"),
    "record-benchmark" -> Set("--out", "--questions", "--prompts", "--price-in", "--price-out"),
    "replay-benchmark" -> Set("--in", "--questions", "--prompts")
  )

  private def parse(cmd: String, args: List[String]): Map[String, String] = {
    var opts = Map.empty[String, String]
    var r = args
    while (r.nonEmpty) {
      r match {
        case o :: v :: tail if Valued(cmd).contains(o) =>
          if (opts.contains(o)) throw new Usage(o + " given twice")
          opts += (o -> v); r = tail
        case other :: _ => throw new Usage("unknown or incomplete option " + other)
        case Nil        => ()
      }
    }
    opts
  }

  /** Runs one command and returns the exit code. `out` receives every line. The factories are the
    * seams for tests: no test reaches the network.
    */
  def run(
      args: List[String],
      environment: Map[String, String],
      out: String => Unit,
      llmFactory: LlmFactory = realLlm,
      embedderFactory: EmbedderFactory = voyage,
      root: Path = BenchmarkWorld.repoRoot()
  ): Int =
    try {
      val cmd = args.headOption.getOrElse(throw new Usage("missing command"))
      if (!Valued.contains(cmd))
        throw new Usage("unknown command " + cmd + ": " + Valued.keys.toList.sorted.mkString(", "))
      val opts = parse(cmd, args.tail)
      def present(k: String): Boolean = environment.get(k).exists(_.nonEmpty)
      val needed =
        cmd match {
          case "ask"              => List(AnthropicKey, VoyageKey)
          case "record-benchmark" => List(AnthropicKey)
          case _                  => Nil
        }
      needed.filterNot(present).foreach { k =>
        out("error: " + k + " is not set. It is read only from the environment, and never printed.")
      }
      if (needed.exists(!present(_))) ExitCode.Usage
      else {
        val cfg = configFor(environment) match {
          case Right(c) => c
          case Left(es) => throw new Usage("configuration: " + es.mkString("; "))
        }
        val assets = loadAssets(opts, root)
        cmd match {
          case "ask" => ask(opts, cfg, assets, environment, out, llmFactory, embedderFactory, root)
          case "record-benchmark" => record(opts, cfg, assets, environment, out, llmFactory, root)
          case _                  => replay(opts, cfg, assets, out, root)
        }
      }
    } catch {
      case u: Usage =>
        out("error: " + u.getMessage)
        UsageText.foreach(out)
        ExitCode.Usage
      case e: NoServedRun =>
        out("failed: " + e.getMessage)
        ExitCode.Failed
      case NonFatal(e) =>
        out("failed: " + e.getClass.getSimpleName)
        ExitCode.Failed
    }

  private def loadAssets(opts: Map[String, String], root: Path): PromptAssets = {
    val dir = opts
      .get("--prompts")
      .map(Paths.get(_).toAbsolutePath.normalize())
      .orElse(PromptAssets.find(root))
      .getOrElse(throw new Usage("the prompts directory was not found; pass --prompts <dir>"))
    try PromptAssets.load(dir)
    catch { case e: IllegalStateException => throw new Usage(e.getMessage) }
  }

  // ------------------------------------------------------------------------------ printing

  private def counts(r: RuntimeResult): String = {
    val by = r.claims.groupBy(_._1.status).map { case (k, v) => k -> v.size }
    VerificationStatus.values
      .map(s => s.wire + "=" + by.getOrElse(s, 0))
      .mkString(" ")
  }

  /** The lines of one question: tokens per call, latency per stage, verification statuses and the
    * answer. No key and no thinking text exist in a result, so none can be printed.
    */
  def describe(
      label: String,
      question: String,
      r: RuntimeResult,
      price: Option[(Double, Double)]
  ): List[String] = {
    val (tin, tout) = r.tokens
    val head = List(
      "[" + label + "] " + question,
      "  plans: " + (if (r.plans.isEmpty) "none"
                     else
                       r.plans
                         .map(p =>
                           p.operation.wire + "(" + p.parameters.getOrElse("windows", "") + ")"
                         )
                         .mkString(", ")),
      "  resolved: " + r.audit.json("resolvedResearcherIds").arr.map(_.str).mkString(", ")
    )
    val calls = r.calls.map(c =>
      "  call " + c.stage + " attempt " + (c.attempt + 1) + ": in=" + c.inputTokens + " out=" +
        c.outputTokens + " stop=" + c.stopReason + " " + c.latencyMs + "ms " + c.outcome
    )
    val cost = price.map { case (pi, po) =>
      "  cost: $" + BigDecimal((tin * pi + tout * po) / 1000000.0)
        .setScale(6, BigDecimal.RoundingMode.HALF_UP)
    }
    val latency =
      "  latencyMs: " + r.latenciesMs.map { case (k, v) => k + "=" + v }.mkString(" ")
    val semantic = r.semanticSkipped.map(s => "  semantic: " + s)
    val verification =
      "  verification: " + counts(r) + " answerStatus=" +
        r.response.answerStatus.map(_.wire).getOrElse("none")
    val reasons = r.claims.map { case (c, v) =>
      "    claim " + c.claimType.wire + " " + c.status.wire + " (" + v.reason + ")"
    }
    val abst = r.response.abstention.toList.flatMap { a =>
      ("  abstention: " + a.reason.wire) :: a.candidates.map(c =>
        "    candidate " + c.researcherId + " " + c.displayName + " resolved=" + c.resolved +
          c.matchPath.map(" matchPath=" + _.wire).getOrElse("") +
          " publications=" + c.publicationCount
      )
    }
    val audit = r.auditWrite.map(w => "  audit: " + w.toString)
    head ++ calls ++ cost.toList ++ List(latency) ++ semantic.toList ++ List(
      verification
    ) ++ reasons ++ abst ++
      audit.toList ++ List(
        "  tokens: in=" + tin + " out=" + tout,
        "  answer: " + r.response.answerText.replace("\n", "\n    ")
      )
  }

  private def promptLines(a: PromptAssets): List[String] =
    a.all.map(x => "  " + x.version + " " + x.file + " sha256=" + x.sha256)

  // ------------------------------------------------------------------------------ ask

  private def ask(
      opts: Map[String, String],
      cfg: ScholarChainConfig,
      assets: PromptAssets,
      environment: Map[String, String],
      out: String => Unit,
      llmFactory: LlmFactory,
      embedderFactory: EmbedderFactory,
      root: Path
  ): Int = {
    val question = opts.getOrElse("--question", throw new Usage("--question is required"))
    if (question.trim.isEmpty) throw new Usage("--question is empty")
    def dir(k: String, default: String): Path =
      opts.get(k).map(Paths.get(_)).getOrElse(root.resolve(default)).toAbsolutePath.normalize()
    val graphDir = dir("--fake", DefaultGraphDir)
    val vectorsDir = dir("--vectors", DefaultVectorsDir)
    val auditDir = dir("--audit", DefaultAuditDir)
    if (!Files.isRegularFile(graphDir.resolve("graph").resolve("jobs.jsonl")))
      throw new Usage("no graph under " + graphDir + " (graph/jobs.jsonl is missing)")
    if (!Files.isDirectory(vectorsDir.resolve("vectors")))
      throw new Usage("no vectors under " + vectorsDir + " (vectors/ is missing)")
    val llm = llmFactory(cfg, environment) match {
      case Right(l)  => l
      case Left(why) => throw new Usage(why)
    }
    val files = new UriFileSource(new FileObjectStore(graphDir.resolve("objects")))
    // FileGraph reads its CSV files at query time and never writes unless it loads. No graph
    // timeout (D18): its latency is not Neptune's.
    val graph =
      FileGraph.open(graphDir, cfg.algorithms.bridge.maxPathLength, files, cfg.spark.windows)
    val ix = cfg.storage.vectorIndexes
    val vectors = new BackedVectorStore(
      new FileVectorBackend(vectorsDir),
      VectorIndexNames.all(ix),
      new VectorValidator(cfg.embedding.dimension),
      cfg.storage.batch.s3VectorsPut,
      cfg.storage.batch.getVectors,
      RetryPolicy(cfg.storage.retry),
      _ => false
    )
    val textObjects = new FileObjectStore(vectorsDir.resolve("objects"))
    val key = environment.getOrElse(VoyageKey, "")
    val embedder = embedderFactory(cfg, key)
    Files.createDirectories(auditDir.resolve("tables"))
    val clock = RuntimeClock.system
    val ports = AuditPorts(
      new TableEvidenceBundles(
        FileItemTable.open(
          TableSchemas.EvidenceBundle,
          cfg.storage.batch.dynamoWrite,
          auditDir.resolve("tables")
        )
      ),
      new TableQuerySessions(
        FileItemTable.open(
          TableSchemas.QuerySession,
          cfg.storage.batch.dynamoWrite,
          auditDir.resolve("tables")
        ),
        clock.instant
      )
    )
    val reader = graph.reader
    val runtime = new Runtime(
      RuntimeDeps(
        cfg,
        assets,
        llm,
        reader,
        SemanticRetrieval.forRuntime(cfg, Some(embedder), Some(vectors), Some(textObjects)),
        Some(ports),
        clock
      )
    )
    out(
      "ask: graph=" + graphDir + " (read only, FileGraph, NO graph timeout: a local CSV scan is not Neptune, D18)"
    )
    out("     vectors=" + vectorsDir + " (read only) audit=" + auditDir)
    reader
      .snapshots()
      .foreach(s =>
        out(
          "     run=" + s.runId + " graph=" + s.graphVersion
            .getOrElse("?") + " metrics=" + s.metricVersion.getOrElse("?")
        )
      )
    out(
      "     model: provider=" + cfg.llm.provider.wire + " id=" + cfg.llm.synthesisModelId +
        " plannerEffort=" + cfg.llm.plannerEffort + " synthesisEffort=" + cfg.llm.synthesisEffort +
        " maxOutputTokens=" + cfg.llm.runtimeMaxOutputTokens + " tokenBudget=" + cfg.llm.maxTokensPerQuery
    )
    promptLines(assets).foreach(out)
    val r = runtime.answer(question)
    describe("ask", question, r, None).foreach(out)
    if (r.calls.exists(_.outcome == "failed")) ExitCode.Failed else ExitCode.Ok
  }

  // ------------------------------------------------------------------------------ record

  private def questionsPath(opts: Map[String, String], root: Path): Path =
    opts
      .get("--questions")
      .map(Paths.get(_))
      .getOrElse(root.resolve(BenchmarkWorld.QuestionsFile))
      .toAbsolutePath
      .normalize()

  private def benchRuntime(
      cfg: ScholarChainConfig,
      assets: PromptAssets,
      world: BenchmarkWorld.World,
      llm: LlmPort
  ): Runtime = {
    val ports = AuditPorts(
      new TableEvidenceBundles(new InMemoryItemTable(TableSchemas.EvidenceBundle, 25)),
      new TableQuerySessions(
        new InMemoryItemTable(TableSchemas.QuerySession, 25),
        RuntimeClock.system.instant
      )
    )
    new Runtime(
      RuntimeDeps(
        cfg,
        assets,
        llm,
        world.graph,
        new SemanticRetrieval(
          Some(world.embedder),
          Some(world.vectors),
          Some(world.objects),
          cfg,
          restrictToRun = false
        ),
        Some(ports)
      )
    )
  }

  private def record(
      opts: Map[String, String],
      cfg: ScholarChainConfig,
      assets: PromptAssets,
      environment: Map[String, String],
      out: String => Unit,
      llmFactory: LlmFactory,
      root: Path
  ): Int = {
    val target = Paths
      .get(opts.getOrElse("--out", throw new Usage("--out is required")))
      .toAbsolutePath
      .normalize()
    if (Files.exists(target)) {
      out(
        "refused: " + target + " already exists. A recording is never overwritten. Move or delete it yourself to record again."
      )
      return ExitCode.Usage
    }
    val price = for {
      i <- opts.get("--price-in")
      o <- opts.get("--price-out")
    } yield (i.toDouble, o.toDouble)
    val qPath = questionsPath(opts, root)
    val questions = BenchmarkQuestions.load(qPath)
    val real = llmFactory(cfg, environment) match {
      case Right(l)  => l
      case Left(why) => throw new Usage(why)
    }
    val world = BenchmarkWorld.load(root, cfg)
    Files.createDirectories(target.getParent)
    def append(line: String): Unit =
      Files.write(
        target,
        (line + "\n").getBytes(StandardCharsets.UTF_8),
        StandardOpenOption.CREATE,
        StandardOpenOption.APPEND
      )
    append(
      ujson.write(
        ujson.Obj(
          "kind" -> "header",
          "format" -> Recording.Format,
          "benchmark" -> "benchmark-v1",
          "benchmarkSha256" -> BenchmarkQuestions.sha256(qPath),
          "provider" -> cfg.llm.provider.wire,
          "model" -> cfg.llm.synthesisModelId,
          "plannerEffort" -> cfg.llm.plannerEffort,
          "synthesisEffort" -> cfg.llm.synthesisEffort,
          "prompts" -> ujson.Arr.from(
            assets.all.map(a =>
              ujson.Obj("version" -> a.version, "sha256" -> a.sha256): ujson.Value
            )
          )
        )
      )
    )
    val recorder = new RecordingLlm(real, append, () => System.currentTimeMillis())
    val runtime = benchRuntime(cfg, assets, world, recorder)
    out(
      "record-benchmark: " + questions.size + " questions on the fixture fakes (no Voyage call) -> " + target
    )
    out("     model: provider=" + cfg.llm.provider.wire + " id=" + cfg.llm.synthesisModelId)
    promptLines(assets).foreach(out)
    var failed = 0
    var tin = 0L
    var tout = 0L
    questions.foreach { q =>
      recorder.questionId = q.id
      val r = runtime.answer(q.question)
      describe(q.id, q.question, r, price).foreach(out)
      if (r.calls.exists(_.outcome == "failed")) failed += 1
      tin += r.tokens._1
      tout += r.tokens._2
    }
    out(
      "record-benchmark: done. questions=" + questions.size + " failedCalls=" + failed + " tokens in=" + tin + " out=" + tout +
        price
          .map { case (pi, po) =>
            " cost=$" + BigDecimal((tin * pi + tout * po) / 1000000.0)
              .setScale(6, BigDecimal.RoundingMode.HALF_UP)
          }
          .getOrElse("")
    )
    out(
      "record-benchmark: the replay test reads " + BenchmarkWorld.RecordingFile + ": save or move the file there."
    )
    if (failed > 0) ExitCode.Failed else ExitCode.Ok
  }

  // ------------------------------------------------------------------------------ replay

  /** A model that is never called: the graph layer feeds plans directly. */
  object NoModel extends LlmPort {
    def complete(request: LlmRequest): Either[LlmFailure, LlmReply] =
      Left(LlmFailure.Api(None, "NoModel"))
  }

  private def replay(
      opts: Map[String, String],
      cfg: ScholarChainConfig,
      assets: PromptAssets,
      out: String => Unit,
      root: Path
  ): Int = {
    val in = Paths
      .get(opts.getOrElse("--in", throw new Usage("--in is required")))
      .toAbsolutePath
      .normalize()
    if (!Files.isRegularFile(in)) throw new Usage("no recording at " + in)
    val (_, calls) =
      Recording.parse(new String(Files.readAllBytes(in), StandardCharsets.UTF_8).linesIterator)
    val questions = BenchmarkQuestions.load(questionsPath(opts, root))
    val world = BenchmarkWorld.load(root, cfg)
    val graphRuntime = benchRuntime(cfg, assets, world, NoModel)
    val graphResults = questions.map(GraphLayer.evaluate(_, graphRuntime))
    BenchmarkSummary.graph(graphResults).foreach(out)
    val replayLlm = new ReplayLlm(calls)
    val runtime = benchRuntime(cfg, assets, world, replayLlm)
    val modelResults = questions.map { q =>
      val m = ModelLayer.evaluate(q, runtime)
      describe(q.id, q.question, m.result, None).foreach(out)
      m
    }
    BenchmarkSummary.model(modelResults).foreach(out)
    if (modelResults.exists(_.replayRefused) || graphResults.exists(!_.passed)) ExitCode.Failed
    else ExitCode.Ok
  }
}
