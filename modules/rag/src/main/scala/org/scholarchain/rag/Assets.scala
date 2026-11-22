package org.scholarchain.rag

import org.scholarchain.core.Hashing

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

/** One versioned prompt or schema file (phase-09 Q10, K4). `version` is `<name>@<n>`, as in the
  * audit record, for example `query-planner@1`. `sha256` is the hash of the file's bytes. The
  * version of a file never changes: a changed prompt is a new file (`.v2.`), and a file that a run
  * has used is not edited in place.
  */
final case class Asset(name: String, version: String, file: String, sha256: String, content: String)

/** The five files of the runtime workflow, loaded from `prompts/`. Their versions and sha256 go in
  * every audit record.
  */
final case class PromptAssets(
    plannerPrompt: Asset,
    answerPrompt: Asset,
    planSchema: Asset,
    answerSchema: Asset,
    bundleSchema: Asset
) {
  def all: List[Asset] = List(plannerPrompt, answerPrompt, planSchema, answerSchema, bundleSchema)
}

/** Why the five files cannot be loaded (see [[PromptAssets.tryLoad]]). */
sealed trait PromptAssetError {

  /** The files named, relative to `prompts`. */
  def files: List[String]
}
object PromptAssetError {
  final case class Missing(files: List[String]) extends PromptAssetError
  final case class Invalid(file: String, why: String) extends PromptAssetError {
    def files: List[String] = List(file)
  }
}

object PromptAssets {

  val PlannerFile = "runtime/query-planner.v1.md"
  // Wave 3R: the answer prompt and schema are v2 (the v1 files are kept byte-identical, law 5)
  val AnswerFile = "runtime/answer-synthesis.v2.md"
  val PlanSchemaFile = "schemas/query-plan.v1.schema.json"
  val AnswerSchemaFile = "schemas/answer.v2.schema.json"
  val BundleSchemaFile = "schemas/evidence-bundle.v1.schema.json"

  /** The five files, relative to the `prompts` directory. */
  val allFiles: List[String] =
    List(PlannerFile, AnswerFile, PlanSchemaFile, AnswerSchemaFile, BundleSchemaFile)

  /** `query-planner.v1.md` gives `query-planner@1`. */
  private val FileName = "^(.+)\\.v([0-9]+)\\.[a-z.]+$".r

  private def versionOf(file: String): (String, String) = {
    val base = file.substring(file.lastIndexOf('/') + 1)
    base match {
      case FileName(name, v) => (name, name + "@" + v)
      case _ => throw new IllegalArgumentException("not a versioned file name: " + file)
    }
  }

  private def read(root: Path, file: String): Asset = {
    val p = root.resolve(file)
    if (!Files.isRegularFile(p))
      throw new IllegalStateException("prompt asset is missing: " + file + " under " + root)
    val bytes = Files.readAllBytes(p)
    val (name, version) = versionOf(file)
    val content = new String(bytes, StandardCharsets.UTF_8)
    // the version in the file's own title must agree with its file name
    val declared =
      if (file.endsWith(".md")) content.linesIterator.nextOption().map(_.stripPrefix("# ").trim)
      else Some(ujson.read(content)("title").str)
    if (!declared.contains(version))
      throw new IllegalStateException(
        "prompt asset " + file + " declares " + declared.getOrElse("nothing") + ", not " + version
      )
    Asset(name, version, file, Hashing.sha256Hex(bytes), content)
  }

  /** Loads the five files under `root` (the `prompts` directory). Fails when one is missing or its
    * declared version differs from its file name.
    */
  def load(root: Path): PromptAssets =
    PromptAssets(
      read(root, PlannerFile),
      read(root, AnswerFile),
      read(root, PlanSchemaFile),
      read(root, AnswerSchemaFile),
      read(root, BundleSchemaFile)
    )

  /** [[load]] with a typed reason instead of an exception (Phase 10, P1, for `/readyz`):
    *   - [[PromptAssetError.Missing]] names every one of the five files that is not a regular file
    *     under `root`, in the order of [[allFiles]];
    *   - [[PromptAssetError.Invalid]] names the first file that is there but cannot be used: its
    *     declared version differs from its file name, or it is not valid JSON.
    * The reason holds file names relative to `prompts`, never the host path.
    */
  def tryLoad(root: Path): Either[PromptAssetError, PromptAssets] = {
    val missing = allFiles.filterNot(f => Files.isRegularFile(root.resolve(f)))
    if (missing.nonEmpty) Left(PromptAssetError.Missing(missing))
    else {
      val loaded = allFiles.map { f =>
        try Right(read(root, f))
        catch {
          case e: IllegalStateException => Left(PromptAssetError.Invalid(f, e.getMessage))
          // not valid JSON, no title, or not readable: the cause is not echoed
          case scala.util.control.NonFatal(_) =>
            Left(PromptAssetError.Invalid(f, "cannot be read or parsed"))
        }
      }
      loaded.collectFirst { case Left(e) => e } match {
        case Some(e) => Left(e)
        case None    =>
          val a = loaded.collect { case Right(x) => x }
          Right(PromptAssets(a(0), a(1), a(2), a(3), a(4)))
      }
    }
  }

  /** The `prompts` directory: the nearest `prompts` directory with a `runtime` folder, starting at
    * `start` and going up. For the command line and tests, which run inside the repository.
    */
  def find(start: Path): Option[Path] = {
    var d: Path = start.toAbsolutePath.normalize()
    var found: Option[Path] = None
    while (d != null && found.isEmpty) {
      val c = d.resolve("prompts")
      if (Files.isDirectory(c.resolve("runtime"))) found = Some(c)
      d = d.getParent
    }
    found
  }
}
