package org.scholarchain.rag

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters._

/** Phase 10 (item 6): the file-backed wiring that `AskMain ask` and the service's local mode share.
  * Nothing here calls a model or a network.
  */
class LocalWiringSpec extends munit.FunSuite {

  private def listing(dir: Path): List[String] =
    if (!Files.exists(dir)) Nil
    else {
      val s = Files.walk(dir)
      try s.iterator().asScala.map(p => dir.relativize(p).toString).toList.sorted
      finally s.close()
    }

  private def layout(): (Path, Path, Path) = {
    val graph = Files.createTempDirectory("lw-graph")
    Files.createDirectories(graph.resolve("graph"))
    Files.write(graph.resolve("graph").resolve("jobs.jsonl"), Array.emptyByteArray)
    val vectors = Files.createTempDirectory("lw-vectors")
    Files.createDirectories(vectors.resolve("vectors"))
    (graph, vectors, Files.createTempDirectory("lw-audit"))
  }

  test("an empty directory has both problems, in the words AskMain prints") {
    val g = Files.createTempDirectory("lw-empty-g")
    val v = Files.createTempDirectory("lw-empty-v")
    assertEquals(
      LocalWiring.layoutProblems(g, v),
      List(
        "no graph under " + g + " (graph/jobs.jsonl is missing)",
        "no vectors under " + v + " (vectors/ is missing)"
      )
    )
  }

  test("a directory with graph/jobs.jsonl and vectors/ has none") {
    val (g, v, _) = layout()
    assertEquals(LocalWiring.layoutProblems(g, v), Nil)
  }

  test("fileBacked builds a runtime, and writes only under the audit directory") {
    val (g, v, a) = layout()
    val before = (listing(g), listing(v))
    val built = LocalWiring.fileBacked(
      RT.cfg,
      RT.assets,
      RT.NoLlm,
      RT.world.embedder,
      g,
      v,
      a
    )
    assertEquals(built.runtime.config, RT.cfg)
    assertEquals((listing(g), listing(v)), before)
    assert(Files.isDirectory(a.resolve("tables")))
  }

  test("a runtime over a graph with no snapshot says so (NoServedRun), it does not invent a run") {
    val (g, v, a) = layout()
    val built = LocalWiring.fileBacked(RT.cfg, RT.assets, RT.NoLlm, RT.world.embedder, g, v, a)
    intercept[NoServedRun](built.runtime.answer("who?"))
  }
}
