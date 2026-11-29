# Phase 16 — Human gate (2026-11-29)

**Decision: ACCEPTED.** Phase 16 (evaluate data quality, retrieval, answers and the agentic factory)
passes the gate:
- the write-up: `docs/evaluation.md`;
- the frozen raw outputs: `experiments/results/phase-16/` (`SHA256SUMS`, 88 files, sha256 `b7caaad4…c71fa`);
- the scripts: `experiments/evaluation/`;
- the orchestrator's account: `final-report.md`;
- the decisions: `orchestrator-notes.md` (H-1 to H-24, C-1 to C-8 and C-7a, D-W1E-1 and D-W1E-2).

The accepted commit is in `commit.txt`.

## What the human checked
- **The ratings:** the human rated the 12 archived answers in `human-ratings.csv`. Near-identical answers
  were rated in five groups, and the items in a group share scores: R01/R11, R02/R12, R03/R04/R07/R08, R05/R09/R10 and
  R06 (H-11). The 10 Phase 15 items are 4 independent judgements. R02 and R12 (Phase 14) are reported separately.
  The script checks that each group's items carry identical scores.
- **The repair-round counts:** the human supplied 05 = 3, 14 = 0 and 15 = 1 in
  `human-factory-counts.csv`. They count repair rounds recorded at the phase gate (H-19).
- **The freeze:** the orchestrator and
  documentation-engineer ran `sha256sum -c` after each later step, the erratum included, and it passed each time.
  The regeneration after the freeze was ALL EQUAL, 86 of 86 (`logs/phase-16-validation.log` section 2).
- **The clean checkout:** `sbt clean check` on a `git archive` copy of 062bc7b passed: 2,775 tests,
  0 failed, 8 skipped, 1 ignored. The human archived the log as `logs/p16-clean-check.log` (H-23). Its sha256
  `10c94065b113…` equals the one recorded in validation log section 1.
- **The reviews:**
  - Wave 3: two code-reviewer runs split by scope, combined REQUEST_CHANGES (3 MAJOR, all wording or presentation;
    no reported value wrong) (`review-report.md`).
  - Wave 4: one repair round of `docs/evaluation.md` only.
  - Re-review: APPROVE (`review-report-2.md`), with one MINOR (N-1) and 8 NITs (N-2 to N-9).
  - N-1 was fixed at this gate (H-21).
- **What is committed:** before the commit, the orchestrator scanned every non-PNG file in this folder, in
  `docs/evaluation.md`, `experiments/evaluation/` and `experiments/results/phase-16/` (131 files, this draft
  included):
  - no email address and no AWS or Anthropic key;
  - the only 12-digit numbers are two restored hash fragments, quoted in `agent-report-experiment-engineer-w1-f.md`
    and `review-report.md`. Review part B shows they are not the account number: they appear unmasked in the
    archived `EvidenceBundle.json`, which is masked for the account number;
  - "ANTHROPIC_API_KEY" and "VOYAGE_API_KEY" appear only as names (rule text, and "not set" in the sbt log);
  - 77 lines in agent reports hold `/home/<user>/scholarchain/...` paths, as 573 already-committed files do.

## What is accepted
- **All seven evaluation groups**, with every number linked to its frozen raw file and labelled local, local-live,
  fixture or aws (A11). The headline numbers are in `final-report.md` section 2.
- **Not measured or not derived:** `docs/evaluation.md` section 9. That includes:
  - 75 factory counts "not derived (needs human judgment)": a known limit, not asked for at this gate (H-12);
  - 12 rated answers instead of 20 (H-8: 24 h QuerySession TTL, export not made in time).
- **Negative results kept:** `docs/evaluation.md` 1.5. These include:
  - the LLM-adjudicated recall of 0.025;
  - D's shedding at c10 and c50 with no API scale-out;
  - the F-api HTTP 500s and the 1 FAILED replay;
  - the 50k S3 size differences;
  - the deploy checks that failed;
  - abstention precision 8 of 11.

## Decisions recorded at this gate
- **Ratings in five groups (H-11):** as above. The write-up says so, and reports the means over items and over
  groups.
- **The Wave 4 scope (H-18):** doc fixes plus stated limits, no `-v2` folder. The write-up does not present the
  group 4 claim intervals at 0 %/100 % or the group 3 intervals that pool two repeats as valid. It marks them "not
  reliable" and gives the plain counts. The 35 guard blocks are a lower bound, with the missed Phase 15 lines cited.
- **Repair rounds counted at the gate (H-19):** the human's values count gate-recorded repair rounds. The in-wave
  review-and-repair cycles are listed next to them as a separate figure.
- **The name in the group 1 quote is kept (H-20):** `1-entity-resolution/summary.json` quotes
  `phase-05/human-gate.md:40`, which is already committed. The frozen outputs are unchanged.
- **The F-api correction (H-21):** authorized outside the repair-round count.
  - `docs/evaluation.md` 1.5 now says the 8 replays returned "202 QUEUED" as new jobs, which later SUCCEEDED (the
    incident record timeline).
  - They are no longer a negative result. No other edit was made
    (`agent-report-documentation-engineer-erratum.md`).
- **Billed totals deferred (H-22):** to Phase 17, after the final AWS cleanup, so the numbers are final. The
  placeholders in `docs/evaluation.md` 6.2, 9.1 and 9.3 stay and hold no number.
- **Carried to Phase 17 (H-24):**
  - the 8 re-review nits N-2 to N-9 (documentation-engineer);
  - the known defects of the frozen raw outputs in `docs/evaluation.md` section 10.11 (experiment-engineer). A fix
    to raw outputs writes a `-v2` folder (Y9).

## Instructor conditions
- **A7 (entity-resolution metrics):** group 1 reports per entity type and path: the confusion matrix, precision,
  recall, F1, coverage and the unresolved rate, with Wilson and bootstrap intervals (Y5).
- **A8 (the frozen gold set):** nothing in entity resolution was rerun or tuned. Review part A found no label
  leakage.
- **A11 (evidence kept apart):** every table is labelled. The reviews checked this, and the gaps they found (A-N6, and
  N-6 for two new tables) are recorded.
- **A6:** the EMR comparison is described as resource scaling, not automatic elasticity.
- **A10:** unchanged from Phase 15: NOT MET on the strict basis. The billed totals follow in Phase 17 (H-22).

## Cost
- Phase 16 made no AWS, Anthropic or Voyage call (Y12). AWS cost: $0.

## Dispositions
- **Phase 17:**
  - documentation-engineer: N-2 to N-9; the billed totals; the reviewer's alternative explanation of the 50k byte
    differences (unverified, beside the part-file guess);
  - experiment-engineer: the section 10.11 defects, including a freeze guard on default reruns and the guard-block
    rule;
  - build-engineer: one `sbt check` runs the tests twice (observation);
  - the factory counts for phases 16 and 17 (Y8).

  `final-report.md` section 8 has the list.

## Process notes and disclosures
- **Manual interventions, disclosed:**
  - the human's read-only QuerySession scan at about 05:15Z, which found 0 items (H-8);
  - the human made the clean-checkout copy with `git archive` (H-9);
  - the human copied the clean-checkout log into this folder (H-23).
- **Shell writes against "Files change only through Write or Edit":** W1-A edited `g2_graph.py` once with a
  `python3` heredoc. In W1-E the auto-mode classifier denied a heredoc edit of `g6_factory.py`, and it was redone with
  Edit.
- **Harness refusal:** test-engineer's second hand-back was refused ("one report per result"). The report was
  obtained by message. H-7 was never needed.
- **Guard blocks:** reported by the agents and the orchestrator, none worked around (`final-report.md` section 6;
  one more orchestrator X1 at the pre-commit scan).
- **Corrections told to the human:** C-7 (7 of the 8 Hadoop prefixes differ, not all 8) and H-16 (two masked joins
  were affected, not only W1-A's).

## Next
- Phase 17: documentation, the demonstration video, the final report, and the billed totals after the final AWS
  cleanup.
- Record the accepted commit in `commit.txt` after the close commit.
