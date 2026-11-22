package org.scholarchain.tests

import org.scholarchain.storage.NeighborEdgeType

// Phase 10 wave 3: the Q15 `Forwarding` reader must forward the graph-API reads that waves 1 and
// 1b added to `GraphReader` (`node`, `neighborsPage`). Without the forwards those calls fall to
// the port's default bodies, which throw `UnsupportedOperationException`, so any test that wraps
// a reader and then reaches the graph API fails for a reason unrelated to the behaviour tested.
//
// Requirement covered: test support must not hide or break a port method (S10).
class Q15ForwardingSpec extends munit.FunSuite {

  import Q15._

  private val Researcher = "dblp:homepages/r/R03"
  private val Co = NeighborEdgeType.Coauthored

  test("Forwarding forwards GraphReader.node to the wrapped reader") {
    val direct = world.graph.node(Researcher)
    assert(direct.nonEmpty, "the fixture has the researcher, so the comparison is not vacuous")
    assertEquals(new Forwarding(world.graph).node(Researcher), direct)
    assertEquals(new Forwarding(world.graph).node("no-such-node"), None)
  }

  test("Forwarding forwards GraphReader.neighborsPage, including the cursor") {
    val direct = world.graph.neighborsPage(Researcher, Co, "all", None, 2)
    assert(direct.edges.nonEmpty, "the fixture researcher has coauthor edges")
    val fwd = new Forwarding(world.graph)
    assertEquals(fwd.neighborsPage(Researcher, Co, "all", None, 2), direct)
    val after = Some(direct.edges.head.edgeId)
    assertEquals(
      fwd.neighborsPage(Researcher, Co, "all", after, 2),
      world.graph.neighborsPage(Researcher, Co, "all", after, 2)
    )
  }
}
