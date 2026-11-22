package org.scholarchain.rag

import org.scholarchain.core.{
  AuditPlanScores,
  AuditRankedScore,
  AuditScoreValue,
  EvidenceBundle,
  EvidenceType,
  QueryOperation
}

import scala.util.Try

/** The score components of the ranking plans of one question (Phase 10, S11, R-5), for the audit
  * record and the explain API.
  *
  * Every number is read from the metric facts of the evidence bundle, which hold the values as the
  * graph store gave them (`Facts`, `FactKit`): no value is computed here, rounded or taken from a
  * model. It lists only what the bundle holds, so a truncated bundle lists the ranked rows that
  * survived.
  *
  *   - RESEARCHER_RANKING: the metric (`P_r`..`W_r`) and window of the plan, and for each ranked
  *     researcher its rank and stored value;
  *   - BRIDGE_RANKING: the same for the bridge measure, with the stored `C_r` and `W_r` of the same
  *     window as that researcher's components, so degree and bridge importance stay apart;
  *   - DIRECT_COAUTHORS: the strongest coauthors of the resolved researcher in the window, ordered
  *     as the store ordered them (`jointPublicationCount` descending), with that count as the
  *     value. When the same bundle also holds another plan's edge of the same researcher and
  *     window, that edge is listed too.
  *
  * No composite score exists in this runtime (the six metrics stay separate), so `weights` is
  * always empty. A question with no ranking plan gives `None`, which leaves the record exactly as
  * Phase 9 wrote it.
  */
object ScoreComponents {

  private def number(v: ujson.Value): Option[Double] = v match {
    case ujson.Str(s) =>
      Try(java.lang.Double.parseDouble(s)).toOption.filter(d => !d.isNaN && !d.isInfinite)
    case ujson.Num(d) => Some(d).filter(x => !x.isNaN && !x.isInfinite)
    case _            => None
  }

  private def str(o: ujson.Obj, k: String): Option[String] = o.value.get(k).flatMap(_.strOpt)

  /** The facts of the bundle, in bundle order, with their evidence type. */
  private def facts(bundle: EvidenceBundle): List[(EvidenceType, ujson.Obj)] =
    bundle.items.flatMap { i =>
      Try(ujson.read(i.text)).toOption.collect { case o: ujson.Obj => (i.evidenceType, o) }
    }

  def of(
      plans: List[ValidPlan],
      researchers: Map[String, List[ResolvedResearcher]],
      bundle: EvidenceBundle
  ): Option[List[AuditPlanScores]] = {
    lazy val all = facts(bundle)

    def ranked(
        kind: String,
        evidenceType: EvidenceType,
        metric: String,
        label: String
    ): List[(Int, String, Double, ujson.Obj)] =
      all
        .collect {
          case (t, f)
              if t == evidenceType && str(f, "kind").contains(kind) &&
                str(f, "metric").contains(metric) && str(f, "window").contains(label) =>
            for {
              rank <- f.value.get("rank").flatMap(number).map(_.toInt)
              id <- str(f, "researcherId")
              v <- f.value.get("value").flatMap(number)
            } yield (rank, id, v, f)
        }
        .flatten
        .sortBy(_._1)

    def stored(id: String, metric: String, label: String): Option[Double] =
      all.collectFirst {
        case (EvidenceType.Metric, f)
            if str(f, "kind").contains("metric") && str(f, "researcherId").contains(id) &&
              str(f, "metric").contains(metric) && str(f, "window").contains(label) &&
              f.value.get("rank").forall(_ == ujson.Null) =>
          f.value.get("value").flatMap(number)
      }.flatten

    val rows: List[AuditPlanScores] = plans.flatMap { p =>
      val label = p.firstWindow
      val window = Some(p.windowRange(label))
      p.operation match {
        case QueryOperation.ResearcherRanking =>
          val metric = p.metric.get
          val rs = ranked("metric", EvidenceType.Metric, metric, label)
          if (rs.isEmpty) None
          else
            Some(
              AuditPlanScores(
                p.plan.planId,
                metric,
                window,
                Nil,
                rs.map { case (rank, id, v, _) => AuditRankedScore(id, rank, v, Nil) }
              )
            )
        case QueryOperation.BridgeRanking =>
          val stem = p.metric.get
          val rs = ranked("bridge", EvidenceType.Bridge, stem, label)
          if (rs.isEmpty) None
          else
            Some(
              AuditPlanScores(
                p.plan.planId,
                stem,
                window,
                Nil,
                rs.map { case (rank, id, v, _) =>
                  AuditRankedScore(
                    id,
                    rank,
                    v,
                    List("C_r", "W_r").flatMap(m => stored(id, m, label).map(AuditScoreValue(m, _)))
                  )
                }
              )
            )
        case QueryOperation.DirectCoauthors =>
          val who = researchers.getOrElse(p.plan.planId, Nil).headOption.map(_.researcherId)
          val edges = who.toList.flatMap { id =>
            all.collect {
              case (EvidenceType.CoauthorEdge, f)
                  if str(f, "kind").contains("edge") && str(f, "window").contains(label) &&
                    (str(f, "a").contains(id) || str(f, "b").contains(id)) =>
                for {
                  a <- str(f, "a")
                  b <- str(f, "b")
                  n <- f.value.get("jointPublicationCount").flatMap(number)
                } yield (if (a == id) b else a, n)
            }.flatten
          }
          if (edges.isEmpty) None
          else
            Some(
              AuditPlanScores(
                p.plan.planId,
                "jointPublicationCount",
                window,
                Nil,
                edges.zipWithIndex.map { case ((other, n), i) =>
                  AuditRankedScore(other, i + 1, n, Nil)
                }
              )
            )
        case _ => None
      }
    }
    if (rows.isEmpty) None else Some(rows)
  }
}
