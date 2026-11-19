package org.scholarchain.entityresolution

import java.nio.file.{Files, Path}

import org.scholarchain.entityresolution.cli.Main

import TestData.World

/** Part B repair-01, P5-21 (findings 4, 5 and 10): the CLI fails closed. Every refusal is a
  * `Main.Refused`, which `Main.main` turns into exit code 2.
  */
class R1CliGuardsSpec extends munit.FunSuite {

  private val chain = World.build(TestData.tempDir("er-r1-cli-chain"))
  private val chainRoot = chain.j04.get.getParent.getParent.getParent
  private val v1 = Map("SCHOLARCHAIN_ER_POLICY_VERSION" -> "er-policy-v1")

  private def adjudicate(max: String, env: Map[String, String]): (Int, String) = {
    val printed = new java.io.ByteArrayOutputStream
    val code = Console.withOut(printed) {
      Main.run(
        List(
          "adjudicate",
          "--chain-root",
          chainRoot.toString,
          "--cache",
          TestData.tempDir("er-r1-cli-cache").resolve("c.jsonl").toString,
          "--queue",
          "none.csv",
          "--max",
          max,
          "--dry-run"
        ),
        env
      )
    }
    (code, printed.toString("UTF-8"))
  }

  // ----- finding 4: --max -----

  test("--max above the configured maxAdjudicationsPerRun is clamped to it, and says so") {
    val env = v1 + ("SCHOLARCHAIN_ER_MAX_ADJUDICATIONS" -> "5")
    val (code, text) = adjudicate("50", env)
    assertEquals(code, 0)
    assert(text.contains("of at most 5"), text)
    assert(!text.contains("of at most 50"), text)
    assert(text.contains("clamped"), text)
  }

  test("--max at or below the configured bound is used as given") {
    val env = v1 + ("SCHOLARCHAIN_ER_MAX_ADJUDICATIONS" -> "5")
    val (code, text) = adjudicate("3", env)
    assertEquals(code, 0)
    assert(text.contains("of at most 3"), text)
    assert(!text.contains("clamped"), text)
  }

  test("a non-numeric or non-positive --max is a refusal, not an exception") {
    List("abc", "", "1.5", "0", "-3", "99999999999").foreach { bad =>
      val r = intercept[Main.Refused](adjudicate(bad, v1))
      assert(r.reasons.exists(_.contains("--max")), bad + ": " + r.reasons)
    }
  }

  // ----- finding 5: --adjudications on a missing file -----

  test("resolve --adjudications <missing file> is refused and writes nothing") {
    val out = TestData.tempDir("er-r1-cli-missing").resolve("run")
    val missing = TestData.tempDir("er-r1-cli-nocache").resolve("typo.jsonl")
    val r = intercept[Main.Refused](
      Main.run(
        List(
          "resolve",
          "--chain-root",
          chainRoot.toString,
          "--out",
          out.toString,
          "--adjudications",
          missing.toString
        ),
        v1
      )
    )
    assert(r.reasons.exists(_.contains("typo.jsonl")), r.reasons)
    assert(!Files.exists(out))
  }

  // ----- finding 10: evaluate never overwrites -----

  test("evaluate refuses an --out that already holds results, and leaves them unchanged") {
    val root = TestData.tempDir("er-r1-cli-eval")
    val resolveOut = Files.createDirectories(root.resolve("resolve"))
    val labels = root.resolve("labels.csv")
    Files.writeString(labels, "candidateId,label,notes\n")
    val queue = root.resolve("queue.csv")
    Files.writeString(queue, "candidateId,kind,left_id,right_id\n")
    val out = root.resolve("eval-out")
    def run(): Int =
      Main.run(
        List(
          "evaluate",
          "--resolve-out",
          resolveOut.toString,
          "--labels",
          labels.toString,
          "--queue",
          queue.toString,
          "--out",
          out.toString
        ),
        v1
      )
    assertEquals(run(), 0)
    val json: Path = out.resolve("evaluation.json")
    val before = Files.readAllBytes(json)
    val r = intercept[Main.Refused](run())
    assert(r.reasons.exists(_.contains("not empty")), r.reasons)
    assertEquals(Files.readAllBytes(json).toList, before.toList)
  }

  test("evaluate accepts an --out that does not exist yet or is an empty directory") {
    val root = TestData.tempDir("er-r1-cli-eval2")
    val labels = root.resolve("labels.csv")
    Files.writeString(labels, "candidateId,label,notes\n")
    val queue = root.resolve("queue.csv")
    Files.writeString(queue, "candidateId,kind,left_id,right_id\n")
    val out = Files.createDirectories(root.resolve("empty-out"))
    assertEquals(
      Main.run(
        List(
          "evaluate",
          "--resolve-out",
          root.toString,
          "--labels",
          labels.toString,
          "--queue",
          queue.toString,
          "--out",
          out.toString
        ),
        v1
      ),
      0
    )
  }
}
