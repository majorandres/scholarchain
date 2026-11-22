package org.scholarchain.storage

import org.scholarchain.storage.fake.{FileGraph, InMemoryObjectStore, UriFileSource}

import java.nio.file.{Files, Path, Paths}
import scala.jdk.CollectionConverters._

/** Phase 9 wave 1 read-only smoke of the Phase 9 reads on the r4 graph (K8). It opens an existing
  * fake directory (`w3-fake-r1`) through [[FileGraph]] and asks each new read once, with the time
  * of the call. It loads nothing and writes nothing: the file source is `file://` only (an empty
  * in-memory object store stands behind it), and `FileGraph` appends to `jobs.jsonl` only on a
  * load, which this never calls. It is a test-scope tool, run by hand:
  *
  * {{{
  * XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt -J-Xmx9g "storage/Test/runMain
  *   org.scholarchain.storage.R4Smoke <fake-dir> <collaboration-path.jsonl>"
  * }}}
  *
  * `sbt check` compiles it and never runs it.
  */
object R4Smoke {

  private def timed[A](what: String)(body: => A): A = {
    val t0 = System.nanoTime()
    try {
      val r = body
      println(f"  [time] $what%-46s ${(System.nanoTime() - t0) / 1e6}%12.1f ms")
      r
    } catch {
      case e: Throwable =>
        println(
          f"  [time] $what%-46s ${(System.nanoTime() - t0) / 1e6}%12.1f ms  FAILED: ${e.getMessage}"
        )
        throw e
    }
  }

  def main(args: Array[String]): Unit = {
    require(args.length == 2, "usage: R4Smoke <fake-dir> <collaboration-path.jsonl>")
    val dir: Path = Paths.get(args(0))
    val cfg = TestConfig.cfg
    val windows = cfg.spark.windows
    println(
      "windows: " + windows.toList
        .sortBy(_._1)
        .map { case (l, w) => l + "=" + w.startYear + "-" + w.endYear }
        .mkString(", ")
    )
    println("maxPathLength: " + cfg.algorithms.bridge.maxPathLength)
    val graph =
      FileGraph.open(
        dir,
        cfg.algorithms.bridge.maxPathLength,
        new UriFileSource(new InMemoryObjectStore),
        windows
      )
    val r = graph.reader

    println("== snapshots")
    timed("snapshots")(r.snapshots()).foreach(println)

    println("== name lookup: \"wei wang\" (limit 301, so more than 300 would show)")
    val wei = timed("researchersByNameKey(wei wang, 301)")(r.researchersByNameKey("wei wang", 301))
    val byBase = wei.filter(_.matches.exists(_.property == NameProperty.BaseNameKey))
    val direct = wei.filter(_.matches.exists(_.via == MatchVia.Direct))
    val mentionOnly = wei.filter(_.matches.forall(_.via == MatchVia.ByMention))
    println(
      "  candidates: " + wei.size + ", by baseNameKey: " + byBase.size + ", direct: " + direct.size + ", mention-only: " + mentionOnly.size
    )
    wei
      .take(6)
      .foreach(c =>
        println(
          "  " + c.researcherId + " | " + c.displayName + " | " + c.matches
            .map(m =>
              m.via.toString + "/" + m.property.property + "/hits=" + m.mentionHits + "/paths=" + m.matchPaths
                .mkString("+")
            )
            .mkString("; ")
        )
      )
    println("  ... last: " + wei.lastOption.map(_.researcherId))

    println("== name lookup: \"wei wang 0115\"")
    val w115 =
      timed("researchersByNameKey(wei wang 0115, 5)")(r.researchersByNameKey("wei wang 0115", 5))
    println("  candidates: " + w115.size)
    w115.foreach(c =>
      println(
        "  " + c.researcherId + " | " + c.displayName + " | " + c.matches
          .map(m => m.via.toString + "/" + m.property.property + "/hits=" + m.mentionHits)
          .mkString("; ")
      )
    )

    println("== top 5 by C_r in window all")
    val top = timed("topResearchers(C_r, all, 5)")(r.topResearchers("C_r", "all", 5))
    top.foreach(t =>
      println(
        "  " + t.rank + " " + t.researcherId + " | " + t.displayName + " | " + t.value + " | resolved=" + t.resolved
      )
    )
    println("== top 3 by externalCommunitiesTouched in window 2024")
    timed("topResearchers(externalCommunitiesTouched, 2024, 3)")(
      r.topResearchers("externalCommunitiesTouched", "2024", 3)
    )
      .foreach(t =>
        println("  " + t.rank + " " + t.researcherId + " | " + t.displayName + " | " + t.value)
      )

    val leader = top.head.researcherId
    println("== profile of " + leader)
    val prof = timed("researcherProfile(top1, 5)")(r.researcherProfile(leader, 5)).get
    println(
      "  " + prof.displayName + " | resolved=" + prof.resolved + " | mentionCount=" + prof.mentionCount + " | runId=" + prof.runId + " | graphVersion=" + prof.graphVersion
    )
    prof.windows.foreach(w =>
      println(
        "  window " + w.window + ": P=" + w.publicationCount + " C=" + w.distinctCoauthorCount + " T=" + w.totalCoauthorOccurrences + " A=" + w.averageCoauthorsPerPaper + " M=" + w.maxCoauthorsOnOnePaper + " W=" + w.weightedDegree + " community=" + w.communityId + " component=" + w.componentId
      )
    )
    println(
      "  affiliations: " + prof.affiliations
        .map(a => a.institutionId + ":" + a.name + ":" + a.affiliationRecordCount)
        .mkString("; ")
    )

    println("== strongest coauthors of " + leader + " (all, 3)")
    timed("strongestCoauthors(top1, all, 3)")(r.strongestCoauthors(leader, "all", 3))
      .foreach(n =>
        println(
          "  " + n.researcherId + " joint=" + n.edge.jointPublicationCount + " works=" + n.edge.supportingWorkCount + " " + n.edge.firstCollaborationYear + "-" + n.edge.lastCollaborationYear
        )
      )

    println("== largest teams of " + leader + " (all, 3)")
    timed("largestTeams(top1, all, 3)")(r.largestTeams(leader, "all", 3))
      .foreach(w =>
        println(
          "  " + w.workId + " | " + w.title.take(60) + " | " + w.year + " | teamSize=" + w.teamSize
        )
      )

    val comm = prof.windows.find(_.window == "all").flatMap(_.communityId)
    val comp = prof.windows.find(_.window == "all").flatMap(_.componentId)
    comp.foreach { c =>
      println("== component " + c)
      val v = timed("componentMembers(top1 component, all, 5)")(r.componentMembers(c, "all", 5))
      println(
        "  size=" + v.size + " first=" + v.members.map(_.researcherId) + " truncated=" + v.truncated
      )
    }
    comm.foreach { c =>
      println("== community " + c)
      val v = timed("communityMembers(top1 community, all, 5)")(r.communityMembers(c, "all", 5))
      println(
        "  size=" + v.size + " first=" + v.members.map(_.researcherId) + " truncated=" + v.truncated
      )
      val nb = timed("neighboringCommunities(top1 community, all, 5)")(
        r.neighboringCommunities(c, "all", 5)
      )
      println("  neighbors: " + nb.map(n => n.communityId + ":" + n.edgeCount).mkString("; "))
      nb.headOption.foreach { n =>
        val x = timed("crossCommunityEdges(c, nb1, all, 3)")(
          r.crossCommunityEdges(c, n.communityId, "all", 3)
        )
        println(
          "  cross " + c + " / " + n.communityId + ": count=" + x.edgeCount + " sample=" + x.sample
            .map(_.edgeId.takeRight(12))
        )
      }
    }

    println("== topic lookup")
    val topics = timed("findTopics(learning, 5)")(r.findTopics("learning", 6))
    topics.foreach(t => println("  " + t.entityId + " | " + t.name + " | exact=" + t.exact))
    topics.headOption.foreach { t =>
      println("== researchers with topic " + t.entityId + " in 2024")
      timed("researchersWithTopic(t1, 2024, 3)")(r.researchersWithTopic(t.entityId, "2024", 3))
        .foreach(x =>
          println("  " + x.researcherId + " | " + x.displayName + " | works=" + x.workCount)
        )
    }
    println("== institution lookup")
    val insts = timed("findInstitutions(university of oxford, 3)")(
      r.findInstitutions("university of oxford", 3)
    )
    insts.foreach(i =>
      println("  " + i.entityId + " | " + i.name + " | " + i.country + " | exact=" + i.exact)
    )
    insts.headOption.foreach { i =>
      println("== researchers at " + i.entityId)
      timed("researchersAtInstitution(i1, 3)")(r.researchersAtInstitution(i.entityId, 3))
        .foreach(x =>
          println(
            "  " + x.researcherId + " | " + x.displayName + " | count=" + x.affiliationRecordCount
          )
        )
    }

    println("== works support")
    val works =
      prof.affiliations.size // no work IDs known yet: take the leader's strongest edge works
    val ids = r.strongestCoauthors(leader, "all", 1).flatMap(_.edge.supportingWorkIds).take(3).toSet
    timed("worksByIds(" + ids.size + " ids)")(r.worksByIds(ids))
      .foreach(w =>
        println(
          "  " + w.workId + " | " + w.title.take(
            60
          ) + " | " + w.year + " | teamSize=" + w.teamSize + " | venue=" + w.venueId
        )
      )
    println("  (affiliations seen: " + works + ")")

    println("== shortest paths named by the collaboration-path semantic units")
    val units = Files
      .readAllLines(Paths.get(args(1)))
      .asScala
      .iterator
      .map(ujson.read(_))
      .filter(_("window").str == "all")
    val all = units.toList
    val within = all.find(u => u("pathLength").num.toInt <= cfg.algorithms.bridge.maxPathLength)
    val beyond = all.find(u => u("pathLength").num.toInt > cfg.algorithms.bridge.maxPathLength)
    List("within the bound" -> within, "beyond the bound" -> beyond).foreach { case (label, u) =>
      u.foreach { unit =>
        val from = unit("startResearcherId").str
        val to = unit("endResearcherId").str
        val expected = unit("fields")("researchers").arr.map(_("researcherId").str).toList
        println(
          "  " + label + ": " + from + " -> " + to + ", unit pathLength=" + unit(
            "pathLength"
          ).num.toInt + ", unit hops=" + expected.mkString(" > ")
        )
        val p = timed("boundedPath(" + label + ")")(
          r.boundedPath(from, to, "all", cfg.algorithms.bridge.maxPathLength)
        )
        p match {
          case None =>
            println(
              "    runtime path: none within " + cfg.algorithms.bridge.maxPathLength + " hops"
            )
          case Some(path) =>
            println("    runtime path: " + path.researchers.mkString(" > "))
            println("    same length as the unit: " + (path.researchers.size == expected.size))
            path.edges.foreach(e =>
              println(
                "    hop " + e.researcherA + "-" + e.researcherB + " joint=" + e.jointPublicationCount + " works=" + e.supportingWorkCount + " (inline " + e.supportingWorkIds.size + ") ptr=" + e.evidencePointer
                  .take(48) + " years=" + e.firstCollaborationYear + "-" + e.lastCollaborationYear
              )
            )
        }
      }
    }
    println("done")
  }
}
