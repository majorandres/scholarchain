package org.scholarchain.spark

import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.Path

import java.io.FileNotFoundException
import java.nio.charset.StandardCharsets
import scala.util.Try

/** Decision K27 (phase 14): finds the Phase 6 run that `ExportsMain` must export, so that an EMR
  * stage-argument file, which is filled before the pipeline starts and so cannot know the graph run
  * ID, can name the same `--out`, `--j09` and `--er` as the `spark` stage instead.
  *
  * Discovery lists the children `run=*` of the `--out` prefix, reads only the small
  * `run-manifest.json` of each (on the driver; never graph data) and keeps the runs whose
  * `inputs.j09Dir` and `inputs.erDir` equal `--j09` and `--er`.
  *
  * Comparison form: Main records `--j09` and `--er` verbatim as `inputs.j09Dir` and `inputs.erDir`,
  * so both sides are compared after `normalise`: surrounding whitespace removed and every trailing
  * `/` removed. Nothing else is rewritten (scheme, case and host stay significant).
  *
  * A `run=*` directory whose manifest is missing, unreadable or not a manifest is skipped, not
  * fatal, and is counted and named in every refusal message. Reason: a failed or half-written run
  * of the same prefix must not block exporting a good run; when the single match is found the run
  * is exported as always, and when it is not found the human sees exactly which directories were
  * skipped.
  */
object RunDiscovery {

  /** One examined `run=*` directory: its root and the recorded inputs, or `None` when unreadable.
    */
  final case class Candidate(root: String, j09Dir: Option[String], erDir: Option[String])

  /** What `ExportsMain` runs on: the run root, whether it was discovered, and the ER override
    * (`None` under discovery, so the manifest's own `erDir` is used).
    */
  final case class Resolved(root: String, discovered: Boolean, er: Option[String])

  /** Strips surrounding whitespace and trailing slashes. */
  def normalise(uri: String): String = uri.trim.reverse.dropWhile(_ == '/').reverse

  /** Lists `<out>/run=*` and reads their manifests. A missing `out` gives no candidates. */
  def candidates(conf: Configuration, out: String): List[Candidate] = {
    val outPath = new Path(normalise(out))
    val fs = outPath.getFileSystem(conf)
    val dirs =
      try
        fs.listStatus(outPath)
          .toList
          .filter(s => s.isDirectory && s.getPath.getName.startsWith("run="))
      catch { case _: FileNotFoundException => Nil }
    dirs
      .map(_.getPath)
      .sortBy(_.toString)
      .map { p =>
        val manifest = new Path(p, "run-manifest.json")
        val inputs = Try {
          val in = fs.open(manifest)
          val text =
            try scala.io.Source.fromInputStream(in, StandardCharsets.UTF_8.name).mkString
            finally in.close()
          ujson.read(text)("inputs")
        }.toOption
        Candidate(
          p.toString,
          inputs.flatMap(i => Try(i("j09Dir").str).toOption),
          inputs.flatMap(i => Try(i("erDir").str).toOption)
        )
      }
  }

  /** Selects the one run whose recorded inputs equal `j09` and `er`; refuses on zero or several. */
  def select(cs: List[Candidate], out: String, j09: String, er: String): Either[String, String] = {
    val j = normalise(j09)
    val e = normalise(er)
    val matches =
      cs.filter(c => c.j09Dir.map(normalise).contains(j) && c.erDir.map(normalise).contains(e))
    val unreadable = cs.filter(c => c.j09Dir.isEmpty || c.erDir.isEmpty)
    val skipped =
      if (unreadable.isEmpty) ""
      else
        "; skipped " + unreadable.size + " run directories with no readable run-manifest.json inputs: " +
          unreadable.map(_.root).mkString(", ")
    matches match {
      case one :: Nil => Right(one.root)
      case Nil        =>
        Left(
          "exports: no run matches under --out " + normalise(
            out
          ) + " with --j09 " + j + " and --er " +
            e + "; examined " + cs.size + " run manifests" + skipped
        )
      case many =>
        Left(
          "exports: " + many.size + " runs match --j09 " + j + " and --er " + e + " under --out " +
            normalise(out) + ", pass --run to choose one: " + many
              .map(_.root)
              .mkString(", ") + skipped
        )
    }
  }

  /** Resolves the arguments of `ExportsMain`. `--run` alone (optionally with `--er`) is used as
    * given and is never discovered. `--run` together with `--out` or `--j09` is refused as
    * ambiguous. Without `--run`, `--out`, `--j09` and `--er` are all required.
    */
  def resolve(a: Map[String, String], conf: Configuration): Resolved =
    a.get("run") match {
      case Some(run) =>
        val clash = List("out", "j09").filter(a.contains)
        require(
          clash.isEmpty,
          "ambiguous arguments: --run names the run, so " + clash.map("--" + _).mkString(", ") +
            " must not be given"
        )
        Resolved(run, discovered = false, a.get("er"))
      case None =>
        val missing = List("out", "j09", "er").filterNot(a.contains)
        require(
          missing.isEmpty,
          "missing " + missing.map("--" + _).mkString(", ") +
            " (without --run, --out, --j09 and --er are all required)"
        )
        val root = select(candidates(conf, a("out")), a("out"), a("j09"), a("er")) match {
          case Right(r) => r
          case Left(m)  => throw new IllegalArgumentException(m)
        }
        // No override under discovery: the raw --er may differ from the recorded one by blanks or a
        // trailing slash, so ExportJob uses the matched manifest's erDir, exactly what Main recorded.
        Resolved(root, discovered = true, None)
    }
}
