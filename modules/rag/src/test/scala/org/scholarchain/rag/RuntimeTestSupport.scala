package org.scholarchain.rag

import org.scholarchain.core.{ConfigLoader, ScholarChainConfig}
import org.scholarchain.storage.{
  CoauthorEdge,
  CoauthorNeighbor,
  GraphNode,
  GraphPath,
  GraphReader,
  NeighborEdgeType,
  NeighborPage,
  GroupView,
  NameCandidate,
  NamedEntity,
  NeighborCommunity,
  RankedResearcher,
  ResearcherProfile,
  SnapshotInfo,
  TableEvidenceBundles,
  TableQuerySessions,
  TableSchemas,
  TeamWork,
  TopicResearcher,
  AffiliatedResearcher,
  CrossCommunityEdges,
  WorkSupport
}
import org.scholarchain.storage.fake.InMemoryItemTable

import java.nio.file.Path
import java.time.Instant
import scala.collection.mutable.ListBuffer

/** Shared helpers of the runtime specs. Nothing here reaches the network: the model is a scripted
  * fake, the graph is the benchmark world on storage's in-memory fake, the vectors are the recorded
  * Phase 8 fixture.
  */
object RT {

  lazy val cfg: ScholarChainConfig = RagTestConfig.defaultDimensionCfg
  lazy val root: Path = RagFiles.repoRoot.toPath
  lazy val assets: PromptAssets = PromptAssets.load(PromptAssets.find(root).get)
  lazy val world: BenchmarkWorld.World = BenchmarkWorld.load(root, cfg)
  lazy val questions: List[BenchmarkQuestion] =
    BenchmarkQuestions.load(root.resolve(BenchmarkWorld.QuestionsFile))

  def question(id: String): BenchmarkQuestion = questions.find(_.id == id).get

  /** A configuration with some `SCHOLARCHAIN_*` settings changed. */
  def cfgWith(extra: Map[String, String]): ScholarChainConfig =
    ConfigLoader.load(RagTestConfig.env - "SCHOLARCHAIN_EMBEDDING_DIMENSION" ++ extra) match {
      case Right(c) => c
      case Left(es) => throw new IllegalStateException(es.mkString("; "))
    }

  val Clock: RuntimeClock = {
    var n = 0L
    RuntimeClock(() => { n += 3000000L; n }, () => Instant.parse("2026-11-21T12:00:00Z"))
  }

  final class Ports {
    val bundlesTable = new InMemoryItemTable(TableSchemas.EvidenceBundle, 25)
    val sessionsTable = new InMemoryItemTable(TableSchemas.QuerySession, 25)
    val bundles = new TableEvidenceBundles(bundlesTable)
    val sessions =
      new TableQuerySessions(sessionsTable, () => Instant.parse("2026-11-21T12:00:00Z"))
    def ports: AuditPorts = AuditPorts(bundles, sessions)
  }

  def semantic(c: ScholarChainConfig = cfg): SemanticRetrieval =
    new SemanticRetrieval(
      Some(world.embedder),
      Some(world.vectors),
      Some(world.objects),
      c,
      restrictToRun = false
    )

  def runtime(
      llm: LlmPort,
      reader: GraphReader = world.graph,
      ports: Option[Ports] = None,
      c: ScholarChainConfig = cfg
  ): Runtime =
    new Runtime(
      RuntimeDeps(c, assets, llm, reader, semantic(c), ports.map(_.ports), Clock)
    )

  lazy val served: ServedRun = {
    val s = world.graph.snapshots().head
    ServedRun(s.runId, s.datasetSnapshot.get, s.graphVersion.get, s.metricVersion.get)
  }

  def draft(
      op: String,
      names: List[String] = Nil,
      windows: List[String] = List("all"),
      metric: Option[String] = None,
      topic: Option[String] = None,
      institution: Option[String] = None,
      coauthor: Option[String] = None,
      limit: Option[Long] = None
  ): PlanDraft = PlanDraft(op, names, windows, metric, topic, institution, None, coauthor, limit)

  /** The bundle that the graph layer builds for a benchmark question. */
  def bundleOf(id: String): org.scholarchain.core.EvidenceBundle =
    runtime(NoLlm).gather(question(id).question, question(id).plan) match {
      case Right(g) => g.bundle
      case Left(s)  => throw new AssertionError("no evidence for " + id + ": " + s.reason.wire)
    }

  object NoLlm extends LlmPort {
    def complete(r: LlmRequest): Either[LlmFailure, LlmReply] = Left(
      LlmFailure.Api(None, "NoModel")
    )
  }
}

/** A scripted model: every request is kept, the answer comes from `f`. */
final class ScriptedLlm(f: LlmRequest => Either[LlmFailure, LlmReply]) extends LlmPort {
  private val seen: ListBuffer[LlmRequest] = ListBuffer.empty
  def requests: List[LlmRequest] = synchronized(seen.toList)
  def complete(r: LlmRequest): Either[LlmFailure, LlmReply] = synchronized {
    seen += r
    f(r)
  }
}

object Scripted {
  def reply(
      text: String,
      in: Long = 100,
      out: Long = 50,
      stop: String = "end_turn"
  ): Either[LlmFailure, LlmReply] =
    Right(LlmReply(text, stop, in, out))
}

/** A model that answers faithfully: the planner returns the expected plan of the benchmark
  * question, the synthesis states every deterministic fact of the bundle, with the typed fields
  * copied. It is what the benchmark's expected claims look like.
  */
final class FaithfulModel(qs: List[BenchmarkQuestion]) extends LlmPort {

  private val QuestionRe = "(?s)<<<QUESTION\n(.*?)\nQUESTION>>>".r
  private val EvidenceRe =
    "(?s)<<<EVIDENCE evidenceId=(\\S+) evidenceType=(\\S+) window=(\\S+)\n(.*?)\nEVIDENCE>>>".r

  def questionOf(user: String): Option[BenchmarkQuestion] =
    QuestionRe.findFirstMatchIn(user).flatMap(m => qs.find(_.question == m.group(1)))

  def complete(r: LlmRequest): Either[LlmFailure, LlmReply] = {
    val q = questionOf(r.user)
    r.stage match {
      case "planner" =>
        val plans = q.map(_.plan).getOrElse(Nil)
        Scripted.reply(
          ujson.write(ujson.Obj("plans" -> ujson.Arr.from(plans.map(PlanDraft.toJson)))),
          700,
          120
        )
      case _ =>
        Scripted.reply(claimsJson(synthesisClaims(r.user), Nil), 2500, 400)
    }
  }

  /** The claims a faithful model writes for the evidence in a synthesis request. */
  def synthesisClaims(user: String): List[RawClaim] =
    EvidenceRe.findAllMatchIn(user).toList.flatMap { m =>
      val fact = ujson.read(m.group(4))
      if (m.group(2) == "SEMANTIC")
        List(
          RawClaim(
            "The retrieved context describes related material.",
            org.scholarchain.core.ClaimType.DescriptiveClaim,
            Nil,
            None,
            None,
            None,
            None,
            None,
            None,
            List(m.group(1))
          )
        )
      else GraphLayer.referenceClaims(fact, fact, m.group(1))
    }

  def claimsJson(claims: List[RawClaim], limits: List[String]): String =
    ujson.write(
      ujson.Obj(
        "claims" -> ujson.Arr.from(claims.map(claimJson)),
        "limitations" -> ujson.Arr.from(limits.map(ujson.Str(_)))
      )
    )

  def claimJson(c: RawClaim): ujson.Value =
    ujson.Obj(
      "text" -> c.text,
      "claimType" -> c.claimType.wire,
      "subjectIds" -> ujson.Arr.from(c.subjectIds.map(ujson.Str(_))),
      "metricName" -> Facts.str(c.metricName),
      "window" -> Facts.str(c.window),
      "value" -> Facts.str(c.value),
      "hopFrom" -> Facts.str(c.hopFrom),
      "hopTo" -> Facts.str(c.hopTo),
      "workId" -> Facts.str(c.workId),
      "evidenceIds" -> ujson.Arr.from(c.evidenceIds.map(ujson.Str(_)))
    )
}

/** A reader that forwards every read, so a test can change one. */
class ForwardingReader(val inner: GraphReader) extends GraphReader {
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
  def componentMembers(id: String, w: String, l: Int): GroupView = inner.componentMembers(id, w, l)
  def communityMembers(id: String, w: String, l: Int): GroupView = inner.communityMembers(id, w, l)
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
  override def node(id: String): Option[GraphNode] = inner.node(id)
  override def neighborsPage(
      nodeId: String,
      edgeType: NeighborEdgeType,
      window: String,
      afterEdgeId: Option[String],
      limit: Int
  ): NeighborPage = inner.neighborsPage(nodeId, edgeType, window, afterEdgeId, limit)
}
