package org.scholarchain.storage

import org.scholarchain.core.Hashing

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.util.zip.GZIPOutputStream

/** A small Phase 6 export in the schemaVersion 2 layout of spark-engineer's exports job: Gremlin
  * CSV under `export/neptune/{vertices,edges}/`, coauthor evidence shards, semantic units, a
  * `load-manifest.json` with the rows, bytes and sha256 of every file, a `run-manifest.json`, and
  * the ER assignments. The manifest numbers are computed here, independently of the code under
  * test.
  *
  * The graph: researchers R1 to R4 and an unresolved mention `sc-mention:v1:m1` (a Researcher
  * vertex), works W1 to W4, window `all` edges R1-R2 (works W1, W2, W4: three works, inline prefix
  * of two), R2-R3 (W2), R3-R4 (W3), R3-m1 (W3), and window `2023` edge R1-R2 (W1).
  */
final class FixtureExport(
    val root: Path,
    val runId: String,
    val erRunId: String,
    val inline: Int
) {
  val manifestPath: Path = root.resolve("load-manifest.json")
  val erDir: Path = root.resolveSibling(root.getFileName.toString + "-er").resolve("er-policy-v2")
  def path(rel: String): Path = root.resolve(rel)
  def text(rel: String): String = new String(Files.readAllBytes(path(rel)), StandardCharsets.UTF_8)
  def overwrite(rel: String, s: String): Unit =
    Files.write(path(rel), s.getBytes(StandardCharsets.UTF_8))
}

object FixtureExport {
  val DefaultRun = "sc-run:v1:fixture-run-1"
  val DefaultEr = "sc-run:v1:fixture-er-1"

  def edgeAllR1R2 = "sc-edge:v1:r1-r2-all"
  def edgeAllR2R3 = "sc-edge:v1:r2-r3-all"
  def edgeAllR3R4 = "sc-edge:v1:r3-r4-all"
  def edgeAllR3M1 = "sc-edge:v1:r3-m1-all"
  def edge2023R1R2 = "sc-edge:v1:r1-r2-2023"

  private def write(dir: Path, rel: String, s: String): Unit = {
    val p = dir.resolve(rel)
    Files.createDirectories(p.getParent)
    Files.write(p, s.getBytes(StandardCharsets.UTF_8))
  }

  private def coHeader =
    "~id,~from,~to,~label,window:String,windowStart:Int,windowEnd:Int,jointPublicationCount:Long," +
      "firstCollaborationYear:Int,lastCollaborationYear:Int,supportingWorkIds:String," +
      "supportingWorkCount:Int,evidencePointer:String,bothResolved:Bool,graphVersion:String," +
      "runId:String"

  private final case class Co(
      id: String,
      from: String,
      to: String,
      window: String,
      works: List[String],
      shard: Int
  )

  private val coauthors = List(
    Co(edgeAllR1R2, "R1", "R2", "all", List("W1", "W2", "W4"), 0),
    Co(edgeAllR2R3, "R2", "R3", "all", List("W2"), 1),
    Co(edgeAllR3R4, "R3", "R4", "all", List("W3"), 0),
    Co(edgeAllR3M1, "R3", "sc-mention:v1:m1", "all", List("W3"), 1),
    Co(edge2023R1R2, "R1", "R2", "2023", List("W1"), 1)
  )

  private def shardPath(n: Int): String = f"export/evidence/coauthor/shard=$n%04d.jsonl"

  def write(
      dir: Path,
      runId: String = DefaultRun,
      erRunId: String = DefaultEr,
      inline: Int = 2
  ): FixtureExport = {
    val fx = new FixtureExport(dir, runId, erRunId, inline)
    def q(s: String): String = if (s.exists(c => c == ',' || c == '"' || c == '\n'))
      "\"" + s.replace("\"", "\"\"") + "\""
    else s

    val researchers = List("R1", "R2", "R3", "R4", "sc-mention:v1:m1")
    write(
      dir,
      "export/neptune/vertices/Researcher-00000.csv",
      "~id,~label,displayName:String(single),resolved:Bool(single),runId:String(single)\n" +
        researchers
          .map(r =>
            r + ",Researcher," + q("Name of " + r) + "," + (r != "sc-mention:v1:m1") + "," + runId
          )
          .mkString("", "\n", "\n")
    )
    write(
      dir,
      "export/neptune/vertices/Work-00000.csv",
      "~id,~label,title:String(single),year:Int(single),runId:String(single)\n" +
        List("W1", "W2", "W3", "W4")
          .map(w =>
            w + ",Work," + q(
              if (w == "W1") "Tom, \"the\" Dick\nPart 2" else "Title " + w
            ) + ",2023," + runId
          )
          .mkString("", "\n", "\n")
    )
    write(
      dir,
      "export/neptune/vertices/DatasetSnapshot-00000.csv",
      "~id,~label,datasetSnapshot:String(single),erRunId:String(single),runId:String(single)\n" +
        runId + ",DatasetSnapshot,dblp.fixture," + erRunId + "," + runId + "\n"
    )
    val authored = List(
      "R1" -> "W1",
      "R1" -> "W2",
      "R1" -> "W4",
      "R2" -> "W1",
      "R2" -> "W2",
      "R2" -> "W4",
      "R3" -> "W2",
      "R3" -> "W3",
      "R4" -> "W3",
      "sc-mention:v1:m1" -> "W3"
    )
    write(
      dir,
      "export/neptune/edges/AUTHORED-00000.csv",
      "~id,~from,~to,~label,position:Int,runId:String\n" +
        authored.zipWithIndex
          .map { case ((r, w), i) =>
            "sc-edge:v1:au" + i + "," + r + "," + w + ",AUTHORED," + i + "," + runId
          }
          .mkString("", "\n", "\n")
    )
    write(
      dir,
      "export/neptune/edges/COAUTHORED_WITH-00000.csv",
      coHeader + "\n" + coauthors
        .map { c =>
          val ys = if (c.window == "all") "1,9999" else "2023,2023"
          c.id + "," + c.from + "," + c.to + ",COAUTHORED_WITH," + c.window + "," + ys + "," +
            c.works.size + ",2023,2023," + c.works.sorted.take(inline).mkString(";") + "," +
            c.works.size + "," + shardPath(c.shard) + "#" + c.id + ",true,spark-graph-v1," + runId
        }
        .mkString("", "\n", "\n")
    )
    (0 to 1).foreach { s =>
      write(
        dir,
        shardPath(s),
        coauthors
          .filter(_.shard == s)
          .map { c =>
            ujson.write(
              ujson.Obj(
                "edgeId" -> c.id,
                "window" -> c.window,
                "src" -> c.from,
                "dst" -> c.to,
                "supportingWorkIds" -> ujson.Arr.from(c.works.sorted.map(ujson.Str(_)))
              )
            )
          }
          .mkString("", "\n", "\n")
      )
    }
    SemanticUnit.DocumentTypes.foreach { t =>
      write(
        dir,
        "export/semantic-units/" + t + ".jsonl",
        ujson.write(
          ujson.Obj(
            "documentType" -> t,
            "entityId" -> ("e-" + t),
            "window" -> "all",
            "windowStartYear" -> 1,
            "windowEndYear" -> 9999,
            "runId" -> runId,
            "fields" -> ujson.Obj()
          )
        ) + "\n"
      )
    }

    // ER assignments (gzip, one JSON line each)
    val erDir = fx.erDir.resolve("assignments")
    Files.createDirectories(erDir)
    val gz = new GZIPOutputStream(Files.newOutputStream(erDir.resolve("part-00000.gz")))
    try
      List("sc-mention:v1:m1" -> "R3", "sc-mention:v1:m2" -> "R1", "sc-mention:v1:m3" -> "R2")
        .foreach { case (m, c) =>
          gz.write(
            ("{\"schemaVersion\":1,\"entityId\":\"" + m + "\",\"canonicalId\":\"" + c +
              "\",\"matchPath\":\"exact_id\",\"clusterSize\":2,\"decisionIds\":[],\"reasons\":[]," +
              "\"policyVersion\":\"er-policy-v2\",\"provenance\":{\"runId\":\"" + erRunId + "\"}}\n")
              .getBytes(StandardCharsets.UTF_8)
          )
        }
    finally gz.close()
    write(
      dir,
      "run-manifest.json",
      ujson.write(ujson.Obj("inputs" -> ujson.Obj("erDir" -> fx.erDir.toString)))
    )
    writeManifest(fx)
    fx
  }

  /** Writes `load-manifest.json` from the files as they are now. */
  def writeManifest(fx: FixtureExport): Unit = {
    def entry(rel: String, kind: String, label: String, csv: Boolean): ujson.Obj = {
      val bytes = Files.readAllBytes(fx.path(rel))
      val s = new String(bytes, StandardCharsets.UTF_8)
      val rows = if (csv) s.count(_ == '\n') - 1 - quotedNewlines(s) else s.count(_ == '\n')
      ujson.Obj(
        "path" -> rel,
        "format" -> (if (csv) "CSV" else "JSONL"),
        "kind" -> kind,
        "label" -> label,
        "rows" -> rows,
        "bytes" -> bytes.length,
        "sha256" -> Hashing.sha256Hex(bytes)
      )
    }
    val vertexLabels = List("DatasetSnapshot", "Researcher", "Work")
    val edgeLabels = List("AUTHORED", "COAUTHORED_WITH")
    val nep = vertexLabels.map(l =>
      entry("export/neptune/vertices/" + l + "-00000.csv", "vertex", l, csv = true)
    ) ++
      edgeLabels.map(l => entry("export/neptune/edges/" + l + "-00000.csv", "edge", l, csv = true))
    val ev = (0 to 1).toList.map(s => entry(shardPath(s), "evidence", "coauthor", csv = false))
    val units = SemanticUnit.DocumentTypes.map(t =>
      entry("export/semantic-units/" + t + ".jsonl", "semantic-unit", t, csv = false)
    )
    val labels = ujson.Obj.from(
      nep.map(e => e("label").str -> ujson.Obj("kind" -> e("kind").str, "rows" -> e("rows")))
    )
    val manifest = ujson.Obj(
      "schemaVersion" -> 2,
      "runId" -> fx.runId,
      "exportVersion" -> "spark-exports-v1",
      "graphVersion" -> "spark-graph-v1",
      "metricVersion" -> "spark-metrics-v1",
      "datasetSnapshot" -> "dblp.fixture",
      "exportParameters" -> ujson
        .Obj("supportingWorkIdsInline" -> fx.inline, "evidenceShards" -> 2),
      "stores" -> ujson.Obj(
        "neptune" -> ujson.Obj(
          "format" -> "gremlin-csv",
          "loadOrder" -> ujson.Arr("vertices", "edges"),
          "files" -> ujson.Arr.from(nep)
        ),
        "dynamodb" -> ujson.Obj("files" -> 0),
        "s3" -> ujson.Obj("files" -> ujson.Arr.from(ev)),
        "s3Vectors" -> ujson.Obj("files" -> ujson.Arr.from(units))
      ),
      "labels" -> labels,
      "invariantFailures" -> ujson.Obj(
        "export.csvRowsWrittenDifferFromTableRows" -> 0,
        "export.coauthor.edgesWithoutEvidencePointer" -> 0
      ),
      "allInvariantsHold" -> true,
      "notExported" -> ujson.Arr(ujson.Obj("label" -> "SUPPORTED_BY", "kind" -> "edge"))
    )
    Files.write(fx.manifestPath, ujson.write(manifest, indent = 2).getBytes(StandardCharsets.UTF_8))
  }

  /** Newlines that sit inside a quoted field, so they are not row ends. */
  private def quotedNewlines(s: String): Int = {
    var inQ = false
    var n = 0
    s.foreach { c =>
      if (c == '"') inQ = !inQ
      else if (c == '\n' && inQ) n += 1
    }
    n
  }
}
