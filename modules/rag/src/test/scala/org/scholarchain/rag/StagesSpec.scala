package org.scholarchain.rag

import org.scholarchain.core.{AbstentionReason, QueryOperation}
import org.scholarchain.storage.{
  EmbeddingFailure,
  EmbeddingPort,
  EmbeddingResult,
  GraphReader,
  InputType,
  MetaFilter,
  MetaValue,
  VectorHit,
  VectorStore
}

import java.lang.reflect.{InvocationHandler, InvocationTargetException, Method, Proxy}
import scala.collection.mutable

/** Which `GraphReader` reads each operation uses: the graph query templates per operation. A reader
  * wrapped in a proxy logs every top-level read, so the test sees exactly what a question reaches.
  */
class OperationReadsSpec extends munit.FunSuite {

  private def logging(target: GraphReader, log: mutable.LinkedHashSet[String]): GraphReader =
    Proxy
      .newProxyInstance(
        getClass.getClassLoader,
        Array[Class[?]](classOf[GraphReader]),
        new InvocationHandler {
          def invoke(proxy: Any, m: Method, args: Array[AnyRef]): AnyRef = {
            log += m.getName
            try m.invoke(target, Option(args).getOrElse(Array.empty[AnyRef]): _*)
            catch { case e: InvocationTargetException => throw e.getCause }
          }
        }
      )
      .asInstanceOf[GraphReader]

  /** The reads each operation may use, besides the name lookup that its researchers need. */
  private val Reads: Map[QueryOperation, Set[String]] = Map(
    QueryOperation.ResearcherRanking -> Set("topResearchers"),
    QueryOperation.BridgeRanking -> Set("topResearchers", "researcherProfiles"),
    QueryOperation.MaxTeamSize -> Set("largestTeams"),
    QueryOperation.DirectCoauthors -> Set("strongestCoauthors", "researcherProfiles", "worksByIds"),
    QueryOperation.ShortestPath -> Set("boundedPath", "researcherProfiles", "worksByIds"),
    QueryOperation.ComponentLookup -> Set("componentMembers"),
    QueryOperation.CommunityComparison -> Set(
      "communityMembers",
      "crossCommunityEdges",
      "neighboringCommunities"
    ),
    QueryOperation.TemporalComparison -> Set.empty,
    QueryOperation.TopicFilter -> Set("findTopics", "researchersWithTopic"),
    QueryOperation.InstitutionFilter -> Set("findInstitutions", "researchersAtInstitution"),
    QueryOperation.SemanticExplanation -> Set.empty
  )

  private val Always = Set("snapshots")
  private val Resolver = Set("researchersByNameKey", "researcherProfile")
  private val Hints =
    Set("researcherProfiles", "findTopics", "researchersWithTopic", "strongestCoauthors")

  test(
    "each operation reaches only the reads of its own templates, and never a write or a raw scan"
  ) {
    RT.questions.filter(_.plan.nonEmpty).foreach { q =>
      val log = mutable.LinkedHashSet.empty[String]
      val rt = RT.runtime(RT.NoLlm, reader = logging(RT.world.graph, log))
      rt.gather(q.question, q.plan)
      val ops = q.plan.map(d => QueryOperation.fromWire(d.operation).get)
      val allowed = Always ++ Resolver ++ Hints ++ ops.flatMap(Reads)
      assert(log.toSet.subsetOf(allowed), q.id + ": " + (log.toSet -- allowed))
    }
  }

  test("the reads of one operation are exactly its templates (spot checks)") {
    def reads(id: String): Set[String] = {
      val log = mutable.LinkedHashSet.empty[String]
      val q = RT.question(id)
      RT.runtime(RT.NoLlm, reader = logging(RT.world.graph, log)).gather(q.question, q.plan)
      log.toSet
    }
    assertEquals(reads("b01"), Set("snapshots", "topResearchers"))
    assertEquals(
      reads("b06"),
      Set("snapshots", "researchersByNameKey", "researcherProfile", "largestTeams")
    )
    assertEquals(
      reads("b13") -- Set("researcherProfiles"),
      Set("snapshots", "researchersByNameKey", "researcherProfile", "boundedPath", "worksByIds")
    )
    assertEquals(reads("b37"), Set("snapshots"))
    assertEquals(reads("b49"), Set("snapshots"))
  }

  test("GraphReader has no write method: the runtime holds only read access") {
    val names = classOf[GraphReader].getMethods.map(_.getName.toLowerCase).toSet
    List("put", "write", "delete", "drop", "load", "update", "insert", "remove", "create", "start")
      .foreach { w =>
        assert(!names.exists(_.startsWith(w)), w)
      }
  }

  test(
    "hostile text in a name, topic or institution is only ever a parameter value and only abstains"
  ) {
    val hostile = "x' OR 1=1 DETACH DELETE n; g.V().drop(); aws s3 rm --recursive s3://b"
    val log = mutable.LinkedHashSet.empty[String]
    val rt = RT.runtime(RT.NoLlm, reader = logging(RT.world.graph, log))
    List(
      RT.draft("DIRECT_COAUTHORS", List(hostile)),
      RT.draft("TOPIC_FILTER", topic = Some(hostile)),
      RT.draft("INSTITUTION_FILTER", institution = Some(hostile))
    ).foreach { d =>
      val r = rt.gather("q", List(d))
      assert(r.isLeft, d.operation)
      assert(
        Set(AbstentionReason.ResearcherNotFound, AbstentionReason.InsufficientEvidence).contains(
          r.left.toOption.get.reason
        )
      )
    }
  }
}

/** The SemanticContext stage: the query vector, the run filter, and failures that skip instead of
  * failing the question.
  */
class SemanticStageSpec extends munit.FunSuite {

  private val question = "graph neural network researchers"
  private val fixtureRun = "sc-run:v1:fixture"

  private def stage(
      embedder: Option[EmbeddingPort] = Some(RT.world.embedder),
      vectors: Option[VectorStore] = Some(RT.world.vectors),
      restrict: Boolean = false
  ) =
    new SemanticRetrieval(embedder, vectors, Some(RT.world.objects), RT.cfg, restrict)

  test(
    "the question is embedded as a query, then the five indexes are searched through the VectorStore port"
  ) {
    val seen = mutable.ListBuffer.empty[(Seq[String], InputType)]
    val spy = new EmbeddingPort {
      def embed(texts: Seq[String], t: InputType): Either[EmbeddingFailure, EmbeddingResult] = {
        seen += ((texts, t))
        RT.world.embedder.embed(texts, t)
      }
    }
    val SemanticOutcome.Retrieved(ctx, _, failed) =
      stage(Some(spy)).retrieve(question, fixtureRun): @unchecked
    assertEquals(seen.toList, List((List(question), InputType.Query)))
    assertEquals(failed, 0)
    assert(ctx.entries.nonEmpty)
    // hits of the five indexes are merged by distance, so the profile is among them, not first
    assert(
      ctx.entries.exists(_.hit.key == "researcher-profile:dblp:homepages/fx/gnn1:all"),
      ctx.entries.map(_.hit.key).toString
    )
    assertEquals(ctx.entries.map(_.hit.score), ctx.entries.map(_.hit.score).sorted.reverse)
    assert(ctx.entries.forall(_.textStatus == TextStatus.Ok))
    assertEquals(
      ctx.entries
        .map(_.hit.documentType)
        .toSet
        .subsetOf(
          Set(
            "researcher-profile",
            "collaboration-community",
            "paper-abstract",
            "collaboration-path",
            "topic-institution-summary"
          )
        ),
      true
    )
  }

  test(
    "hits carry their subject IDs and a pointer to the text in ordinary S3, and are turned into SEMANTIC drafts"
  ) {
    val SemanticOutcome.Retrieved(ctx, _, _) = stage().retrieve(question, fixtureRun): @unchecked
    val s = stage()
    val drafts = s.drafts(ctx)
    assertEquals(drafts.size, ctx.entries.size)
    drafts.foreach { d =>
      assertEquals(d.evidenceType, org.scholarchain.core.EvidenceType.Semantic)
      assert(d.pointer.exists(_.startsWith("s3://")))
    }
    val profile =
      drafts.find(_.sourceRecordId == "researcher-profile:dblp:homepages/fx/gnn1:all").get
    assert(profile.subjectIds.contains("dblp:homepages/fx/gnn1"), profile.subjectIds.toString)
  }

  test("restricted to the served run, only vectors of that run are returned") {
    val SemanticOutcome.Retrieved(none, _, _) =
      stage(restrict = true).retrieve(question, "sc-run:v1:" + "9" * 64): @unchecked
    assertEquals(none.entries, Nil)
    val SemanticOutcome.Retrieved(some, _, _) =
      stage(restrict = true).retrieve(question, fixtureRun): @unchecked
    assert(some.entries.nonEmpty)
  }

  test(
    "an embedding failure skips the semantic stage and says why; it is not a failure of the question"
  ) {
    val failing = new EmbeddingPort {
      def embed(t: Seq[String], i: InputType) =
        Left(EmbeddingFailure.Transient(Some(429), 3, "rate limited"))
    }
    val SemanticOutcome.Skipped(why) =
      stage(Some(failing)).retrieve(question, fixtureRun): @unchecked
    assert(why.contains("could not be embedded") && why.contains("429"), why)
    assert(
      stage(embedder = None).retrieve(question, fixtureRun).isInstanceOf[SemanticOutcome.Skipped]
    )
  }

  test("an index that cannot be searched is counted and the others still answer") {
    val flaky = new VectorStore {
      def put(i: String, v: Seq[org.scholarchain.storage.VectorRecord], r: Option[String]) =
        RT.world.vectors.put(i, v, r)
      def getMetadata(i: String, k: Seq[String]) = RT.world.vectors.getMetadata(i, k)
      def query(i: String, v: IndexedSeq[Float], k: Int, f: Option[MetaFilter]): List[VectorHit] =
        if (i == RT.cfg.storage.vectorIndexes.community)
          throw new IllegalStateException("index down")
        else RT.world.vectors.query(i, v, k, f)
    }
    val SemanticOutcome.Retrieved(ctx, _, failed) =
      stage(vectors = Some(flaky)).retrieve(question, fixtureRun): @unchecked
    assertEquals(failed, 1)
    assert(ctx.entries.nonEmpty)
    assert(ctx.entries.forall(_.hit.documentType != "collaboration-community"))
  }

  test("the retrieved text is bounded by rag.semanticContext.maxChars") {
    val c = RT.cfgWith(Map("SCHOLARCHAIN_RAG_SEMANTIC_CONTEXT_MAX_CHARS" -> "1200"))
    val s = new SemanticRetrieval(
      Some(RT.world.embedder),
      Some(RT.world.vectors),
      Some(RT.world.objects),
      c,
      false
    )
    val SemanticOutcome.Retrieved(ctx, _, _) = s.retrieve(question, fixtureRun): @unchecked
    assert(ctx.render.length <= 1200, ctx.render.length.toString)
  }

  test(
    "a vector score is not evidence: a SEMANTIC item states its score only as a rounded string"
  ) {
    val SemanticOutcome.Retrieved(ctx, _, _) = stage().retrieve(question, fixtureRun): @unchecked
    val d = stage().drafts(ctx).head
    assert(d.fact("score").str.matches("-?[0-9]+\\.[0-9]{4}"), d.fact("score").toString)
  }
}
