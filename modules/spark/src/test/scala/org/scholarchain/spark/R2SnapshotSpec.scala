package org.scholarchain.spark

import java.nio.charset.StandardCharsets
import java.nio.file.Files

/** Repair-01, wave R2, item 5, finding 9 (P6-07): the dataset snapshot is in the run manifest.
  * CLAUDE.md requires every run manifest to record the dataset snapshot. The snapshot is the
  * `snapshot` field of the J09 `_export-manifest.json`.
  */
class R2SnapshotSpec extends munit.FunSuite {

  private val spark = SparkTest.spark

  test("finding 9: the reader takes the dataset snapshot from the J09 export manifest") {
    val root = Fixture.tempDir("sc-snap-")
    val (j09, er) = Fixture.writeInputs(root)
    // the fixture's export manifest says "snapshot":"fixture"
    assertEquals(Inputs.identity(spark, j09, er).datasetSnapshot, "fixture")
  }

  test("finding 9: the run manifest records the snapshot under inputs") {
    val ctx = RunContext.create(
      TestIds.identity.copy(datasetSnapshot = "dblp.xml.2026-11-01"),
      SparkTest.sparkConfig("target/unused"),
      SparkTest.jobParams()
    )
    val m = RunManifestWriter.build(ctx, new RunReport, Nil, None, "3.5.8")
    assertEquals(m("inputs")("datasetSnapshot").str, "dblp.xml.2026-11-01")
  }

  test("finding 9: an export manifest with no snapshot fails the read, it is not guessed") {
    val root = Fixture.tempDir("sc-snap-none-")
    val (j09, er) = Fixture.writeInputs(root)
    Files.write(
      root.resolve("j09").resolve("_export-manifest.json"),
      ("""{"schemaVersion":1,"runId":"""" + Fixture.J09RunId + """"}""" + "\n")
        .getBytes(StandardCharsets.UTF_8)
    )
    val ex = intercept[IllegalArgumentException](Inputs.identity(spark, j09, er))
    assert(ex.getMessage.contains("snapshot"), ex.getMessage)
  }

  test("finding 9: the snapshot is already covered by the run ID through the manifest hash") {
    // the run ID hashes the sha256 of the export manifest, which holds the snapshot, so the
    // snapshot is not hashed a second time: a different snapshot is a different manifest text
    val a = TestIds.identity.copy(datasetSnapshot = "s1")
    val b = TestIds.identity.copy(datasetSnapshot = "s2")
    val cfg = SparkTest.sparkConfig("target/unused")
    val p = SparkTest.jobParams()
    assertEquals(RunContext.deriveRunId(a, cfg, p), RunContext.deriveRunId(b, cfg, p))
  }
}
