package org.scholarchain.spark

/** Repair-02, wave S2, items 2 and 3 (P6-14).
  *
  * N2: the command line overrides `--checkpoint-interval`, `--max-path-hops`,
  * `--effective-diameter-percentile` and `--summary-list-size` go through core's own bounds
  * (`ConfigLoader.validate` on a copy of the configuration), and `--shuffle-partitions` through a
  * positivity check. A bad value fails in `Main.resolve`, before any session or job.
  *
  * N4: the shared test session is built by `Main.start`, the function `Main.main` calls, from the
  * arguments in [[SparkTest.sessionArgs]], whose checkpoint interval (7) differs from the
  * configured one (5).
  */
class S2LaunchSpec extends munit.FunSuite {

  private def resolve(args: String*): Either[List[String], Main.Launch] =
    Main.resolve(Main.parse(args.toList), SparkTest.full)

  private def errors(args: String*): List[String] = resolve(args: _*) match {
    case Left(es) => es
    case Right(l) => fail("expected the override to be rejected, got " + l.params)
  }

  test("N2: --checkpoint-interval 0 and -1 are rejected with core's message") {
    assert(errors("--checkpoint-interval", "0").exists(_.contains("spark.checkpointInterval")))
    assert(errors("--checkpoint-interval", "-1").exists(_.contains("spark.checkpointInterval")))
  }

  test("N2: --max-path-hops 0 is rejected with core's message") {
    assert(errors("--max-path-hops", "0").exists(_.contains("spark.paths.maxHops")))
  }

  test("N2: --effective-diameter-percentile 1.5 and 0 are rejected with core's message") {
    assert(
      errors("--effective-diameter-percentile", "1.5").exists(
        _.contains("spark.diameter.percentile")
      )
    )
    assert(
      errors("--effective-diameter-percentile", "0").exists(
        _.contains("spark.diameter.percentile")
      )
    )
  }

  test("N2: --summary-list-size 0 is rejected with core's message") {
    assert(errors("--summary-list-size", "0").exists(_.contains("spark.summaries.listSize")))
  }

  test("N2: --shuffle-partitions 0 is rejected") {
    assert(errors("--shuffle-partitions", "0").exists(_.contains("--shuffle-partitions")))
  }

  test("N2: a value that is not a number is reported with its flag, not as a stack trace") {
    assert(errors("--max-path-hops", "abc").exists(_.contains("--max-path-hops")))
    assert(errors("--effective-diameter-percentile", "x").exists(_.contains("percentile")))
    assert(errors("--checkpoint-interval", "1.5").exists(_.contains("--checkpoint-interval")))
  }

  test("N2: every bad override is reported, not only the first") {
    val es =
      errors("--checkpoint-interval", "0", "--max-path-hops", "0", "--summary-list-size", "0")
    assert(es.exists(_.contains("spark.checkpointInterval")), es.toString)
    assert(es.exists(_.contains("spark.paths.maxHops")), es.toString)
    assert(es.exists(_.contains("spark.summaries.listSize")), es.toString)
  }

  test("N2: a valid override still works and reaches the job parameters") {
    val l = resolve(
      "--checkpoint-interval",
      "9",
      "--max-path-hops",
      "2",
      "--effective-diameter-percentile",
      "0.5",
      "--summary-list-size",
      "5",
      "--shuffle-partitions",
      "4"
    ) match {
      case Right(x) => x
      case Left(es) => fail(es.toString)
    }
    assertEquals(l.params.checkpointInterval, 9)
    assertEquals(l.params.maxPathHops, 2)
    assertEquals(l.params.effectiveDiameterPercentile, 0.5)
    assertEquals(l.params.summaryListSize, 5)
    assertEquals(l.params.maxTeamSize, SparkTest.maxTeamSize)
    // the configured Spark section is left as it was: the overrides are in the job parameters
    assertEquals(l.cfg, SparkTest.full.spark)
    // and with no flag the launch is the configured one
    assertEquals(
      resolve().map(_.params),
      Right(JobParams.fromConfig(SparkTest.full.spark, SparkTest.maxTeamSize, false))
    )
  }

  test("N2: a bad override stops Main.start before any session is built") {
    var built = false
    val e = intercept[IllegalArgumentException] {
      Main.start(
        Main.parse(List("--checkpoint-interval", "0")),
        SparkTest.full,
        _ => { built = true; SparkTest.spark }
      )
    }
    assert(e.getMessage.contains("spark.checkpointInterval"), e.getMessage)
    assert(!built, "the session was built before the override was validated")
  }

  test("N4: the session of the main path has the overridden checkpoint interval") {
    // the session was built by Main.start from `--checkpoint-interval 7`; the configured value is 5
    assertEquals(SparkTest.full.spark.checkpointInterval, 5)
    assertEquals(SparkTest.launch.params.checkpointInterval, 7)
    assertEquals(
      SparkTest.spark.sparkContext.getConf.get("spark.graphx.pregel.checkpointInterval"),
      "7"
    )
  }
}
