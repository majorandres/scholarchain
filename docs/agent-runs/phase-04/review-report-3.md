STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 04 repair-02 follow-up (repair-02-prompt.md, "Follow-up: fresh review by code-reviewer"). This is a fresh read-only review of the whole Phase 4 change (working tree against HEAD 45d7747), checked against prompt.md (H1 to H11 and the gate checklist), decisions.md (P4-1 to P4-30), CLAUDE.md and docs/agents.md.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool). I used only Read, Grep and Glob. I read no raw dump or tier file. I read the three small J05 files `_task-stats/round=0{0,1,2}/job-summary.json` under modules/hadoop/target/tier-chain/run-F1/.
TEST RESULTS: reported, not observed. These come from logs/repair-02-validation.log:
- `sbt check` exit=0: core 149 (two runs), entityResolutionKeys 54, hadoop 184, integrationTests 130, 0 failed, and "Test marker updated after 9 passing test tasks" (lines 422-427).
- validate_manifest.py: "OK: manifest valid".
- test_validate_manifest.py and test_make_dblp_subsets.py: PASS.
- The `.pyc` find printed nothing.
- The D1 mutation runs M1 to M3 and the Wave B before-fix failures are reported by the agents. I did not observe them.
VALIDATION RESULTS:
- review-report-2 findings 1 to 10: all CLOSED.
- P4-21 to P4-28: all CLOSED. P4-28 is closed as scoped (tier-small only).
- review-report.md findings 1 to 4, and P4-1 to P4-4: still CLOSED.
- Stable-ID formulas are unchanged. Every wire or contract change made in repair-02 traces to a ratified decision.
- New findings: 0 CRITICAL, 0 MAJOR, 1 MINOR, 5 NIT.
ASSUMPTIONS:
- The archived patches and logs are unaltered.
- diff-*-repair-02.patch is complete for repair-02 against the pre-Wave-A snapshot.
- The tier job-summary files belong to run F1, as their runId shows.
RISKS:
- **Collapse-buffer overflow at the last level.** It lists members of complete exact groups in `oversize-blocks/`, so P4-9 makes them UNRESOLVED, even when the non-collapsed count is within the cap. P4-21 allows this mechanism by name, and README:190 describes it. Known limits (README:411-416) does not spell out this recall cost.
- **tier-small is a single year (2024), so the year level does not split.** Round 01 reproduced the 9 spilled level-0 blocks under two year keys (18 blocks, same sizes, max 2,100). That doubled the pending copies, which round 02 then removes as DUPLICATE_MEMBERS. This is not a defect. It is a cost input for Phase 5 (P4-28), and the key scheme is entity-resolution-engineer's.
- **P4-22 is not exercised at scale.** In tier-small, J04 wrote no `exact-truncated/`, `exact-conflicts/` or `oversize-groups/` (largest group 76). So the D2 report's guess that P4-22 added candidates is wrong for this run. The +22,678 candidates can only come from P4-21 or other changes.
- **Rule drift.** `HadoopSettings.fromEnv` repeats core's `hadoop` rules by hand (Params.scala:154-196). It is documented, and UnitSpec ties the two.
- **Sample regeneration.** dblp_real_sample.xml can no longer be regenerated with extract_dblp_real_sample.py. The manifest provenance records the manual addition.
- **Disambiguation count.** NON_PERSON_HOMEPAGES_DISAMBIGUATION = 11,354, against the human's 11,353. The job's total (115,340 + 11,371 = 126,711) matches the tier's homepage count, so the job count looks internally consistent.
MANUAL ACTION REQUIRED:
- Human: confirm hadoop-engineer's P4-24 assumption 1. Non-person details are written to both `source-record-details/` and `non-person-homepages/` (Bundles.scala:208-215). This is a defensible reading of P4-24 and loses no data.
- Human: keep `.claude/settings.local.json.bak` out of the commit (P4-30). It is still untracked (validation log:558).
- Human: the EMR run (H8) is still a pending gate item.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: the human gate. The MINOR and the NITs can go to hadoop-engineer, test-engineer and domain-engineer in Phase 5 housekeeping, or before the commit if the human prefers.

VERDICT: APPROVE

## 1. review-report-2 findings 1 to 10

| # | Status | Evidence |
|---|---|---|
| 1 | CLOSED | BlockingJobs.scala:497-522. Once a block is spilling, every later member is spilled (:499). On the spill the whole buffer, collapsed members included, goes to `spill` (:519). The collapse counter counts only final drops (:533). CollapseSpillSpec:125-149 is the cap-2 example m1, x, y, m2, u, and the {m2, u} block forms at level 1. SpilledCollapseSpec ADV-10.01 and 10.03 are at :145 and :174. Mutation M3 made both fail (D1 report, reported). |
| 2 | CLOSED | `oversize-groups/` is read into `neverDropped` (BlockingJobs.scala:162-169). The README rule is at README:55-59. ADV-9.04 (ExactTruncationChainSpec:171-222) requires both a listed member at risk and an evicted member at risk, and it checks the exact collapse count. M1 and M2 each made it fail (D1, reported). |
| 3 | CLOSED | SnapshotLabels.scala:41-60 refuses one label, `--snapshot-dblp`, or no label when there is more than one input. drive checks first (DblpExtractJob.scala:249). See NIT 6 for a glob or directory input. |
| 4 | CLOSED | SnapshotLabelsSpec:38-64 reads only `"hadoop/Test/runMain…` and `step …` lines and asserts exact set equality (:77-78). The mutation test is at :87-113. |
| 5 | CLOSED | Grep finds `BlockGroupingComparator` nowhere outside docs. README:194 names `NaturalKeyGroupingComparator`. |
| 6 | CLOSED | README:296-309 lists run-tier-chain.sh. SnapshotLabelsSpec:75,78 and :115-125 cover it. |
| 7 | CLOSED | `requireLabels` is gone from modules and tests (Grep: no match). Params.scala diff at patch lines 579-598, AdvSupport diff at test-patch lines 5-34. |
| 8a | CLOSED (see MINOR 1) | `TaskStats.clear` (TaskStats.scala:96-100) is called from `Jobs.run` (Plumbing.scala:432). The test is CollapseSpillSpec:315-342. |
| 8b | CLOSED | Configuration.scala:439-444 adds the core rule, and the case-class defaults are removed (:111-121). Params.scala:188-195 adds the same rule to `fromEnv`. Tests: ConfigSpec in diff-core-repair-02.patch:146-203. |
| 9 | CLOSED by P4-30 | The file is still untracked and must stay out of the commit. |
| 10 | CLOSED by P4-25 | Scaladoc at Records.scala, core patch lines 55-72. New frozen example MatchDecisionWork.json. Mixed-kind rejection is tested at WireContractSpec, patch lines 244-257. |

## 2. P4-21 to P4-28

| Decision | Status | Evidence |
|---|---|---|
| P4-21 | CLOSED | See finding 1 above. At the final level, `spill` writes `oversize-blocks/` for every buffered entry, collapsed ones included (BlockingJobs.scala:466-481, :519). The bounded buffer is the "(entry, collapsed)" buffer, with spill when `blocked > cap \|\| collapsed > cap` (:516). The mechanism is documented at README:190. |
| P4-22 | CLOSED | See finding 2 above. |
| P4-23 | CLOSED | See findings 3 and 4 above. Both test call sites (DuplicateIdentifierSpec, MalformedXmlSpec ADV-1.21) now pass labels per input. |
| P4-24 | CLOSED | DblpMapping.scala:99-140: any non-blank `publtype` gives details only. Bundles.scala:211-215 writes `non-person-homepages/` and the counters. Counters are bounded through the OTHER bucket (Plumbing.scala:42-53). DblpExtractJobSpec has the "P4-24" tests (patch lines 1441-1527). Tier: NON_PERSON_HOMEPAGES 11,371 (log-tier-small.txt:21-24). |
| P4-25 | CLOSED | See finding 10 above. |
| P4-26 | CLOSED | Items 5 to 8 are as in findings 5 to 8 above. |
| P4-27 | CLOSED | The tier-small chain ran J01 to J09 to completion: J09 SUCCEEDED (log-tier-small.txt:208), exit 0, total 4,581 s. Wall times are reported, not verified. |
| P4-28 | CLOSED as scoped | The histograms are in `_task-stats/` and job-summary.json (TaskStats.scala:185-189), and the candidate count is recorded. Only tier-small was run, which is what repair-02-prompt asked for. tier-main and tier-large have no histograms yet. |

Checks of P4-24 against hadoop-engineer's assumptions:
- **Assumption 1** (details written to both directories): flagged for the human above. It is not a defect.
- **Assumption 3** (no `homepages/` prefix check): P4-24 is still met. A www or person record whose key is outside `homepages/` fails core's researcher-ID rule (StableIds.scala:371-374, 385-386). It becomes the reject `invalid_key` (DblpMapping.scala:314-316, DblpExtractJob.scala:136-140), not a CanonicalResearcher. However, README:116 says the opposite (NIT 2).

## 3. Recheck of review-report.md findings 1 to 4 and P4-1 to P4-4

- **Finding 1 and P4-1: CLOSED.** J04's directory order is unchanged: conflicts first, then truncated, then matches (ExactIdentifierJobs.scala:392-400). J05 never collapses a member of a truncated or conflict group, listed or evicted (BlockingJobs.scala:155-169, :503).
- **Finding 2 and P4-2: CLOSED.** J05 takes the J04 root and reads all four directories itself. The mappers exclude nothing (BlockingJobs.scala:251-324). The collapse is now final only in a block that ends within the cap (P4-21).
- **Finding 3 and P4-3: CLOSED.** J01 and J02 fail closed, with labels per input. NIT 6 records a residual operator path.
- **Finding 4 and P4-4: CLOSED.** The tier cut is unchanged, and tier homepages = 126,711 (115,340 researchers + 11,371 non-person). P4-24 now classifies the non-person homepages.

## 4. Stable IDs and wire changes

- **Stable-ID formulas are unchanged.** diff-core-repair-02.patch touches only Configuration.scala, scaladoc in Records.scala, test files and one new wire example. Hashing.scala and StableIds.scala are not in it. The earlier review established that their Phase 4 changes are additions only.
- **Repair-02 changes, each traced to a decision:**
  - `HadoopConfig` has no default arguments and gains the look-behind > markup rule. This is a configuration contract, not a wire change; HOCON keys are unchanged (P4-26 8b).
  - New example MatchDecisionWork.json (P4-25).
  - New J01 output `non-person-homepages/`, using core's unchanged SourceRecordDetails. J01 no longer emits CanonicalResearcher for homepages with a `publtype`. New counters NON_PERSON_HOMEPAGES_* (P4-24).
  - Hadoop-local:
    - `TaskStatsRow.histograms` (defaulted, so old rows still parse);
    - `histograms` in job-summary.json;
    - `JobResult.histograms` (P4-28);
    - `JobParams.requireLabels` removed (P4-26 item 7).
  - Semantic changes under P4-21:
    - EXACT_GROUP_MEMBERS_COLLAPSED counts final drops only;
    - OVERSIZE_BLOCKS also counts a collapse-buffer overflow;
    - `oversize-block-summaries.blockSize` counts arrived members, collapsed ones included;
    - `oversize-blocks/` lists collapsed members.
- **No unratified wire change found.**

## 5. Specific questions

- **J05 reducer rewrite:**
  - **Memory:** the buffer holds at most cap blocked plus cap collapsed plus 1 entries, because spill fires at blocked > cap or collapsed > cap (BlockingJobs.scala:516). README:190's "2 x cap + 2" is a loose but true bound. `seen` is bounded by trackLimit.
  - **Re-key:** the whole buffer is spilled (:519), and every later member is spilled (:499), so collapsed members are re-keyed. The collapse restarts per reduce call at the finer level (CollapseSpillSpec:151-176).
  - **Counters:**
    - EXACT_GROUP_MEMBERS_COLLAPSED is counted only when the block did not spill (:533).
    - OVERSIZE_BLOCKS counts every spill, including a collapse overflow (:518).
    - LARGEST_OVERSIZE_BLOCK is set only when the block wrote members to `oversize-blocks/` (:536-539).
  - **Final level:** every member, collapsed ones included, is listed in `oversize-blocks/` (:466-481).
- **D2 observations:** the counters and histograms are internally consistent in every round (from the three job-summary.json files).
  - **Round 00:** histogram totals 110,581 = singleton blocks 89,358 + blocks 21,214 + 9 oversize summaries, for both histograms. Members: 206,612 blocked + 89,358 singletons + 13,684 re-keyed + 27,881 collapsed = 337,535 input, with one key per member.
  - **Round 01:** all 13,684 members emit 2 year keys, giving 18 blocks. All 18 spill, with LARGEST_GROUP_SIZE 2,100, so "up to 4096" is only the bucket bound. Members re-keyed: 27,368. Duplicates: 0.
  - **Round 02:**
    - Each member arrives as 2 pending copies with 2 level-2 keys each. That gives 54,736 key emissions, 27,368 distinct arrivals and 27,368 duplicates. DUPLICATE_MEMBERS equals INPUT only because there are 2 copies and 2 keys.
    - Arrivals: 24,744 blocked + 1,406 singletons + 1,218 collapsed = 27,368.
    - Histogram total 3,182 = 1,406 + 1,776.
  - **LARGEST_OVERSIZE_BLOCK = 0:** consistent, because no member was written to `oversize-blocks/` (OVERSIZE_MEMBERS and OVERSIZE_FINAL_BLOCKS are absent). The README does not define the counter (NIT 3).
- **Tests and mutations:** the new tests fail on broken behaviour, except ADV-10.02 (NIT 4).
  - CollapseSpillSpec: before-fix failures reported in Wave B.
  - SpilledCollapseSpec: M3 failure reported.
  - ADV-9.04: M1 and M2 failures reported.
  - SnapshotLabelsSpec: label-mutation failure reported, plus an in-test mutation.
- **Ownership:** each repair-02 patch stays inside its author's paths:
  - core: modules/core/**;
  - dataset: datasets/**;
  - hadoop: modules/hadoop/** (scripts unchanged);
  - tests: tests/**.
  No constitutional file changed (git status, validation log:538-585). test-engineer's attempted Edit of BlockingJobs.scala was refused by the guard (W1) and wrote nothing. The orchestrator recorded it as its own routing error. No tool fence or floor invariant was weakened.
- **P4-29:** every reported file change went through Write or Edit. The other disclosed shell commands are acceptable:
  - scalafmt rewrites, a class accepted by P4-16;
  - two no-op heredoc commands that wrote no file (Wave B);
  - a `cp` of BlockingJobs.scala into the scratchpad, with Edit mutations checked by `cmp` (D1);
  - `rm -rf` of run directories under target/ (D2).

  The diffs match the reported files. I cannot rule out unreported shell writes.

FINDINGS (ranked, most severe first)

| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MINOR | modules/hadoop/src/main/scala/org/scholarchain/hadoop/Plumbing.scala:430-433; TaskStats.scala:96-100 | Rerun `run-tier-chain.sh F1 ffff…ff <tier>` with the same run ID while run-F1 outputs exist. `TaskStats.clear` deletes `j01-dblp-extract/snapshot=…/_task-stats/run=sc-run-v1-ffff…/` (its rows and job-summary.json). Only then does `waitForCompletion` reach Hadoop's output-spec check, which throws FileAlreadyExistsException. J05 behaves the same way (`run=<r>/_task-stats/round=NN/`). | A completed run loses its job summary (counters, maxima, histograms), which is the evidence D2 used, while its data output survives. P4-26 8a meant "clear before writing", not "clear before a run that will be refused". | hadoop-engineer | Traced in code: no existence check before `clear`, and `setOutput` only sets the path (Plumbing.scala:420-424). Fix: clear only when the output path does not exist, or after `checkOutputSpecs`. |
| 2 | NIT | modules/hadoop/README.md:116 | The README says (a) tier-small has 11,353 disambiguation pages, but the run counted 11,354 (log-tier-small.txt:22). It says (b) "A homepage without a publtype stays a researcher, whatever its key prefix". | (b) is false. A www or person key outside `homepages/` fails `researcherIdFromExternal` (StableIds.scala:374, 385-386) and becomes the reject `invalid_key` (DblpMapping.scala:314-316, DblpExtractJob.scala:136-140). The code meets P4-24, but the README states the opposite, and no hadoop test pins this behaviour. | hadoop-engineer | Verified in code. |
| 3 | NIT | BlockingJobs.scala:353-354 and :359; :721-722; DblpExtractJob.scala:176-178; README:197 | Stale or incomplete docs: the reducer scaladoc says "buffers at most maxBlockSize + 1 members", which contradicts :378-380 and the code. The `drive` scaladoc omits `oversize-groups/`. J01's scaladoc output list omits `non-person-homepages/`. LARGEST_OVERSIZE_BLOCK is not defined anywhere, so D2 had to ask why it is 0 when OVERSIZE_BLOCKS is 27. | Documentation drift. | hadoop-engineer | Verified. |
| 4 | NIT | tests/adversarial/SpilledCollapseSpec.scala (ADV-10.02, about :163-172) | ADV-10.02's title says "the exact pair is still collapsed at the finer level". But p and q are in different year buckets, and at cap 2 the level-0 block always spills, so "no block holds p and q" holds even with collapse disabled. | A test that passes on broken behaviour. Finer-level re-collapse is covered at module level (CollapseSpillSpec:151-176). | test-engineer | Traced against the fixture and the reducer. |
| 5 | NIT | modules/core/src/main/scala/org/scholarchain/core/Configuration.scala:105-109 | The new "no default argument values" paragraph sits inside the field list, so the maxSideTableEntries and skipSameWorkPairs bullets come after it. | Garbled scaladoc. | domain-engineer | Verified. |
| 6 | NIT | DblpExtractJob.scala:185-190 and :213-215; SnapshotLabels.scala:52-59 | `--input 'datasets/samples/dblp/*.xml' --snapshot-dblp dblp-real-sample.2026-11-11`, or a directory holding both samples, is one `--input`. P4-23 accepts it, and every expanded file gets one label. | The mislabel P4-3 forbids is still reachable by operator choice. The literal wording of P4-23 does allow it. | hadoop-engineer (the human decides between documenting it and refusing a single label for a multi-file glob) | Verified in code. |

FINDINGS BY OWNER
- hadoop-engineer: 1, 2, 3, 6
- test-engineer: 4
- domain-engineer: 5
- human: the P4-24 assumption 1 confirmation, `.claude/settings.local.json.bak` (P4-30), the EMR gate (H8), and the decision behind NIT 6

Checked against code, logs or files:
- the J05 reducer, ExactGroupTable, SnapshotLabels, DblpMapping, the Bundles reducer, TaskStats and Plumbing;
- the core, dataset, hadoop and tests repair-02 patches;
- the README J04, J05, J01, Running, Configuration and Known-limits sections;
- SnapshotLabelsSpec, CollapseSpillSpec, SpilledCollapseSpec and ExactTruncationChainSpec;
- the repair-02 validation log and the tier log;
- the three J05 round job summaries.

Not verified:
- the before-fix and mutation failures (reported only);
- wall times;
- byte identity of the two added sample records against the dump;
- the cause of the +22,678 candidates;
- EMR behaviour.

Key files:
- /home/majorandres/scholarchain/modules/hadoop/src/main/scala/org/scholarchain/hadoop/BlockingJobs.scala
- /home/majorandres/scholarchain/modules/hadoop/src/main/scala/org/scholarchain/hadoop/Plumbing.scala
- /home/majorandres/scholarchain/modules/hadoop/src/main/scala/org/scholarchain/hadoop/TaskStats.scala
- /home/majorandres/scholarchain/modules/hadoop/src/main/scala/org/scholarchain/hadoop/dblp/DblpMapping.scala
- /home/majorandres/scholarchain/modules/hadoop/src/main/scala/org/scholarchain/hadoop/SnapshotLabels.scala
- /home/majorandres/scholarchain/modules/hadoop/README.md
- /home/majorandres/scholarchain/tests/adversarial/SpilledCollapseSpec.scala
- /home/majorandres/scholarchain/tests/adversarial/ExactTruncationChainSpec.scala
- /home/majorandres/scholarchain/modules/core/src/main/scala/org/scholarchain/core/Configuration.scala
- /home/majorandres/scholarchain/docs/agent-runs/phase-04/logs/repair-02-validation.log
