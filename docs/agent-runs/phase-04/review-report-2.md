STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 04 repair-01 follow-up. A fresh read-only review of the whole Phase 4 change (working tree against HEAD 45d7747), checked against prompt.md (H1 to H11 and the spec gate), decisions.md (P4-1 to P4-20), repair-01-prompt.md "Follow-up", CLAUDE.md and docs/agents.md.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool). Read, Grep and Glob only. I did not read any raw dump. I read datasets/raw/dblp/2026-11-01/subsets/counts.json, a small JSON file the script writes, and used Glob to confirm the three tier files exist.
TEST RESULTS: reported, not observed. These come from logs/repair-01-validation.log: `sbt check` exit=0 (core 145 on Scala 3 and 145 on 2.12, entityResolutionKeys 54, hadoop 167, integrationTests 126, 0 failed); validate_manifest.py "OK: manifest valid"; test_validate_manifest.py PASS; test_make_dblp_subsets.py PASS; find *.pyc found nothing. The log appears complete: it ends with the requested `git status --short` section (lines 515-562).
VALIDATION RESULTS: 10 verified new findings: 0 CRITICAL, 1 MAJOR, 3 MINOR, 6 NIT. Old findings 1 to 14 are all CLOSED. P4-1 to P4-14 are CLOSED. P4-15 is CLOSED for the dataset part and OPEN for the hadoop part (the smoke run did not finish).
ASSUMPTIONS: the logs and patches under docs/agent-runs/phase-04/ are unaltered copies. The repair-only patches are complete for repair-01. Core's Hashing and StableIds did not change between the wave1-repair-01 patch and the repair-01 baseline (no core patch exists for waves 2 and 3).
RISKS:
- J04 checks for an identifier clash only among the kept members (P4-20). At the 1000 cap, an ORCID with 1000 or more mentions always evicts its DBLP homepages (wire order MENTION < RESEARCHER < WORK). A two-homepage clash on that ORCID then shows up as `exact-truncated/`, not as a conflict. Nothing merges, but Phase 5 must treat a truncated group as possibly conflicting.
- Unverified, from domain knowledge only: dblp disambiguation pages are also `homepages/` www records. P4-4 selects them by exact name, and J01 (DblpMapping.mapPerson) emits them as CanonicalResearcher with no marker. Nothing in the repository shows one, so I am not reporting this as a finding. Phase 5 should check it.
- J06 cost: at cap 1000 a block can produce about 500k pairs. tier-small gave 15.9M candidates (about 282 per work), and tier-main and tier-large will be larger.
- J05 reads `--j04-output` with no check that the path exists. A mistyped root silently disables collapse. This fails safe: no member is dropped.
MANUAL ACTION REQUIRED:
- Human: decide what follows the incomplete P4-15 smoke run (J09 killed at 60 minutes; J06 produced 15,894,873 candidates).
- Human: decide whether collapse in re-keyed blocks (finding 1) is a code fix or needs a P4-2 clarification.
- Human: record the process deviations that broke the P3-18 "Write or Edit only" rule: hadoop-engineer's `sed -i` on ExactIdentifierSpec.scala and dataset-engineer's `python3 -B -` heredoc on dataset-manifest.yaml. Both stayed inside the writers' own paths and both were disclosed.
- Human: keep `.claude/settings.local.json.bak` out of the phase commit.
- Note: repair-01-orchestrator-notes.md:30 says decisions.md has no P4-20. That is now stale: decisions.md:98-99 contains it.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: the orchestrator routes finding 1 (and the P4-2 clarification if the human wants one), findings 2 to 6 and 8 to hadoop-engineer, finding 4's test half and finding 7's first step to test-engineer, and findings 9 and 10 to the human. Then a fresh code-reviewer pass and the human gate.

VERDICT: REQUEST_CHANGES

## 1. Status of review findings 1 to 14

| # | Status | Evidence |
|---|---|---|
| 1 | CLOSED | ExactIdentifierJobs.scala:388-402: conflict first, then truncated, then matches. A group over the cap is never in `exact-matches/`. BlockingJobs.scala:152-157: the members listed in a truncated group are never dropped. The review example (m1 and m2 kept, a and b evicted) now goes to `exact-truncated/` with truncated=true. A clash among evicted members is still not detected. P4-20 accepts this, and README:44 states it. |
| 2 | CLOSED | BlockingJobs.scala:133-162 and 666-683: J05 takes `--j04-output` and reads all three directories itself. The mappers exclude nothing (234-313). Chained tests: ExactCollapseSpec:135-221 and ADV-9.01 to 9.05. |
| 3 | CLOSED | J01 takes labels per input: SnapshotLabels.scala:34-59, DblpExtractJob.scala:51-62 and 204-207 (a split with no label throws). J02 refuses before configuring: SourceNormalizeJob.scala:78 and 114-116. Manifest labels are used: run-local-chain.sh:57-58. See finding 3 for a remaining permissive path. |
| 4 | CLOSED | make_dblp_subsets.py:157-177 (pass 2). counts.json shows tier-small with 126,711 homepages, 34,828 of them with an ORCID, which matches J01 RESEARCHERS_EMITTED 126,711. |
| 5 | CLOSED | P4-7 (decisions.md:53-60). |
| 6 | CLOSED | Core keys in scholarchain-defaults.conf. Read in HadoopSettings (Params.scala:162-208) and written to the job configuration with -D precedence (Params.scala:74-90). ToolRunner: Cli.scala:79-92. KeyParams accepted as part of the key version (P4-10). |
| 7 | CLOSED | TaskStats.scala, and Plumbing.scala:295-341 and 405-425. Grep finds no `NAME@task` counter in main code. The only "@" is the team-stats source record ID. |
| 8 | CLOSED | README:288-301 documents `hadoop/Test/runMain`. The tier log shows six jobs SUCCEEDED through it. |
| 9 | CLOSED | Bundles.scala:172-185: the losing version's own content, with the run ID masked and clipped. |
| 10 | CLOSED | make_dblp_subsets.py:136-139. counts.json `selected_venue_records_without_year: 0`. |
| 11 | CLOSED | HadoopRecords.scala:170-176 (BlockEntry has schemaVersion and provenance). BlockingJobs.scala:183-189 and 417-425. |
| 12 | CLOSED | PipelineDeterminismSpec: HashCarrying removed. Only `j08/team-stats` is excluded, and only across reducer counts. Presence assertions added. |
| 13 | CLOSED | RunCompare.scala:8-22 now names all three masks and the `_` skip. |
| 14 | CLOSED | DblpExtractJob.scala:1-15 has no java.io.File or Files import. |

## 2. Status of P4-1 to P4-15

| Decision | Status | Evidence |
|---|---|---|
| P4-1 | CLOSED | `exact-truncated/` at ExactIdentifierJobs.scala:395-398. Duplicate of an evicted member: a secondary sort (mapper key `id\0kind\0entity`, NaturalKeyGroupingComparator at :441) means the copy is skipped at :332 before keep or evict, so it counts DUPLICATE_RECORDS only. Conflict first per P4-20 at :388. README:38-57. |
| P4-2 | CLOSED as decided, with findings 1 and 2 against it | Root input, no exclusion in mappers, collapse rule at BlockingJobs.scala:461-483. Chained test: ExactCollapseSpec. |
| P4-3 | CLOSED, with finding 3 | No reachable fallback to the run snapshot in J01 or J02. `Params.snapshotOf` (Params.scala:42) still has a generic fallback, but J02 calls it only after `requireForSources` (SourceNormalizeJob.scala:26 and 78), and J01 overrides it with the split label. The manifest-label test is SnapshotLabelsSpec:31-44 (see finding 4). |
| P4-4 | CLOSED | Two passes; exact decoded-name equality (dblp_stream.py:132-137, make_dblp_subsets.py:157-177). Only `homepages/` records (dblp_stream.py:145-147). In-memory tests use the real sample's homepages, covering the second-variant match, no match, a non-homepage www record and nesting (test_make_dblp_subsets.py:96-143). |
| P4-5 | CLOSED | rule.yaml: status APPROVED citing P4-5, 85 keys (lines 19-103), tiers as decided, team_cap 50 CONFIRMED. I did not compare the key list with venue-options.yaml. The works counts (56,345, 101,934 and 394,713 in counts.json) match the P4-5 table. |
| P4-6 | CLOSED | Defaults 50, 1000 and 2. tier-small has 22 teams over 50, and tier-large 84. |
| P4-7 | CLOSED | See section 3. |
| P4-8 | CLOSED | TeamAndPairJobs.scala:243-270 and 320-331. The team is kept, there is a counter, and the J06 skip is unchanged. |
| P4-9 | CLOSED for Phase 4 (deferred by the decision) | Finding 1 shows collapsed members leave no per-member record, so P4-9's accounting cannot see them. |
| P4-10 | CLOSED, with NIT 8 | Core repair diff: config only. |
| P4-11 | CLOSED | `_task-stats/` is a sibling of the output, and ADV-8.05 is unedited (per the test diff). |
| P4-12 | CLOSED, with NIT 6 | README:272-317. run-local-chain.sh passes the labels and `--j04-output`. No build change in repair-01. |
| P4-13 | CLOSED | Items 9 to 14 as above. |
| P4-14 | CLOSED | DblpParserSpec:22-61: the resource sha256 must equal the manifest value and the pinned file. The synthetic sample uses `&times;`. Labelled fixture: fixture_undeclared_entity.xml. I did not hash the bytes myself. |
| P4-15 | Dataset part CLOSED; hadoop part OPEN | Tiers exist (Glob), and counts.json matches the dataset report. The smoke run followed the stop rule: log-tier-small.txt:11-165 shows J01 to J06 SUCCEEDED, :176 shows J09 exit 143, status.txt:8 shows "tier exit 1". J09 is therefore unverified at real scale. The human decides the follow-up. |

The README cites P4-20 (README:47). It exists at decisions.md:98-99 and matches the human's "conflict first" answer, so the citation is valid.

## 3. Stable IDs and wire changes

- Stable-ID formulas are unchanged. The Hashing.scala change only adds `UndirectedPair.canonicalWithPositions` (current file lines 118-129; patch hunk @@ -114,4 +114,17). The StableIds.scala change only adds `Ids.entityKindOf`, `isEntityId` and `IdentifierNamespaces` (diff-core-wave1-repair-01.patch:388-413). The repair-01 core diff is configuration only (diff-core-repair-01.patch).
- One consequence: mention IDs include the snapshot label, so per-input labels (P4-3) change DBLP mention IDs relative to wave 3. The formula itself is the same.
- Wire changes ratified by P4-7:
  - CoauthorPairCandidate gains positionA and positionB;
  - pair endpoints may be mention IDs, of the same kind;
  - the new handoff records in HandoffRecords.scala, plus the EntityKind enum;
  - `Checks.sameKind` on MatchCandidate and MatchDecision.
- Additions required by a P4 decision or by prompt.md:
  - P4-1 and P4-20: J04 `exact-truncated/` (core ExactIdentifierGroup, no schema change), counter EXACT_TRUNCATED_GROUPS, and J09 dataset `exact-identifier-truncated` (GraphCandidateExportJob.scala:315).
  - P4-2: J05 `--j04-output`, counters EXACT_GROUP_MEMBERS_COLLAPSED and EXACT_COLLAPSE_UNTRACKED_GROUPS; EXACT_MATCHED_EXCLUDED removed.
  - P4-3: J01 `--input-snapshots`.
  - P4-8: J07 `rejects/repeated_author_in_team/` (unchanged RejectRecord schema), counters REPEATED_AUTHOR_NAMES and REJECT_REPEATED_AUTHOR_IN_TEAM.
  - P4-10: five HadoopConfig fields and their HOCON keys. This is a config contract, not a wire change.
  - P4-11: TaskStatsRow and job-summary.json, both hadoop-local.
  - P4-13 item 9: the conflicting_record excerpt now holds the losing content (a semantic change, same schema).
  - P4-13 item 11: BlockEntry schemaVersion and provenance (hadoop-local).
  - prompt.md wave 0 F1: the CoauthorEdge, GraphEdge, EvidenceItem and RunManifest validators now use `Checks.recomputed` (validation behaviour, no format change).
- One addition not named in P4-7 (NIT 10): the MatchCandidate and MatchDecision endpoint check changed from "mention or researcher" to `Ids.entityKindOf(id).isDefined`, so it now also accepts WORK IDs (Records.scala; patch lines 258-275). J06 work blocking needs this.

## 4. Answers to the specific questions

- **J04 eviction.** A clash is detected only among the kept members (ExactIdentifierJobs.scala:356-357 calls `conflictNamespaces(kept)`). That is consistent with P4-20 and README:44-50. No over-merge is possible, because truncated groups are never must-link.
- **J05 collapse.** It can never drop a listed member of a conflict or truncated group. It can drop:
  - (a) a member whose group's kept member was spilled out of the block (re-keyed or written to oversize), not blocked there (finding 1);
  - (b) a member evicted from a truncated or conflict group, because J05 never reads `oversize-groups/` (finding 2).
- **Fallback.** None is reachable in J01 or J02 (see P4-3 above).
- **README "P4-20".** The decision exists (decisions.md:98-99).
- **Smoke run.** Not completed. P4-15's hadoop part stays OPEN as a human decision. It is not ranked as a code defect.
- **Homepage selection.** Correct against P4-4 and tested. See the unverified risk about disambiguation pages.
- **Tests that pass on broken behaviour.** Findings 2 (test part) and 4. There is also no test of collapse in a re-keyed block (finding 1).

## Findings (ranked, most severe first)

| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MAJOR | modules/hadoop/src/main/scala/org/scholarchain/hadoop/BlockingJobs.scala:461-483 (collapse is decided before `spill`; a collapsed member is never passed to `spill`); BlockingKeys.scala:190-256 (finer researcher levels use the member's own year, venue, coauthors and affiliation) | Level-0 block `rk1\|0\|wang\|y`, cap 2, members in ID order: m1 (exact group G, venue V1), x, y, m2 (G, venue V2), u ("Y. Wang", V2, no ID). m1 is kept and G is marked seen. At x and y, total 3 > cap, so m1, x and y are spilled to `pending/`. m2 is collapsed and never spilled. u is spilled. In the next rounds the level-2 block `wang\|y\|2024\|V2` holds u but not m2, so the strong pair (u, m2) is never formed. At the last level, m2 is not in `oversize-blocks/` either. | This loses recall in exactly the common-name blocks: in tier-small all 9 level-0 researcher blocks over 1000 were re-keyed. It reopens risk A, which P4-2 says it closes ("a non-representative member now meets other records under its own name variant"). The dropped member leaves only a counter, so P4-9's never-compared accounting cannot list it. ExactCollapseSpec:181-189 uses a cap at which the block does not spill, so no test covers this. | hadoop-engineer. The human may need to clarify P4-2 for re-keyed blocks. | Traced in code. Fix direction: do not collapse in a block that spills; re-key collapsed members with the rest (needs bounded buffering or a side output), or apply collapse only to blocks that end within the cap. |
| 2 | MINOR | BlockingJobs.scala:152-157 (never-dropped set = listed members only; `oversize-groups/` is not read); tests: ExactCollapseSpec.scala:191-221 and tests/adversarial/ExactTruncationChainSpec.scala:112-129 | J04 cap 2. ORCID X is held by mentions e1 < e2 < e3, so the group is truncated and e3 is evicted. OpenAlex author A is held by h and e3, with h < e3, a complete group, and both share a level-0 key. e3 is collapsed. The tests: neither fixture has a member that is in both a complete group and a truncated group. Both tests still pass if `exact-truncated` is removed from the list at :152. | Breaks P4-2's "A member of any conflict or truncated group is never dropped". README:53, 183 and 383 overstate the rule. The practical effect is small, because e3 is must-linked to h. The truncated half of the never-dropped logic is untested. | hadoop-engineer (code and module spec); test-engineer (ADV-9.04 fixture) | Verified in code and by tracing both fixtures. |
| 3 | MINOR | SnapshotLabels.scala:40-49; DblpExtractJob.scala:192-195; README:98 | `--input real.xml,synthetic.xml --input-snapshots dblp-real-sample.2026-11-11`, or `--snapshot-dblp L` with two inputs: both inputs get one label. | P4-3 says "J01 takes one label per input, so the real and synthetic DBLP samples get different labels". This is the exact mislabel that finding 3 described, now reachable by an operator's choice. Fail-closed alternative: require one label per input whenever there is more than one input. | hadoop-engineer | Verified in code. SnapshotLabelsSpec:116-146 asserts the permissive path, with one input only. |
| 4 | MINOR | modules/hadoop/src/test/scala/org/scholarchain/hadoop/SnapshotLabelsSpec.scala:29-39; scripts/run-local-chain.sh:19-25 | The test scans the whole script text, and the comment header at lines 19-25 lists all six labels. A wrong label on the command lines at :57-58 that does not fit the label pattern, such as the old `openalex.sample.2026-11-11`, still passes. | A test that passes on broken behaviour, for the P4-3 check of the labels the driver actually uses. | hadoop-engineer | Verified by reading the regex and the script. |
| 5 | NIT | modules/hadoop/README.md:187 | The README names `BlockGroupingComparator`, which no longer exists. J05 uses `NaturalKeyGroupingComparator` (Plumbing.scala:263; BlockingJobs.scala:601). | Documentation drift. | hadoop-engineer | Grep shows the name only in the README and archived patches. |
| 6 | NIT | modules/hadoop/scripts/run-tier-chain.sh (new in Wave D) | A second committed local driver. The work order did not ask for it, the README does not list it, and SnapshotLabelsSpec does not check it. | Strains P4-12's single documented driver (run-local-chain.sh:3, README:280). | hadoop-engineer; the human decides whether to keep it | Verified. |
| 7 | NIT | Params.scala:34-35; tests/adversarial/AdvSupport.scala:123 and 137 | `.copy(requireLabels = true)` has no effect, but the comment at :123 claims it makes an unlabelled run refuse. | Misleading dead code. A two-step cleanup is still open. | test-engineer (drop the call and comment), then hadoop-engineer (delete the field) | Verified. |
| 8 | NIT | TaskStats.scala:74-99 (rows filtered by job and runId only); Configuration.scala HadoopConfig defaults (diff-core-repair-01.patch:56-60) | (a) A rerun with the same run ID after deleting only `run=<seg>/` keeps stale `_task-stats/run=<seg>/` rows, for example `r-000004` from an earlier 5-reducer run, and folds them into the maxima. (b) Setting SCHOLARCHAIN_HADOOP_DBLP_MAX_MARKUP_BYTES above 262144 without raising look-behind passes validation, but README:102 needs look-behind above the markup limit. The case-class defaults also repeat the HOCON values. | (a) Wrong reported maxima. (b) Split starts become inexact when misconfigured. | hadoop-engineer (a); domain-engineer (b) | Verified in code. For (b), the domain report confirms no cross-field check. |
| 9 | NIT | .claude/settings.local.json.bak (untracked) | The path matches no row of the path ownership map, and no agent reported creating it. | Unowned file under `.claude/`. It must stay out of the commit. | human | Seen in the git status in validation log:536. I did not read its content. |
| 10 | NIT | Records.scala, MatchCandidate and MatchDecision `endpoint` | A WORK-WORK candidate is now valid. Phase 3 accepted only mention and researcher IDs. | A wire widening that P4-7 does not name explicitly (it falls under the record's "same-kind" scaladoc). | human (record it), then domain-engineer | Verified in diff-core-wave1-repair-01.patch:258-283. |

Ownership: every repair-01 patch writes only inside its author's owned paths (hadoop: modules/hadoop/**; dataset: datasets/**; tests: tests/**; core: modules/core/**). No constitutional file was touched. No tool fence or floor invariant was weakened.

Claims checked against code, logs or files:
- J04 routing and the duplicate fix.
- J05 reads the J04 root, and its collapse rule.
- J01 and J02 refuse to run without labels.
- README P4-20 and decisions.md:98-99.
- The core diff is configuration only, and Hashing and StableIds changed only by additions.
- counts.json matches the dataset report.
- compare-AB.txt:109 says "ALL EQUAL: true (directories compared: 101)", and compare-AC.txt:191 says false.
- The tier log's counters and its J09 exit 143.
- The validation log's sections and exit codes (reported values).
- Ownership of every repair-01 patch.

Not verified:
- The before-fix failures the agents report (except the archived wave-3 ones).
- The byte identity of the DTD.
- Wall times.
- That the 85 venue keys equal Option D in venue-options.yaml.
- That ADV tests fail under mutation (test-engineer did not run mutations).
- EMR behaviour (H8).
- Whether the tiers contain dblp disambiguation pages.

FINDINGS BY OWNER
- hadoop-engineer: 1, 2 (code and module spec), 3, 4, 5, 6, 7 (second step), 8a
- test-engineer: 2 (ADV-9.04 fixture), 7 (first step)
- domain-engineer: 8b, 10 (after the human records it)
- human: 1 (P4-2 clarification, optional), 9, 10, the P4-15 smoke-run outcome, and the recorded shell-write deviations

Key files: /home/majorandres/scholarchain/modules/hadoop/src/main/scala/org/scholarchain/hadoop/BlockingJobs.scala, /home/majorandres/scholarchain/modules/hadoop/src/main/scala/org/scholarchain/hadoop/ExactIdentifierJobs.scala, /home/majorandres/scholarchain/modules/hadoop/src/main/scala/org/scholarchain/hadoop/SnapshotLabels.scala, /home/majorandres/scholarchain/modules/hadoop/src/test/scala/org/scholarchain/hadoop/SnapshotLabelsSpec.scala, /home/majorandres/scholarchain/modules/hadoop/src/test/scala/org/scholarchain/hadoop/ExactCollapseSpec.scala, /home/majorandres/scholarchain/tests/adversarial/ExactTruncationChainSpec.scala, /home/majorandres/scholarchain/modules/hadoop/README.md, /home/majorandres/scholarchain/datasets/scripts/make_dblp_subsets.py, /home/majorandres/scholarchain/docs/agent-runs/phase-04/logs/repair-01/log-tier-small.txt
