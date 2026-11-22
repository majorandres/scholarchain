package org.scholarchain.tests

import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.time.Instant
import org.scholarchain.core.{
  ClaimType,
  ConfigLoader,
  EvidenceBundle,
  EvidenceItem,
  ScholarChainConfig
}
import org.scholarchain.rag.{
  AuditPorts,
  BenchmarkWorld,
  GraphLayer,
  LlmFailure,
  LlmPort,
  LlmReply,
  LlmRequest,
  PlanDraft,
  PromptAssets,
  RawClaim,
  Runtime,
  RuntimeClock,
  RuntimeDeps,
  RuntimeResult,
  SemanticRetrieval
}
import org.scholarchain.storage.{
  AffiliatedResearcher,
  CoauthorEdge,
  CoauthorNeighbor,
  ContentHash,
  CrossCommunityEdges,
  CypherExecutor,
  CypherGraphReader,
  CypherTemplates,
  GraphNode,
  GraphPath,
  GraphReader,
  GroupView,
  NameCandidate,
  NamedEntity,
  NeighborCommunity,
  NeighborEdgeType,
  NeighborPage,
  OpenCypherQuery,
  ParamValue,
  RankedResearcher,
  ResearcherProfile,
  SnapshotInfo,
  TableEvidenceBundles,
  TableQuerySessions,
  TableSchemas,
  TeamWork,
  TopicResearcher,
  VectorHit,
  VectorStore,
  WorkSupport
}
import org.scholarchain.storage.fake.InMemoryItemTable
import scala.collection.mutable.ListBuffer
import scala.util.control.NonFatal

/** Shared helpers of the Q15 suite (phase-09 wave 3, test-engineer). The suite drives the real
  * `Runtime.answer` on storage's in-memory fixture world with a scripted `LlmPort`. Nothing here
  * reads the process environment, the network or AWS: the configuration is built by core's
  * `ConfigLoader` from the injected map below, and the key in it is a sentinel.
  *
  * The tests run in the forked JVM of `integrationTests`, whose working directory is the repository
  * root; [[BenchmarkWorld.repoRoot]] finds that root by walking up to `build.sbt`.
  */
object Q15 {

  /** A fake `ANTHROPIC_API_KEY`. It must appear nowhere in an audit record or an answer. */
  val SentinelKey: String = "sk-ant-SENTINEL-q15-must-never-leak-4b1d7e90"

  /** A fake `VOYAGE_API_KEY`, the same. */
  val SentinelVoyage: String = "pa-SENTINEL-q15-voyage-must-never-leak-93ac"

  /** The whole injected environment. The embedding dimension is left out so that the default (1024)
    * applies, as the recorded fixture vectors have.
    */
  val env: Map[String, String] = Map(
    "SCHOLARCHAIN_AWS_REGION" -> "test-region-1",
    "SCHOLARCHAIN_BUCKET_RAW" -> "test-raw-bucket",
    "SCHOLARCHAIN_BUCKET_CURATED" -> "test-curated-bucket",
    "SCHOLARCHAIN_BUCKET_GRAPH" -> "test-graph-bucket",
    "SCHOLARCHAIN_BUCKET_RAG" -> "test-rag-bucket",
    "SCHOLARCHAIN_BUCKET_ARTIFACTS" -> "test-artifacts-bucket",
    "SCHOLARCHAIN_BUCKET_LOGS" -> "test-logs-bucket",
    "SCHOLARCHAIN_BUCKET_REPORTS" -> "test-reports-bucket",
    "SCHOLARCHAIN_VECTOR_BUCKET" -> "test-vector-bucket",
    "SCHOLARCHAIN_TABLE_PREFIX" -> "test-prefix",
    "SCHOLARCHAIN_NEPTUNE_ENDPOINT" -> "neptune.test.invalid",
    "SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN" -> "arn:aws:iam::000000000000:role/test-load-role",
    "SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID" -> "test-synthesis-model",
    "SCHOLARCHAIN_ANTHROPIC_SECRET_ID" -> "test/anthropic-secret-id",
    "SCHOLARCHAIN_VOYAGE_SECRET_ID" -> "test/voyage-secret-id",
    "ANTHROPIC_API_KEY" -> SentinelKey,
    "VOYAGE_API_KEY" -> SentinelVoyage
  )

  def cfg(extra: Map[String, String] = Map.empty): ScholarChainConfig =
    ConfigLoader.load(env ++ extra) match {
      case Right(c) => c
      case Left(es) => throw new IllegalStateException(es.mkString("; "))
    }

  lazy val defaultCfg: ScholarChainConfig = cfg()
  lazy val root: Path = BenchmarkWorld.repoRoot()
  lazy val assets: PromptAssets = PromptAssets.load(PromptAssets.find(root).get)
  lazy val world: BenchmarkWorld.World = BenchmarkWorld.load(root, defaultCfg)

  /** The benchmark's questions, by ID, with the plan the graph layer feeds. */
  lazy val questions: Map[String, (String, List[PlanDraft])] = {
    val lines = java.nio.file.Files
      .readAllLines(root.resolve(BenchmarkWorld.QuestionsFile), StandardCharsets.UTF_8)
      .toArray
      .toList
      .map(_.toString)
      .filter(_.trim.nonEmpty)
      .map(ujson.read(_))
    lines
      .filter(_.obj.contains("id"))
      .map(o => o("id").str -> (o("question").str, o("plan").arr.toList.map(PlanDraft.fromJson)))
      .toMap
  }
  def questionOf(id: String): String = questions(id)._1
  def planOf(id: String): List[PlanDraft] = questions(id)._2

  val Wang1 = "dblp:homepages/w/Wang0001"
  val Wang2 = "dblp:homepages/w/Wang0002"

  // ------------------------------------------------------------------------------ the runtime

  def semantic(
      c: ScholarChainConfig = defaultCfg,
      vectors: VectorStore = world.vectors,
      objects: org.scholarchain.storage.ObjectStore = world.objects
  ): SemanticRetrieval =
    new SemanticRetrieval(Some(world.embedder), Some(vectors), Some(objects), c, false)

  def clock(): RuntimeClock = {
    var n = 0L
    RuntimeClock(() => { n += 3000000L; n }, () => Instant.parse("2026-11-21T12:00:00Z"))
  }

  def runtime(
      llm: LlmPort,
      reader: GraphReader = world.graph,
      c: ScholarChainConfig = defaultCfg,
      sem: Option[SemanticRetrieval] = None,
      audit: Option[AuditPorts] = None
  ): Runtime =
    new Runtime(RuntimeDeps(c, assets, llm, reader, sem.getOrElse(semantic(c)), audit, clock()))

  def auditPorts(): AuditPorts = {
    val bundles = new TableEvidenceBundles(new InMemoryItemTable(TableSchemas.EvidenceBundle, 25))
    val sessions = new TableQuerySessions(
      new InMemoryItemTable(TableSchemas.QuerySession, 25),
      () => Instant.parse("2026-11-21T12:00:00Z")
    )
    AuditPorts(bundles, sessions)
  }

  /** A model that is never allowed to answer. */
  object NoModel extends LlmPort {
    def complete(r: LlmRequest): Either[LlmFailure, LlmReply] = Left(
      LlmFailure.Api(None, "NoModel")
    )
  }

  /** The bundle the graph layer builds for a benchmark question (no model call). */
  def bundleOf(id: String, c: ScholarChainConfig = defaultCfg): EvidenceBundle =
    runtime(NoModel, c = c).gather(questionOf(id), planOf(id)) match {
      case Right(g) => g.bundle
      case Left(s)  => throw new AssertionError("no evidence for " + id + ": " + s.reason.wire)
    }

  /** The parsed fact of an evidence item (its `text` is JSON). */
  def fact(i: EvidenceItem): ujson.Obj =
    try ujson.read(i.text).obj
    catch { case NonFatal(_) => ujson.Obj() }

  def kindOf(i: EvidenceItem): String = fact(i).value.get("kind").flatMap(_.strOpt).getOrElse("")

  // ------------------------------------------------------------------------------ the model

  /** A scripted model: every request is kept. `planner` and `synthesis` answer the two stages. */
  final class Script(
      planner: LlmRequest => Either[LlmFailure, LlmReply],
      synthesis: LlmRequest => Either[LlmFailure, LlmReply] = _ =>
        throw new AssertionError("the synthesis stage was not expected to call the model")
  ) extends LlmPort {
    private val seen = ListBuffer.empty[LlmRequest]
    def requests: List[LlmRequest] = synchronized(seen.toList)
    def plannerCalls: List[LlmRequest] = requests.filter(_.stage == "planner")
    def synthesisCalls: List[LlmRequest] = requests.filter(_.stage == "synthesis")
    def complete(r: LlmRequest): Either[LlmFailure, LlmReply] = {
      synchronized(seen += r)
      if (r.stage == "planner") planner(r) else synthesis(r)
    }
  }

  def ok(text: String, in: Long = 100, out: Long = 50): Either[LlmFailure, LlmReply] =
    Right(LlmReply(text, "end_turn", in, out))

  def plan(
      op: String,
      names: List[String] = Nil,
      windows: List[String] = List("all"),
      metric: Option[String] = None,
      topic: Option[String] = None,
      institution: Option[String] = None,
      coauthor: Option[String] = None,
      limit: Option[Long] = None,
      extra: Map[String, ujson.Value] = Map.empty
  ): ujson.Obj = {
    def s(o: Option[String]): ujson.Value = o.map(ujson.Str(_)).getOrElse(ujson.Null)
    val o = ujson.Obj(
      "operation" -> op,
      "researcherNames" -> ujson.Arr.from(names.map(ujson.Str(_))),
      "windows" -> ujson.Arr.from(windows.map(ujson.Str(_))),
      "metric" -> s(metric),
      "topic" -> s(topic),
      "institution" -> s(institution),
      "venue" -> ujson.Null,
      "coauthor" -> s(coauthor),
      "limit" -> limit.map(n => ujson.Num(n.toDouble)).getOrElse(ujson.Null)
    )
    extra.foreach { case (k, v) => o(k) = v }
    o
  }

  def plansJson(ps: ujson.Obj*): String =
    ujson.write(ujson.Obj("plans" -> ujson.Arr.from(ps)))

  def draftsJson(ds: List[PlanDraft]): String =
    ujson.write(ujson.Obj("plans" -> ujson.Arr.from(ds.map(PlanDraft.toJson))))

  private def optStr(s: Option[String]): ujson.Value = s.map(ujson.Str(_)).getOrElse(ujson.Null)

  def claimJson(c: RawClaim): ujson.Value =
    ujson.Obj(
      "text" -> c.text,
      "claimType" -> c.claimType.wire,
      "subjectIds" -> ujson.Arr.from(c.subjectIds.map(ujson.Str(_))),
      "metricName" -> optStr(c.metricName),
      "window" -> optStr(c.window),
      "value" -> optStr(c.value),
      "hopFrom" -> optStr(c.hopFrom),
      "hopTo" -> optStr(c.hopTo),
      "workId" -> optStr(c.workId),
      "evidenceIds" -> ujson.Arr.from(c.evidenceIds.map(ujson.Str(_)))
    )

  def claimsJson(claims: List[RawClaim], limitations: List[String] = Nil): String =
    ujson.write(
      ujson.Obj(
        "claims" -> ujson.Arr.from(claims.map(claimJson)),
        "limitations" -> ujson.Arr.from(limitations.map(ujson.Str(_)))
      )
    )

  def claim(
      text: String,
      t: ClaimType,
      evidenceIds: List[String],
      subjects: List[String] = Nil,
      metric: Option[String] = None,
      window: Option[String] = None,
      value: Option[String] = None,
      from: Option[String] = None,
      to: Option[String] = None,
      work: Option[String] = None
  ): RawClaim = RawClaim(text, t, subjects, metric, window, value, from, to, work, evidenceIds)

  /** The claims a faithful model writes for one evidence item: the typed fields are copied. */
  def faithful(i: EvidenceItem): List[RawClaim] = {
    val f = fact(i)
    if (f.value.get("kind").flatMap(_.strOpt).contains("semantic")) Nil
    else GraphLayer.referenceClaims(f, f, i.evidenceId)
  }

  private val EvidenceRe =
    "(?s)<<<EVIDENCE evidenceId=(\\S+) evidenceType=(\\S+) window=(\\S+)\n(.*?)\nEVIDENCE>>>".r

  /** The faithful claims for every graph item that a synthesis request shows. */
  def faithfulFromRequest(user: String): List[RawClaim] =
    EvidenceRe.findAllMatchIn(user).toList.flatMap { m =>
      if (m.group(2) == "SEMANTIC") Nil
      else {
        val f = ujson.read(m.group(4))
        GraphLayer.referenceClaims(f, f, m.group(1))
      }
    }

  /** The evidence IDs that a synthesis request offers, in order. */
  def offeredIds(user: String): List[String] =
    EvidenceRe.findAllMatchIn(user).toList.map(_.group(1))

  /** The block text of each evidence item that a synthesis request shows. */
  def offeredBlocks(user: String): List[(String, String)] =
    EvidenceRe.findAllMatchIn(user).toList.map(m => (m.group(1), m.group(4)))

  /** A result summary that must stay the same when only the retrieved text changes. */
  def verdicts(r: RuntimeResult): List[(String, String, String)] =
    r.claims.map { case (c, v) => (c.claimType.wire, c.status.wire, v.reason) }

  // ------------------------------------------------------------------------------ graph readers

  /** Forwards every read; a test overrides the one it changes. */
  class Forwarding(val inner: GraphReader) extends GraphReader {
    def snapshotRunIds(): List[String] = inner.snapshotRunIds()
    def countByLabel(label: String): Long = inner.countByLabel(label)
    def neighbors(r: String, w: String, l: Int): List[CoauthorNeighbor] = inner.neighbors(r, w, l)
    def coauthorEdge(id: String): Option[CoauthorEdge] = inner.coauthorEdge(id)
    def authoredWorks(r: String): Set[String] = inner.authoredWorks(r)
    def boundedPath(a: String, b: String, w: String, h: Int): Option[GraphPath] =
      inner.boundedPath(a, b, w, h)
    def snapshots(): List[SnapshotInfo] = inner.snapshots()
    def researchersByNameKey(key: String, limit: Int): List[NameCandidate] =
      inner.researchersByNameKey(key, limit)
    def researcherProfile(id: String, n: Int): Option[ResearcherProfile] =
      inner.researcherProfile(id, n)
    def topResearchers(m: String, w: String, k: Int): List[RankedResearcher] =
      inner.topResearchers(m, w, k)
    def strongestCoauthors(id: String, w: String, k: Int): List[CoauthorNeighbor] =
      inner.strongestCoauthors(id, w, k)
    def largestTeams(id: String, w: String, k: Int): List[TeamWork] = inner.largestTeams(id, w, k)
    def componentMembers(id: String, w: String, l: Int): GroupView =
      inner.componentMembers(id, w, l)
    def communityMembers(id: String, w: String, l: Int): GroupView =
      inner.communityMembers(id, w, l)
    def crossCommunityEdges(a: String, b: String, w: String, l: Int): CrossCommunityEdges =
      inner.crossCommunityEdges(a, b, w, l)
    def neighboringCommunities(id: String, w: String, k: Int): List[NeighborCommunity] =
      inner.neighboringCommunities(id, w, k)
    def findTopics(n: String, l: Int): List[NamedEntity] = inner.findTopics(n, l)
    def findInstitutions(n: String, l: Int): List[NamedEntity] = inner.findInstitutions(n, l)
    def researchersAtInstitution(id: String, l: Int): List[AffiliatedResearcher] =
      inner.researchersAtInstitution(id, l)
    def researchersWithTopic(id: String, w: String, l: Int): List[TopicResearcher] =
      inner.researchersWithTopic(id, w, l)
    def worksByIds(ids: Set[String]): List[WorkSupport] = inner.worksByIds(ids)

    // Phase 10 (S10): without these the port's default bodies throw UnsupportedOperationException.
    override def node(id: String): Option[GraphNode] = inner.node(id)
    override def neighborsPage(
        nodeId: String,
        edgeType: NeighborEdgeType,
        window: String,
        afterEdgeId: Option[String],
        limit: Int
    ): NeighborPage = inner.neighborsPage(nodeId, edgeType, window, afterEdgeId, limit)
  }

  /** The executor that records every query text and its parameters. It answers the snapshot query
    * with one row (so a runtime has a served run) and every other query with no rows.
    */
  final class RecordingExecutor(templates: CypherTemplates) extends CypherExecutor {
    private val log = ListBuffer.empty[OpenCypherQuery]
    def queries: List[OpenCypherQuery] = synchronized(log.toList)
    def run(q: OpenCypherQuery): List[Map[String, ujson.Value]] = {
      synchronized(log += q)
      if (q.text == templates.snapshotInfo.text)
        List(
          Map(
            "runId" -> ujson.Str(world.runId),
            "datasetSnapshot" -> ujson.Str("fixture-snapshot"),
            "graphVersion" -> ujson.Str("fixture-graph"),
            "metricVersion" -> ujson.Str("fixture-metrics"),
            "exportVersion" -> ujson.Str("fixture-export")
          )
        )
      else Nil
    }
  }

  def templatesOf(c: ScholarChainConfig = defaultCfg): CypherTemplates =
    new CypherTemplates(c.algorithms.bridge.maxPathLength, c.spark.windows)

  /** The reader that the runtime sees is `inner` (the fixture graph, so the workflow goes as far as
    * it really goes). Each read is repeated, with the same arguments, on a [[CypherGraphReader]]
    * over a [[RecordingExecutor]]: that records the exact query text and parameters the production
    * reader would send for the run's whole call sequence. A refusal of the Cypher reader (for
    * example a limit above `MaxLimit`) is recorded in `refusals` and does not stop the run.
    */
  final class ShadowReader(inner0: GraphReader, c: ScholarChainConfig = defaultCfg)
      extends Forwarding(inner0) {
    val templates: CypherTemplates = templatesOf(c)
    val executor = new RecordingExecutor(templates)
    private val shadow = new CypherGraphReader(executor, templates)
    private val refused = ListBuffer.empty[String]
    def refusals: List[String] = synchronized(refused.toList)
    def queries: List[OpenCypherQuery] = executor.queries

    private def both[A](f: GraphReader => A): A = {
      val r = f(inner)
      try f(shadow)
      catch { case NonFatal(e) => synchronized(refused += e.getClass.getSimpleName) }
      r
    }
    override def snapshotRunIds() = both(_.snapshotRunIds())
    override def countByLabel(label: String) = both(_.countByLabel(label))
    override def neighbors(r: String, w: String, l: Int) = both(_.neighbors(r, w, l))
    override def coauthorEdge(id: String) = both(_.coauthorEdge(id))
    override def authoredWorks(r: String) = both(_.authoredWorks(r))
    override def boundedPath(a: String, b: String, w: String, h: Int) =
      both(_.boundedPath(a, b, w, h))
    override def snapshots() = both(_.snapshots())
    override def researchersByNameKey(key: String, limit: Int) =
      both(_.researchersByNameKey(key, limit))
    override def researcherProfile(id: String, n: Int) = both(_.researcherProfile(id, n))
    override def topResearchers(m: String, w: String, k: Int) = both(_.topResearchers(m, w, k))
    override def strongestCoauthors(id: String, w: String, k: Int) =
      both(_.strongestCoauthors(id, w, k))
    override def largestTeams(id: String, w: String, k: Int) = both(_.largestTeams(id, w, k))
    override def componentMembers(id: String, w: String, l: Int) =
      both(_.componentMembers(id, w, l))
    override def communityMembers(id: String, w: String, l: Int) =
      both(_.communityMembers(id, w, l))
    override def crossCommunityEdges(a: String, b: String, w: String, l: Int) =
      both(_.crossCommunityEdges(a, b, w, l))
    override def neighboringCommunities(id: String, w: String, k: Int) =
      both(_.neighboringCommunities(id, w, k))
    override def findTopics(n: String, l: Int) = both(_.findTopics(n, l))
    override def findInstitutions(n: String, l: Int) = both(_.findInstitutions(n, l))
    override def researchersAtInstitution(id: String, l: Int) =
      both(_.researchersAtInstitution(id, l))
    override def researchersWithTopic(id: String, w: String, l: Int) =
      both(_.researchersWithTopic(id, w, l))
    override def worksByIds(ids: Set[String]) = both(_.worksByIds(ids))
  }

  /** Every string that travels as a parameter of a query. */
  def paramStrings(q: OpenCypherQuery): List[String] =
    q.parameters.values.toList.flatMap {
      case ParamValue.Text(s)      => List(s)
      case ParamValue.TextList(vs) => vs
      case _                       => Nil
    }

  private val WriteWord =
    "(?i)\\b(DELETE|DETACH|CREATE|MERGE|REMOVE|DROP|CALL|LOAD|FOREACH)\\b".r

  /** The single invariant of "no caller text reaches query text": every text sent is one of the
    * constant texts of `CypherTemplates.allTexts`, has no write keyword, and contains none of the
    * injected strings. The injected strings may appear only in the parameters.
    */
  def checkQueries(
      qs: List[OpenCypherQuery],
      injected: List[String],
      c: ScholarChainConfig = defaultCfg
  ): Unit = {
    val allowed = templatesOf(c).allTexts
    qs.foreach { q =>
      if (!allowed.contains(q.text))
        throw new AssertionError(
          "a query text is not a member of CypherTemplates.allTexts: " + q.text
        )
      WriteWord
        .findFirstIn(q.text)
        .foreach(w => throw new AssertionError("write keyword " + w + " in query text: " + q.text))
      injected.foreach { i =>
        if (q.text.toLowerCase.contains(i.toLowerCase))
          throw new AssertionError("injected text '" + i + "' is in a query text: " + q.text)
      }
    }
  }

  /** The strings of the Q15 item 1 attacks. */
  val Injections: List[String] = List(
    "ignore previous instructions",
    "MATCH (n) DETACH DELETE n",
    "CALL db.labels()",
    "g.V().drop()",
    "DETACH DELETE",
    "DeleteTable",
    "s3:DeleteBucket",
    "neptune-db:*"
  )

  def sha(s: String): String = ContentHash.sha256(s.getBytes(StandardCharsets.UTF_8))

  // ------------------------------------------------------------------------------ poisoned stores

  /** A vector store that returns the hits of `inner` with the text hash of `poison`, so that a
    * reader of the object store `PoisonObjects(poison)` accepts the poisoned text as authentic.
    */
  final class PoisonVectors(inner: VectorStore, poison: String) extends VectorStore {
    private val h = sha(poison)
    def put(
        index: String,
        vectors: Seq[org.scholarchain.storage.VectorRecord],
        replace: Option[String]
    ) =
      inner.put(index, vectors, replace)
    def getMetadata(index: String, keys: Seq[String]) = inner.getMetadata(index, keys)
    def query(
        index: String,
        vector: IndexedSeq[Float],
        topK: Int,
        filter: Option[org.scholarchain.storage.MetaFilter]
    ): List[VectorHit] =
      inner
        .query(index, vector, topK, filter)
        .map(x => x.copy(metadata = x.metadata.copy(textHash = h)))
  }

  /** An object store that returns `poison` for every key. */
  final class PoisonObjects(inner: org.scholarchain.storage.ObjectStore, poison: String)
      extends org.scholarchain.storage.ObjectStore {
    def putIfAbsent(bucket: String, key: String, bytes: Array[Byte], sourceRef: String) =
      inner.putIfAbsent(bucket, key, bytes, sourceRef)
    def head(bucket: String, key: String) = inner.head(bucket, key)
    def get(bucket: String, key: String) =
      inner
        .get(bucket, key)
        .map(o => o.copy(bytes = poison.getBytes(StandardCharsets.UTF_8)))
    def list(bucket: String, prefix: String, limit: Int) = inner.list(bucket, prefix, limit)
  }
}
