package org.scholarchain.storage

import org.scholarchain.core.{ConfigLoader, ScholarChainConfig}
import org.scholarchain.storage.aws.{
  AwsClients,
  DynamoItemTable,
  NeptuneBulkLoader,
  NeptuneCypherExecutor,
  NeptuneLoadSettings,
  S3ObjectStore
}
import org.scholarchain.storage.fake.{FileGraph, FileItemTable, FileObjectStore, UriFileSource}

import java.nio.file.{Path, Paths}
import java.time.Instant
import scala.util.control.NonFatal

/** The loader command line (phase-07 L11):
  *
  * {{{
  * LoadMain plan --manifest <uri|path> [--er <dir>]
  * LoadMain load --manifest <uri|path> --stores s3,dynamodb,neptune [--fake <dir>] [--reload]
  *               [--skip-entity-links] [--er <dir>] [--sample <n>] [--seed <n>]
  * }}}
  *
  * `plan` validates the manifest (schemaVersion, then the rows, bytes and sha256 of every file) and
  * prints what each store would get. It writes nothing, and it does not open any store. On a local
  * manifest it needs no `SCHOLARCHAIN_*` variable (G11); on an `s3://` manifest it needs the full
  * environment, as `load` does.
  *
  * `load` runs, in this order: (1) S3 evidence objects, (2) ArtifactRegistry and EntityLinkCache,
  * (3) Neptune vertices then edges, (4) verification, (5) the RunLedger record. A second load of
  * the same run does nothing unless `--reload`. With `--fake <dir>` the whole path runs against the
  * file-backed fakes under `<dir>` (objects, tables, graph) and reads the export from the local run
  * directory, so nothing touches AWS. Without `--fake` it uses AWS with the default credential
  * chain, which is a human action (the loader role writes). Vectors load in Phase 8.
  *
  * `--skip-entity-links` (phase-15 W2-S1, opt-in) turns off stage (2b), the EntityLinkCache load,
  * for an operator who loads a run whose ER run differs from the one the table holds (the table and
  * its ER guard row are neither read nor written, and the stage gets no ledger record, so a later
  * load without the flag still runs it). It prints `SKIPPED-BY-FLAG`, counts as ok, and is recorded
  * on the `load#run` record. It is refused (exit 2) when `--stores` lacks `dynamodb` and on
  * `load-chunks`; `--reload` applies to the other stages; `--er` is ignored with it.
  *
  * Exit codes: 0 ok (or nothing to do), 1 a stage failed or was refused, 2 bad arguments or an
  * invalid manifest.
  */
object LoadMain {

  /** Placeholders for the configuration that `--fake` needs and the environment does not hold. They
    * name nothing real: the fake keeps objects under `<dir>/objects/<name>/`.
    */
  val FakeEnv: Map[String, String] = Map(
    "SCHOLARCHAIN_AWS_REGION" -> "fake-region-1",
    "SCHOLARCHAIN_BUCKET_RAW" -> "fake-raw",
    "SCHOLARCHAIN_BUCKET_CURATED" -> "fake-curated",
    "SCHOLARCHAIN_BUCKET_GRAPH" -> "fake-graph",
    "SCHOLARCHAIN_BUCKET_RAG" -> "fake-rag",
    "SCHOLARCHAIN_BUCKET_ARTIFACTS" -> "fake-artifacts",
    "SCHOLARCHAIN_BUCKET_LOGS" -> "fake-logs",
    "SCHOLARCHAIN_BUCKET_REPORTS" -> "fake-reports",
    "SCHOLARCHAIN_VECTOR_BUCKET" -> "fake-vectors",
    "SCHOLARCHAIN_TABLE_PREFIX" -> "fake",
    "SCHOLARCHAIN_NEPTUNE_ENDPOINT" -> "fake.neptune.invalid",
    // fixed on purpose: a placeholder that names no real account (000000000000), like the rest
    "SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN" -> "arn:aws:iam::000000000000:role/fake-load-role",
    "SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID" -> "fake-synthesis-model",
    "SCHOLARCHAIN_ANTHROPIC_SECRET_ID" -> "fake/anthropic",
    "SCHOLARCHAIN_EMBEDDING_MODEL_ID" -> "fake-embedding-model",
    "SCHOLARCHAIN_EMBEDDING_DIMENSION" -> "1024",
    "SCHOLARCHAIN_VOYAGE_SECRET_ID" -> "fake/voyage"
  )

  def main(args: Array[String]): Unit = {
    val code = run(args.toList, sys.env, s => println(s))
    if (code != 0) sys.exit(code)
  }

  private final class Usage(msg: String) extends RuntimeException(msg)

  /** `plan` and `load` take Spark's `load-manifest.json`. `plan-chunks` and `load-chunks` take the
    * embedding run's own `embedding-load-manifest.json` (phase-08 D10).
    */
  private val Commands = List("plan", "load", "plan-chunks", "load-chunks")

  private def parse(args: List[String]): (String, Map[String, String], Set[String]) = {
    val valued = Set("--manifest", "--stores", "--fake", "--er", "--sample", "--seed")
    val flags = Set("--reload", "--confirm-no-neptune-job", LoadStages.SkipEntityLinksFlag)
    args match {
      case Nil         => throw new Usage("missing command: plan or load")
      case cmd :: rest =>
        if (!Commands.contains(cmd))
          throw new Usage("unknown command " + cmd + ": " + Commands.mkString(", "))
        var opts = Map.empty[String, String]
        var fl = Set.empty[String]
        var r = rest
        while (r.nonEmpty) {
          r match {
            case f :: tail if flags.contains(f)       => fl += f; r = tail
            case o :: v :: tail if valued.contains(o) =>
              if (opts.contains(o)) throw new Usage(o + " given twice")
              opts += (o -> v); r = tail
            case other :: _ => throw new Usage("unknown or incomplete option " + other)
            case Nil        => ()
          }
        }
        (cmd, opts, fl)
    }
  }

  /** Runs one command and returns the exit code. `out` receives every line. For tests. `adjust`
    * changes the loaded configuration (a test sets, for example, a small reject cap).
    */
  def run(
      args: List[String],
      environment: Map[String, String],
      out: String => Unit,
      adjust: ScholarChainConfig => ScholarChainConfig = identity
  ): Int =
    try {
      val (cmd, opts, flags) = parse(args)
      val manifest = opts.getOrElse("--manifest", throw new Usage("--manifest is required"))
      val fakeDir = opts.get("--fake").map(Paths.get(_))
      if (cmd == "plan" && (opts.contains("--stores") || opts.contains("--fake") || flags.nonEmpty))
        throw new Usage("plan takes only --manifest and --er")
      if (
        cmd == "plan-chunks" &&
        (opts.keys.exists(k => k != "--manifest" && k != "--fake") || flags.nonEmpty)
      ) throw new Usage("plan-chunks takes only --manifest and --fake")
      if (cmd == "load-chunks" && opts.keys.exists(k => k != "--manifest" && k != "--fake"))
        throw new Usage("load-chunks takes only --manifest, --fake and --reload")
      if (cmd == "load-chunks" && flags.contains(LoadStages.SkipEntityLinksFlag))
        throw new Usage(
          "load-chunks does not take " + LoadStages.SkipEntityLinksFlag + " (it loads no EntityLinkCache)"
        )
      // G11: `plan` on a local manifest reads files only and opens no store, so it needs no
      // SCHOLARCHAIN_* variable: the placeholders of --fake fill what the environment lacks, and a
      // variable that is set still wins. An s3:// manifest opens the AWS object store, so it keeps
      // the full environment (and fails closed without it).
      val planLocal = cmd == "plan" && !manifest.startsWith("s3://")
      val cfg = adjust(configFor(environment, fakeDir.isDefined || planLocal))
      cmd match {
        case "plan-chunks" =>
          val env = fakeDir.map(fakeEnv(cfg, _)).getOrElse(planEnv(cfg, manifest))
          if (new LoadService(env, out).planChunks(manifest)) 0 else 2
        case "load-chunks" =>
          val env = fakeDir.map(fakeEnv(cfg, _)).getOrElse(awsEnv(cfg))
          new LoadService(env, out)
            .loadChunks(
              ChunkLoadOptions(
                manifest,
                flags.contains("--reload"),
                flags.contains("--confirm-no-neptune-job")
              )
            )
            .exitCode
        case "plan" =>
          // plan reads files only. A throw-away environment over an empty in-memory object store
          // is enough for local paths. s3:// manifests use the AWS object store.
          val svc = new LoadService(planEnv(cfg, manifest), out)
          if (svc.plan(manifest, opts.get("--er"))) 0 else 2
        case _ =>
          val stores = opts
            .getOrElse("--stores", throw new Usage("--stores is required (s3,dynamodb,neptune)"))
            .split(",")
            .map(_.trim)
            .filter(_.nonEmpty)
            .toSet
          if (stores.isEmpty) throw new Usage("--stores is empty")
          val skipLinks = flags.contains(LoadStages.SkipEntityLinksFlag)
          if (skipLinks && !stores.contains("dynamodb"))
            throw new Usage(
              "refused: " + LoadStages.SkipEntityLinksFlag + " needs dynamodb in --stores (it turns off the EntityLinkCache stage of the dynamodb store); remove the flag or add dynamodb"
            )
          val sample = opts.get("--sample").map(_.toInt).getOrElse(cfg.storage.load.verifySample)
          if (sample < 1) throw new Usage("--sample must be at least 1")
          val env = fakeDir.map(fakeEnv(cfg, _)).getOrElse(awsEnv(cfg))
          val svc = new LoadService(env, out)
          svc
            .load(
              LoadOptions(
                manifest,
                stores,
                flags.contains("--reload"),
                opts.get("--er"),
                sample,
                opts.get("--seed").map(_.toLong),
                flags.contains("--confirm-no-neptune-job"),
                skipLinks
              )
            )
            .exitCode
      }
    } catch {
      case u: Usage =>
        out("error: " + u.getMessage)
        out("usage: LoadMain plan --manifest <uri|path> [--er <dir>]")
        out(
          "       LoadMain load --manifest <uri|path> --stores s3,dynamodb,neptune [--fake <dir>] [--reload [--confirm-no-neptune-job]] [--skip-entity-links] [--er <dir>] [--sample <n>] [--seed <n>]"
        )
        out(
          "       LoadMain plan-chunks --manifest <uri|path>/embedding-load-manifest.json [--fake <dir>]"
        )
        out(
          "       LoadMain load-chunks --manifest <uri|path>/embedding-load-manifest.json [--fake <dir>] [--reload [--confirm-no-neptune-job]]"
        )
        2
      case e: MalformedItem =>
        out("refused: " + e.getMessage)
        2
      case e: NumberFormatException =>
        out("error: " + e.getMessage)
        2
      case NonFatal(e) =>
        out("failed: " + e.getClass.getSimpleName + ": " + e.getMessage)
        1
    }

  private def configFor(environment: Map[String, String], fake: Boolean): ScholarChainConfig = {
    val env =
      if (fake) FakeEnv ++ environment.filter(_._1.startsWith("SCHOLARCHAIN_")) else environment
    ConfigLoader.load(env) match {
      case Right(c) => c
      case Left(es) => throw new MalformedItem("configuration: " + es.mkString("; "))
    }
  }

  private def planEnv(cfg: ScholarChainConfig, manifest: String): LoadEnv = {
    // plan never writes; for an s3:// manifest it reads through the AWS object store
    val objects: ObjectStore =
      if (manifest.startsWith("s3://"))
        new S3ObjectStore(AwsClients.s3(cfg.storage.region), RetryPolicy(cfg.storage.retry))
      else new FileObjectStore(Paths.get("/nonexistent-plan-root"))
    LoadEnv(
      cfg,
      objects,
      new UriFileSource(objects),
      null,
      null,
      null,
      Sleeper.Real,
      () => Instant.now()
    )
  }

  /** The file-backed fakes under `dir`: objects, tables and the graph. */
  def fakeEnv(cfg: ScholarChainConfig, dir: Path): LoadEnv = {
    val objects = new FileObjectStore(dir.resolve("objects"))
    val files = new UriFileSource(objects)
    val clock = () => Instant.now()
    def table(s: TableSchema): ItemTable =
      FileItemTable.open(s, cfg.storage.batch.dynamoWrite, dir.resolve("tables"))
    val ports = DynamoPorts.over(
      table(TableSchemas.RunLedger),
      table(TableSchemas.EntityLinkCache),
      table(TableSchemas.QuerySession),
      table(TableSchemas.EvidenceBundle),
      table(TableSchemas.ArtifactRegistry),
      clock
    )
    val graph = FileGraph.open(
      dir,
      cfg.algorithms.bridge.maxPathLength,
      files,
      cfg.spark.windows
    ) // no graphTimeoutMs: a local scan of the 2 GB export cannot meet a Neptune query budget
    LoadEnv(cfg, objects, files, ports, graph.loader, graph.reader, Sleeper.Real, clock)
  }

  /** The AWS adapters. The process's credentials are the loader role's: a human step. */
  def awsEnv(cfg: ScholarChainConfig): LoadEnv = {
    val s = cfg.storage
    val retry = RetryPolicy(s.retry)
    val objects = new S3ObjectStore(AwsClients.s3(s.region), retry)
    val ddb = AwsClients.dynamoDb(s.region)
    def table(name: String, schema: TableSchema): ItemTable =
      new DynamoItemTable(ddb, name, schema, s.batch.dynamoWrite, retry)
    val clock = () => Instant.now()
    val ports = DynamoPorts.over(
      table(s.runLedgerTable, TableSchemas.RunLedger),
      table(s.entityLinkCacheTable, TableSchemas.EntityLinkCache),
      table(s.querySessionTable, TableSchemas.QuerySession),
      table(s.evidenceBundleTable, TableSchemas.EvidenceBundle),
      table(s.artifactRegistryTable, TableSchemas.ArtifactRegistry),
      clock
    )
    val neptune = AwsClients.neptuneData(s.region, s.neptuneEndpoint, s.neptunePort)
    val loader = new NeptuneBulkLoader(
      neptune,
      NeptuneLoadSettings(s.region, s.neptuneLoadRoleArn, s.neptune.loaderParallelism),
      retry
    )
    val reader = new CypherGraphReader(
      new NeptuneCypherExecutor(neptune, retry, cfg.rag.limits.graphTimeoutMs.toLong),
      new CypherTemplates(cfg.algorithms.bridge.maxPathLength, cfg.spark.windows)
    )
    LoadEnv(cfg, objects, new UriFileSource(objects), ports, loader, reader, Sleeper.Real, clock)
  }
}
