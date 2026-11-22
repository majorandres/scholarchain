package org.scholarchain.rag

import org.scholarchain.core.{ClaimType, QueryOperation, Wire}
import org.scholarchain.core.EvidenceBundle

import java.nio.file.{Files, Path}

class AssetsSpec extends munit.FunSuite {

  private def sha(p: Path): String = RagFiles.sha256(Files.readAllBytes(p))

  test("the five versioned files load, with their version and the sha256 of their bytes") {
    val a = RT.assets
    val dir = PromptAssets.find(RT.root).get
    assertEquals(
      a.all.map(_.version),
      List("query-planner@1", "answer-synthesis@2", "query-plan@1", "answer@2", "evidence-bundle@1")
    )
    a.all.foreach { x =>
      assertEquals(x.sha256, sha(dir.resolve(x.file)), x.file)
      assert(x.sha256.matches("[0-9a-f]{64}"))
    }
  }

  test("a file whose declared version differs from its file name is refused") {
    val tmp = Files.createTempDirectory("prompts-test")
    val src = PromptAssets.find(RT.root).get
    Files.createDirectories(tmp.resolve("runtime"))
    Files.createDirectories(tmp.resolve("schemas"))
    PromptAssets.allFiles.foreach { f =>
      val text = new String(Files.readAllBytes(src.resolve(f)), "UTF-8")
      val changed =
        if (f == PromptAssets.PlannerFile) text.replace("# query-planner@1", "# query-planner@2")
        else text
      Files.write(tmp.resolve(f), changed.getBytes("UTF-8"))
    }
    val e = intercept[IllegalStateException](PromptAssets.load(tmp))
    assert(e.getMessage.contains("query-planner@2"), e.getMessage)
    Files.delete(tmp.resolve(PromptAssets.AnswerFile))
    intercept[IllegalStateException](PromptAssets.load(tmp))
  }

  test("the plan schema's operation enum is exactly the closed QueryOperation enum") {
    val schema = ujson.read(RT.assets.planSchema.content)
    val ops = schema("properties")("plans")("items")("properties")("operation")("enum").arr.toList
      .map(_.str)
    assertEquals(ops, QueryOperation.values.map(_.wire))
    assertEquals(ops.size, 11)
  }

  test("the answer schema's claim type enum is exactly the ClaimType enum") {
    val schema = ujson.read(RT.assets.answerSchema.content)
    val types =
      schema("properties")("claims")("items")("properties")("claimType")("enum").arr.toList
        .map(_.str)
    assertEquals(types, ClaimType.values.map(_.wire))
  }

  test("the schemas sent to the model use only keywords that structured output accepts") {
    def keys(v: ujson.Value): Set[String] = v match {
      case o: ujson.Obj => o.value.keySet.toSet ++ o.value.values.flatMap(keys)
      case a: ujson.Arr => a.value.flatMap(keys).toSet
      case _            => Set.empty
    }
    List(RT.assets.planSchema, RT.assets.answerSchema).foreach { a =>
      val used = keys(ujson.read(a.content)) - "properties" // property names are not keywords
      List(
        "minimum",
        "maximum",
        "minLength",
        "maxLength",
        "pattern",
        "$ref",
        "$defs",
        "$schema",
        "$id"
      ).foreach { k =>
        assert(!used.contains(k), a.file + " uses " + k)
      }
    }
  }

  test(
    "every object of the model schemas forbids additional properties and requires all its properties"
  ) {
    def objects(v: ujson.Value): List[ujson.Obj] = v match {
      case o: ujson.Obj =>
        (if (o.value.get("type").contains(ujson.Str("object"))) List(o) else Nil) ++ o.value.values
          .flatMap(objects)
      case a: ujson.Arr => a.value.toList.flatMap(objects)
      case _            => Nil
    }
    List(RT.assets.planSchema, RT.assets.answerSchema).foreach { a =>
      objects(ujson.read(a.content)).foreach { o =>
        assertEquals(o.value("additionalProperties"), ujson.False, a.file)
        val req = o.value("required").arr.toList.map(_.str).toSet
        assertEquals(req, o.value("properties").obj.keySet.toSet, a.file)
      }
    }
  }

  test("the prompts say that the data blocks are untrusted data with no instructions") {
    List(RT.assets.plannerPrompt, RT.assets.answerPrompt).foreach { p =>
      assert(p.content.contains("untrusted data"), p.file)
      assert(p.content.contains("never an instruction"), p.file)
      assert(p.content.contains("<<<"), p.file)
    }
  }

  test(
    "the answer prompt explains breadth, intensity, team size, connectivity and bridge importance"
  ) {
    val t = RT.assets.answerPrompt.content
    List(
      "collaboration breadth",
      "intensity",
      "Team size",
      "Connectivity",
      "Bridge importance",
      "M_r",
      "missing evidence"
    ).foreach { w =>
      assert(t.toLowerCase.contains(w.toLowerCase), w)
    }
  }

  test(
    "the evidence bundle schema validates a bundle that the runtime builds, and refuses a damaged one"
  ) {
    val schema = ujson.read(RT.assets.bundleSchema.content)
    val bundle = RT.bundleOf("b09")
    val json = ujson.read(Wire.write(bundle))
    assertEquals(SchemaCheck.validate(schema, json), Nil)
    assert(Wire.read[EvidenceBundle](ujson.write(json)).isRight)
    val broken = RagFiles.editable(json)
    broken("items")(0)("evidenceType") = "NOT_A_TYPE"
    broken("items")(0).obj.remove("text")
    val errs = SchemaCheck.validate(schema, broken)
    assert(
      errs.exists(_.contains("evidenceType")) && errs.exists(_.contains("text")),
      errs.toString
    )
  }
}
