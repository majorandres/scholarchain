package org.scholarchain.rag

import org.scholarchain.core.ScholarChainConfig
import org.scholarchain.storage.{
  BackedVectorStore,
  ContentHash,
  EmbeddingFailure,
  EmbeddingPort,
  EmbeddingResult,
  GraphLoadKind,
  GraphLoadRequest,
  GraphLoadState,
  InputType,
  MetaValue,
  ObjectStore,
  RetryPolicy,
  SemanticUnit,
  VectorIndexNames,
  VectorMetadata,
  VectorRecord,
  VectorStore,
  VectorValidator
}
import org.scholarchain.storage.fake.{
  FakeGraphLoader,
  InMemoryGraph,
  InMemoryObjectStore,
  InMemoryVectorBackend
}

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}

/** The fixture world of `benchmark-v1` (phase-09 Q13, D14): the Phase 6 fixture graph rebuilt on
  * storage's main-scope fakes, plus the Phase 8 semantic fixture. It is data under
  * `modules/rag/src/test/resources`, read by path from the repository root, so `rag`'s tests, the
  * `AskMain` benchmark modes and the cross-module tests all build the same world. No network, no
  * AWS.
  *
  * The graph is loaded through the fakes' public loading API: Gremlin CSV text, written to an
  * in-memory object store and loaded by [[FakeGraphLoader]] into an [[InMemoryGraph]]. The
  * `nameKey` and `baseNameKey` columns are in the Researcher and AuthorMention files (D17).
  */
object BenchmarkWorld {

  val WorldFile = "modules/rag/src/test/resources/benchmark/world.json"
  val QuestionsFile = "modules/rag/src/test/resources/benchmark/benchmark-v1.jsonl"
  val RecordingFile = "modules/rag/src/test/resources/benchmark/recording-v1.jsonl"
  val FixtureDir = "modules/rag/src/test/resources/fixture"

  /** The nearest parent of the working directory that holds `build.sbt`. */
  def repoRoot(): Path = {
    var d: Path = Paths.get(System.getProperty("user.dir")).toAbsolutePath.normalize()
    while (d != null && !Files.exists(d.resolve("build.sbt"))) d = d.getParent
    if (d == null)
      throw new IllegalStateException("build.sbt not found above the working directory")
    d
  }

  /** The graph, the semantic stores, and the run that the graph reports. */
  final case class World(
      graph: InMemoryGraph,
      vectors: VectorStore,
      objects: ObjectStore,
      embedder: EmbeddingPort,
      runId: String
  )

  def load(root: Path, cfg: ScholarChainConfig): World = {
    val graph = loadGraph(root, cfg)
    val (v, o, e) = loadSemantic(root, cfg)
    World(graph, v, o, e, ujson.read(Files.readString(root.resolve(WorldFile)))("runId").str)
  }

  // ------------------------------------------------------------------------------ graph

  private def q(s: String): String =
    if (s.exists(c => c == ',' || c == '"' || c == '\n')) "\"" + s.replace("\"", "\"\"") + "\""
    else s

  private def csv(header: List[String], rows: List[List[String]]): String =
    (header :: rows).map(_.map(q).mkString(",")).mkString("", "\n", "\n")

  private val StemTypes: List[(String, String)] = List(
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

  /** The compact metric keys of world.json and the stored property stem each one is. */
  private val Compact: Map[String, String] = Map(
    "P" -> "publicationCount",
    "C" -> "distinctCoauthorCount",
    "T" -> "totalCoauthorOccurrences",
    "A" -> "averageCoauthorsPerPaper",
    "M" -> "maxCoauthorsOnOnePaper",
    "W" -> "weightedDegree",
    "crossDeg" -> "crossCommunityDegree",
    "extComm" -> "externalCommunitiesTouched",
    "partCoef" -> "participationCoefficient",
    "core" -> "coreness",
    "compId" -> "componentId",
    "compSize" -> "componentSize",
    "commId" -> "communityId",
    "commSize" -> "communitySize"
  )

  private def cell(v: ujson.Value): String = v match {
    case ujson.Str(s) => s
    case ujson.Num(d) => if (d == math.rint(d)) d.toLong.toString else d.toString
    case ujson.Null   => ""
    case ujson.True   => "true"
    case ujson.False  => "false"
    case other        => throw new IllegalArgumentException("world.json: unexpected value " + other)
  }

  private def loadGraph(root: Path, cfg: ScholarChainConfig): InMemoryGraph = {
    val w = ujson.read(Files.readString(root.resolve(WorldFile)))
    val run = w("runId").str
    val gv = w("graphVersion").str
    val labels = cfg.spark.windows.keys.toList.sorted
    val objects = new InMemoryObjectStore
    val bucket = "benchmark-world"
    def put(key: String, text: String): Unit =
      objects.putIfAbsent(bucket, key, text.getBytes(StandardCharsets.UTF_8), "benchmark-world")

    val windowHeader =
      for { l <- labels; (s, t) <- StemTypes } yield s + "_" + l + ":" + t + "(single)"
    val researchers = w("researchers").arr.toList.map(_.obj)
    put(
      "vertices/Researcher-00000.csv",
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
        researchers.map { r =>
          val metrics = r("metrics").obj
          List(
            r("id").str,
            "Researcher",
            r("name").str,
            cell(r("resolved")),
            cell(r("mentions")),
            cell(r("resolved")),
            r("externalIds").str,
            gv,
            run
          ) ++ (for {
            l <- labels
            (stem, _) <- StemTypes
          } yield {
            val key = Compact.collectFirst { case (k, s) if s == stem => k }
            (for { k <- key; wm <- metrics.get(l); v <- wm.obj.get(k) } yield cell(v)).getOrElse("")
          }) ++ List(r("nameKey").str, r("baseNameKey").str)
        }
      )
    )
    val mentions = w("mentions").arr.toList.map(_.obj)
    put(
      "vertices/AuthorMention-00000.csv",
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
        mentions.map(m =>
          List(
            m("id").str,
            "AuthorMention",
            m("matchPath").str,
            cell(m("clusterSize")),
            gv,
            run,
            m("nameKey").str,
            m("baseNameKey").str
          )
        )
      )
    )
    put(
      "vertices/Work-00000.csv",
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
        w("works").arr.toList
          .map(_.obj)
          .map(x =>
            List(x("id").str, "Work", x("title").str, cell(x("year")), cell(x("teamSize")), "", run)
          )
      )
    )
    put(
      "vertices/Topic-00000.csv",
      csv(
        List("~id", "~label", "name:String(single)", "runId:String(single)"),
        w("topics").arr.toList.map(_.obj).map(x => List(x("id").str, "Topic", x("name").str, run))
      )
    )
    put(
      "vertices/Institution-00000.csv",
      csv(
        List(
          "~id",
          "~label",
          "name:String(single)",
          "country:String(single)",
          "runId:String(single)"
        ),
        w("institutions").arr.toList
          .map(_.obj)
          .map(x => List(x("id").str, "Institution", x("name").str, x("country").str, run))
      )
    )
    put(
      "vertices/DatasetSnapshot-00000.csv",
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
            run,
            "DatasetSnapshot",
            w("datasetSnapshot").str,
            gv,
            w("metricVersion").str,
            w("exportVersion").str,
            run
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
    put(
      "edges/COAUTHORED_WITH-00000.csv",
      csv(
        coHeader,
        w("edges").arr.toList.map(_.obj).map { e =>
          val (a, b, l) = (e("a").str, e("b").str, e("window").str)
          val id = "edge:" + a + "|" + b + "|" + l
          val ws = e("works").arr.toList.map(_.str).sorted
          val range = cfg.spark.windows(l)
          List(
            id,
            a,
            b,
            "COAUTHORED_WITH",
            l,
            range.startYear.toString,
            range.endYear.toString,
            cell(e("joint")),
            cell(e("first")),
            cell(e("last")),
            ws.mkString(";"),
            ws.size.toString,
            "export/evidence/coauthor/shard=0000.jsonl#" + id,
            "true",
            gv,
            run
          )
        }
      )
    )
    val authored = w("works").arr.toList.map(_.obj).flatMap { x =>
      x("authors").arr.toList.map(_.str).zipWithIndex.map { case (r, i) => (r, x("id").str, i) }
    }
    put(
      "edges/AUTHORED-00000.csv",
      csv(
        List("~id", "~from", "~to", "~label", "position:Int", "runId:String"),
        authored.map { case (r, wk, i) =>
          List("au:" + r + "|" + wk, r, wk, "AUTHORED", i.toString, run)
        }
      )
    )
    val topics = w("works").arr.toList.map(_.obj).flatMap { x =>
      x("topics").arr.toList.map(_.str).map(t => (x("id").str, t))
    }
    put(
      "edges/HAS_TOPIC-00000.csv",
      csv(
        List("~id", "~from", "~to", "~label", "score:Double", "runId:String"),
        topics.map { case (wk, t) => List("ht:" + wk + "|" + t, wk, t, "HAS_TOPIC", "0.5", run) }
      )
    )
    put(
      "edges/AFFILIATED_WITH-00000.csv",
      csv(
        List("~id", "~from", "~to", "~label", "affiliationRecordCount:Long", "runId:String"),
        w("affiliations").arr.toList
          .map(_.obj)
          .map(a =>
            List(
              "af:" + a("researcher").str + "|" + a("institution").str,
              a("researcher").str,
              a("institution").str,
              "AFFILIATED_WITH",
              cell(a("count")),
              run
            )
          )
      )
    )
    put(
      "edges/RESOLVES_TO-00000.csv",
      csv(
        List("~id", "~from", "~to", "~label", "matchPath:String", "runId:String"),
        mentions.map(m =>
          List(
            "rt:" + m("id").str,
            m("id").str,
            m("resolvesTo").str,
            "RESOLVES_TO",
            m("matchPath").str,
            run
          )
        )
      )
    )

    val graph = new InMemoryGraph(cfg.algorithms.bridge.maxPathLength, cfg.spark.windows)
    val loader = new FakeGraphLoader(graph, objects)
    def load(kind: GraphLoadKind, prefix: String): Unit = {
      val st =
        loader.status(loader.startLoad(GraphLoadRequest(kind, "s3://" + bucket + "/" + prefix)))
      if (st.state != GraphLoadState.Succeeded)
        throw new IllegalStateException(
          "the benchmark world did not load: " + st.state + " " + st.errors.mkString("; ")
        )
    }
    load(GraphLoadKind.Vertices, "vertices/")
    load(GraphLoadKind.Edges, "edges/")
    graph
  }

  // ------------------------------------------------------------------------------ semantic

  /** Answers only the questions whose text is a recorded Phase 8 fixture query, with the recorded
    * vector. Any other question is a permanent embedding failure, so the semantic stage is skipped
    * for it (no Voyage call, ever, in the benchmark).
    */
  final class RecordedQueryEmbedding(byText: Map[String, IndexedSeq[Float]], modelVersion: String)
      extends EmbeddingPort {
    def embed(texts: Seq[String], inputType: InputType): Either[EmbeddingFailure, EmbeddingResult] =
      texts.toList match {
        case List(t) if inputType == InputType.Query && byText.contains(t.trim) =>
          Right(EmbeddingResult(Vector(byText(t.trim)), modelVersion, 0L, 1))
        case _ =>
          Left(EmbeddingFailure.Permanent(None, 1, "no recorded query vector for this question"))
      }
  }

  /** The Phase 8 fixture: units rendered with the real templates, their recorded vectors in an
    * in-memory index, their text in an in-memory object store, and the recorded query vectors.
    */
  def loadSemantic(
      root: Path,
      cfg: ScholarChainConfig
  ): (VectorStore, ObjectStore, EmbeddingPort) = {
    val dir = root.resolve(FixtureDir)
    val vectors = FixtureVectors.parse(Files.readAllBytes(dir.resolve("vectors.jsonl")))
    val units = new String(
      Files.readAllBytes(dir.resolve("units.jsonl")),
      StandardCharsets.UTF_8
    ).linesIterator
      .filter(_.trim.nonEmpty)
      .toList
      .map(SemanticUnit.parseRecord(_))
    val ix = cfg.storage.vectorIndexes
    val store = new BackedVectorStore(
      new InMemoryVectorBackend(),
      VectorIndexNames.all(ix),
      new VectorValidator(cfg.embedding.dimension),
      cfg.storage.batch.s3VectorsPut,
      cfg.storage.batch.getVectors,
      RetryPolicy(cfg.storage.retry),
      _ => false
    )
    val objects = new InMemoryObjectStore
    val bucket = "benchmark-text"
    val byKey = vectors.units.map(u => u.key -> u).toMap
    units.foreach { rec =>
      val u = byKey.getOrElse(
        rec.unit.vectorKey,
        throw new IllegalStateException("no recorded vector for " + rec.unit.vectorKey)
      )
      val rendered = Templates.renderer(rec) match {
        case Right(r)  => r
        case Left(why) => throw new IllegalStateException("fixture unit does not render: " + why)
      }
      val bytes = rendered.text.getBytes(StandardCharsets.UTF_8)
      val hash = ContentHash.sha256(bytes)
      val key = "text/" + hash + ".txt"
      objects.putIfAbsent(bucket, key, bytes, "benchmark-fixture")
      val md = VectorMetadata(
        rec.unit.filterable ++ Map[String, MetaValue](
          VectorMetadata.EmbeddingModel -> MetaValue.Text(vectors.modelVersion),
          VectorMetadata.TemplateVersion -> MetaValue.Text(u.templateVersion)
        ),
        "s3://" + bucket + "/" + key,
        hash
      )
      val res = store.put(u.index, List(VectorRecord(u.key, u.vector, md)), None)
      if (res.rejected.nonEmpty)
        throw new IllegalStateException("fixture vector rejected: " + res.rejected.head.reason)
    }
    val expect = ujson.read(Files.readString(dir.resolve("expectations.json")))
    val byId = vectors.queries.map(x => x.id -> x.vector).toMap
    val byText = expect("queries").arr.toList.map { qq =>
      qq("query").str.trim -> byId(qq("id").str)
    }.toMap
    (store, objects, new RecordedQueryEmbedding(byText, vectors.modelVersion))
  }
}
