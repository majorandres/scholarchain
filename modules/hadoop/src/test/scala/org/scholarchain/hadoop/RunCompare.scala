package org.scholarchain.hadoop

import java.io.{BufferedReader, File, FileInputStream, InputStreamReader}
import java.nio.charset.StandardCharsets
import java.util.zip.GZIPInputStream
import scala.collection.mutable

/** Wave 3 tool: logical equivalence of two pipeline runs, run as
  * `sbt "hadoop/Test/runMain org.scholarchain.hadoop.RunCompare <baseA> <runIdA> <baseB> <runIdB>"`.
  *
  * For every directory below `<base>/<job>/snapshot=<s>/run=<segment>/` that holds data files, it
  * reads all files (gzip by extension; `.crc`, `_SUCCESS` and names starting with `.` skipped),
  * sorts the lines and compares the two runs line by line. Two literal text replacements mask what
  * is expected to differ between the two runs: the run's own ID (`sc-run:v1:<hex>`) and run segment
  * (`sc-run-v1-<hex>`) become `<RUN>`, and the local output base directory of each run (the two
  * runs are written to two base directories, and J09's `_export-manifest.json` names it in the
  * input paths) becomes `<BASE>`. No other field is touched; a hash or ID that differs between the
  * runs therefore shows up as a difference.
  *
  * Directories whose name starts with `_` are not compared: `_task-stats/` holds one row for each
  * task, and the number of tasks is not a property of the data.
  */
object RunCompare {

  private def isData(f: File): Boolean =
    f.isFile && !f.getName.startsWith(".") && !f.getName.startsWith("_SUCCESS") &&
      !f.getName.endsWith(".crc")

  /** `_task-stats/` and other directories that start with `_`. */
  private def hidden(d: File): Boolean = d.getName.startsWith("_")

  private def readLines(f: File): List[String] = {
    val raw = new FileInputStream(f)
    val in = if (f.getName.endsWith(".gz")) new GZIPInputStream(raw) else raw
    val r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))
    try Iterator.continually(r.readLine()).takeWhile(_ != null).toList
    finally r.close()
  }

  /** Relative directory (below the run directory, prefixed by job) -> its files. */
  private def directories(base: File): Map[String, List[File]] = {
    val out = mutable.TreeMap.empty[String, List[File]]
    for {
      job <- Option(base.listFiles()).toList.flatten.filter(_.isDirectory).sortBy(_.getName)
      snap <- Option(job.listFiles()).toList.flatten.filter(_.isDirectory)
      run <- Option(snap.listFiles()).toList.flatten.filter(d => d.isDirectory && !hidden(d))
    } {
      def walk(d: File, rel: String): Unit = {
        val kids = Option(d.listFiles()).toList.flatten
        val files = kids.filter(isData).sortBy(_.getName)
        if (files.nonEmpty) out(job.getName + "/" + (if (rel.isEmpty) "." else rel)) = files
        kids
          .filter(k => k.isDirectory && !hidden(k))
          .sortBy(_.getName)
          .foreach(k => walk(k, if (rel.isEmpty) k.getName else rel + "/" + k.getName))
      }
      walk(run, "")
    }
    out.toMap
  }

  def main(args: Array[String]): Unit = {
    val Array(baseA, idA, baseB, idB) = args
    // also masked: the local output base directory (it differs only because the two runs were
    // written to two base directories; the manifest and the `file:` paths in J09 name it)
    def mask(id: String, base: String): String => String = {
      val seg = id.replace(':', '-')
      val b = base.stripSuffix("/")
      s => s.replace(id, "<RUN>").replace(seg, "<RUN>").replace(b, "<BASE>")
    }
    val (maskA, maskB) = (mask(idA, baseA), mask(idB, baseB))
    val da = directories(new File(baseA))
    val db = directories(new File(baseB))
    var allEqual = da.keySet == db.keySet
    if (da.keySet != db.keySet)
      println(
        "DIRECTORY SETS DIFFER: onlyA=" + (da.keySet -- db.keySet) + " onlyB=" + (db.keySet -- da.keySet)
      )
    println("directory\trecordsA\trecordsB\tequal\tmaskedRunIdA\tmaskedRunIdB")
    (da.keySet ++ db.keySet).toList.sorted.foreach { dir =>
      val ra = da.getOrElse(dir, Nil).flatMap(readLines)
      val rb = db.getOrElse(dir, Nil).flatMap(readLines)
      val ma = ra.map(maskA).sorted
      val mb = rb.map(maskB).sorted
      val eq = ma == mb
      allEqual &&= eq
      val hitsA = ra.count(l => maskA(l) != l)
      val hitsB = rb.count(l => maskB(l) != l)
      println(
        dir + "\t" + ra.size + "\t" + rb.size + "\t" + (if (eq) "yes"
                                                        else "NO") + "\t" + hitsA + "\t" + hitsB
      )
      if (!eq) {
        val sa = ma.toSet
        val sb = mb.toSet
        ma.filterNot(sb).take(3).foreach(l => println("  only in A: " + l.take(400)))
        mb.filterNot(sa).take(3).foreach(l => println("  only in B: " + l.take(400)))
      }
    }
    println(
      "ALL EQUAL: " + allEqual + " (directories compared: " + (da.keySet ++ db.keySet).size + ")"
    )
    if (!allEqual) sys.exit(1)
  }
}
