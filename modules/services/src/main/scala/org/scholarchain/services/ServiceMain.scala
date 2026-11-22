package org.scholarchain.services

import org.scholarchain.core.{ConfigLoader, ScholarChainConfig}
import org.scholarchain.rag.{BenchmarkWorld, PromptAssets}

import java.nio.file.{Path, Paths}
import java.util.concurrent.CountDownLatch

/** The service process (Phase 10). Settings come from versioned configuration and `SCHOLARCHAIN_*`
  * environment variables (`services.*`, the port, bind address, auth mode, limits and timeouts);
  * the command line only chooses what to run and where the local stores are.
  *
  * {{{
  * ServiceMain [--groups query,evidence,graph] --store fixture|file|aws
  *             [--prompts DIR] [--root DIR]
  *             [--fake GRAPH_DIR --vectors DIR --audit DIR]        (file store)
  * }}}
  *
  *   - `--groups`: the route groups to run, any subset (default all three). A route of a group that
  *     is not running is `404 NOT_FOUND`. `/healthz`, `/readyz` and `/metrics` are always on.
  *   - `--store fixture`: the benchmark world with in-memory tables and the recorded model. Needs
  *     `services.auth.mode=local` on a loopback bind address. `--root` is the repository (default:
  *     the nearest directory with `build.sbt` above the working directory).
  *   - `--store file`: the file-backed stores of `AskMain ask` (`--fake`, `--vectors`, `--audit`,
  *     all required: nothing defaults to a kept store), with the real model and Voyage from the
  *     environment. Only `--audit` is written.
  *   - `--store aws`: the AWS adapters built from configuration (tables, Neptune, S3, S3 Vectors),
  *     for the ECS task. Nothing is called at startup but the readiness checks.
  *   - `--prompts`: the `prompts` directory (default: the nearest one above the working directory,
  *     `/app/prompts` in the image).
  *
  * Exit codes: 0 after a clean stop, 2 for a refused start (bad option, bad configuration, or a
  * [[StartupRefused]]). Messages never hold an environment value.
  */
object ServiceMain {

  final case class Running(app: ServiceApp, server: ApiServer)

  private final class Usage(message: String) extends RuntimeException(message, null, false, false)

  val UsageText: String =
    "usage: ServiceMain [--groups query,evidence,graph] --store fixture|file|aws " +
      "[--prompts DIR] [--root DIR] [--fake GRAPH_DIR --vectors DIR --audit DIR]"

  private val Known =
    Set("--groups", "--store", "--prompts", "--root", "--fake", "--vectors", "--audit")

  private def options(args: List[String]): Map[String, String] = {
    def go(rest: List[String], acc: Map[String, String]): Map[String, String] = rest match {
      case Nil                                                        => acc
      case k :: v :: tail if Known.contains(k) && !v.startsWith("--") =>
        if (acc.contains(k)) throw new Usage(k + " is given twice")
        go(tail, acc + (k -> v))
      case k :: _ if Known.contains(k) => throw new Usage(k + " needs a value")
      case other :: _                  => throw new Usage("unknown option " + Safe.text(other))
    }
    go(args, Map.empty)
  }

  private def dir(opts: Map[String, String], k: String): Path =
    Paths
      .get(opts.getOrElse(k, throw new Usage(k + " is required with --store file")))
      .toAbsolutePath
      .normalize()

  /** Builds and starts the service, or returns the exit code of a refused start. `out` receives the
    * lines the process prints.
    */
  def start(
      args: List[String],
      env: Map[String, String],
      out: String => Unit
  ): Either[Int, Running] =
    try {
      val opts = options(args)
      val groups =
        Group.parseList(opts.getOrElse("--groups", Group.all.map(_.wire).mkString(","))) match {
          case Right(g)  => g
          case Left(why) => throw new Usage(why)
        }
      val store = opts.getOrElse("--store", throw new Usage("--store is required"))
      val cfg: ScholarChainConfig = ConfigLoader.load(env) match {
        case Right(c)     => c
        case Left(errors) =>
          out("configuration refused: " + errors.map(Safe.text).mkString("; "))
          return Left(2)
      }
      val clock = SystemClock
      val backends: Backends = store match {
        case "fixture" =>
          val root = opts
            .get("--root")
            .map(Paths.get(_).toAbsolutePath.normalize())
            .getOrElse(BenchmarkWorld.repoRoot())
          FixtureBackends.load(cfg, root, clock)
        case "file" =>
          new FileBackends(
            cfg,
            Providers.llm(cfg, env),
            Providers.embedder(cfg, env),
            dir(opts, "--fake"),
            dir(opts, "--vectors"),
            dir(opts, "--audit"),
            clock
          )
        case "aws" => new AwsBackends(cfg, env, clock)
        case other =>
          throw new Usage("--store must be fixture, file or aws, not " + Safe.text(other))
      }
      val prompts: Option[Path] =
        opts
          .get("--prompts")
          .map(Paths.get(_).toAbsolutePath.normalize())
          .orElse(
            PromptAssets.find(Paths.get("").toAbsolutePath)
          )
      val app = new ServiceApp(cfg, backends, groups, env, prompts, clock)
      val server = new ApiServer(app, cfg.services.http.bindAddress, cfg.services.http.port).start()
      out(
        "listening on " + cfg.services.http.bindAddress + ":" + server.boundPort +
          " store=" + backends.mode + " groups=" + groups.toList.map(_.wire).sorted.mkString(",") +
          " auth=" + cfg.services.auth.mode.wire
      )
      val problems = app.readiness()
      out(
        if (problems.isEmpty) "ready"
        else
          "not ready: " + problems
            .map(p => p.code + p.subjects.mkString("(", ",", ")"))
            .mkString(", ")
      )
      Right(Running(app, server))
    } catch {
      case u: Usage =>
        out(u.getMessage)
        out(UsageText)
        Left(2)
      case s: StartupRefused =>
        out("start refused: " + s.getMessage)
        Left(2)
    }

  def main(args: Array[String]): Unit =
    start(args.toList, sys.env, line => println(line)) match {
      case Left(code)     => sys.exit(code)
      case Right(running) =>
        val stopped = new CountDownLatch(1)
        Runtime.getRuntime.addShutdownHook(new Thread(() => {
          running.server.stop()
          stopped.countDown()
        }))
        stopped.await()
    }
}
