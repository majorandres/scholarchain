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

/** The Phase 9 read fixture (wave 1): a small export in the Phase 7 and 9 layout, with the
  * `nameKey` and `baseNameKey` columns, the per-window properties of every stem of every window
  * (`all`, `2023`, `2024`), `AuthorMention` vertices with `RESOLVES_TO`, institutions, topics and a
  * homonym pair. It is separate from [[FixtureExport]] so the Phase 7 and 8 tests keep their
  * counts. The expected values in `Phase9ReadsSpec` are written by hand from the tables below, not
  * computed from the code under test.
  *
  * Researchers (`name`, `nameKey`, `baseNameKey`, community and component in `all`):
  * {{{
  * R1 "Wei Wang 0001"  wei wang 0001   wei wang   com-1 cmp-1
  * R2 "Wang Wei"       wang wei        wang wei   com-2 cmp-1   (reached as "wei wang" only by mentions)
  * R3 "Quiet Person"   (blank)         (blank)    com-2 cmp-2   (blank keys: kept, never matches)
  * R4 "Ada Lovelace"   ada lovelace    ada lovelace com-1 cmp-1
  * R5 "Ed Fifth"       ed fifth        ed fifth   com-3 cmp-1
  * }}}
  * Mentions: `m-a` and `m-b` (nameKey and baseNameKey `wei wang`) resolve to R2 (matchPath
  * `name_orcid`, `exact_id`); `m-c` (nameKey `wei wang 0001`, baseNameKey `wei wang`) resolves to
  * R1 (`exact_id`).
  *
  * COAUTHORED_WITH, window `all` (stored from to, joint publications): e1 R1 R2 3; e2 R3 R1 5; e3
  * R1 R4 3; e4 R2 R3 2; e5 R4 R5 1. Window `2023`: e6 R1 R2 1.
  */
object ReadsFixture {
  val Run = "sc-run:v1:reads-run-1"

  val Windows: Map[String, org.scholarchain.core.TimeWindow] = Map(
    "all" -> org.scholarchain.core.TimeWindow(1, 9999),
    "2023" -> org.scholarchain.core.TimeWindow(2023, 2023),
    "2024" -> org.scholarchain.core.TimeWindow(2024, 2024)
  )

  private val WindowLabels = List("2023", "2024", "all")

  private def q(s: String): String =
    if (s.exists(c => c == ',' || c == '"' || c == '\n')) "\"" + s.replace("\"", "\"\"") + "\""
    else s

  private def csv(header: List[String], rows: List[List[String]]): String =
    (header :: rows).map(_.map(q).mkString(",")).mkString("", "\n", "\n")

  private def write(dir: Path, rel: String, s: String): Unit = {
    val p = dir.resolve(rel)
    Files.createDirectories(p.getParent)
    Files.write(p, s.getBytes(StandardCharsets.UTF_8))
  }

  private val stemTypes: List[(String, String)] = List(
    "publicationCount" -> "Long",
    "distinctCoauthorCount" -> "Long",
    "totalCoauthorOccurrences" -> "Long",
    "averageCoauthorsPerPaper" -> "Double",
    "maxCoauthorsOnOnePaper" -> "Long",
    "weightedDegree" -> "Long",
    "oversizeWorkCount" -> "Long",
    "crossCommunityDegree" -> "Long",
    "externalCommunitiesTouched" -> "Long",
    "participationCoefficient" -> "Double",
    "coreness" -> "Int",
    "componentId" -> "String",
    "componentSize" -> "Long",
    "communityId" -> "String",
    "communitySize" -> "Long"
  )

  private val windowHeader: List[String] = for {
    w <- WindowLabels
    (s, t) <- stemTypes
  } yield s + "_" + w + ":" + t + "(single)"

  /** `stem_window` to value, per researcher. Absent means an empty cell (no property). */
  private val metrics: Map[String, Map[String, String]] = Map(
    "R1" -> Map(
      "publicationCount_all" -> "10",
      "distinctCoauthorCount_all" -> "3",
      "totalCoauthorOccurrences_all" -> "11",
      "averageCoauthorsPerPaper_all" -> "2.5",
      "maxCoauthorsOnOnePaper_all" -> "5",
      "weightedDegree_all" -> "11",
      "crossCommunityDegree_all" -> "2",
      "externalCommunitiesTouched_all" -> "1",
      "participationCoefficient_all" -> "0.5",
      "coreness_all" -> "2",
      "componentId_all" -> "cmp-1",
      "componentSize_all" -> "4",
      "communityId_all" -> "com-1",
      "communitySize_all" -> "2",
      "distinctCoauthorCount_2023" -> "2",
      "communityId_2023" -> "com-1",
      "communitySize_2023" -> "1",
      "componentId_2023" -> "cmp-9",
      "componentSize_2023" -> "2"
    ),
    "R2" -> Map(
      "publicationCount_all" -> "7",
      "distinctCoauthorCount_all" -> "5",
      "totalCoauthorOccurrences_all" -> "9",
      "averageCoauthorsPerPaper_all" -> "1.75",
      "maxCoauthorsOnOnePaper_all" -> "4",
      "weightedDegree_all" -> "5",
      "crossCommunityDegree_all" -> "4",
      "externalCommunitiesTouched_all" -> "3",
      "participationCoefficient_all" -> "0.64",
      "coreness_all" -> "1",
      "componentId_all" -> "cmp-1",
      "componentSize_all" -> "4",
      "communityId_all" -> "com-2",
      "communitySize_all" -> "2",
      "distinctCoauthorCount_2023" -> "1",
      "communityId_2023" -> "com-2",
      "communitySize_2023" -> "1",
      "componentId_2023" -> "cmp-9",
      "componentSize_2023" -> "2"
    ),
    "R3" -> Map(
      "publicationCount_all" -> "7",
      "distinctCoauthorCount_all" -> "5",
      "averageCoauthorsPerPaper_all" -> "3.0",
      "weightedDegree_all" -> "7",
      "crossCommunityDegree_all" -> "2",
      "externalCommunitiesTouched_all" -> "2",
      "participationCoefficient_all" -> "0.32",
      "componentId_all" -> "cmp-2",
      "componentSize_all" -> "1",
      "communityId_all" -> "com-2",
      "communitySize_all" -> "2"
    ),
    "R4" -> Map(
      "publicationCount_all" -> "2",
      "distinctCoauthorCount_all" -> "1",
      "averageCoauthorsPerPaper_all" -> "1.0",
      "weightedDegree_all" -> "4",
      "crossCommunityDegree_all" -> "0",
      "externalCommunitiesTouched_all" -> "0",
      "participationCoefficient_all" -> "0.0",
      "componentId_all" -> "cmp-1",
      "componentSize_all" -> "4",
      "communityId_all" -> "com-1",
      "communitySize_all" -> "2"
    ),
    "R5" -> Map(
      "publicationCount_all" -> "1",
      "distinctCoauthorCount_all" -> "1",
      "weightedDegree_all" -> "1",
      "componentId_all" -> "cmp-1",
      "componentSize_all" -> "4",
      "communityId_all" -> "com-3",
      "communitySize_all" -> "1"
    )
  )

  private val researchers: List[(String, String, String, String, String, String)] = List(
    ("R1", "Wei Wang 0001", "wei wang 0001", "wei wang", "7", "true"),
    ("R2", "Wang Wei", "wang wei", "wang wei", "3", "true"),
    ("R3", "Quiet Person", "", "", "1", "true"),
    ("R4", "Ada Lovelace", "ada lovelace", "ada lovelace", "1", "true"),
    ("R5", "Ed Fifth", "ed fifth", "ed fifth", "1", "false")
  )

  private def coRow(
      id: String,
      from: String,
      to: String,
      window: String,
      joint: Int,
      works: List[String]
  ): List[String] = {
    val (s, e) = if (window == "all") ("1", "9999") else (window, window)
    List(
      id,
      from,
      to,
      "COAUTHORED_WITH",
      window,
      s,
      e,
      joint.toString,
      "2023",
      "2024",
      works.sorted.mkString(";"),
      works.size.toString,
      "export/evidence/coauthor/shard=0000.jsonl#" + id,
      "true",
      "spark-graph-v1",
      Run
    )
  }

  def write(dir: Path): Path = {
    write(
      dir,
      "export/neptune/vertices/Researcher-00000.csv",
      csv(
        List(
          "~id",
          "~label",
          "displayName:String(single)",
          "resolved:Bool(single)",
          "mentionCount:Long(single)",
          "hasResearcherRecord:Bool(single)",
          "externalIds:String(single)",
          "graphVersion:String(single)",
          "runId:String(single)"
        ) ++ windowHeader ++ List("nameKey:String(single)", "baseNameKey:String(single)"),
        researchers.map { case (id, name, nk, bk, mentions, resolved) =>
          List(
            id,
            "Researcher",
            name,
            resolved,
            mentions,
            resolved,
            if (id == "R1") "dblp:homepages/1/1;orcid:0000-0000-0000-0001" else "",
            "spark-graph-v1",
            Run
          ) ++ (for { w <- WindowLabels; (s, _) <- stemTypes } yield metrics
            .getOrElse(id, Map.empty)
            .getOrElse(s + "_" + w, "")) ++ List(nk, bk)
        }
      )
    )
    write(
      dir,
      "export/neptune/vertices/AuthorMention-00000.csv",
      csv(
        List(
          "~id",
          "~label",
          "matchPath:String(single)",
          "clusterSize:Int(single)",
          "graphVersion:String(single)",
          "runId:String(single)",
          "nameKey:String(single)",
          "baseNameKey:String(single)"
        ),
        List(
          List(
            "m-a",
            "AuthorMention",
            "name_orcid",
            "2",
            "spark-graph-v1",
            Run,
            "wei wang",
            "wei wang"
          ),
          List(
            "m-b",
            "AuthorMention",
            "exact_id",
            "2",
            "spark-graph-v1",
            Run,
            "wei wang",
            "wei wang"
          ),
          List(
            "m-c",
            "AuthorMention",
            "exact_id",
            "1",
            "spark-graph-v1",
            Run,
            "wei wang 0001",
            "wei wang"
          ),
          List("m-d", "AuthorMention", "exact_id", "1", "spark-graph-v1", Run, "", "")
        )
      )
    )
    write(
      dir,
      "export/neptune/vertices/Work-00000.csv",
      csv(
        List(
          "~id",
          "~label",
          "title:String(single)",
          "year:Int(single)",
          "teamSize:Long(single)",
          "venueId:String(single)",
          "runId:String(single)"
        ),
        List(
          List("W1", "Work", "Alpha, the \"first\"", "2023", "3", "V1", Run),
          List("W2", "Work", "Beta", "2024", "5", "V1", Run),
          List("W3", "Work", "Gamma", "2023", "5", "V2", Run),
          List("W4", "Work", "Delta (no year)", "", "9", "V2", Run),
          List("W5", "Work", "Epsilon", "2024", "2", "", Run)
        )
      )
    )
    write(
      dir,
      "export/neptune/vertices/Topic-00000.csv",
      csv(
        List("~id", "~label", "name:String(single)", "runId:String(single)"),
        List(
          List("T1", "Topic", "Graph Theory", Run),
          List("T2", "Topic", "Machine Learning", Run),
          List("T3", "Topic", "Graph Databases", Run)
        )
      )
    )
    write(
      dir,
      "export/neptune/vertices/Institution-00000.csv",
      csv(
        List(
          "~id",
          "~label",
          "name:String(single)",
          "country:String(single)",
          "runId:String(single)"
        ),
        List(
          List("I1", "Institution", "University of Graphs", "US", Run),
          List("I2", "Institution", "Graph Institute", "DE", Run),
          List("I3", "Institution", "Other Lab", "", Run)
        )
      )
    )
    write(
      dir,
      "export/neptune/vertices/DatasetSnapshot-00000.csv",
      csv(
        List(
          "~id",
          "~label",
          "datasetSnapshot:String(single)",
          "graphVersion:String(single)",
          "metricVersion:String(single)",
          "exportVersion:String(single)",
          "runId:String(single)"
        ),
        List(
          List(
            Run,
            "DatasetSnapshot",
            "dblp.reads",
            "spark-graph-v1",
            "spark-metrics-v1",
            "spark-exports-v1",
            Run
          )
        )
      )
    )
    val coHeader = List(
      "~id",
      "~from",
      "~to",
      "~label",
      "window:String",
      "windowStart:Int",
      "windowEnd:Int",
      "jointPublicationCount:Long",
      "firstCollaborationYear:Int",
      "lastCollaborationYear:Int",
      "supportingWorkIds:String",
      "supportingWorkCount:Int",
      "evidencePointer:String",
      "bothResolved:Bool",
      "graphVersion:String",
      "runId:String"
    )
    write(
      dir,
      "export/neptune/edges/COAUTHORED_WITH-00000.csv",
      csv(
        coHeader,
        List(
          coRow("e1-r1r2-all", "R1", "R2", "all", 3, List("W1", "W2", "W3")),
          coRow("e2-r3r1-all", "R3", "R1", "all", 5, List("W1", "W2", "W3", "W4", "W5")),
          coRow("e3-r1r4-all", "R1", "R4", "all", 3, List("W1", "W2", "W3")),
          coRow("e4-r2r3-all", "R2", "R3", "all", 2, List("W1", "W2")),
          coRow("e5-r4r5-all", "R4", "R5", "all", 1, List("W5")),
          coRow("e6-r1r2-2023", "R1", "R2", "2023", 1, List("W1"))
        )
      )
    )
    def plain(label: String, header: List[String], rows: List[List[String]]): Unit =
      write(dir, "export/neptune/edges/" + label + "-00000.csv", csv(header, rows))
    val authored = List(
      "R1" -> "W1",
      "R1" -> "W2",
      "R1" -> "W3",
      "R1" -> "W4",
      "R2" -> "W1",
      "R2" -> "W2",
      "R2" -> "W5"
    )
    plain(
      "AUTHORED",
      List("~id", "~from", "~to", "~label", "position:Int", "runId:String"),
      authored.zipWithIndex.map { case ((r, w), i) =>
        List("au" + i, r, w, "AUTHORED", i.toString, Run)
      }
    )
    plain(
      "HAS_TOPIC",
      List("~id", "~from", "~to", "~label", "score:Double", "runId:String"),
      List("W1" -> "T1", "W2" -> "T1", "W3" -> "T2", "W4" -> "T1", "W5" -> "T1").zipWithIndex.map {
        case ((w, t), i) => List("ht" + i, w, t, "HAS_TOPIC", "0.5", Run)
      }
    )
    plain(
      "AFFILIATED_WITH",
      List("~id", "~from", "~to", "~label", "affiliationRecordCount:Long", "runId:String"),
      List(
        ("R1", "I1", "4"),
        ("R1", "I2", "4"),
        ("R1", "I3", "9"),
        ("R2", "I1", "2"),
        ("R3", "I1", "7")
      ).zipWithIndex.map { case ((r, i, n), k) =>
        List("af" + k, r, i, "AFFILIATED_WITH", n, Run)
      }
    )
    plain(
      "RESOLVES_TO",
      List("~id", "~from", "~to", "~label", "matchPath:String", "runId:String"),
      List(
        List("rt-a", "m-a", "R2", "RESOLVES_TO", "name_orcid", Run),
        List("rt-b", "m-b", "R2", "RESOLVES_TO", "exact_id", Run),
        List("rt-c", "m-c", "R1", "RESOLVES_TO", "exact_id", Run),
        List("rt-d", "m-d", "R3", "RESOLVES_TO", "exact_id", Run)
      )
    )
    dir
  }

  /** The files as `(kind, relative path)`, vertices first, for loading through a loader. */
  def vertexDir: String = "export/neptune/vertices/"
  def edgeDir: String = "export/neptune/edges/"
}
