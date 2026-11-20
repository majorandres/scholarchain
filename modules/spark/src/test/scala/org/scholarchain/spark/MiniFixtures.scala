package org.scholarchain.spark

import org.scholarchain.core.{EntityAssignment, MatchPath}

/** Small fixtures for the repair-01 cases that the main fixture of [[Fixture]] does not hold. They
  * reuse its builders. Researchers are the canonical researchers R01 to R07 of the main fixture.
  */
object MiniFixtures {

  import Fixture._

  private val S1 = "openalex:S1"

  private def parts(
      sws: List[SW],
      maxTeamSize: Int,
      affiliations: List[org.scholarchain.core.AffiliationLink] = Nil,
      extraAssignments: List[EntityAssignment] = Nil
  ): Parts =
    Parts(
      works = worksOf(sws),
      authorMentions = authorMentionsOf(sws),
      authorPapers = authorPapersOf(sws),
      pairs = pairsOf(sws, maxTeamSize),
      oversizePairs = Nil,
      researchers = researcherRecords,
      venues = venues,
      topics = topics,
      institutions = institutions,
      workTopicLinks = Nil,
      affiliationLinks = affiliations,
      assignments = assignmentsOf(sws) ++ extraAssignments
    )

  // ---- oversize teams (P6-03) ---------------------------------------------------------------

  /** Works of the oversize fixture, with the cap `maxTeamSize = 3` (a work with more than 3 authors
    * makes no pair, as Hadoop does):
    * {{{
    *   X1 2023  R01 R02 R03 R04      4 authors, oversize
    *   X2 2024  R01 R02 R03 R04 R05  5 authors, oversize
    *   X3 2024  R01 R05              2 authors, one pair R01-R05
    *   X4 2023  R06 R01              2 authors, one pair R01-R06
    *   X5 2024  R07                  1 author, a solo paper
    * }}}
    */
  val oversizeWorks: List[SW] = List(
    SW(W("X1"), W("X1"), Some(2023), S1, true, (1 to 4).toList.map(mem(_, "X1"))),
    SW(W("X2"), W("X2"), Some(2024), S1, true, (1 to 5).toList.map(mem(_, "X2"))),
    SW(W("X3"), W("X3"), Some(2024), S1, true, List(mem(1, "X3"), mem(5, "X3"))),
    SW(W("X4"), W("X4"), Some(2023), S1, true, List(mem(6, "X4"), mem(1, "X4"))),
    SW(W("X5"), W("X5"), Some(2024), S1, true, List(mem(7, "X5")))
  )

  def oversizeParts: Parts = parts(oversizeWorks, 3)

  /** The oversize fixture, but with the pairs of every team up to 10 authors, as if J08 had used a
    * larger cap than the Spark run's `maxTeamSize = 3` (the cap mismatch of P6-13). X1 and X2 are
    * labelled oversize by Spark and still have pairs.
    */
  def capMismatchParts: Parts = parts(oversizeWorks, 10)

  // ---- merged works (P6-13, N1) ---------------------------------------------------------------

  /** Works of the merged-work fixture, with the cap `maxTeamSize = 3`. All are in 2024. A source
    * team is its number of distinct author positions, which is what Hadoop caps.
    * {{{
    *   M1a  -> canonical M1   R01 R02 R03       3 positions, pairs R01-R02 R01-R03 R02-R03
    *   M1b  -> canonical M1   R01 R04 R05       3 positions, pairs R01-R04 R01-R05 R04-R05
    *   Z1a  -> canonical Z1   R06 R07 R08 R09   4 positions, no pair
    *   Z1b  -> canonical Z1   R06 R07 R08 R10   4 positions, no pair
    *   D1   -> canonical D1   R11 R12a R12b R01 4 positions (R12a and R12b are one researcher),
    *                          3 researcher nodes, no pair
    * }}}
    * M1 merges two sources of 3 positions each (5 researcher nodes together): not oversize. Z1
    * merges two sources of 4 positions: oversize. D1 has one source of 4 positions but 3 nodes:
    * oversize, because Hadoop counted positions.
    */
  val mergedWorks: List[SW] = List(
    SW(W("M1a"), W("M1"), Some(2024), S1, true, List(mem(1, "M1a"), mem(2, "M1a"), mem(3, "M1a"))),
    SW(W("M1b"), W("M1"), Some(2024), S1, true, List(mem(1, "M1b"), mem(4, "M1b"), mem(5, "M1b"))),
    SW(W("Z1a"), W("Z1"), Some(2024), S1, true, (6 to 9).toList.map(mem(_, "Z1a"))),
    SW(
      W("Z1b"),
      W("Z1"),
      Some(2024),
      S1,
      true,
      List(6, 7, 8, 10).map(mem(_, "Z1b"))
    ),
    SW(
      W("D1"),
      W("D1"),
      Some(2024),
      S1,
      true,
      List(
        mem(11, "D1"),
        M(mid("R12a-D1"), r(12), "Rae Twelve"),
        M(mid("R12b-D1"), r(12), "R. Twelve"),
        mem(1, "D1")
      )
    )
  )

  def mergedParts: Parts = parts(mergedWorks, 3)

  // ---- reject reasons that the main fixture does not reach (finding 11) --------------------

  val orcidSubject: String = "orcid:0000-0000-0000-0001"

  /** Works of the rejects fixture:
    * {{{
    *   Y1 2024  R01 R02                   normal: one pair R01-R02
    *   Y2 2024  R01 R02    (assigned, but no work record): WORK_NODE_MISSING for the two
    *                       author-paper rows and PAIR_WORK_NODE_MISSING for its pair
    *   Y3 2024  R03 R04    (a work record, but no ER assignment for the work): works/WORK_NOT_IN_ER,
    *                       authored/WORK_NOT_IN_ER (2) and PAIR_WORK_NOT_IN_ER (1)
    *   Y4 2024  R05 ghost  (no assignment for the work or for the ghost mention, which is not in the
    *                       main fixture's ghost table): MENTION_AND_WORK_NOT_IN_ER for the ghost
    *                       row; the R05 row is WORK_NOT_IN_ER
    * }}}
    * One affiliation names the ORCID subject `orcid:0000-0000-0000-0001`, which is not a node:
    * affiliations/RESEARCHER_NODE_MISSING.
    */
  val rejectWorks: List[SW] = List(
    SW(W("Y1"), W("Y1"), Some(2024), S1, true, List(mem(1, "Y1"), mem(2, "Y1"))),
    SW(
      W("Y2"),
      W("Y2"),
      Some(2024),
      S1,
      hasRecord = false,
      members = List(mem(1, "Y2"), mem(2, "Y2"))
    ),
    SW(
      W("Y3"),
      W("Y3"),
      Some(2024),
      S1,
      hasRecord = true,
      members = List(mem(3, "Y3"), mem(4, "Y3")),
      workAssigned = false
    ),
    SW(
      W("Y4"),
      W("Y4"),
      Some(2024),
      S1,
      hasRecord = false,
      members = List(mem(5, "Y4"), M(mid("GHOST-Y4"), "", "Ghost Four", assigned = false)),
      workAssigned = false
    )
  )

  def rejectParts: Parts = parts(
    rejectWorks,
    50,
    affiliations = List(
      org.scholarchain.core.AffiliationLink(
        1,
        orcidSubject,
        None,
        "openalex:I1",
        org.scholarchain.core.Provenance(
          org.scholarchain.core.SourceType.Orcid,
          Snapshot,
          "ar1",
          J09RunId,
          "hadoop-j02-source-normalize-v1",
          1
        )
      )
    )
  )

  /** The unknown path of the allow-list test (finding 5): a path that no policy version defines. */
  val UnknownPath: String = "future_path_not_in_the_policy"

  def acceptingPaths: List[String] =
    List(
      MatchPath.ExactId,
      MatchPath.DeterministicBibliographic,
      MatchPath.Probabilistic,
      MatchPath.LlmAdjudicated
    ).map(_.wire)
}
