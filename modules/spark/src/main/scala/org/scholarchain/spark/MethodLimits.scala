package org.scholarchain.spark

/** The limits of each graph method, in the words of the README ("Limits" under each job). The run
  * manifest copies them into `methods.<method>.limits`, so a run states what each method does not
  * do next to its parameters (CLAUDE.md law 4, P6-07 finding 8). Plain text, no parameter values:
  * the values are the neighbouring manifest keys.
  */
object MethodLimits {

  val OversizeWorks: List[String] = List(
    "The cap is read from hadoop.maxTeamSize. The J09 _export-manifest.json does not record the " +
      "cap that Hadoop J08 used, so Spark's hadoop.maxTeamSize must equal it. If they differ the " +
      "labels are wrong, and the invariant job3.allOversizeWorksWithCoauthors can show it, but " +
      "only when the Spark cap is the smaller one.",
    "The team of a source work is its number of distinct author positions in the author-papers " +
      "input, not the number of researcher nodes of the canonical work (which can be larger " +
      "after merging, or smaller after identity resolution).",
    "A canonical work that merges a source version over the cap with one that is not is not " +
      "labelled oversize. The over the cap version made no pair, so a researcher whose mention " +
      "is only in that version has no coauthor from that work, although the work is not " +
      "labelled and their oversizeWorkCount does not count it. The label under-reports in that " +
      "case; the invariant cannot see it.",
    "A source work with no author-papers row has a team of 0, so it is never over the cap, and " +
      "a canonical work that merges it is not oversize."
  )

  val Components: List[String] = List(
    "Edges are unweighted and come from source works with at most maxTeamSize distinct author " +
      "positions. A canonical work whose every source work is over that cap (an oversize work) " +
      "makes no pair, so a researcher whose works in the window are all oversize is a singleton " +
      "(see oversizeWorks and job4.singletonsWithOnlyOversizeWorks). This holds only while the " +
      "cap equals the one Hadoop used; the invariant job3.allOversizeWorksWithCoauthors checks " +
      "it.",
    "Components are per window and scope. A component ID is the smallest member node ID and is " +
      "window-local: the same ID in two windows is not the same group.",
    "An unresolved mention is its own node, so one researcher who stayed unresolved can appear as " +
      "several nodes. Scope resolved reports the graph without them."
  )

  val Communities: List[String] = List(
    "There is no convergence guarantee within maxSteps. A window that did not converge is output as " +
      "it stood after maxSteps, with the number of nodes still changing " +
      "(job6.lpa.lastStepChanges, job6.lpa.converged), per window and scope.",
    "Synchronous label propagation can oscillate on bipartite or near-bipartite structures. The " +
      "own-label vote removes the two-node swap but not every cycle.",
    "The result is a local-optimum partition, not a modularity optimum, with no resolution " +
      "parameter. On a graph with no clear groups it can collapse to one label.",
    "Edges are unweighted: a pair with 20 joint papers counts like a pair with one.",
    "Community IDs are window-local and scope-local. Scope resolved is a second run of the same " +
      "method on the resolved-only subgraph, not a filter of scope all, so a resolved node can " +
      "have a different community in the two scopes.",
    "An oversize work (every source version over maxTeamSize) makes no edge, so it does not " +
      "influence the communities (see oversizeWorks)."
  )

  val Bridges: List[String] = List(
    "Measured on the communities of scope all (every node), not on the resolved-only communities.",
    "All measures depend on the community partition of job 6 and inherit its limits, including " +
      "that a window that did not converge is measured on the partition after maxSteps.",
    "They count edges, not joint publications: a coauthor with 20 joint papers counts once.",
    "The participation coefficient is biased for small degree: a node with one coauthor has 0 " +
      "whichever community it is in, and a node with two coauthors in different communities " +
      "has 0.5.",
    "They describe how a node's direct neighbours are spread. They say nothing about whether " +
      "removing the node would disconnect anything (betweenness is not computed)."
  )

  val KCore: List[String] = List(
    "A paper with n authors gives every pair an edge, so one team is an n-clique and gives its " +
      "members coreness of at least n - 1: a high coreness can mean one paper.",
    "Oversize works (every source version over maxTeamSize) make no pairs, so they add no " +
      "clique unless include-oversize-pairs is set (see oversizeWorks).",
    "Edges are unweighted, and coreness is per window and not comparable across windows without " +
      "the inclusion rule.",
    "The h-index iteration runs one set of Spark jobs per round and its worst case is a number " +
      "of rounds proportional to the longest chain of low-degree nodes (O(n), for example a " +
      "path). The number of rounds on real collaboration graphs is not yet measured."
  )

  val Paths: List[String] = List(
    "The estimate is of the largest component of the window only (scope all). The sample is " +
      "hash-ordered: deterministic, but not a random sample with a confidence interval. When the " +
      "component is not larger than the sample the result is exact.",
    "Hop distance ignores edge weights and years, so a path can run through one-off " +
      "coauthorships.",
    "If maxPathHops is reached before the search ends, longer distances are missing and the " +
      "diameter is a lower bound (bfsExhausted is false).",
    "One shortest path is kept per pair (the smallest-ID one); other paths of the same length are " +
      "not listed. The effective diameter is an integer, with no interpolation.",
    "The benchmark pairs are drawn from a pool of benchmark.poolSize nodes, so they touch at most " +
      "that many researchers (job5.benchmark.distinctResearchers). A pair of the pairs file is " +
      "searched from its smaller node ID only.",
    "The BFS table has roots times reached nodes rows, so memory and shuffle grow with the number " +
      "of roots; all pairs are never computed."
  )

  val TemporalComparison: List[String] = List(
    "A node absent from a window is absent, not zero: its row says baselineOnly or targetOnly and " +
      "the other side is null.",
    "The two windows have disjoint paper sets, so a delta compares two sets of papers. A year only " +
      "partly covered by the snapshot has lower counts for that reason alone.",
    "Component and community IDs are window-local; compare membership with the shared-member " +
      "counts, not with the IDs. Communities are of scope all.",
    "The deltas assume windows of equal length. The job does not check it."
  )

  val SemanticSummaries: List[String] = List(
    "The selection is of the widest window only, so a researcher active in one year with a low " +
      "overall weighted degree is not selected.",
    "A summary states computed values and does not interpret them. A researcher with oversize " +
      "works (every source version over maxTeamSize) says how many were left out of the coauthor " +
      "counts.",
    "Community summaries and the community size in a researcher summary are of scope all.",
    "Works of unselected researchers have no summary when the researcher split is below the number " +
      "of researchers. Paths that job 5 did not find have none."
  )
}
