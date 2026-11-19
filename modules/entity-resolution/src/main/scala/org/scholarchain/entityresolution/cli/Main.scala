package org.scholarchain.entityresolution.cli

import java.nio.file.{Files, Path, Paths}

import org.scholarchain.core._
import org.scholarchain.entityresolution.adjudication._
import org.scholarchain.entityresolution.config.ErSettings
import org.scholarchain.entityresolution.evaluation.{Corrections, Evaluation}
import org.scholarchain.entityresolution.exact.ExactLinks
import org.scholarchain.entityresolution.io.{Chain, JsonLines, OutputGuard}
import org.scholarchain.entityresolution.load.{Details, Tables}
import org.scholarchain.entityresolution.model._
import org.scholarchain.entityresolution.policy.{Policy, PolicyFile}
import org.scholarchain.entityresolution.queue.ReviewQueue
import org.scholarchain.entityresolution.resolve.{Decider, ResolveOptions, Resolver, UnresolvedBand}
import org.scholarchain.entityresolution.scoring.Scorer

/** The one command line of the module: `resolve`, `queue`, `adjudicate` and `evaluate`. Exit code 0
  * on success, 1 on a failed run, 2 on refused options.
  */
object Main {

  final class Refused(val reasons: List[String]) extends RuntimeException(reasons.mkString("; "))

  /** `--name value` options and `--flag` switches. */
  final case class Args(values: Map[String, String], flags: Set[String]) {
    def get(k: String): Option[String] = values.get(k)
    def path(k: String): Option[Path] = values.get(k).map(Paths.get(_))
    def flag(k: String): Boolean = flags.contains(k)
  }

  private val Switches = Set("dry-run")

  def parse(args: List[String]): Args = {
    var vals = Map.empty[String, String]
    var flags = Set.empty[String]
    var rest = args
    while (rest.nonEmpty) {
      rest match {
        case k :: tail if k.startsWith("--") && Switches.contains(k.drop(2)) =>
          flags += k.drop(2); rest = tail
        case k :: v :: tail if k.startsWith("--") =>
          vals += (k.drop(2) -> v); rest = tail
        case other :: _ => throw new Refused(List("unexpected argument: " + other))
        case Nil        => ()
      }
    }
    Args(vals, flags)
  }

  def main(argv: Array[String]): Unit = {
    val code =
      try run(argv.toList, sys.env)
      catch {
        case r: Refused =>
          Console.err.println("refused:\n  " + r.reasons.mkString("\n  "))
          2
      }
    if (code != 0) sys.exit(code)
  }

  private def repoRoot(): Path =
    OutputGuard.repoRoot(Paths.get("")).getOrElse(Paths.get("").toAbsolutePath)

  private def erDir(): Path = repoRoot().resolve("modules").resolve("entity-resolution")

  def run(argv: List[String], env: Map[String, String]): Int =
    argv match {
      case Nil =>
        throw new Refused(List("a subcommand is needed: resolve, queue, adjudicate, evaluate"))
      case cmd :: rest =>
        val args = parse(rest)
        val settings = ErSettings.fromEnv(env).fold(e => throw new Refused(e), identity)
        // the policy file is named by the configured policy version; `resolve` still fails closed
        // when the file's version or thresholds differ from the configuration
        val policy =
          try Policy.loadResource(Policy.resourceFor(settings.policyVersion))
          catch {
            case e @ (_: IllegalStateException | _: IllegalArgumentException) =>
              throw new Refused(List(e.getMessage))
          }
        cmd match {
          case "resolve"    => resolve(args, settings, policy)
          case "queue"      => queue(args, settings, policy)
          case "adjudicate" => adjudicate(args, settings, policy, env)
          case "evaluate"   => evaluate(args, policy)
          case other        => throw new Refused(List("unknown subcommand: " + other))
        }
    }

  /** The chain from `--chain-root`, with any `--j01` ... `--j07` override (comma separated for j01
    * and j02).
    */
  def chainOf(a: Args): Chain = {
    val base = a
      .path("chain-root")
      .map(r => Chain.discover(r).fold(e => throw new Refused(List(e)), identity))
    def one(k: String, b: Option[Path]): Option[Path] = a.path(k).orElse(b)
    def many(k: String, b: List[Path]): List[Path] =
      a.get(k).map(_.split(",").toList.filter(_.nonEmpty).map(Paths.get(_))).getOrElse(b)
    val c = Chain(
      many("j01", base.map(_.j01).getOrElse(Nil)),
      many("j02", base.map(_.j02).getOrElse(Nil)),
      one("j04", base.flatMap(_.j04)),
      one("j05", base.flatMap(_.j05)),
      one("j06", base.flatMap(_.j06)),
      one("j07", base.flatMap(_.j07))
    )
    if (c.j01.isEmpty && c.j02.isEmpty)
      throw new Refused(List("no J01 or J02 output: give --chain-root or --j01 / --j02"))
    c
  }

  private def resolve(a: Args, s: ErSettings, p: PolicyFile): Int = {
    val chain = chainOf(a)
    // P5-21: a named cache that is missing is refused (exit 2) before anything is written
    val cache = a.path("adjudications")
    cache.filterNot(Files.exists(_)).foreach { m =>
      throw new Refused(List("--adjudications file does not exist: " + m))
    }
    // P5-20: the run ID covers the cache, so a run with a cache is not a run without one
    val runId =
      a.get("run-id")
        .getOrElse(Resolver.deriveRunId(chain, p.policyVersion, s.promptVersion, cache))
    val out = a
      .path("out")
      .getOrElse(
        erDir()
          .resolve("target")
          .resolve("resolve")
          .resolve(p.policyVersion)
          .resolve("run=" + HadoopRun.segment(runId))
      )
    val opts = ResolveOptions(chain, out, Some(runId), cache)
    Resolver.run(opts, s, p) match {
      case Left(errs) =>
        Console.err.println("resolve failed:\n  " + errs.mkString("\n  "))
        1
      case Right(r) =>
        println("policy " + p.policyVersion + " run " + runId)
        println("output " + r.outDir)
        println(ujson.write(r.summary("unresolvedRate"), indent = 2))
        println("summary " + r.outDir.resolve("summary.json"))
        0
    }
  }

  private def queue(a: Args, s: ErSettings, p: PolicyFile): Int = {
    val chain = chainOf(a)
    val csv = a
      .path("out")
      .getOrElse(erDir().resolve("gold").resolve(p.reviewQueue.name + ".csv"))
    ReviewQueue.generate(chain, s, p, csv) match {
      case Left(errs) =>
        Console.err.println("queue failed:\n  " + errs.mkString("\n  "))
        1
      case Right(r) =>
        println("rows " + r.rows)
        r.stratumCounts.foreach { case (n, q, t, av) =>
          println("  " + n + ": quota " + q + ", selected " + t + ", available " + av)
        }
        println("wrote " + r.csv + " and " + r.md)
        r.features.foreach(f => println("wrote " + f + " (features, read only by evaluate)"))
        0
    }
  }

  /** The default cache file name, named for the policy version: `er-policy-v1` gives
    * `adjudications-v1.jsonl`, `er-policy-v2` gives `adjudications-v2.jsonl` (E10).
    */
  def defaultCacheName(policyVersion: String): String =
    "adjudications-" + policyVersion.stripPrefix("er-policy-") + ".jsonl"

  /** The default files of `evaluate` below `erDir`, named for the policy (P5-8): the human labels
    * (`review-queue-vN` read as `labels-vN`), the queue, and the features file next to the queue.
    * `--labels`, `--queue` and `--features` override.
    */
  def evaluatePaths(a: Args, p: PolicyFile, erDir: Path): (Path, Path, Option[Path]) = {
    val labelsName = p.reviewQueue.name.replace("review-queue", "labels")
    val labels = a.path("labels").getOrElse(erDir.resolve("gold").resolve(labelsName + ".csv"))
    val queue =
      a.path("queue").getOrElse(erDir.resolve("gold").resolve(p.reviewQueue.name + ".csv"))
    (labels, queue, a.path("features").orElse(Some(ReviewQueue.featuresPathOf(queue))))
  }

  /** P5-17: the corrections file, named for the policy like the labels (`labels-v2.csv` gives
    * `label-corrections-v2.csv`). `--corrections` overrides. The bool says whether it was named
    * explicitly (an explicit file that is missing is refused; a missing default is zero
    * corrections).
    */
  def correctionsPath(a: Args, p: PolicyFile, erDir: Path): (Path, Boolean) = {
    val name = p.reviewQueue.name.replace("review-queue", "label-corrections")
    a.path("corrections")
      .map(_ -> true)
      .getOrElse(erDir.resolve("gold").resolve(name + ".csv") -> false)
  }

  /** The adjudication cache that `evaluate` reads for the LLM-path report: `--adjudications`, else
    * the cache named for the policy when it exists.
    */
  def evaluateCache(a: Args, p: PolicyFile, erDir: Path): Option[Path] =
    a.path("adjudications")
      .orElse(Some(erDir.resolve("adjudications").resolve(defaultCacheName(p.policyVersion))))
      .filter(Files.exists(_))

  /** The pairs `adjudicate` would send: the unresolved band (see `UnresolvedBand`), the bounded
    * selection from it, and the model input of each selected pair. `detailsMissing` counts the
    * selected pairs whose details could not be loaded (they are not dropped silently).
    */
  final case class BandPlan(
      items: List[Prepared],
      bandCount: Long,
      priorityInBand: Long,
      selected: Int,
      bandByKind: scala.collection.Map[String, Int],
      priorityByKind: scala.collection.Map[String, Int],
      detailsMissing: Int
  )

  def planBand(chain: Chain, s: ErSettings, p: PolicyFile, queuePath: Path, max: Int): BandPlan = {
    val counters = new Counters
    val mentions = Tables.loadMentions(chain.mentionDirs, counters)
    val exact = ExactLinks.loadChain(chain, mentions, p, s.maxFamilyNameKeysPerIdGroup, counters)
    val teams = Tables.loadTeams(chain.teams, exact.multiWorkMembers, counters)
    val decider = new Decider(new Scorer(p), mentions, exact, teams, None, counters)
    val priorityIds = ReviewQueue.readCandidateIds(queuePath)
    val selector = new BandSelector(max, priorityIds)
    val bandByKind = scala.collection.mutable.TreeMap.empty[String, Int]
    val priorityByKind = scala.collection.mutable.TreeMap.empty[String, Int]
    UnresolvedBand.foreach(chain, decider) { c =>
      selector.offer(c)
      val k = PairKind.of(c.leftId).map(_.label).getOrElse("unknown")
      bandByKind.update(k, bandByKind.getOrElse(k, 0) + 1)
      if (priorityIds.contains(c.candidateId))
        priorityByKind.update(k, priorityByKind.getOrElse(k, 0) + 1)
    }
    val chosen = selector.selected
    val details =
      Details.load(chain, chosen.flatMap(c => List(c.leftId, c.rightId)).toSet, mentions)
    val items = chosen.flatMap(c => Prepared.of(details, c))
    BandPlan(
      items,
      selector.bandCount,
      selector.priorityInBand,
      chosen.size,
      bandByKind,
      priorityByKind,
      chosen.size - items.size
    )
  }

  /** The dry run's cache hits: candidate ID to cache key, for the pairs whose key is in the cache.
    */
  def dryRunHits(
      items: List[Prepared],
      cache: AdjudicationCache,
      cfg: AdjConfig
  ): Map[String, String] =
    items.flatMap { i =>
      val key = i.key(cfg.promptVersion, cfg.model, cfg.policyVersion)
      cache.get(key).map(_ => i.candidate.candidateId -> key)
    }.toMap

  /** P5-21 finding 4: `--max` is parsed safely and never exceeds the configured
    * `entityResolution.maxAdjudicationsPerRun`. A value that is not a positive whole number is a
    * refusal (exit 2). A value above the configured bound is clamped to it, and the clamp is
    * printed. Without `--max` the configured value is used.
    */
  def effectiveMax(a: Args, s: ErSettings): Int =
    a.get("max") match {
      case None      => s.maxAdjudicationsPerRun
      case Some(raw) =>
        val n = raw.trim.toIntOption.filter(_ > 0).getOrElse {
          throw new Refused(List("--max must be a positive whole number, got '" + raw + "'"))
        }
        if (n > s.maxAdjudicationsPerRun) {
          println(
            "--max " + n + " exceeds the configured maxAdjudicationsPerRun " +
              s.maxAdjudicationsPerRun + ": clamped to " + s.maxAdjudicationsPerRun
          )
          s.maxAdjudicationsPerRun
        } else n
    }

  private def adjudicate(a: Args, s: ErSettings, p: PolicyFile, env: Map[String, String]): Int = {
    Policy.verify(p, s).left.foreach(e => throw new Refused(e))
    val chain = chainOf(a)
    val cachePath =
      a.path("cache")
        .getOrElse(erDir().resolve("adjudications").resolve(defaultCacheName(p.policyVersion)))
    val queuePath =
      a.path("queue").getOrElse(erDir().resolve("gold").resolve(p.reviewQueue.name + ".csv"))
    val max = effectiveMax(a, s)
    val plan = planBand(chain, s, p, queuePath, max)
    val items = plan.items
    println(
      "unresolved-band candidates " + plan.bandCount + " (review-queue pairs among them " +
        plan.priorityInBand + "); selected " + plan.selected + " of at most " + max
    )
    println(
      "band by kind " + plan.bandByKind.mkString(
        ", "
      ) + "; review-queue pairs in the band by kind " +
        plan.priorityByKind.mkString(", ")
    )
    println("pairs with complete inputs: " + items.size)
    if (plan.detailsMissing > 0)
      println("adjudication.details_missing: " + plan.detailsMissing)
    val cfg = AdjConfig(
      s.adjudicationModel,
      s.adjudicationEffort,
      s.promptVersion,
      p.policyVersion,
      max,
      s.maxTokensPerRun,
      s.maxOutputTokens,
      p.adjudication.pricingUsdPerMillionTokens.get(s.adjudicationModel)
    )
    val prompt = PromptFile.load(s.promptVersion)
    if (a.flag("dry-run")) {
      val cache = new AdjudicationCache(cachePath)
      val hit = dryRunHits(items, cache, cfg)
      val misses = items.size - hit.size
      val est = items.map(i => (prompt.length + i.input.canonical.length) / 3L).sum
      // the worst case the real run's token bound uses: chars/3 plus the output limit for each call
      val worst = items
        .filterNot(i => hit.contains(i.candidate.candidateId))
        .map(i => (prompt.length + i.input.canonical.length) / 3L + cfg.maxOutputTokens)
        .sum
      println(
        "dry run: no call is made. cache hits " + (items.size - misses) + ", calls needed " + misses
      )
      println(
        "estimated input tokens (all pairs, chars/3) " + est + ", prompt " + s.promptVersion + " model " + cfg.model
      )
      println(
        "worst-case tokens for the calls needed (chars/3 plus " + cfg.maxOutputTokens +
          " output each) " + worst + " against the bound " + cfg.maxTokens
      )
      0
    } else
      AnthropicAdjudicationClient.fromEnvironment(env) match {
        case Left(e) =>
          Console.err.println(e)
          1
        case Right(client) =>
          val cache = new AdjudicationCache(cachePath)
          val rep = new Adjudicator(client, cache, cfg, prompt).run(items)
          println(
            "selected " + rep.selected + ", cache hits " + rep.cacheHits + ", calls " + rep.calls + ", errors " + rep.errors
          )
          println(
            "accept " + rep.accept + ", reject " + rep.reject + ", abstain " + rep.abstain + ", invalid " + rep.invalid
          )
          println(
            "skipped by call bound " + rep.skippedCallBound + ", by token bound " + rep.skippedTokenBound
          )
          println(
            "tokens in " + rep.inputTokens + ", out " + rep.outputTokens + ", dollars " + rep.dollars
              .map("%.4f".format(_))
              .getOrElse("unknown (no rate for the model)")
          )
          println("cache " + cachePath + " now holds " + cache.size + " entries")
          if (rep.errors > 0) 1 else 0
      }
  }

  private def evaluate(a: Args, p: PolicyFile): Int = {
    val resolveOut =
      a.path("resolve-out").getOrElse(throw new Refused(List("--resolve-out is needed")))
    // the queue, labels and features of the configured policy, unless named: v1 gives
    // review-queue-v1.csv and labels-v1.csv, v2 gives review-queue-v2.csv, labels-v2.csv and
    // review-queue-v2-features.csv (P5-8: only this command reads the features)
    val (labels, queue, features) = evaluatePaths(a, p, erDir())
    val out = a.path("out").getOrElse(resolveOut.resolve("evaluation"))
    OutputGuard.check(out).left.foreach(e => throw new Refused(List(e)))
    // P5-21 finding 10: raw results are never overwritten, as for `resolve`
    if (Evaluation.hasEntries(out)) throw new Refused(List(Evaluation.notEmptyMessage(out)))
    if (!Files.exists(labels)) throw new Refused(List("no labels file: " + labels))
    val chain = a.path("chain-root").map(_ => chainOf(a))
    val sourceOf: String => String =
      chain
        .map { c =>
          val counters = new Counters
          val ms = Tables.loadMentions(c.mentionDirs, counters)
          val ws = Tables.loadWorks(c.workDirs, counters)
          (id: String) =>
            ms.get(id).map(_.source.wire).orElse(ws.get(id).map(_.source.wire)).getOrElse("")
        }
        .getOrElse((_: String) => "")
    // P5-17: validate the corrections before anything is written; a bad file is refused (exit 2)
    val (corrPath, explicit) = correctionsPath(a, p, erDir())
    if (explicit && !Files.exists(corrPath))
      throw new Refused(List("no corrections file: " + corrPath))
    if (Files.exists(corrPath))
      Evaluation.readLabels(labels).foreach { frozen =>
        Corrections.read(corrPath, frozen).left.foreach(e => throw new Refused(e))
      }
    Evaluation.run(
      resolveOut,
      labels,
      queue,
      out,
      chain,
      sourceOf,
      features,
      Some(corrPath),
      evaluateCache(a, p, erDir())
    ) match {
      case Left(errs) =>
        Console.err.println("evaluate failed:\n  " + errs.mkString("\n  "))
        1
      case Right(json) =>
        println(ujson.write(json("resolution"), indent = 2))
        println("wrote " + out)
        0
    }
  }
}

/** The directory segment of a run ID (`sc-run-v1-<hex>`), as core defines it. */
object HadoopRun {
  def segment(runId: String): String = HadoopConfig.runSegment(runId)
}
