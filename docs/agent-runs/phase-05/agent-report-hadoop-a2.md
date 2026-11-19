STATUS: BLOCKED-ON (test-engineer; also entity-resolution-engineer). All A2 hadoop work is done and `hadoop/test` is green (201 tests). Full `sbt check` is NOT green, and `markTestRun` did not run. Three integrationTests specs fail because they assert the old behaviour that E1 changes by design. Four entityResolution specs also fail, which are the parallel agent's in-progress work.
OWNER: hadoop-engineer
WORK ORDER: Phase 05, Part A, wave A2: E1 (J03 dblpname), E5 (J03 arxiv), E2 (J06 same-source skip), A3 preparation, README.

FILES CREATED
- /home/majorandres/scholarchain/modules/hadoop/scripts/run-tier-main-chain.sh
- /home/majorandres/scholarchain/modules/hadoop/src/test/scala/org/scholarchain/hadoop/Phase5HadoopSpec.scala (14 tests)

FILES MODIFIED (Write/Edit only; `sbt hadoop/scalafmt` also reformatted hadoop files)
- main: ExactIdentifierJobs.scala (J03), CandidateJoinJob.scala (J06), Params.scala, HadoopRecords.scala (`BlockMember.source`), BlockingJobs.scala (J05 fills `source`), Plumbing.scala (counters), dblp/DblpMapping.scala (non-person details keep names), SourceNormalizers.scala (OpenAlex `ids.arxiv` to a WorkLink)
- tests: BlockingSpec.scala, ExactIdentifierSpec.scala, SnapshotLabelsSpec.scala
- scripts: run-tier-chain.sh, run-local-chain.sh (J03 now gets `--non-person-homepages` and `--work-links`)
- README.md

COMMANDS RUN
- `sbt hadoop/scalafmt hadoop/Test/scalafmt hadoop/test`
- `sbt "hadoop/testOnly *Phase5HadoopSpec"` on mutated code (see Test results)
- `bash -n` on the three scripts
- tier-small chain via `run-tier-chain.sh` (see Counters)
- `sbt check`
- read-only zcat, grep, awk and bzcat on outputs
- No shell writes to any source file.
- Guard events, all false positives, none worked around:
  - W4 on a `$L` shell variable
  - K2 on a quoted `set` inside a grep pattern
  - X1 on `$L` in a loop
  - I also ran two no-op `python3` one-liners that wrote nothing.

TEST RESULTS
- `hadoop/test`: Passed 201, Failed 0 (187 before; +14 in Phase5HadoopSpec and SnapshotLabelsSpec).
- Final `sbt check`:
  - core 172 passed, keys 57 passed, hadoop 201 passed.
  - entityResolution: 6 of 115 failed (`PolicySpec`, `ResolveSpec`, `ClustererSpec`, `adjudication.AdjudicationSpec`). These are in entity-resolution-engineer's in-progress files; I did not touch them.
  - integrationTests: 3 of 130 failed. These are in test-engineer's tests, and my E1 behaviour change causes them:
    - `DuplicateIdentifierSpec` ADV-4.11 (tests/adversarial/DuplicateIdentifierSpec.scala:344) asserts that mentions without IDs are not indexed. Under E1 they get `dblpname` keys.
    - `CommonNamesSpec` ADV-5.06 (tests/adversarial/CommonNamesSpec.scala:108) expects 3 index entries; it now gets 415 because J03 runs without `--non-person-homepages`.
    - `SpilledCollapseSpec` ADV-10.02 (tests/adversarial/SpilledCollapseSpec.scala:220) fails on `EXACT_GROUP_MEMBERS_COLLAPSED >= scenarios`. All four mentions of a scenario share one exact name, so the `dblpname` groups now link the no-ID partner and change the collapse. The fixture needs names that block together but differ as exact dblp names, for example a four-digit suffix on some mentions.
- Failure before the change (mutation check): I disabled the same-source condition, the non-person exclusion and the arXiv-DOI branch with `false &&` and ran Phase5HadoopSpec. 7 of 13 tests failed. Restored; `grep -c "false &&"` is 0 in both files and everything recompiled.
- Old tests I changed on purpose:
  - BlockingSpec: DBLP-only J06 tests now pass `skipSameSourcePairs = Some(false)`.
  - ExactIdentifierSpec: expects 15 exact-match groups (12 + 3 `dblpname`) and allows the namespaces `dblpname` and `arxiv`.

VALIDATION RESULTS
- The P4-3 label test is green. I added a test for run-tier-main-chain.sh: its command lines carry exactly {dblp.xml.2026-11-01, openalex-api.tier-main.v1, crossref-api.tier-main.v1, orcid-public-api-v3.0.tier-main.v1}, all in the manifest.
- Multi-member gzip J02 test (dataset risk 5): a 3-member gzip of 5 OpenAlex lines gave 5 records read and 5 works emitted. Hadoop reads multi-member gzip in full.

ASSUMPTIONS AND CHOICES
- **arXiv DOI form (your question):** I treat `10.48550/arXiv.<id>` as the same identifier as arXiv `<id>`. J03 indexes it as `arxiv:<id>` and keeps `doi:` too. Consequence: a preprint (arXiv DOI) and a published version (publisher DOI) sharing one arXiv ID have disjoint DOI sets. J04 reports an `exact-conflicts` group with `conflictNamespaces=["doi"]`, not a match. Two DBLP works with one arXiv ID likewise conflict in `dblp`. Please confirm this is wanted.
- Non-person names: J01's `non-person-homepages/` details did not carry the page's author names, so I now write them into the details field `author`. This adds a field to `source-record-details/` for non-person pages only.
- J03 needs `--non-person-homepages` on the command line when `--mentions` or `--researchers` is given; the directory may be empty. `--work-links` is optional.
- `BlockMember` gained `source: String = ""`. An empty value means unknown and is never skipped.
- arXiv sources:
  - DBLP `<ee>` and `<url>` links, read from J01 `work-links/`.
  - A WorkLink of type `arxiv`, which J02 writes from OpenAlex `ids.arxiv` when present.
  - The arXiv DOI form.
- Core normalizes all of them and rejects go to `invalid_identifier`.

RISKS
1. **10.3% of DBLP mentions get no dblp identity.** On tier-small, 29,004 of 281,190 mentions have a name equal to a disambiguation page's unsuffixed name, for example "Pin-Yu Chen" or "Yang Liu" (11,475 distinct names). E1 leaves them out. With E2, no DBLP-DBLP pair is ever scored, so within DBLP they stay unresolved and can only match cross-source. That is exactly the set of the most ambiguous names. The human should know this.
2. **No arXiv data expected at tier-main.** The DBLP tier-main bz2 has 0 `<ee>` arXiv links and 0 10.48550 DOIs, and tier-small has 0 too. The A0 fetch selects no OpenAlex `ids`. So `arxiv` is tested but will occur nowhere in the tier-main run.
3. tier-small DBLP-only: E2 removes every candidate (0 left), as expected, because all pairs are DBLP-DBLP.
4. Three integrationTests specs fail (see Test results) until test-engineer updates them.
5. The 532 `dblpname` conflict groups are all ORCID clashes inside a group (a mention's ORCID attribute against another mention's or the homepage's). They are real data inconsistencies and are never merged.

MANUAL ACTION REQUIRED: none for the human now.

BLOCKED-ON OWNER: test-engineer (tests/adversarial/DuplicateIdentifierSpec ADV-4.11, CommonNamesSpec ADV-5.06, SpilledCollapseSpec ADV-10.02); entity-resolution-engineer (4 failing specs listed above).
BLOCKED-ON EVIDENCE: the `sbt check` log at /tmp/claude-1001/-home-majorandres-scholarchain/b9dd18bd-c936-4158-8e31-8ef815356e38/scratchpad/check.log. The assertion lines are quoted above.
NEXT GATE: test-engineer fixes the three specs, entity-resolution-engineer finishes its specs, then a rerun of `sbt check` (hadoop is already green). A3 starts after the fetch receipt exists.

JOB GRAPH (A2 changes only)
- J01 non-person-homepages details now carry the field `author`.
- J02 OpenAlex also writes `work-links/` (type `arxiv`) when `ids.arxiv` is present.
- J03 mappers: `WorkIndexMapper` (arxiv keys from the link side table and from 10.48550 DOIs); `MentionIndexMapper` and `ResearcherIndexMapper` (`dblpname`, DBLP records only, with the non-person name side table). Map key `<identifier>\u0000<kind>\u0000<entityId>`, value `IdentifierIndexEntry`; the reducer is unchanged. Side tables are read in `setup`, bounded by `hadoop.maxSideTableEntries`, and read-only afterwards.
- J04 unchanged; it now also sees `dblpname` and `arxiv` groups.
- J05 stamps `BlockMember.source`.
- J06 skips same-source pairs before features, with a new counter and `--skip-same-source-pairs true|false`.

COUNTERS
New counters:
- J03: `DBLPNAME_MENTION_KEYS`, `DBLPNAME_HOMEPAGE_KEYS`, `DBLPNAME_EXCLUDED_MENTION_NAMES`, `DBLPNAME_EXCLUDED_HOMEPAGE_NAMES`, `ARXIV_KEYS_FROM_LINKS`, `ARXIV_KEYS_FROM_DOIS`; maxima `NON_PERSON_NAMES_LOADED` and `ARXIV_LINK_WORKS_LOADED`; reject reason `non_person_name`.
- J06: `SAME_SOURCE_PAIRS_SKIPPED`.

Observed on tier-small (run `p5small2`, run ID `sc-run:v1:` plus 64 fives, DBLP only, 2 reducers):

| Job | Wall seconds |
|---|---|
| J01 | 71 |
| J03 | 46 |
| J04 | 44 |
| J07 | 38 |
| J08 | 57 |
| J05 | 51 |
| J06 | 14 |
| J09 | 135 |
| Total | 456 |

- **J01:** works 56,345; mentions 281,190; researchers 115,340; non-person homepages 11,371 (11,354 disambiguation, 5 group, 12 noshow); work links 171,329.
- **J03:**
  - input records 452,875; index entries 702,881.
  - `DBLPNAME_MENTION_KEYS` 252,186; `DBLPNAME_HOMEPAGE_KEYS` 125,192.
  - `DBLPNAME_EXCLUDED_MENTION_NAMES` 29,004; `DBLPNAME_EXCLUDED_HOMEPAGE_NAMES` 0; rejects `non_person_name` 29,004.
  - `NON_PERSON_NAMES_LOADED` max 13,230; `ARXIV_LINK_WORKS_LOADED` max 0; no arXiv counters.
  - 252,186 + 29,004 = 281,190, so every mention is either indexed or counted.
- **J04:** `EXACT_MATCH_GROUPS` 140,383; `EXACT_CONFLICT_GROUPS` 532; `EXACT_TRUNCATED_GROUPS` 0; `UNMATCHED_KEYS` 260,239; `LARGEST_GROUP_SIZE` 120.
  - Matches: 115,777 `dblpname` and 24,606 `orcid`.
  - Conflicts: 532, all `dblpname` with `conflictNamespaces=["orcid"]`.
- **dblpname measurement for the cap risk (E1):**
  - 116,309 `dblpname` groups: 115,777 matches plus 532 conflicts.
  - Size histogram by power-of-two upper bound: <=2: 72,634; <=4: 28,874; <=8: 10,410; <=16: 3,281; <=32: 918; <=64: 178; <=128: 14. Exact counts for size 2: 72,634, size 3: 19,852, size 4: 8,877.
  - Largest group: 120 members ("Yu Qiao 0001"), well under the cap of 1000.
  - Truncated: 0. Conflicts: 532.
  - So there is no cap risk at tier-small: the largest prolific author has 120 members against a cap of 999. The cap semantics are unchanged and no decision is needed. At tier-main (about 1.5 times larger by work count) the margin is still more than 6 times.
- **J05:** blocks 10,253; `EXACT_GROUP_MEMBERS_COLLAPSED` 125,075; `OVERSIZE_BLOCKS` 9, all re-keyed; `LARGEST_BLOCK_BEFORE_REKEY` 2,100; `LARGEST_BLOCK_AFTER_REKEY` 902; `LARGEST_OVERSIZE_BLOCK` 0.
- **J06:** `SAME_SOURCE_PAIRS_SKIPPED` 8,385,237; `SAME_WORK_PAIRS_SKIPPED` 725; candidates 0 (all pairs DBLP-DBLP).
- Largest team and pair expansion: not extracted for this run.

OUTPUT PATHS
- tier-small run: /home/majorandres/scholarchain/modules/hadoop/target/tier-chain/run-p5small2/<job>/snapshot=dblp.xml.2026-11-01/run=sc-run-v1-5555555555555555555555555555555555555555555555555555555555555555/. A first launch `run-p5small` failed at J01 on a relative input path and wrote nothing.
- Job log: /tmp/claude-1001/-home-majorandres-scholarchain/b9dd18bd-c936-4158-8e31-8ef815356e38/scratchpad/p5small2.log
- New J03 reject directory: `rejects/non_person_name/`.

EXACT A3 COMMAND LINE (not run; run it in the background after the fetch receipt exists)
```
cd /home/majorandres/scholarchain && CEILING_SECONDS=14400 bash modules/hadoop/scripts/run-tier-main-chain.sh LABEL RUNHEX64 > <log file> 2>&1
```
- LABEL is the run name, for example `a3`.
- RUNHEX64 is 64 hex digits and needs a new, unused value.
- The script wraps each job in `timeout` against the 4-hour ceiling and exits 3 when it is used up. It exits 2 if any of the four input files is missing.
- Inputs: `datasets/raw/dblp/2026-11-01/subsets/tier-main/dblp-tier-main.xml.bz2`, and the three fetched gzip files with their E4 labels.
- Output: modules/hadoop/target/tier-main-chain/run-LABEL/.
- Options: `SKIP_SAME_SOURCE_PAIRS=false` turns the skip off for a comparison run.
