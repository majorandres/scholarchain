package org.scholarchain.storage

import scala.collection.mutable.ListBuffer

/** Stands in for Neptune for the Phase 9 templates: it recognises a query by its exact constant
  * text and answers from a [[GraphReader]] (an in-memory graph) in the row shape the service
  * returns. It records every query. It proves the reader's parameter hand-off and row decoding, not
  * the correctness of the openCypher text, which only the real service can show (Phase 14, by the
  * human).
  */
final class GraphStubExecutor(g: GraphReader, t: CypherTemplates) extends CypherExecutor {
  type Row = Map[String, ujson.Value]
  val sent: ListBuffer[OpenCypherQuery] = ListBuffer.empty

  private val Big = CypherTemplates.MaxLimit

  private def txt(q: OpenCypherQuery, n: String): String = q.parameters(n) match {
    case ParamValue.Text(s) => s
    case other              => throw new IllegalStateException(n + " is not text: " + other)
  }
  private def num(q: OpenCypherQuery, n: String): Int = q.parameters(n) match {
    case ParamValue.Whole(v) => v.toInt
    case other               => throw new IllegalStateException(n + " is not a number: " + other)
  }
  private def list(q: OpenCypherQuery, n: String): List[String] = q.parameters(n) match {
    case ParamValue.TextList(v) => v
    case other                  => throw new IllegalStateException(n + " is not a list: " + other)
  }

  private def s(v: String): ujson.Value = ujson.Str(v)
  private def n(v: Long): ujson.Value = ujson.Num(v.toDouble)
  private def opt(v: Option[String]): ujson.Value = v.map(s).getOrElse(ujson.Null)

  private def edgeRow(e: CoauthorEdge): Row = Map(
    "edgeId" -> s(e.edgeId),
    "fromId" -> s(e.researcherA),
    "toId" -> s(e.researcherB),
    "window" -> s(e.window),
    "jointPublicationCount" -> n(e.jointPublicationCount),
    "firstCollaborationYear" -> n(e.firstCollaborationYear.toLong),
    "lastCollaborationYear" -> n(e.lastCollaborationYear.toLong),
    "supportingWorkIds" -> s(e.supportingWorkIds.mkString(";")),
    "supportingWorkCount" -> n(e.supportingWorkCount),
    "evidencePointer" -> s(e.evidencePointer)
  )

  private def windowCols(m: WindowMetrics): Row = {
    def w(stem: String, v: Option[Long]): Option[(String, ujson.Value)] =
      v.map(x => GraphReads.property(stem, m.window) -> n(x))
    def d(stem: String, v: Option[BigDecimal]): Option[(String, ujson.Value)] =
      v.map(x => GraphReads.property(stem, m.window) -> ujson.Num(x.toDouble))
    def str(stem: String, v: Option[String]): Option[(String, ujson.Value)] =
      v.map(x => GraphReads.property(stem, m.window) -> s(x))
    List(
      w("publicationCount", m.publicationCount),
      w("distinctCoauthorCount", m.distinctCoauthorCount),
      w("totalCoauthorOccurrences", m.totalCoauthorOccurrences),
      d("averageCoauthorsPerPaper", m.averageCoauthorsPerPaper),
      w("maxCoauthorsOnOnePaper", m.maxCoauthorsOnOnePaper),
      w("weightedDegree", m.weightedDegree),
      w("oversizeWorkCount", m.oversizeWorkCount),
      w("crossCommunityDegree", m.crossCommunityDegree),
      w("externalCommunitiesTouched", m.externalCommunitiesTouched),
      d("participationCoefficient", m.participationCoefficient),
      w("coreness", m.coreness.map(_.toLong)),
      str("componentId", m.componentId),
      w("componentSize", m.componentSize),
      str("communityId", m.communityId),
      w("communitySize", m.communitySize)
    ).flatten.toMap
  }

  private def labelOf(q: OpenCypherQuery): String = {
    val (a, b) = (num(q, "startYear"), num(q, "endYear"))
    t.windows.ranges.collectFirst { case (l, w) if w.startYear == a && w.endYear == b => l }.get
  }

  private def membersOf(community: String, window: String): Set[String] =
    g.communityMembers(community, window, Big - 1).members.map(_.researcherId).toSet

  private val fixed: Map[String, OpenCypherQuery => List[Row]] = Map(
    CypherTemplates.NeighborsOut -> { q =>
      val r = txt(q, "researcherId")
      g.neighbors(r, txt(q, "window"), Int.MaxValue)
        .filter(_.edge.researcherA == r)
        .take(num(q, "limit"))
        .map(x => edgeRow(x.edge))
    },
    CypherTemplates.NeighborsIn -> { q =>
      val r = txt(q, "researcherId")
      g.neighbors(r, txt(q, "window"), Int.MaxValue)
        .filter(_.edge.researcherB == r)
        .take(num(q, "limit"))
        .map(x => edgeRow(x.edge))
    },
    CypherTemplates.CoauthorEdgeById -> { q =>
      g.coauthorEdge(txt(q, "edgeId")).toList.map(edgeRow)
    },
    CypherTemplates.SnapshotInfo -> { _ =>
      g.snapshots()
        .map(x =>
          Map(
            "runId" -> s(x.runId),
            "datasetSnapshot" -> opt(x.datasetSnapshot),
            "graphVersion" -> opt(x.graphVersion),
            "metricVersion" -> opt(x.metricVersion),
            "exportVersion" -> opt(x.exportVersion)
          )
        )
    },
    CypherTemplates.NameDirect -> { q =>
      g.researchersByNameKey(txt(q, "key"), Big)
        .filter(_.matches.exists(_.via == MatchVia.Direct))
        .take(num(q, "limit"))
        .map { c =>
          def by(p: NameProperty): ujson.Value =
            if (c.matches.exists(m => m.via == MatchVia.Direct && m.property == p)) ujson.True
            else ujson.Null // the stored property is missing or different: null or false
          Map(
            "researcherId" -> s(c.researcherId),
            "displayName" -> s(c.displayName),
            "resolved" -> ujson.Bool(c.resolved),
            "byNameKey" -> by(NameProperty.NameKey),
            "byBaseNameKey" -> by(NameProperty.BaseNameKey)
          )
        }
    },
    CypherTemplates.NameMentionsByNameKey -> mentionRows(NameProperty.NameKey),
    CypherTemplates.NameMentionsByBaseNameKey -> mentionRows(NameProperty.BaseNameKey),
    t.profile("x").text -> { q =>
      g.researcherProfile(txt(q, "researcherId"), 1).toList.map { p =>
        Map(
          "researcherId" -> s(p.researcherId),
          "displayName" -> s(p.displayName),
          "resolved" -> ujson.Bool(p.resolved),
          "mentionCount" -> p.mentionCount.map(n).getOrElse(ujson.Null),
          "hasResearcherRecord" -> p.hasResearcherRecord.map(ujson.Bool(_)).getOrElse(ujson.Null),
          "externalIds" -> opt(p.externalIds),
          "nameKey" -> opt(p.nameKey),
          "baseNameKey" -> opt(p.baseNameKey),
          "graphVersion" -> opt(p.graphVersion),
          "runId" -> opt(p.runId)
        ) ++ p.windows.flatMap(windowCols)
      }
    },
    CypherTemplates.Affiliations -> { q =>
      g.researcherProfile(txt(q, "researcherId"), num(q, "limit"))
        .toList
        .flatMap(_.affiliations)
        .map { a =>
          Map(
            "institutionId" -> s(a.institutionId),
            "name" -> opt(a.name),
            "country" -> opt(a.country),
            "affiliationRecordCount" -> n(a.affiliationRecordCount)
          )
        }
    },
    CypherTemplates.StrongestOut -> { q =>
      val r = txt(q, "researcherId")
      g.strongestCoauthors(r, txt(q, "window"), Big)
        .filter(_.edge.researcherA == r)
        .take(num(q, "limit"))
        .map(x => edgeRow(x.edge))
    },
    CypherTemplates.StrongestIn -> { q =>
      val r = txt(q, "researcherId")
      g.strongestCoauthors(r, txt(q, "window"), Big)
        .filter(_.edge.researcherB == r)
        .take(num(q, "limit"))
        .map(x => edgeRow(x.edge))
    },
    CypherTemplates.LargestTeams -> { q =>
      g.largestTeams(txt(q, "researcherId"), labelOf(q), num(q, "limit")).map { w =>
        Map(
          "workId" -> s(w.workId),
          "title" -> s(w.title),
          "year" -> w.year.map(y => n(y.toLong)).getOrElse(ujson.Null),
          "teamSize" -> n(w.teamSize)
        )
      }
    },
    CypherTemplates.FindTopics -> { q =>
      g.findTopics(txt(q, "needle"), num(q, "limit")).map(namedRow)
    },
    CypherTemplates.FindInstitutions -> { q =>
      g.findInstitutions(txt(q, "needle"), num(q, "limit")).map(namedRow)
    },
    CypherTemplates.ResearchersAtInstitution -> { q =>
      g.researchersAtInstitution(txt(q, "institutionId"), num(q, "limit")).map { r =>
        Map(
          "researcherId" -> s(r.researcherId),
          "displayName" -> s(r.displayName),
          "affiliationRecordCount" -> n(r.affiliationRecordCount)
        )
      }
    },
    CypherTemplates.ResearchersWithTopic -> { q =>
      g.researchersWithTopic(txt(q, "topicId"), labelOf(q), num(q, "limit")).map { r =>
        Map(
          "researcherId" -> s(r.researcherId),
          "displayName" -> s(r.displayName),
          "workCount" -> n(r.workCount)
        )
      }
    },
    CypherTemplates.WorksByIds -> { q =>
      g.worksByIds(list(q, "workIds").toSet).map { w =>
        Map(
          "workId" -> s(w.workId),
          "title" -> s(w.title),
          "year" -> w.year.map(y => n(y.toLong)).getOrElse(ujson.Null),
          "teamSize" -> w.teamSize.map(n).getOrElse(ujson.Null),
          "venueId" -> opt(w.venueId)
        )
      }
    }
  )

  private def namedRow(e: NamedEntity): Row = Map(
    "entityId" -> s(e.entityId),
    "name" -> s(e.name),
    "matchRank" -> n(if (e.exact) 0L else 1L),
    "country" -> opt(e.country)
  )

  private def mentionRows(p: NameProperty): OpenCypherQuery => List[Row] = { q =>
    g.researchersByNameKey(txt(q, "key"), Big)
      .flatMap(c =>
        c.matches
          .find(m => m.via == MatchVia.ByMention && m.property == p)
          .map(m =>
            Map(
              "researcherId" -> s(c.researcherId),
              "displayName" -> s(c.displayName),
              "resolved" -> ujson.Bool(c.resolved),
              "mentionHits" -> n(m.mentionHits),
              "firstMentionId" -> opt(m.firstMentionId),
              "matchPaths" -> ujson.Arr.from(m.matchPaths.map(s))
            )
          )
      )
      .take(num(q, "limit"))
  }

  private val perWindow: Map[String, OpenCypherQuery => List[Row]] = {
    val entries = for {
      l <- t.windows.labels
    } yield List(
      t.componentMembers("x", l, 1).text -> groupRows(true),
      t.communityMembers("x", l, 1).text -> groupRows(false),
      t.crossCount("a", "b", l).text -> { (q: OpenCypherQuery) =>
        List(
          Map(
            "c" -> n(
              g.crossCommunityEdges(txt(q, "communityA"), txt(q, "communityB"), l, 1).edgeCount
            )
          )
        )
      },
      t.crossSampleOut("a", "b", l, 1).text -> { (q: OpenCypherQuery) =>
        val (a, b) = (txt(q, "communityA"), txt(q, "communityB"))
        val inA = membersOf(a, l)
        g.crossCommunityEdges(a, b, l, Big)
          .sample
          .filter(e => inA.contains(e.researcherA))
          .take(num(q, "limit"))
          .map(edgeRow)
      },
      t.crossSampleIn("a", "b", l, 1).text -> { (q: OpenCypherQuery) =>
        val (a, b) = (txt(q, "communityA"), txt(q, "communityB"))
        val inB = membersOf(b, l)
        g.crossCommunityEdges(a, b, l, Big)
          .sample
          .filter(e => inB.contains(e.researcherA))
          .take(num(q, "limit"))
          .map(edgeRow)
      },
      t.neighborCommunities("x", l, 1).text -> { (q: OpenCypherQuery) =>
        g.neighboringCommunities(txt(q, "communityId"), l, num(q, "limit"))
          .map(c => Map("communityId" -> s(c.communityId), "edgeCount" -> n(c.edgeCount)))
      }
    ) ++ GraphReads.RankingStems.map { stem =>
      t.ranking(stem, l, 1).text -> { (q: OpenCypherQuery) =>
        g.topResearchers(stem, l, num(q, "limit"))
          .map(r =>
            Map(
              "researcherId" -> s(r.researcherId),
              "displayName" -> s(r.displayName),
              "resolved" -> ujson.Bool(r.resolved),
              "value" -> ujson.Num(r.value.toDouble)
            )
          )
      }
    }
    entries.flatten.toMap
  }

  private def groupRows(component: Boolean): OpenCypherQuery => List[Row] = { q =>
    // the template's window is in its text; find it from the registered key
    val id = txt(q, "groupId")
    val limit = num(q, "limit")
    val label = windowOfText(q.text)
    val v =
      if (component) g.componentMembers(id, label, limit - 1)
      else g.communityMembers(id, label, limit - 1)
    // the template returns the first `limit` members, each with the stored size
    (v.members ++ (if (v.truncated) List(GroupMember("~more", "")) else Nil)).take(limit).map { m =>
      Map(
        "researcherId" -> s(m.researcherId),
        "displayName" -> s(m.displayName),
        "size" -> v.size.map(n).getOrElse(ujson.Null)
      )
    }
  }

  private def windowOfText(text: String): String =
    t.windows.labels
      .find(l => text.contains("componentId_" + l + " ") || text.contains("communityId_" + l + " "))
      .get

  private val paths: Map[String, Int] =
    (1 to t.maxPathLength).map(h => t.path("a", "b", "w", h).text -> h).toMap

  private def pathRows(q: OpenCypherQuery, hops: Int): List[Row] =
    g.boundedPath(txt(q, "fromId"), txt(q, "toId"), txt(q, "window"), hops).toList.map { p =>
      Map(
        "researcherIds" -> ujson.Arr.from(p.researchers.map(s)),
        "edgeIds" -> ujson.Arr.from(p.edges.map(e => s(e.edgeId)))
      )
    }

  // Phase 10 (S10): the node read and the four neighbour-page templates. Lazy, so a missing
  // template cannot break the Phase 9 reads that share this stub.
  private lazy val phase10: Map[String, OpenCypherQuery => List[Row]] = {
    def page(
        edgeType: NeighborEdgeType,
        out: Boolean
    ): (String, OpenCypherQuery => List[Row]) = {
      val text = (edgeType, out) match {
        case (NeighborEdgeType.Coauthored, true)  => t.neighborsPageCoauthorOut("x", "all", None, 1)
        case (NeighborEdgeType.Coauthored, false) => t.neighborsPageCoauthorIn("x", "all", None, 1)
        case (NeighborEdgeType.Authored, true)    => t.neighborsPageAuthoredOut("x", "all", None, 1)
        case (NeighborEdgeType.Authored, false)   => t.neighborsPageAuthoredIn("x", "all", None, 1)
      }
      text.text -> { (q: OpenCypherQuery) =>
        val node = txt(q, "nodeId")
        val after = Some(txt(q, "afterEdgeId")).filter(_.nonEmpty)
        val window = edgeType match {
          case NeighborEdgeType.Coauthored => txt(q, "window")
          case NeighborEdgeType.Authored   => labelOf(q)
        }
        g.neighborsPage(node, edgeType, window, after, Big - 1)
          .edges
          .filter { e =>
            edgeType match {
              case NeighborEdgeType.Coauthored =>
                (e.coauthor.get.researcherA == node) == out
              case NeighborEdgeType.Authored => (e.neighborLabel == "Work") == out
            }
          }
          .take(num(q, "limit"))
          .map { e =>
            edgeType match {
              case NeighborEdgeType.Coauthored => edgeRow(e.coauthor.get)
              case NeighborEdgeType.Authored   =>
                val a = e.authored.get
                Map(
                  "edgeId" -> s(e.edgeId),
                  "fromId" -> s(if (out) node else e.neighborId),
                  "toId" -> s(if (out) e.neighborId else node),
                  "position" -> a.position.map(x => n(x.toLong)).getOrElse(ujson.Null),
                  "year" -> a.year.map(x => n(x.toLong)).getOrElse(ujson.Null),
                  "mentionCount" -> a.mentionCount.map(n).getOrElse(ujson.Null),
                  "resolved" -> a.resolved.map(ujson.Bool(_)).getOrElse(ujson.Null)
                )
            }
          }
      }
    }
    Map(
      t.node("x").text -> { (q: OpenCypherQuery) =>
        g.node(txt(q, "nodeId")).toList.map { nd =>
          Map[String, ujson.Value](
            "nodeId" -> s(nd.id),
            "labels" -> ujson.Arr(s(nd.label))
          ) ++ nd.properties.map { case (k, v) => k -> s(v) }
        }
      },
      page(NeighborEdgeType.Coauthored, out = true),
      page(NeighborEdgeType.Coauthored, out = false),
      page(NeighborEdgeType.Authored, out = true),
      page(NeighborEdgeType.Authored, out = false)
    )
  }

  def run(q: OpenCypherQuery): List[Row] = {
    sent += q
    if (paths.contains(q.text)) return pathRows(q, paths(q.text))
    fixed
      .get(q.text)
      .orElse(perWindow.get(q.text))
      .orElse(phase10.get(q.text))
      .getOrElse(throw new IllegalStateException("a query text that is not a template: " + q.text))(
        q
      )
  }
}
