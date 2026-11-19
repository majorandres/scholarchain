package org.scholarchain.entityresolution

import java.nio.file.{Files, Path, Paths}

import org.scholarchain.entityresolution.cli.Main
import org.scholarchain.entityresolution.io.{Chain, JsonLines, JsonlOut, OutputGuard}

import TestData.World

class CliAndIoSpec extends munit.FunSuite {

  private val chain = World.build(TestData.tempDir("er-cli-chain"))
  private val chainRoot = chain.j04.get.getParent.getParent.getParent

  test("output inside the repository must be below a target directory") {
    val root = OutputGuard.repoRoot(Paths.get("")).get
    assert(OutputGuard.check(root.resolve("modules/entity-resolution/gold/out")).isLeft)
    assert(OutputGuard.check(root.resolve("modules/entity-resolution/adjudications")).isLeft)
    assert(OutputGuard.check(root.resolve("datasets/raw/x")).isLeft)
    assert(OutputGuard.check(root.resolve("modules/entity-resolution/target/resolve/x")).isRight)
    assert(OutputGuard.check(Files.createTempDirectory("er-out").resolve("x")).isRight)
  }

  test("JSON lines: gzip parts are read in name order, hidden and underscore files are skipped") {
    val d = TestData.tempDir("er-jl")
    TestData.writeGz(d.resolve("o"), List("a", "b"))
    Files.writeString(d.resolve("o").resolve("_SUCCESS"), "")
    Files.writeString(d.resolve("o").resolve(".part.crc"), "x")
    assertEquals(JsonLines.readAll(d.resolve("o")), List("a", "b"))
    assertEquals(JsonLines.readAll(d.resolve("missing")), Nil)
    val w = new JsonlOut(d.resolve("w"))
    w.write("x")
    w.close()
    assertEquals(JsonLines.readAll(d.resolve("w")), List("x"))
    intercept[IllegalStateException](new JsonlOut(d.resolve("w")))
  }

  test("a chain root with two runs of one job is refused, not guessed") {
    val root = TestData.tempDir("er-two-runs")
    val a = Files.createDirectories(
      root.resolve("j06-candidate-join").resolve("snapshot=s").resolve("run=a")
    )
    Files.createDirectories(
      root.resolve("j06-candidate-join").resolve("snapshot=s").resolve("run=b")
    )
    assert(a.toFile.exists())
    assert(Chain.discover(root).left.toOption.exists(_.contains("several runs")))
    val one = Chain.discover(chainRoot).fold(e => fail(e), identity)
    assert(one.j06.isDefined && one.j04.isDefined && one.j01.nonEmpty)
    assertEquals(one.candidates.size, 1)
  }

  test("options: values, switches and unknown arguments") {
    val a = Main.parse(List("--out", "x", "--dry-run", "--max", "3"))
    assertEquals((a.get("out"), a.flag("dry-run"), a.get("max")), (Some("x"), true, Some("3")))
    intercept[Main.Refused](Main.parse(List("stray")))
    intercept[Main.Refused](Main.run(Nil, Map.empty))
    intercept[Main.Refused](Main.run(List("frobnicate"), Map.empty))
    intercept[Main.Refused](Main.run(List("resolve"), Map.empty)) // no chain given
  }

  test("resolve through the command line writes the E8 outputs and exits 0") {
    val out = TestData.tempDir("er-cli-out").resolve("run")
    val code = Main.run(
      List("resolve", "--chain-root", chainRoot.toString, "--out", out.toString),
      Map.empty
    )
    assertEquals(code, 0)
    List("accepted", "rejected", "unresolved", "conflict", "assignments", "never-compared")
      .foreach { d =>
        assert(Files.isDirectory(out.resolve(d)), d)
      }
    assert(Files.exists(out.resolve("summary.json")))
  }

  test("resolve refuses a configuration that differs from the policy, with exit code 1") {
    val out = TestData.tempDir("er-cli-out2").resolve("run")
    val code = Main.run(
      List("resolve", "--chain-root", chainRoot.toString, "--out", out.toString),
      Map("SCHOLARCHAIN_ER_ACCEPT_THRESHOLD" -> "0.8")
    )
    assertEquals(code, 1)
    assert(!Files.exists(out))
  }

  test("queue through the command line writes the files named by --out") {
    val out = TestData.tempDir("er-cli-q").resolve("queue.csv")
    assertEquals(
      Main.run(List("queue", "--chain-root", chainRoot.toString, "--out", out.toString), Map.empty),
      0
    )
    assert(Files.exists(out) && Files.exists(out.resolveSibling("queue.md")))
  }

  test("adjudicate --dry-run makes no call and needs no key") {
    val cache = TestData.tempDir("er-cli-adj").resolve("c.jsonl")
    val printed = new java.io.ByteArrayOutputStream
    val code = Console.withOut(printed) {
      Main.run(
        List(
          "adjudicate",
          "--chain-root",
          chainRoot.toString,
          "--cache",
          cache.toString,
          "--queue",
          "none.csv",
          "--max",
          "5",
          "--dry-run"
        ),
        Map.empty
      )
    }
    assertEquals(code, 0)
    assert(!Files.exists(cache))
    assert(!Files.exists(cache.getParent.resolve("adjudications")))
    val text = printed.toString("UTF-8")
    assert(text.contains("band by kind"), text)
    assert(text.contains("worst-case tokens for the calls needed"), text)
  }

  test("adjudicate without ANTHROPIC_API_KEY stops before any call") {
    val cache = TestData.tempDir("er-cli-adj2").resolve("c.jsonl")
    val code = Main.run(
      List(
        "adjudicate",
        "--chain-root",
        chainRoot.toString,
        "--cache",
        cache.toString,
        "--queue",
        "none.csv",
        "--max",
        "5"
      ),
      Map.empty
    )
    assertEquals(code, 1)
    assert(!Files.exists(cache))
  }

  test("evaluate needs the resolve output and the human's label file") {
    intercept[Main.Refused](Main.run(List("evaluate"), Map.empty))
    val out: Path = TestData.tempDir("er-cli-ev")
    intercept[Main.Refused](
      Main.run(
        List(
          "evaluate",
          "--resolve-out",
          out.toString,
          "--labels",
          out.resolve("none.csv").toString
        ),
        Map.empty
      )
    )
  }
}
