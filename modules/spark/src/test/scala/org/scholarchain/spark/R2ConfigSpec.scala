package org.scholarchain.spark

/** Repair-01, wave R2, items 1 and 2 (P6-05, finding 4): the algorithm parameters come from the
  * versioned configuration. The values below are the defaults of `scholarchain-defaults.conf`
  * (decisions.md P6-05) or values chosen to differ from them.
  */
class R2ConfigSpec extends munit.FunSuite {

  private val cfg = SparkTest.sparkConfig("target/unused")
  private val id = TestIds.identity

  test("P6-05: the job parameters are the configured values, not Scala defaults") {
    val c = cfg.copy(
      diameterPercentile = 0.75,
      pathsMaxHops = 7,
      summariesListSize = 4,
      checkpointInterval = 3
    )
    assertEquals(
      JobParams.fromConfig(c, 9, includeOversizePairs = true),
      JobParams(
        includeOversizePairs = true,
        effectiveDiameterPercentile = 0.75,
        maxPathHops = 7,
        summaryListSize = 4,
        checkpointInterval = 3,
        maxTeamSize = 9
      )
    )
  }

  test("P6-05: the versioned file gives the values the real runs used") {
    assertEquals(cfg.diameterPercentile, 0.9)
    assertEquals(cfg.pathsMaxHops, 20)
    assertEquals(cfg.summariesListSize, 3)
    assertEquals(cfg.checkpointInterval, 5)
    assertEquals(cfg.benchmark.poolSize, 64)
    assertEquals(SparkTest.maxTeamSize, 50)
    assertEquals(
      JobParams.fromConfig(cfg, SparkTest.maxTeamSize, includeOversizePairs = false),
      JobParams(
        includeOversizePairs = false,
        effectiveDiameterPercentile = 0.9,
        maxPathHops = 20,
        summaryListSize = 3,
        checkpointInterval = 5,
        maxTeamSize = 50
      )
    )
  }

  test("P6-05: with no flag the parameters are the configured ones; a flag overrides one") {
    assertEquals(
      Main.params(Map.empty, cfg, 50),
      JobParams.fromConfig(cfg, 50, includeOversizePairs = false)
    )
    val a = Main.parse(
      List(
        "--max-path-hops",
        "2",
        "--effective-diameter-percentile",
        "0.5",
        "--summary-list-size",
        "5",
        "--checkpoint-interval",
        "9",
        "--include-oversize-pairs"
      )
    )
    val p = Main.params(a, cfg, 50)
    assertEquals(p.maxPathHops, 2)
    assertEquals(p.effectiveDiameterPercentile, 0.5)
    assertEquals(p.summaryListSize, 5)
    assertEquals(p.checkpointInterval, 9)
    assertEquals(p.maxTeamSize, 50)
    assert(p.includeOversizePairs)
  }

  test("P6-05: every parameter, and the pool size, is hashed into the run ID") {
    val p = JobParams.fromConfig(cfg, 50, includeOversizePairs = false)
    val base = RunContext.deriveRunId(id, cfg, p)
    val changed = List(
      RunContext.deriveRunId(id, cfg, p.copy(effectiveDiameterPercentile = 0.8)),
      RunContext.deriveRunId(id, cfg, p.copy(maxPathHops = 19)),
      RunContext.deriveRunId(id, cfg, p.copy(summaryListSize = 4)),
      RunContext.deriveRunId(id, cfg, p.copy(checkpointInterval = 6)),
      RunContext.deriveRunId(id, cfg, p.copy(maxTeamSize = 51)),
      RunContext.deriveRunId(id, cfg.copy(benchmark = cfg.benchmark.copy(poolSize = 65)), p)
    )
    assertEquals(changed.distinct.size, changed.size)
    assert(!changed.contains(base))
  }

  test("P6-05: the checkpoint interval of the Spark session is the configured value") {
    // Spark reads it from the SparkConf at SparkContext creation, so it is part of the session
    // settings, built from the value that Main reads before it builds the session.
    assertEquals(SparkSupport.sparkConf(7)("spark.graphx.pregel.checkpointInterval"), "7")
    assertEquals(Main.checkpointInterval(Map.empty, cfg), cfg.checkpointInterval)
    assertEquals(Main.checkpointInterval(Map("checkpoint-interval" -> "9"), cfg), 9)
  }
}
