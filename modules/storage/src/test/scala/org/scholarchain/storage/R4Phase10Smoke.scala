package org.scholarchain.storage

import org.scholarchain.storage.fake.{FileGraph, InMemoryObjectStore, UriFileSource}

import java.nio.file.{Path, Paths}

/** Phase 10 wave 1 read-only smoke of `node` and `neighborsPage` on the r4 graph. Like [[R4Smoke]]
  * it opens an existing fake directory (`w3-fake-r1`) through [[FileGraph]], loads nothing and
  * writes nothing, and asks each new read once with its time. A test-scope tool, run by hand:
  *
  * {{{
  * XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt -J-Xmx9g "storage/Test/runMain
  *   org.scholarchain.storage.R4Phase10Smoke <fake-dir>"
  * }}}
  *
  * `sbt check` compiles it and never runs it.
  */
object R4Phase10Smoke {

  private def timed[A](what: String)(body: => A): A = {
    val t0 = System.nanoTime()
    try {
      val r = body
      println(f"  [time] $what%-52s ${(System.nanoTime() - t0) / 1e6}%12.1f ms")
      r
    } catch {
      case e: Throwable =>
        println(f"  [time] $what%-52s ${(System.nanoTime() - t0) / 1e6}%12.1f ms  FAILED: $e")
        throw e
    }
  }

  def main(args: Array[String]): Unit = {
    require(args.length == 1, "usage: R4Phase10Smoke <fake-dir>")
    val dir: Path = Paths.get(args(0))
    val cfg = TestConfig.cfg
    val graph = FileGraph.open(
      dir,
      cfg.algorithms.bridge.maxPathLength,
      new UriFileSource(new InMemoryObjectStore),
      cfg.spark.windows
    )
    val r = graph.reader

    val top = timed("topResearchers(C_r, all, 1)")(r.topResearchers("C_r", "all", 1))
    val id = top.headOption.map(_.researcherId).getOrElse(sys.error("no ranked researcher"))
    println("researcher: " + id + " (" + top.head.displayName + ")")

    val node = timed("node(researcher)")(r.node(id))
    println("  " + node.map(n => n.label + " " + n.properties.size + " properties"))
    node.foreach(n => println("  keys: " + n.properties.keys.toList.sorted.mkString(", ")))
    println(
      "  internal fields present: " +
        node.exists(
          _.properties.keySet.exists(
            Set("nameKey", "baseNameKey", "externalIds", "runId", "graphVersion")
          )
        )
    )

    val p1 = timed("neighborsPage(COAUTHORED_WITH, all, limit 5)")(
      r.neighborsPage(id, NeighborEdgeType.Coauthored, "all", None, 5)
    )
    println("  edges: " + p1.edges.size + ", hasMore: " + p1.hasMore + ", next: " + p1.nextAfter)
    p1.edges.foreach(e => println("  " + e.edgeId + " -> " + e.neighborId))
    // the neighbours that are mention-format IDs are unresolved authors: Researcher vertices
    p1.edges.find(_.neighborId.startsWith("sc-mention:")).foreach { e =>
      val nb = timed("node(unresolved neighbour)")(r.node(e.neighborId))
      println("  " + nb.map(n => n.label + " " + n.properties.get("displayName")))
    }
    val p2 = timed("neighborsPage(COAUTHORED_WITH, all, page 2)")(
      r.neighborsPage(id, NeighborEdgeType.Coauthored, "all", p1.nextAfter, 5)
    )
    println("  edges: " + p2.edges.size + ", hasMore: " + p2.hasMore)
    println(
      "  pages disjoint and ordered: " +
        (p1.edges ++ p2.edges).map(_.edgeId).sliding(2).forall {
          case List(a, b) => a < b
          case _          => true
        }
    )

    val a1 = timed("neighborsPage(AUTHORED, all, limit 5)")(
      r.neighborsPage(id, NeighborEdgeType.Authored, "all", None, 5)
    )
    println("  edges: " + a1.edges.size + ", hasMore: " + a1.hasMore)
    a1.edges
      .take(3)
      .foreach(e => println("  " + e.edgeId + " -> " + e.neighborId + " " + e.authored))
    a1.edges.headOption.foreach { e =>
      val w = timed("node(work)")(r.node(e.neighborId))
      println("  " + w.map(n => n.label + " " + n.properties))
    }
    timed("node(unknown)")(r.node("sc-researcher:v1:" + "0" * 64)).foreach(n =>
      println("  UNEXPECTED " + n)
    )
  }
}
