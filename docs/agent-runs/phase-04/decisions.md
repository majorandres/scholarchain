# Phase 04 — human decisions

Reviewer: Andres Popoca. Date: 2026-11-12. These answer review-report.md (findings 1 to 14), the open questions in the agent reports, and the venue choice (P3-8). They refine prompt.md, and they take precedence where the two conflict.

## Review findings 1 to 4 (MAJOR)
- **P4-1. Finding 1, J04 truncated groups: a truncated group is never a complete exact match.**
  - J04 writes a group that went over the cap to its own directory, `exact-truncated/`, not to `exact-matches/`. Then `exact-matches/` holds only complete groups: not truncated and without conflict.
  - The members over the cap still go to `oversize-groups/`, as now.
  - Fix the duplicate count for evicted members. When a duplicate of an evicted member arrives again, the reducer re-adds it and evicts it again, so it writes a second `oversize-groups/` line and counts `total` twice. A duplicate of an evicted member must count as `DUPLICATE_RECORDS` only. Add the failing test first.
  - The core scaladoc (`HandoffRecords.scala:179-180`) already says only a group that is neither a conflict nor truncated is complete. The README states the three directories and what each means.
  - Phase 5 uses only `exact-matches/` as must-link. `exact-conflicts/` and `exact-truncated/` become conflict or unresolved outputs, never merges.
- **P4-2. Finding 2 and entity-resolution risks A and B: J05 de-duplicates exact groups inside each block, not before blocking.**
  - J05 no longer excludes any member from blocking. Every mention and work emits its own keys.
  - J05 takes J04's output root and reads `exact-matches/`, `exact-conflicts/` and `exact-truncated/` itself. The README and the local driver pass only that root.
  - The J05 reducer receives members in member-ID order (the existing secondary sort). In each block it keeps only the first member of each complete exact group it sees, which is the smallest one. A member of any conflict or truncated group is never dropped. Drops are counted as `EXACT_GROUP_MEMBERS_COLLAPSED` and do not count toward the block cap.
  - Why: a non-representative member now meets other records under its own name variant (risk A closed), conflict members always reach blocking whatever the caller passes (finding 2 and risk B closed), and the volume saving remains wherever group members share a key.
  - Add a chained test that runs J04's real output into J05. It covers a complete group whose members share a key (collapsed), the same group with one member under a different name variant (that member is blocked), and the finding 2 example (m2 is blocked).
- **P4-3. Finding 3, snapshot labels: fail closed.**
  - Every record's `provenance.snapshot` is the manifest's snapshot label for its input, verbatim (`dataset-manifest.yaml:36,47`):
    - `dblp.xml.2026-11-01` for the dump and the tiers cut from it;
    - `dblp-real-sample.2026-11-11` for the real sample;
    - `dblp-synthetic-sample.2026-11-11` for the synthetic sample;
    - `openalex-api.2026-11-11`, `crossref-api.2026-11-11` and `orcid-public-api-v3.0.2026-11-11` for the three enrichment samples.
  - J01 and J02 refuse to run when any input lacks its label. There is no fallback to the run's snapshot. J01 takes one label per input, so the real and synthetic DBLP samples get different labels.
  - A test reads `datasets/dataset-manifest.yaml` as text and checks that every label used by the local driver and the README appears in it. This needs no YAML library.
- **P4-4. Finding 4, DBLP person records in the tiers: include the homepages of the tier's authors.**
  - A `www` record whose key starts with `homepages/` goes into a tier when at least one of its `<author>` names is exactly equal to an author name of a selected work in that tier. Use the decoded name, including dblp's four-digit suffix. dblp gives each person one unique name string, so exact equality is the dblp identity rule.
  - The script makes two streaming passes over the dump. Pass 1 selects works and collects each tier's author names. Pass 2 selects the homepage records. Because the tiers nest by year, the homepage sets nest too.
  - Each tier also reports the homepage records selected, how many of them carry an ORCID, and how many tier author names have no homepage record.
  - Other `www` records (not `homepages/`) stay out.
  - Test it on the real sample, with a homepage that matches through a second name variant and one that matches nothing.

## Venue option and tiers (P3-8)
- **P4-5. Option D (data and AI, 85 venue keys), with nested year tiers.** The counts were measured in venue-proposal.md:

  | Tier | Years | Works | Distinct pairs (edges) |
  |---|---|---:|---:|
  | tier-small | 2024 | 56,345 | 602,051 |
  | tier-main | 2023–2024 | 101,934 | 938,707 |
  | tier-large | 2010–2024 | 394,713 | 2,234,936 |

  - tier-main is the integrated functional run (at least 100k works), with DOI enrichment, entity resolution and RAG (P3-6). It stays below 1M edges.
  - tier-small and tier-large are DBLP-only scalability runs. The range from tier-small to tier-large is 7× in works and 3.7× in edges. The instructor approved the bounded subsets with counts reported, which these counts satisfy. The 25k/100k/400k numbers in prompt.md were only an example. tier-large reaches 98.7% of 400k, which is recorded and not padded.
  - Options A and B are too small, and C is not one research community. Mixed venue sets would break the P3-8 shape, so neither is used.
  - P3-8's experiment windows, 2015–2019 against 2020–2024, are computed on tier-large, which contains both. tier-main uses 2023–2024 as one window.
  - The subset-rule file is updated as follows:
    - `rule.yaml` takes the Option D keys from `venue-options.yaml`;
    - `venues.status: APPROVED`, citing this decision;
    - the tier names and years are set as in the table above;
    - `team_cap` becomes the confirmed value from P4-6.
- **P4-6. The provisional caps are confirmed as defaults:** team size 50, block size 1000, reducers 2 for local runs. The EMR reducer count is set at the EMR run (H8). Option D has 84 teams above 50 in 2010–2024. Their pairs go to `oversize-pairs/` (H5), and the report shows the count.

## Contract and policy questions
- **P4-7. Finding 5: the core contract changes stay inside schemaVersion 1, on the P3-1 precedent.** No v1 data has been published or loaded outside test runs. The ratified changes are:
  - the pair positions;
  - mention references in pairs;
  - the new handoff records;
  - the same-kind rule for MatchCandidate and MatchDecision.

  Phase 3 JSON without positions no longer parses, which is accepted. From the Phase 4 commit on, any wire change bumps the version.
- **P4-8. Duplicated authors.** J07 writes a bounded reject, `rejects/repeated_author_in_team/`, with one line per (work, normalized name) when one team lists the same normalized name twice. It uses the existing entityResolutionKeys name normalization, adds a counter, and keeps the team record. The J06 same-work skip is unchanged.
- **P4-9. Never-compared records.** Members of oversize blocks and missing-key rejects become UNRESOLVED in Phase 5, with reason `oversize_block_not_compared` or `missing_blocking_key`, as entity-resolution-engineer proposed. No new comparison job now. Phase 5 reports their count on tier-main, and a finer comparison pass is considered only if that count matters.

## Minor findings 6 to 14
- **P4-10. Finding 6: the limits become configuration.**
  - domain-engineer adds core HOCON keys with today's values for:
    - the DBLP record, markup and look-behind limits;
    - the side-table limit;
    - the same-work skip switch.
  - hadoop-engineer reads them through `HadoopSettings`, as it reads the caps now.
  - The drivers run through ToolRunner, so `-D` overrides work too, for example `mapreduce.job.counters.max`.
  - `KeyParams.V1` is accepted as part of the versioned key definition, `k1`: changing it means a new key version, like the normalization versions. No change is needed there.
- **P4-11. Finding 7: no per-task counters.** Replace the `NAME@<task>` counters with a small per-task statistics output (`_task-stats/`). The driver reads those files after the job and writes the job maximums into the report. The counter count then no longer depends on the number of tasks. Keep ADV-8.05 green without changing what it checks.
- **P4-12. Finding 8.**
  - The README documents `hadoop/Test/runMain`, the form that works, for local runs.
  - The local chain driver is moved to a committed hadoop-owned script, `modules/hadoop/scripts/run-local-chain.sh`. It is the only documented way to run J01 to J09 locally.
  - No build change. EMR runs the assembly jar with `hadoop jar` (H8).
- **P4-13. Findings 9 and 11 to 14.**
  - 9: the losing version's reject holds its own content, bounded like other excerpts.
  - 11: `pending/` is intermediate. Add schemaVersion and provenance to `BlockEntry`; the change is small and keeps the rule uniform.
  - 12: test-engineer updates the stale exclusion reasons. It also brings the `j01 rejects/*` directories into ADV-8.04 if they are now deterministic across reducer counts, or records why not.
  - 13: fix the RunCompare scaladoc. 14: remove the unused imports.
  - 10: dataset-engineer counts selected-venue records without a year in the tier report.
- **P4-14. Bundled DTD and synthetic entity.**
  - hadoop-engineer replaces `modules/hadoop/src/main/resources/dblp/dblp-2023-06-28.dtd` with a byte-identical copy of the pinned file, reading the pinned file without changing it. Its sha256 is `e7f065…`; the pinned file's is `03ec35…`. A test asserts that the resource's sha256 equals the manifest's value.
  - dataset-engineer replaces `&mdash;` in the synthetic sample with an entity that the pinned DTD declares, and updates its checksum.
  - If an undeclared entity must be tested, that test is a labelled hadoop fixture, not a sample.

## Tiers are cut in repair-01
- **P4-15. dataset-engineer cuts the three tiers in repair-01,** after P4-4, P4-5 and its tests pass. It uses `make_dblp_subsets.py --write`, which needs two dump passes, and reports the counts and the sha256 of each tier file. The tier files stay under the gitignored raw folder.
- After that, hadoop-engineer runs the DBLP-only chain (J01, J03, J04, J07, J08 and J05 to J09) once on tier-small as a real-scale smoke run. It reports:
  - every counter;
  - the largest team, pair expansion and block;
  - the wall time.

  If the run exceeds 60 minutes, it stops and reports.

## During repair-01
- **P4-20. P4-1 precedence: a conflict comes first.** An over-cap group whose kept members already conflict on an authoritative ID goes to `exact-conflicts/` with `truncated=true`, as ADV-4.15 asserts. `exact-truncated/` holds only over-cap groups with no clash among the kept members. Neither case is ever in `exact-matches/`, and J05 never collapses either one. A detected conflict is stronger evidence than "incomplete", so Phase 5 emits it as a conflict. The README states this precedence.

## After repair-01 (review-report-2.md, REQUEST_CHANGES: 1 MAJOR, 3 MINOR, 6 NIT)
- **P4-21. Finding 1: clarification of P4-2 for blocks that spill. A collapse is final only in a block that ends within the cap.**
  - If a block spills, every member is re-keyed with it, including members collapsed before the spill. At the finer level, the collapse is applied again from the start.
  - A block that ends within the cap drops its collapsed members, as now.
  - Memory stays bounded. hadoop-engineer picks the mechanism and documents it. Examples:
    - a task-local side file of collapsed members, replayed into `pending/` on a spill;
    - a collapse buffer whose overflow counts as a spill.
  - Required test: the reviewer's example (cap 2: m1, x, y, m2, u). The pair (u, m2) must form at the finer level. The test fails before the fix.
  - At the final level, an oversize block lists every member, collapsed ones included, so P4-9 can account for all never-compared records.
- **P4-22. Finding 2: J05 also reads `oversize-groups/`.** An evicted member of a truncated or conflict group is never dropped either. test-engineer adds a fixture with a member that is in both a complete group and a truncated group. The fixture must fail if `exact-truncated` is removed from the never-dropped list. The README states the rule exactly.
- **P4-23. Findings 3 and 4: snapshot labels.**
  - With more than one J01 input, every input needs its own label. One label or `--snapshot-dblp` with two or more inputs is refused.
  - The label test checks only the labels on the driver's command lines, not the comment header. It must fail when one of them is changed to `openalex.sample.2026-11-11`.
- **P4-24. dblp disambiguation pages are not people.** I checked the reviewer's unverified risk on the tier files, using a count with no content kept:
  - `www` homepage records with `publtype="disambiguation"`: 11,353 in tier-small (9% of its 126,711 homepages), 14,022 in tier-main and 19,267 in tier-large;
  - also in tier-large: `publtype="group"` 11 and `publtype="noshow"` 27.

  The rule:
  - J01 emits a CanonicalResearcher only for a `homepages/` record without a `publtype`.
  - A homepage with any `publtype` keeps its SourceRecordDetails, which already carries `publtype`. It goes to a versioned output, `non-person-homepages/`, with a counter for each `publtype`. It creates no researcher, no identity link and no J03 or J04 index entry.
  - Phase 5 may use the disambiguation names as known-ambiguous name strings.
  - The tier cut is unchanged: P4-4 still selects these records, and J01 classifies them.
  - Add a test with a disambiguation record and a group record. Copy each byte-for-byte from the real dump, through dataset-engineer's sample (P4-14 rules).
- **P4-25. Finding 10 is ratified inside schemaVersion 1 (P4-7).** MatchCandidate and MatchDecision accept two IDs of the same kind: mention, researcher or work. J06 work blocking needs this. domain-engineer updates the scaladoc to say so and adds a WORK-WORK wire example if one is missing.
- **P4-26. Nits 5 to 8.**
  - 5: fix the README name.
  - 6: keep `run-tier-chain.sh` as the second driver, for the DBLP-only tier runs. List it in the README and include it in the label test. This amends P4-12.
  - 7: test-engineer removes the call and the comment, then hadoop-engineer deletes the field.
  - 8a: `_task-stats/` rows are scoped to the current run's output. A rerun clears its own `_task-stats/run=<seg>/` before writing.
  - 8b: domain-engineer validates that look-behind is greater than the markup limit. The case-class defaults read from the HOCON values instead of repeating them.
- **P4-27. P4-15 smoke run: closed in two parts.**
  - J01 to J06 at real scale are verified, and the counts match the dataset report.
  - J09 still needs a real-scale run. After the repair-02 fixes, hadoop-engineer reruns the whole DBLP-only chain on tier-small with `run-tier-chain.sh`, in the background, with a ceiling of 3 hours instead of 60 minutes. The run also checks P4-21 and P4-24 at scale. It reports wall time per job and every counter.
  - The local runner is single-machine. Real-scale timing belongs to the EMR run (H8), so a long local J09 is recorded, not treated as a defect.
- **P4-28. Candidate volume goes to Phase 5; the caps stay (P4-6).** tier-small gave 15,894,873 candidates, about 282 per work, and J06 took 31 minutes locally.
  - Phase 5 (entity-resolution-engineer) measures recall against volume on the gold set and may lower `maxBlockSize` through configuration. That needs no code change.
  - Phase 4 records the block-size distribution and the candidate count per tier as inputs. hadoop-engineer adds a block-size histogram to `_task-stats/` or the job summary if one is not already there.
- **P4-29. Process deviations recorded.** hadoop-engineer's `sed -i` on ExactIdentifierSpec.scala and dataset-engineer's `python3 -B -` heredoc on dataset-manifest.yaml break P3-18. Both stayed in their own paths, were disclosed and show in the diffs. They are accepted. The rule is restated in repair-02.
- **P4-30. Housekeeping.**
  - `.claude/settings.local.json.bak` stays out of the commit (P3-21). The human deletes it after the phase commit.
  - The stale "no P4-20" note in repair-01-orchestrator-notes.md is corrected by the orchestrator's own later note and stays verbatim.
  - The human closes the old Claude session that is still polling.

## After repair-02 (review-report-3.md, APPROVE: 1 MINOR, 5 NIT)
- **P4-31. P4-24 placement is kept.** A non-person homepage's details are written to both `source-record-details/` and `non-person-homepages/` (Bundles.scala:208-215). The first stays the complete details table, and the second is the list Phase 5 reads. Nothing is lost, and the duplication is about 11k small records per tier.
- **P4-32. The remaining findings are deferred to Phase 5 housekeeping, not fixed before the commit.** None affects the data or the identities, and the schedule (13 phases in 13 days) favours committing now.
  - MINOR 1 (job summaries deleted before Hadoop refuses a rerun) goes to hadoop-engineer: clear `_task-stats/` only after the output check passes. Until then, a rerun with an existing run ID is an operator error, and the drivers always use a new run ID.
  - NIT 6: refuse a single label for a glob or directory that expands to more than one file (hadoop-engineer, Phase 5 housekeeping). Until then the README says to pass each DBLP sample as its own `--input`, as `run-local-chain.sh` already does.
  - NITs 2 to 5: README and scaladoc drift (hadoop-engineer, domain-engineer) and ADV-10.02's weak assertion (test-engineer). These are recorded, not routed now.
- **P4-33. The run report's attribution is corrected.** tier-small has no truncated or conflict groups, so P4-22 added none of the extra 22,678 candidates (review-report-3, risks). They come from P4-21, where spilled blocks now re-key their collapsed members, or from other repair-02 changes. agent-report-hadoop-repair-02-runs.md stays verbatim.
- **P4-34. Recall costs recorded for Phase 5 (P4-9, P4-28).** These are not defects. They are inputs to the block-cap and key-scheme choices in Phase 5:
  - members collapsed at the last level, when the collapse buffer overflows, are listed in `oversize-blocks/` and become UNRESOLVED;
  - the single-year tier-small re-keys its spilled blocks into two identical year blocks.
- **P4-35. Orchestration slips accepted.** Both are recorded in repair-02-orchestrator-notes.md:
  - the temporary-revert step was first given to test-engineer outside its paths; the guard blocked it, nothing was written, and the step was rerouted to hadoop-engineer;
  - two `sbt check` runs overlapped after wave C, and both reported 0 failures.

  The authoritative check is the final validation log, which the human reproduced on a clean copy.

## Process
- **P4-16. Accepted, recorded deviations.** These are the reported shell writes, all inside the writers' own areas:
  - sbt output redirected to scratch or `target/`;
  - scalafmt rewriting files;
  - dataset-engineer's repeated full-dump reads;
  - one `sed -i` on a gitignored script;
  - hadoop-engineer's `rm -rf` and `mv` under `modules/hadoop/target/wave3/`;
  - diffs archived by the orchestrator.

  hadoop-engineer re-ran guard-blocked `rm -rf` commands with literal absolute paths. That is the form the guard expects, not a workaround. The rule from P3-18 still applies: source files change only through Write or Edit.
- **P4-17. Guard false blocks** M1, W4, X1, K2 and the `.env` Glob are accepted as known limits (P3-13). Instead of that Glob, I ran a name-only check on 2026-11-12, `find . -path ./.git -prune -o -name '.env*' -print`, which found no files. No content was read.
- **P4-18. MCP:** no change. github's header (P2-16) and the aws-api retirement are in the Phase 12 backlog. No step needed MCP.
- **P4-19. Stale folder:** the human deletes the superseded `venue-counts/` folder under `datasets/raw/` by hand. No agent deletes it.
