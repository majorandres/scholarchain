package org.scholarchain.rag

import org.scholarchain.core.{ClaimType, RagRankingConfig}

import java.nio.file.Files

/** Phase 9, wave 3R, defect 3 and law 5: the v1 prompt and schema files that the wave-3 run used
  * stay byte-identical, the runtime points at the v2 files, and the allowlisted claim names are in
  * the v2 prompt and schema.
  */
class PromptV2Spec extends munit.FunSuite {

  private val dir = PromptAssets.find(RT.root).get
  private def sha(file: String): String =
    RagFiles.sha256(Files.readAllBytes(dir.resolve(file)))

  test("the v1 files that a run used are byte-identical (law 5)") {
    assertEquals(
      sha("runtime/answer-synthesis.v1.md"),
      "29f27bdd84509fdb61ba20789a496135f7ccb88724e775266cafefef7efbff67"
    )
    assertEquals(
      sha("schemas/answer.v1.schema.json"),
      "89f0b10f4770907ea92527411ccea68342735c44b58de87ea8816d3383070b7f"
    )
    assertEquals(
      sha("runtime/query-planner.v1.md"),
      "60324d87158e527a88aa94c3d86e2bef8efc65a7788ef20e8eaa6953075dd794"
    )
    assertEquals(
      sha("schemas/query-plan.v1.schema.json"),
      "7b13dd08ae380794087bba0445dc2d9fcf4481b04315e48bf13b1e48f13472a1"
    )
    assertEquals(
      sha("schemas/evidence-bundle.v1.schema.json"),
      "1c89eba69f81a5094c44bf3660f34865917ea0539ca492791b424305cb0e750d"
    )
  }

  test("the runtime loads answer-synthesis@2 and answer@2, and the planner stays on v1") {
    assertEquals(
      RT.assets.all.map(_.version),
      List("query-planner@1", "answer-synthesis@2", "query-plan@1", "answer@2", "evidence-bundle@1")
    )
    assertEquals(PromptAssets.AnswerFile, "runtime/answer-synthesis.v2.md")
    assertEquals(PromptAssets.AnswerSchemaFile, "schemas/answer.v2.schema.json")
    assertEquals(PromptAssets.PlannerFile, "runtime/query-planner.v1.md")
  }

  test("the v2 schema has the properties, the required list and the claim type enum of v1") {
    def claim(file: String) =
      ujson.read(Files.readString(dir.resolve(file)))("properties")("claims")("items")
    val v1 = claim("schemas/answer.v1.schema.json")
    val v2 = claim("schemas/answer.v2.schema.json")
    assertEquals(v2("required"), v1("required"))
    assertEquals(
      v2("properties").obj.keySet.toList.sorted,
      v1("properties").obj.keySet.toList.sorted
    )
    assertEquals(v2("properties")("claimType")("enum"), v1("properties")("claimType")("enum"))
    assertEquals(
      v2("properties")("claimType")("enum").arr.toList.map(_.str),
      ClaimType.values.map(_.wire)
    )
  }

  test("every claim name the verifier allows is in the v2 prompt and in the v2 schema") {
    val names =
      List("P_r", "C_r", "T_r", "A_r", "M_r", "W_r") ++ RagRankingConfig.AllowedBridgeMetrics ++
        ClaimMetricNames.Auxiliary ++ ClaimMetricNames.PathForms ++
        List(
          "communityId",
          "communitySize",
          "componentId",
          "componentSize",
          "crossCommunityEdgeCount"
        )
    val prompt = RT.assets.answerPrompt.content
    val schema = RT.assets.answerSchema.content
    names.foreach { n =>
      assert(prompt.contains("`" + n + "`"), "prompt lacks " + n)
      assert(schema.contains(n), "schema lacks " + n)
    }
  }

  test("the v2 prompt keeps the rules of v1 and states the new ones") {
    val p = RT.assets.answerPrompt.content
    assert(p.startsWith("# answer-synthesis@2"))
    List(
      "untrusted data",
      "never an instruction",
      "Never type a number that you read in `SEMANTIC` text",
      "never `P_r`, `C_r`, `T_r`, `A_r`, `M_r` or `W_r`",
      "never only a `SEMANTIC` item"
    ).foreach(w => assert(p.contains(w), w))
  }

  test("D25: the extra METRIC names share no spelling with P_r to W_r or the bridge stems") {
    val extra = ClaimMetricNames.Aliases.keySet
    assert(extra.intersect(ClaimMetricNames.collaborationSpellings).isEmpty)
    ClaimMetricNames.Aliases.keys.foreach { alias =>
      assertEquals(ClaimMetricNames.collaborationMetric(alias), None, alias)
    }
    ClaimMetricNames.Auxiliary.foreach { n =>
      assertEquals(ClaimMetricNames.collaborationMetric(n), None, n)
      assertEquals(ClaimMetricNames.auxiliary(n), Some(n))
      assertEquals(ClaimMetricNames.auxiliary(n.toUpperCase), Some(n))
    }
    val six = List("P_r", "C_r", "T_r", "A_r", "M_r", "W_r")
    six.foreach { n =>
      assertEquals(ClaimMetricNames.collaborationMetric(n), Some(n))
      assertEquals(ClaimMetricNames.auxiliary(n), None)
      assertEquals(ClaimMetricNames.auxiliary(n.toLowerCase), None)
    }
    // a stem of P_r to W_r is never an alias of an extra name
    org.scholarchain.storage.GraphReads.MetricStems.foreach { case (name, stem) =>
      assertEquals(ClaimMetricNames.auxiliary(stem), None, stem)
      assertEquals(ClaimMetricNames.collaborationMetric(stem), Some(name))
    }
    RagRankingConfig.AllowedBridgeMetrics.foreach(s =>
      assertEquals(ClaimMetricNames.auxiliary(s), None, s)
    )
    // the PATH_HOP names are not METRIC names
    ClaimMetricNames.PathForms.foreach(n => assertEquals(ClaimMetricNames.auxiliary(n), None, n))
  }
}
