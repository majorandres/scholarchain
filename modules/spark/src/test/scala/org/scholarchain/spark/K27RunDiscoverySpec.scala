package org.scholarchain.spark

import org.apache.hadoop.conf.Configuration

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import scala.collection.JavaConverters._

/** Decision K27 (phase 14): `ExportsMain` finds the run by the `--out`, `--j09` and `--er` that the
  * spark stage used. Local fixtures: tiny `run-manifest.json` files, no SparkSession.
  */
class K27RunDiscoverySpec extends munit.FunSuite {

  private val conf = new Configuration()

  private def manifest(root: Path, j09: String, er: String): Unit = {
    Files.createDirectories(root)
    Files.write(
      root.resolve("run-manifest.json"),
      ("""{"runId":"x","inputs":{"j09Dir":"""" + j09 + """","erDir":"""" + er + """"}}""")
        .getBytes(StandardCharsets.UTF_8)
    )
  }

  private def withOut[T](f: Path => T): T = {
    val out = Files.createTempDirectory("k27-out")
    try f(out)
    finally {
      val s = Files.walk(out)
      try s.iterator().asScala.toList.reverse.foreach(Files.delete)
      finally s.close()
    }
  }

  private def args(kv: (String, String)*): Map[String, String] = kv.toMap

  private def refusal(a: Map[String, String]): String =
    intercept[IllegalArgumentException](RunDiscovery.resolve(a, conf)).getMessage

  test("exactly one match is chosen") {
    withOut { out =>
      manifest(out.resolve("run=a"), "s3://b/j09/run=1", "s3://b/er/run=1")
      manifest(out.resolve("run=b"), "s3://b/j09/run=2", "s3://b/er/run=2")
      val r = RunDiscovery.resolve(
        args("out" -> out.toString, "j09" -> "s3://b/j09/run=2", "er" -> "s3://b/er/run=2"),
        conf
      )
      assert(r.discovered)
      assert(r.root.endsWith("/run=b"), r.root)
      assertEquals(r.er, None)
    }
  }

  test("under discovery no er override is passed, even when --er matched only after normalising") {
    withOut { out =>
      manifest(out.resolve("run=a"), "j", "s3://b/er")
      List(" s3://b/er/ ", "s3://b/er/", "s3://b/er  ", "\ts3://b/er//").foreach { er =>
        val r = RunDiscovery.resolve(args("out" -> out.toString, "j09" -> "j", "er" -> er), conf)
        assert(r.discovered && r.root.endsWith("/run=a"), r.toString)
        assertEquals(r.er, None, "er=[" + er + "]")
      }
    }
  }

  test("ExportsMain.target without --run discovers the run and hands its root on") {
    withOut { out =>
      manifest(out.resolve("run=a"), "j1", "e1")
      manifest(out.resolve("run=b"), "j2", "e2")
      val t = ExportsMain.target(
        args("out" -> out.toString, "j09" -> "j2", "er" -> "e2/ ", "rows-per-file" -> "5"),
        conf
      )
      assert(t.discovered)
      assert(t.root.endsWith("/run=b"), t.root)
      assertEquals(t.er, None)
      val withRun = ExportsMain.target(args("run" -> "s3://b/run=x", "er" -> "e9"), conf)
      assertEquals(withRun, RunDiscovery.Resolved("s3://b/run=x", discovered = false, Some("e9")))
    }
  }

  test("an EMRFS folder marker file and _SUCCESS are not runs") {
    withOut { out =>
      manifest(out.resolve("run=good"), "j", "e")
      Files.write(out.resolve("run=x_$folder$"), Array.emptyByteArray)
      Files.write(out.resolve("run=file"), Array.emptyByteArray)
      Files.write(out.resolve("_SUCCESS"), Array.emptyByteArray)
      val roots = RunDiscovery.candidates(conf, out.toString).map(_.root)
      assertEquals(roots.size, 1, roots.toString)
      assert(roots.head.endsWith("/run=good"), roots.toString)
      val m = refusal(args("out" -> out.toString, "j09" -> "j", "er" -> "nope"))
      assert(m.contains("examined 1 run manifests") && !m.contains("skipped"), m)
    }
  }

  test("a valid manifest lacking inputs.erDir or inputs.j09Dir is skipped and counted") {
    withOut { out =>
      manifest(out.resolve("run=good"), "j", "e")
      def raw(name: String, json: String): Unit = {
        Files.createDirectories(out.resolve(name))
        Files.write(
          out.resolve(name).resolve("run-manifest.json"),
          json.getBytes(StandardCharsets.UTF_8)
        )
      }
      raw("run=noer", """{"inputs":{"j09Dir":"j"}}""")
      raw("run=noj09", """{"inputs":{"erDir":"e"}}""")
      raw("run=noinputs", """{"runId":"x"}""")
      val r = RunDiscovery.resolve(args("out" -> out.toString, "j09" -> "j", "er" -> "e"), conf)
      assert(r.root.endsWith("/run=good"), r.root)
      val m = refusal(args("out" -> out.toString, "j09" -> "j", "er" -> "nope"))
      assert(m.contains("examined 4 run manifests"), m)
      assert(m.contains("skipped 3 run directories"), m)
      assert(m.contains("run=noer") && m.contains("run=noj09") && m.contains("run=noinputs"), m)
    }
  }

  test("zero matches refuses and names the prefix, the values and the count") {
    withOut { out =>
      manifest(out.resolve("run=a"), "s3://b/j09/run=1", "s3://b/er/run=1")
      val m =
        refusal(args("out" -> out.toString, "j09" -> "s3://b/j09/run=9", "er" -> "s3://b/er/run=1"))
      assert(m.contains(out.toString), m)
      assert(m.contains("s3://b/j09/run=9") && m.contains("s3://b/er/run=1"), m)
      assert(m.contains("examined 1 run manifests"), m)
    }
  }

  test("an out prefix with no runs refuses with zero examined") {
    withOut { out =>
      val m = refusal(
        args("out" -> out.resolve("absent").toString, "j09" -> "j", "er" -> "e")
      )
      assert(m.contains("examined 0 run manifests"), m)
    }
  }

  test("two matches refuse and name both run roots") {
    withOut { out =>
      manifest(out.resolve("run=a"), "j", "e")
      manifest(out.resolve("run=b"), "j", "e")
      val m = refusal(args("out" -> out.toString, "j09" -> "j", "er" -> "e"))
      assert(m.contains("2 runs match"), m)
      assert(m.contains("run=a") && m.contains("run=b"), m)
    }
  }

  test("a run with a matching j09 but another er is not chosen") {
    withOut { out =>
      manifest(out.resolve("run=a"), "j", "other-er")
      manifest(out.resolve("run=b"), "j", "e")
      val r = RunDiscovery.resolve(args("out" -> out.toString, "j09" -> "j", "er" -> "e"), conf)
      assert(r.root.endsWith("/run=b"), r.root)
    }
  }

  test("trailing slashes and surrounding blanks are normalised on both sides") {
    withOut { out =>
      manifest(out.resolve("run=a"), "s3://b/j09/", "s3://b/er")
      val r = RunDiscovery.resolve(
        args("out" -> (out.toString + "//"), "j09" -> "s3://b/j09", "er" -> " s3://b/er/ "),
        conf
      )
      assert(r.root.endsWith("/run=a"), r.root)
    }
  }

  test("a run directory without a readable manifest is skipped, counted and named") {
    withOut { out =>
      manifest(out.resolve("run=good"), "j", "e")
      Files.createDirectories(out.resolve("run=nomanifest"))
      Files.createDirectories(out.resolve("run=bad"))
      Files.write(out.resolve("run=bad").resolve("run-manifest.json"), "not json".getBytes)
      Files.createDirectories(out.resolve("other"))
      val r = RunDiscovery.resolve(args("out" -> out.toString, "j09" -> "j", "er" -> "e"), conf)
      assert(r.root.endsWith("/run=good"), r.root)
      val m = refusal(args("out" -> out.toString, "j09" -> "j", "er" -> "nope"))
      assert(m.contains("examined 3 run manifests"), m)
      assert(m.contains("skipped 2 run directories"), m)
      assert(m.contains("run=nomanifest") && m.contains("run=bad"), m)
    }
  }

  test("--run bypasses discovery and keeps --er as the override") {
    val r = RunDiscovery.resolve(args("run" -> "s3://b/g/run=x", "er" -> "s3://b/er2"), conf)
    assertEquals(r, RunDiscovery.Resolved("s3://b/g/run=x", discovered = false, Some("s3://b/er2")))
    assertEquals(
      RunDiscovery.resolve(args("run" -> "s3://b/g/run=x"), conf).er,
      None
    )
  }

  test("--run together with --out or --j09 is refused as ambiguous") {
    val m = refusal(args("run" -> "r", "out" -> "o", "j09" -> "j"))
    assert(m.contains("ambiguous") && m.contains("--out") && m.contains("--j09"), m)
  }

  test("without --run, every missing argument is named") {
    assertEquals(
      refusal(args("out" -> "o")),
      "requirement failed: missing --j09, --er (without --run, --out, --j09 and --er are all required)"
    )
    val m = refusal(Map.empty)
    assert(m.contains("--out, --j09, --er"), m)
  }
}
