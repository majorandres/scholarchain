package org.scholarchain.tests

import org.scholarchain.core.{AuthorMention, CoauthorPairCandidate}
import org.scholarchain.hadoop.{C, DblpExtractJob}
import org.scholarchain.tests.AdvSupport.*

/** Requirement ADV-6 (phase-04 spec gate, wave 2): giant teams and the team cap.
  *
  * A paper with several hundred authors is still a publication team with all its members. Above
  * `hadoop.maxTeamSize` (core configuration, never a literal in the job) the pair expansion goes to
  * `oversize-pairs/` with its counters; nothing is dropped, so normal plus oversize pairs are
  * exactly n(n-1)/2. With a cap at or above the size, all pairs flow through the normal output.
  */
class GiantTeamSpec extends SerialSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(1800, "s")

  private val N = 300
  private def pairsOf(n: Int): Long = n.toLong * (n - 1) / 2

  private def teamPaper(key: String, n: Int, nameOf: Int => String): String =
    "<inproceedings mdate=\"2024-01-01\" key=\"" + key + "\">" +
      (0 until n).map(i => "<author>" + nameOf(i) + "</author>").mkString +
      "<title>Team " + key + "</title><booktitle>GT</booktitle><year>2022</year></inproceedings>"

  // every tenth author is a "Wei Wang": the same name many times in one team
  private def giantName(i: Int): String = if (i % 10 == 0) "Wei Wang" else "Author " + f"$i%04d"

  private val small = teamPaper("conf/gt/Small3", 3, i => "Small " + i)
  private val giant = teamPaper("conf/gt/Giant300", N, giantName)

  private def run(label: String, records: List[String], cap: Int): Chain = {
    val dir = tempDir("giant-" + label)
    val f = writeLatin1(dir.resolve("in").resolve("g.xml"), dblpDocument(records*))
    chain(dir, List(f.toString), params(dir, "giant-" + label, maxTeam = cap), localConf(dir))
  }

  private def pairKeys(c: Chain, dir: String): List[(String, String)] =
    read[CoauthorPairCandidate](c.j08, dir).map(p => (p.researcherA, p.researcherB))

  private lazy val defaultCap: Int = hadoopConfig().maxTeamSize
  private lazy val overCap: Chain = run("over", List(small, giant), defaultCap)
  private lazy val raised: Chain = run("raised", List(small, giant), N)

  test("ADV-6.00 the cap used here is the configured default (not a literal)") {
    assertEquals(defaultCap, 50)
    assert(defaultCap < N)
  }

  test("ADV-6.01 J01 keeps all 300 authors, including 30 mentions of the same name") {
    val ms = read[AuthorMention](overCap.j01, "author-mentions").filter(
      _.workId == "dblp:conf/gt/Giant300"
    )
    assertEquals(ms.size, N)
    assertEquals(ms.map(_.position).sorted, (0 until N).toList)
    assertEquals(ms.map(_.mentionId).distinct.size, N)
    assertEquals(ms.count(_.rawName == "Wei Wang"), N / 10)
  }

  test("ADV-6.02 J07: the giant team is emitted whole, flagged oversize, in author order") {
    val teams = Out.teams(overCap.j07)
    val t = teams.find(_.workId == "dblp:conf/gt/Giant300").get
    assertEquals(t.teamSize, N)
    assert(t.oversize)
    assertEquals(t.positions, (0 until N).toList)
    assertEquals(t.rawNames.map(identity), (0 until N).map(giantName).toList)
    assert(!teams.find(_.workId == "dblp:conf/gt/Small3").get.oversize)
    assertEquals(overCap.j07.counter(C.OversizeAuthorTeams), 1L)
    assertEquals(overCap.j07.counter(C.TeamsEmitted), 2L)
    assertEquals(overCap.j07.counter(C.AuthorPapersEmitted), (N + 3).toLong)
    assertEquals(overCap.j07.counter(C.LargestTeam), N.toLong)
  }

  test(
    "ADV-6.03 J08 over the cap: the 44850 pairs go to oversize-pairs, the normal output has the small team only"
  ) {
    val normalPairs = read[CoauthorPairCandidate](overCap.j08, "coauthor-pairs")
    val over = read[CoauthorPairCandidate](overCap.j08, "oversize-pairs")
    assertEquals(normalPairs.map(_.workId).toSet, Set("dblp:conf/gt/Small3"))
    assertEquals(normalPairs.size, 3)
    assertEquals(over.size.toLong, pairsOf(N))
    assert(over.forall(_.workId == "dblp:conf/gt/Giant300"))
    assertEquals(overCap.j08.counter(C.OversizeTeams), 1L)
    assertEquals(overCap.j08.counter(C.OversizePairs), pairsOf(N))
    assertEquals(overCap.j08.counter(C.EmittedPairs), 3L)
    assertEquals(overCap.j08.counter(C.LargestTeam), N.toLong)
    assertEquals(overCap.j08.counter(C.LargestExpansion), pairsOf(N))
  }

  test(
    "ADV-6.04 the oversize pairs are exactly all n(n-1)/2 distinct position pairs, canonical, no self-pair"
  ) {
    val over = read[CoauthorPairCandidate](overCap.j08, "oversize-pairs")
    val positions =
      over.map(p => (math.min(p.positionA, p.positionB), math.max(p.positionA, p.positionB)))
    assertEquals(positions.distinct.size.toLong, pairsOf(N))
    assert(positions.forall { case (a, b) => a >= 0 && b < N && a < b })
    assert(
      over.forall(p => org.scholarchain.core.ByteOrder.compare(p.researcherA, p.researcherB) < 0)
    )
    assert(over.forall(p => p.researcherA != p.researcherB))
    // each mention appears in exactly N-1 pairs
    val degree =
      over.flatMap(p => List(p.researcherA, p.researcherB)).groupBy(identity).view.mapValues(_.size)
    assertEquals(degree.size, N)
    assert(degree.values.forall(_ == N - 1))
    assertEquals(overCap.j08.counter(C.SelfPairsDropped), 0L)
  }

  test("ADV-6.05 team-stats record the largest team, the largest expansion and the cap") {
    val stats = lines(overCap.j08, "team-stats").map(ujson.read(_))
    assertEquals(stats.map(_("largestTeamSize").num.toInt).max, N)
    assertEquals(stats.map(_("largestPairExpansion").num.toLong).max, pairsOf(N))
    assertEquals(stats.map(_("oversizeTeams").num.toLong).sum, 1L)
    assertEquals(stats.map(_("oversizePairs").num.toLong).sum, pairsOf(N))
    assert(stats.forall(_("maxTeamSize").num.toInt == defaultCap))
  }

  test("ADV-6.06 cap raised to the team size: exactly n(n-1)/2 pairs, none oversize") {
    val normalPairs = pairKeys(raised, "coauthor-pairs")
    assertEquals(normalPairs.size.toLong, pairsOf(N) + 3)
    assertEquals(normalPairs.distinct.size, normalPairs.size, "no pair twice")
    assertEquals(raised.j08.counter(C.EmittedPairs), pairsOf(N) + 3)
    assertEquals(raised.j08.counter(C.OversizePairs), 0L)
    assertEquals(raised.j08.counter(C.OversizeTeams), 0L)
    assertEquals(lines(raised.j08, "oversize-pairs"), Nil)
    assertEquals(raised.j07.counter(C.OversizeAuthorTeams), 0L)
    assert(!Out.teams(raised.j07).exists(_.oversize))
  }

  test(
    "ADV-6.07 raised-cap pairs and over-cap pairs are the same set (nothing dropped either way)"
  ) {
    val a = (pairKeys(overCap, "coauthor-pairs") ++ pairKeys(overCap, "oversize-pairs")).toSet
    val b = pairKeys(raised, "coauthor-pairs").toSet
    // mention IDs derive from snapshot, key and position, not from the run, so the sets compare
    assertEquals(a.size, b.size)
    assertEquals(a, b)
  }

  test("ADV-6.08 boundary: a team of exactly the cap is normal, one above the cap is oversize") {
    val n = 20
    val team = teamPaper("conf/gt/Edge", n, i => "Edge " + i)
    val atCap = run("atcap", List(team), n)
    assertEquals(atCap.j08.counter(C.EmittedPairs), pairsOf(n))
    assertEquals(atCap.j08.counter(C.OversizeTeams), 0L)
    val below = run("below", List(team), n - 1)
    assertEquals(below.j08.counter(C.EmittedPairs), 0L)
    assertEquals(below.j08.counter(C.OversizeTeams), 1L)
    assertEquals(below.j08.counter(C.OversizePairs), pairsOf(n))
    assertEquals(read[CoauthorPairCandidate](below.j08, "oversize-pairs").size.toLong, pairsOf(n))
  }

  test("ADV-6.09 team sizes 1 and 2: zero and one pair") {
    val c = run(
      "tiny",
      List(teamPaper("conf/gt/One", 1, _ => "Only"), teamPaper("conf/gt/Two", 2, i => "T" + i)),
      2
    )
    assertEquals(c.j08.counter(C.EmittedPairs), 1L)
    assertEquals(
      read[CoauthorPairCandidate](c.j08, "coauthor-pairs").map(_.workId),
      List("dblp:conf/gt/Two")
    )
    // a cap of 2 is the smallest valid cap; a team of 2 is within it
    assertEquals(c.j08.counter(C.OversizeTeams), 0L)
  }

  test("ADV-6.10 a cap below 2 is refused by core's configuration and by the job parameters") {
    val bad = org.scholarchain.core.ConfigLoader.load(FakeEnvWith(capEnv(1)))
    assert(bad.isLeft, "maxTeamSize 1 must not load")
    val dir = tempDir("badcap")
    val p = params(dir, "badcap").copy(maxTeamSize = 1)
    val f = writeLatin1(dir.resolve("in").resolve("g.xml"), dblpDocument(small))
    intercept[IllegalArgumentException] {
      DblpExtractJob.run(localConf(dir), p, List(f.toString))
    }
  }

  private def FakeEnvWith(extra: Map[String, String]): Map[String, String] = FakeEnv ++ extra
}
