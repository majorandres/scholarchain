STATUS: COMPLETE
OWNER: test-engineer
WORK ORDER: Phase 04 repair-01, Wave C (P4-13 item 12; P4-3 explicit J01 labels; whole adversarial and integration suite against the repaired jobs; `sbt check`). Written only under /home/majorandres/scholarchain/tests/**.

FILES CREATED:
- /home/majorandres/scholarchain/tests/adversarial/ExactTruncationChainSpec.scala (new, 5 tests, ADV-9.01 to ADV-9.05)

FILES MODIFIED:
- /home/majorandres/scholarchain/tests/adversarial/AdvSupport.scala
- /home/majorandres/scholarchain/tests/adversarial/UnicodeEntitySpec.scala
- /home/majorandres/scholarchain/tests/integration/PipelineDeterminismSpec.scala
- No production source or module test was touched. Untracked `tests/target/**` is sbt output.

COMMANDS RUN (observed):
- `sbt "integrationTests/testOnly ...PipelineDeterminismSpec"`, run with HashCarrying emptied, as the evidence run for item 12.
- `sbt "integrationTests/testOnly ...ExactTruncationChainSpec ...PipelineDeterminismSpec"`: 16 passed, 0 failed.
- `sbt integrationTests/scalafmt integrationTests/Test/scalafmt`: reformatted 3 of my files.
- `sbt check`:
  - One run was killed by my own `timeout 598` wrapper (not a test failure) and is discarded.
  - The second run, with no timeout, ended rc=0 with "[success] Total time: 359 s".
  - Another sbt-launch process (PID 596330, not mine) was running at the same time. It did not affect the result.

TEST RESULTS (final `sbt check`, nothing edited after it):
- core: 145 passed, 0 failed (Scala 3). 145 passed, 0 failed (Scala 2.12).
- entityResolutionKeys: 54 passed, 0 failed.
- hadoop: 166 passed, 0 failed.
- integrationTests: 126 passed, 0 failed, 0 skipped. This was 121 before, plus the 5 new tests.
- The 0-test projects (the other aggregated modules) each reported "Passed: Total 0".
- Counts come from the "Passed: Total" lines. I did not see any "Failed: Total" line.

## Task 1: P4-13 item 12 (PipelineDeterminismSpec HashCarrying)
Method: I emptied the exclusion set and ran the spec. Result: 11 tests, 10 passed, 1 failed.
- Included now (compared in ADV-8.02 across run IDs, and in ADV-8.04 across reducer count and order):
  - `j01/rejects/conflicting_record`
  - `j01/rejects/duplicate_record`
  - `j02/rejects/conflicting_record`
  - `j02/rejects/duplicate_record` (where J02 produced them)
  - All `j01/rejects/*` directories were already compared, because only those two were ever excluded.
  - Evidence: these directories were equal in every comparison. The content hash no longer includes the run ID.
- `j08/team-stats` is now included in ADV-8.02. It is equal across two run IDs, and the old "Hadoop local task ID" reason no longer holds. The `sourceRecordId` is now `team-stats:part-r-00000.gz@0`. ADV-8.09 and ADV-8.10 stay green.
- Kept out of ADV-8.04 only: `j08/team-stats`. The real current reason is now in the code comment. J08 writes one row per map task, which is one per J07 part file, so the number of rows and the per-row totals follow the reducer count.
  - Observed failing comparison (reducers 2 versus 3):
    - 2 rows (teams 21 and 26, `part-r-00000` and `part-r-00001`).
    - 3 rows (teams 19, 13 and 15, `part-r-00000` to `part-r-00002`).
    - Example: `"pairsEmitted":89` in one run against `121` and `23` in the other.
  - Totals and maxima across reducer counts remain covered by ADV-8.11.
- Code: `HashCarrying` is removed. `ReducerCountDependent = Set("j08/team-stats")` is applied only when `outputs(.., acrossReducerCounts = true)`.
- I added assertions to ADV-8.02 and ADV-8.04 that the conflict and duplicate reject directories and `j08/team-stats` are present and non-empty. This stops a silent skip.

## Task 2: P4-3 explicit labels (no fallback needed from tests/**)
- AdvSupport now defines these constants:
  - `DblpFixtureLabel = "dblp-adversarial-fixture.test"` (the test label for synthetic fixtures).
  - `DblpRealSampleLabel = "dblp-real-sample.2026-11-11"` (manifest label, verbatim).
  - `DblpSyntheticSampleLabel = "dblp-synthetic-sample.2026-11-11"` (manifest label, verbatim).
- `AdvSupport.params` now:
  - Passes `"dblp" -> DblpFixtureLabel`.
  - Sets `.copy(requireLabels = true)`, as the command line does, so a missing J01 or J02 label would be refused. Every `params(...)` caller in tests/** therefore supplies a label.
- The J02 source labels were `openalex.sample.2026-11-11` and similar. They are now the manifest labels `openalex-api.2026-11-11`, `crossref-api.2026-11-11` and `orcid-public-api-v3.0.2026-11-11`.
- Explicit per-input `inputLabels` are passed at these calls:
  - The `AdvSupport.chain` helper (`DblpFixtureLabel` for each input).
  - The PipelineDeterminismSpec chain, with the real sample, synthetic sample and adversarial file each on its own label (labels follow the reversed input order in run c).
  - ADV-8.08.
  - The new ExactTruncationChainSpec.
- Other direct J01 calls in tests/** take the label from `params`. `requireLabels=true` makes any call without a label fail, so hadoop-engineer can remove the `requireLabels=false` fallback.
- Changed test: UnicodeEntitySpec ADV-2.11 computed the expected mention ID from the run snapshot. A mention ID uses the snapshot label, which is now `DblpFixtureLabel`, so the test uses that. Decision: P4-3.

## Task 3: whole suite against repaired jobs
- Every existing adversarial and integration test passed against the repaired jobs. The only edits were those above.
- ADV-4.15 is unchanged and passes. It matches the human's "conflict first" answer: an over-cap group whose kept members clash goes to `exact-conflicts/` with `truncated=true`.
- No defect was found, so I am not returning BLOCKED-ON to hadoop-engineer.

New tests (ExactTruncationChainSpec, ADV-9.01 to ADV-9.05). The fixture is five works with one DOI (distinct DBLP keys) and one author, "Ann Lee", on one ORCID. The chain runs J01, J03, J04 (maxBlockSize 2), J07, then J05 with `exactRoots = J04's output root`.
- ADV-9.01 (P4-1): `exact-matches/` never holds an over-cap group, and every group in it has `truncated=false` and `members.size == memberCount`.
- ADV-9.02 (P4-1): the ORCID group is in `exact-truncated/`, with `truncated`, `memberCount` 5 and 2 members listed. The counter `EXACT_TRUNCATED_GROUPS` is at least 1.
- ADV-9.03 (P4-1, conflict first): the DOI group is in `exact-conflicts/` with `truncated=true` and `memberCount` 5. It is not in `exact-truncated/`.
- ADV-9.04 (P4-2): J05 via the J04 root gives `EXACT_GROUP_MEMBERS_COLLAPSED` = 0. All 5 mentions and all 5 works reach a block.
- ADV-9.05 (P4-1): `oversize-groups/` holds the 3 members that did not fit for each key, once each.
- These passed on first run. I did not run a mutation check, so I have not shown that each fails when its behaviour is broken. They are chain-level tests; the module specs already hold the before/after evidence.

Coverage by requirement: ADV-8.02, 8.04 and the new ADV-8.x guards cover P4-13 item 12. ADV-9.01 to 9.05 cover P4-1 and P4-2. `requireLabels=true` in `params` plus the explicit labels cover P4-3. The hadoop wave's P4-8 and P4-11 stay covered in the module tests and ADV-8.05 (green).

Exposed defects: none.

DEVIATIONS (shell writes):
- `sbt integrationTests/scalafmt integrationTests/Test/scalafmt` reformatted my own files under tests/.
- sbt wrote `tests/target/**` and the `modules/*/target/**` build output.
- sbt output was redirected to scratchpad files.
- A guard block (M1) fired once, when a command text of mine mentioned the test marker file. I did not retry or work around it. Nothing was written by that command.

ASSUMPTIONS:
- The new spec's fixture follows ADV-4.15's pattern for DOI conflicts and ORCID groups from DBLP author attributes.
- "Manifest label verbatim" for J02 sources means the `sample_snapshot_labels` values in `datasets/dataset-manifest.yaml`.

RISKS:
- Unverified: whether hadoop-engineer's `SnapshotLabelsSpec` manifest check covers the new test label. It is not a manifest label, and I did not check.
- Parallel sbt: another sbt process was alive during my runs. The final run was rc=0, so no effect was seen.

MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Wave D (hadoop-engineer chain runs with `run-local-chain.sh`). The `requireLabels=false` fallback in J01 can now be removed: tests/** no longer depends on it.
