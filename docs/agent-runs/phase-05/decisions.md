# Phase 05 — human decisions

Reviewer: Andres Popoca. These refine prompt.md (E1 to E16) and take precedence where they conflict.

## During Part A
- **P5-1. Crossref gets a fixed sample, not only OpenAlex's misses.** The full fetch (receipt of 2026-11-13, finished 13:43Z) is the evidence:
  - OpenAlex answered 75,898 of 75,938 tier-main DOIs, so E3's rule (Crossref only for DOIs OpenAlex lacks) sent Crossref 25 requests, and all 25 were 404.
  - That leaves the Crossref dataset empty. The spec requires at least three real enrichment datasets.

  The new rule:
  - **The sample.** dataset-engineer adds `--crossref-sample N` (default 3000) to `fetch_enrichment.py`. Crossref fetches the OpenAlex misses plus the first N tier-main DOIs in sha256(DOI) byte order. The sample is deterministic, independent of OpenAlex, and still bounded by the 3,000 cap and the 1 request/second rate.
  - **Fields.** Only the fields J02 maps; no abstracts (P3-3).
  - **Tests.** Offline, with the recorded fixtures.
  - **The rerun.** The human reruns the same command once. It retries only the 15 failed OpenAlex DOIs and the Crossref work, and writes a new receipt; the old one is renamed.

  The label stays `crossref-api.tier-main.v1`. The manifest notes the sampling rule.

  This amends E3. Crossref is now an independent second view of the sampled works for work and researcher resolution, not only a gap filler.
- **P5-2. Recorded fetch facts, not defects.**
  - **ORCID: 2,448 iDs, against the 2,000 cap per run.** 2,445 records came back; 3 were 404. The smoke run (`--max-dois 20`) and the full run selected different first-2,000 sets, because the full run added OpenAlex ORCIDs to the candidates. The cache is cumulative, so the union was fetched. The extra 448 calls stay within ORCID's anonymous limits and keep the minimal fields of P3-9.
  - **OpenAlex: 200 duplicate records.** Two fetch processes ran together for about a minute on 2026-11-12 (the human started the command twice) and both wrote the same first 200 DOIs. Both copies are byte-identical (checked on 2026-11-12), and no line is corrupt. J02 keeps one copy and counts the other as a duplicate. The raw files are not edited by hand.
  - **OpenAlex: 15 failures** with HTTP 0 URLError, on consecutive `10.1016/j.patcog.2024.1105xx` DOIs, during a host sleep or wake. They are retried in the P5-1 rerun.
  - **The run was interrupted twice by host sleep** and resumed in the same process. Every completed request was cached first.
- **P5-3. P5-1 as implemented is accepted.**
  - **The cap trim stays.** The 25 cached misses take cap slots, so 2,975 sample DOIs plus the 25 misses fill the 3,000 cap. The cut is deterministic and recorded in the receipt's `crossref_selection` block. The cap is not raised.
  - **Date of the duplicates.** "2026-11-12" in P5-2 is local Chicago time. In UTC the duplicate start is 2026-11-13T01:33Z, the `started_utc` of the receipt now renamed `fetch-receipt.20261113T134326Z.json`. The manifest note may cite that receipt.
  - **A second shell edit**, on dataset-manifest.yaml, is recorded with the first. Every later agent order in this phase repeats: change files only through Write or Edit.
  - **The shell edit is recorded, not repaired.**

## At the labeling gate (Part A results, before any label exists)
No label file or adjudication cache exists. These changes therefore come before the freeze in E6. The policy becomes `er-policy-v2` and the queue `review-queue-v2`. The v1 outputs stay as evidence and are never labeled.
- **P5-4. Different authoritative IDs on a candidate mean REJECTED, not CONFLICT.**
  - Two researcher records with different ORCIDs, or two works with different DOIs, are distinct by the authority of the identifier. The candidate is REJECTED on path 1 (exact ID), with reason `id_differs:orcid` or `id_differs:doi`, and is not scored. This applies to 2,304,742 researcher candidates and 183 work candidates in the v1 run.
  - CONFLICT is kept for evidence that disagrees, where something says "same" and an authoritative identifier says "different":
    - members of J04 conflict groups;
    - candidates inside one conflict group;
    - accepted or exact edges that a cannot-link blocks during clustering (E7).
  - The evaluation reports exact-path REJECTED separately from scored REJECTED.
- **P5-5. E7 as written: an OpenAlex author-ID cannot-link holds only within one work.** OpenAlex author IDs are algorithmic clusters, not curated identities, and OpenAlex often splits one person. Two OpenAlex author IDs may therefore join one cluster through stronger evidence, such as a dblp homepage, an ORCID or an accepted match. This reverses entity-resolution-engineer's A2 assumption 1. The work cannot-links (A2 assumption 2) are accepted.
- **P5-6. Suspect identifiers.**
  - entity-resolution-engineer first reports the 10 ORCIDs on the most candidates. For the top three it gives:
    - the number of member mentions;
    - the distinct normalized family-name keys;
    - the distinct OpenAlex author IDs;
    - whether the group is complete or a J04 conflict group.
  - Then the guard: a complete ORCID or OpenAlex-author exact group whose members span more than `entityResolution.maxFamilyNameKeysPerIdGroup` distinct family-name keys is not trusted. The new core key defaults to 2; the dblp suffix is ignored, and family-name keys come from `entityResolutionKeys`.
  - Its members become UNRESOLVED with reason `suspect_identifier`, and it gives no must-link.
  - The report gives the number of groups and members affected. If the guard hits more than 1% of complete groups, the report says so and the human revisits the threshold.
- **P5-7. Queue v2: a usable work half.** Researcher pairs, about 170: the E12 strata under policy v2. Work pairs, about 120:
  - all 74 scored work pairs from v1, rescored under v2;
  - 25 DOI-linked exact pairs (a DBLP work against its OpenAlex or Crossref copy), sampled by hash;
  - 25 `id_differs:doi` pairs, sampled by hash.

  Each row carries an `entity_kind` column. The queue keeps E12's other rules.
- **P5-8. The labeler does not see features.**
  - `review-queue-v2.csv` holds only the raw fields: names, positions, coauthors, affiliations, titles, venues, years, identifiers and links.
  - The `f1.*` features, including the `id_*` agree or conflict flags, move to `review-queue-v2-features.csv`. Only `evaluate` reads that file.
  - The raw identifiers stay visible, because a human labeler would check them anyway.
- **P5-9. Recorded, not changed now:**
  - the duplicate key `llm.adjudicationModelId` next to `llm.adjudicationModel`; domain-engineer removes `adjudicationModelId` in Part B if nothing reads it;
  - the Crossref reject that drops the whole record for one bad author, which explains the off-by-one in the source-record counts; this goes to the Part B review;
  - the 9 arXiv keys from OpenAlex and Crossref DOIs;
  - the B2 token budget, 400,000. dataset-engineer made its first edit to `fetch_enrichment.py` through the shell instead of Edit, which is a reported deviation from the P3-18 rule. The change stayed inside its own path, its tests pass, and the diff is the evidence.

## After the A4 repair (still before any label exists)
A4 is accepted, except for the change in P5-10. No label file or adjudication cache exists, so the policy stays named `er-policy-v2` and the queue `review-queue-v2`. Both are regenerated in A5. The A4 report counts are the evidence of the superseded run.
- **P5-10. An ORCID group that clashes only on OpenAlex author IDs is a complete exact group.**
  - Checked on the run-a3 J04 output (2026-11-13):
    - all 739 `orcid` conflict groups have `conflictNamespaces = [openalex]`;
    - all 990 `dblpname` conflict groups have `conflictNamespaces = [orcid]`.
  - The ten busiest ORCIDs are all in the first set. The top three each have one family-name key (for example `yu` ×298, dblp homepage PhilipSYu) and 2 or 3 OpenAlex author IDs. They are single people that OpenAlex split, which P5-5 calls legitimate.
  - The rule, in entity-resolution under policy v2:
    - A J04 conflict group whose `conflictNamespaces` are all `openalex` (OpenAlex author IDs) is read as a complete exact group: it gives must-links, and its members are checked by the P5-6 guard like any complete group.
    - A truncated group stays truncated.
    - Every other conflict group stays CONFLICT. That includes any group that clashes on `orcid` or `dblpname`.
  - J04 is unchanged. It reports which namespaces disagree, and the ER policy decides which disagreements count. No hadoop rerun.
  - v1 keeps its behaviour.
- **P5-11. The guard's name-order false positives are accepted as a known limit.**
  - About 5 of the 8 suspect groups are probably one person whose family-name key changes with name order, for example "Van Linh Ngo" and "P M Prathap".
  - Their 126 mentions stay UNRESOLVED. That is the safe side: they are not merged, and nothing is wrongly merged. It is 0.005% of complete groups.
  - The threshold stays 2 and the key derivation is unchanged. The evaluation and the README name the limit.
  - If P5-10 raises the suspect count above 1% of complete groups, A5 stops and reports instead.
- **P5-12. The core default ER policy becomes `er-policy-v2`.**
  - domain-engineer changes `entityResolution.policyVersion` in `scholarchain.conf` from `er-policy-v1` to `er-policy-v2`. The `SCHOLARCHAIN_ER_POLICY_VERSION` override stays.
  - A v1 run sets `SCHOLARCHAIN_ER_POLICY_VERSION=er-policy-v1`.
  - Part B commands then need no environment variable for the policy.
- **P5-13. Two A4 counts are traced before the queue is regenerated.**
  - Researcher exact-ID ACCEPTED rose by 1,489 from v1 to v2.
  - The guard counter gives 132 members, but J04 lists 126 mentions. The guess is 6 non-mention members, such as dblp persons. Confirm it or explain it.
  - Each gets a one-paragraph cause, with the counts that show it.
- **P5-15. The labeling aid.**
  - The human labels on a local page (outside the repo) generated from `review-queue-v2.csv`. The page shows only that file's raw fields.
  - It marks each field "same" or "differs" by a plain text comparison that ignores case, accents and punctuation. For coauthors and identifiers it counts the shared entries.
  - It shows no model feature, score, path, outcome or stratum. Every label is the human's decision; no agent writes one.
  - The page records the active labeling time.
- **P5-16. The labeling gate is passed (2026-11-17).**
  - Andres Popoca labeled all 294 rows of `review-queue-v2.csv` on the P5-15 page. No agent wrote a label.
  - The file was copied unchanged into `modules/entity-resolution/gold/labels-v2.csv`, sha256 `907f36095e7f52ee05895c84628a97160e8f9073066cc9ab4d64c225fb73a918`. The validation found no bad label, no unknown ID and no duplicate.
  - The counts:
    - researcher: 97 match, 71 non-match, 2 unsure;
    - work: 26 match, 95 non-match, 3 unsure.
  - 10 rows carry notes.
  - The labeling took about 1.5 hours, by the human's report and the page's active-time counter. It is repeated in human-gate.md.
  - The labels are frozen. Any change after Part B starts is a new file with its own decision.
- **P5-17. Label corrections and held-out use**, following the instructor's guidance to the class (2026-11-17).
  - All 294 labels are held-out. The policy, thresholds, weights and prompt were frozen before labeling (E6), so no label was used for calibration. Nothing is tuned on them later; a threshold chosen with labels is reported as "chosen with gold labels" under a new policy version.
  - A label may be corrected only for a reason found in the source records, never because the model disagreed. Each correction goes in `gold/label-corrections-v2.csv`, with:
    - candidateId;
    - the old and new label;
    - the date;
    - the justification.
  - The corrected labels go in a new file, and the evaluation reports results before and after.
  - The report states the sample-size limits, with a confidence interval for each precision and recall.
- **P5-18. Part B wave 1 is accepted, with these rulings (2026-11-18):**
  - **Token bound.** B2 runs with `SCHOLARCHAIN_LLM_MAX_TOKENS_PER_RUN=650000`, not 400,000. That replaces P5-9's value.
    - The dry run's worst case is 634,786 tokens for 300 calls. One clean run beats a stop and a second 8-minute load.
    - The cost stays well under $0.50. The 300-call cap is unchanged.
  - **The formatter.** sbt's scalafmt run on an agent's own files is accepted. From now on it counts as a tool, not a shell write, so it is not a deviation. Hand shell edits are still deviations.
  - **canonicalId (test-engineer finding 1) is fixed in Part B**, before B3.
    - Two mentions that clustering keeps apart must never share a `canonicalId`, even when they share an ORCID. A step in Phase 6 that groups by that ID would otherwise merge a conflict silently, against the gate rule that conflicts never merge.
    - entity-resolution-engineer fixes it at the start of wave 2, with a test that fails on the current code.
  - **An abstained or invalid answer marked adjudicated (finding 2) stays as is.** "adjudicated" means the LLM was asked, not that it decided, and the README says so. The outcome stays UNRESOLVED.
  - **The leakage check (finding 3)** is covered by the new cross-module test for every label version. No change.
  - **Removing `llm.adjudicationModelId`** (P5-9) is accepted without a red run. It deletes an unread key, so no behaviour changes.
  - **P5-17 is built at the start of wave 2, before B3:** the corrections file, the before-and-after results, and the confidence intervals. It must not run while the human's B2 command runs.
- **P5-19. B2 facts (the human's run, 2026-11-18, 17 min 15 s).**
  - What the run did:
    - 300 selected, 120 of them review-queue pairs (60 researcher, 60 work);
    - 270 calls, 30 cache hits, 0 errors;
    - accept 2, reject 79, abstain 219, invalid 1 (`cited_field_not_in_input`).
  - The tokens: 505,961 in and 45,875 out. The cost was $0.0735. Nothing was skipped by either bound. The 650k bound of P5-18 was needed, because 400k would have stopped the run.
  - For B3 and B4:
    - The cache was empty before the run, so the 30 hits must be identical inputs within the run. Confirm it.
    - Report the abstention rate (73%) and its reasons by kind.
    - The prompt and model are not changed to lower that rate. Tuning on the labeled pairs is not allowed (P5-17), so the evaluation reports the LLM path as it is.
- **P5-14. A red run is shown for P5-10.** The new test runs once against the A4 rule and fails by assertion, not by a compile error. Then it passes with the change. The log keeps both runs.

## At the Part B gate (B4 review REQUEST_CHANGES, 2026-11-18)
- **P5-20. Review findings 1 and 2 are fixed in Part B repair-01**, not ruled away. Both feed Phase 6 and the Phase 16 numbers.
  - **Finding 1, exact-group checks.** The 34 labeled exact-stratum rows (25 work, 9 researcher) are cluster-level checks on J04 complete groups, not candidate pairs.
    - `evaluate` reports them as their own row, `exact_group_check`, with its own confusion matrix and intervals.
    - The per-path rows, the "all" rows and "recall among candidate pairs" count only pairs with a decision record (`recorded=true`).
    - Work then has no accepted recorded candidate, so work precision is undefined (n=0). That is reported as it is, with no tuning.
    - No label, threshold, policy or prompt changes. One `evaluate` rerun.
  - **Finding 2, run provenance.** A `resolve` run with a cache must not share a run ID with one without it.
    - `deriveRunId` adds the cache's sha256 when `--adjudications` is given, and the README B3 command stops pinning the A5 run ID.
    - `summary.json` records the cache path, its sha256 and entry count, and the chain input directories.
    - The A5 output keeps its run ID; the earlier B3 outputs stay as evidence and are superseded.
- **P5-21. Small fixes in the same repair** (each fail-closed, each with a test):
  - finding 4: `--max` is clamped to the configured `maxAdjudicationsPerRun`, and a bad value is a refusal, not an exception. domain-engineer sets the core default to 300, matching E9;
  - finding 5: `resolve --adjudications` on a missing file is refused;
  - finding 10: `evaluate` refuses a `--out` that already holds results;
  - finding 3, the module part only: the module leakage check forbids every `labels-v[0-9]+`, not only `labels-v1`;
  - finding 6: the README and the LLM-path report say "answers applied ≥ calls" and show `applied_by_shared_key` next to the calls;
  - finding 8: the evaluation report says in one line that blocking recall on silver pairs is not informative by construction (J05 collapses complete groups before J06).
- **P5-22. Deferred, with owners**, to Phase 6 housekeeping or the report's known limits. None changes a Phase 5 number.
  - Finding 3, the rest: move `planBand` out of `cli`, and scan resources in the leakage tests (entity-resolution-engineer, test-engineer).
  - Finding 7: canonical IDs depend on the whole run when a stray record holds a shared identifier (295 clusters, 650 records at tier-main). Phase 6 must not look clusters up by ORCID or dblp homepage alone. Known limit in the report; the misleading comment is fixed in repair-01 as a one-line Edit.
  - Finding 9 (hadoop-engineer): a separate field-level reject counter and a test for the Crossref nameless-author path.
  - Findings 11 to 17: counter labels, CONFLICT vs UNRESOLVED for unrecorded pairs, the cache key not recomputed on load, the scaladoc drift, provenance on auxiliary outputs, the OutputGuard `target` segment, and the two_orcids residue.
- **P5-23. Corrections to earlier entries.**
  - P5-9: a Crossref author with no name is dropped on its own, with a `rejects/invalid_value/` row; the record and its other authors are kept. The A3 off-by-one comes from counting field-level notes as `REJECTED_RECORDS` (finding 9). A single AuthorMention that fails validation does still reject its whole record; that did not fire at tier-main.
  - P5-19: `resolve` applied 301 answers, 31 by shared input, against 270 calls. The 301st is a pair outside the B2 selection whose canonical input equals a cache entry's (E10 by design). It adds a redundant edge to an existing 3-member cluster; nothing new merges.
  - B3 found two defects in how `resolve` applied the cache (lookup by candidate ID; details loaded only for cache endpoints). Both were fixed with failing-first tests (logs `b3b-*`, `b3c-*`). Applying answers the cache already holds is a code-to-spec fix, not tuning.
- **P5-24. Part B repair-01 is accepted** (re-review APPROVE, `sbt check` exit 0). The new findings N1 to N5 are added to the P5-22 deferred list. None changes a Phase 5 number.
  - **N1 is a known limit until Phase 6 housekeeping.** An explicit `--run-id` given together with `--adjudications` skips the cache hash. The final run derived its ID (`sc-run:v1:f0c9d0c8…0364`), and `summary.json` records the cache either way. Phase 6 reads `summary.json`'s `adjudicationCache`, not the run ID alone, to tell an adjudicated run. The housekeeping fix refuses the combination unless the ID equals the derived one.
  - N2: pin a literal expected no-cache run ID in a test.
  - N3: hash and load the cache bytes once per run.
  - N4: `evaluate --adjudications` refuses a missing file, like `resolve`.
  - N5: one wording for blocking recall.
  - The final results are `b3-results-final/`. `b3-results/`, `b3r-partial/` and `b3-unfixed/` are superseded evidence.
