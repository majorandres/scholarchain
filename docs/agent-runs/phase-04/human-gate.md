# Phase 04 — Human gate

- Phase: 04, raw ingestion and Hadoop MapReduce
- Reviewer: Andres Popoca
- Date: 2026-11-12
- Claude Code: 2.1.316 (native Linux install in WSL2 Ubuntu 22.04; auto-update disabled)
- Agents:
  - domain-engineer, dataset-engineer, hadoop-engineer, entity-resolution-engineer, test-engineer and build-engineer (all Sonnet 5.5);
  - code-reviewer (Opus 5.5);
  - orchestrator (Opus 5.5).
- Work order: prompt.md (spec Phase 4 text verbatim plus H1 to H11), repair-01-prompt.md and repair-02-prompt.md. The human decisions are decisions.md, P4-1 to P4-35.

## What was reviewed
- Every agent report: wave 0 to wave 3, repair-01 and repair-02, entity-resolution-engineer's wave 3 answer, and the two orchestrator notes.
- The archived diffs (`diff-*.patch`), and the validation and run logs under `logs/`.
- review-report.md: REQUEST_CHANGES, with 4 MAJOR, 5 MINOR and 5 NIT findings.
- review-report-2.md: REQUEST_CHANGES, with 1 MAJOR, 3 MINOR and 6 NIT findings.
- review-report-3.md: APPROVE, with 1 MINOR and 5 NIT findings.
- No constitutional file changed in this phase: `git diff HEAD -- .claude CLAUDE.md docs/agents.md` is empty. The only build change is build-engineer's H9 fork settings in build.sbt.

## Spec gate
| Gate item | Result | Evidence |
|---|---|---|
| At least two real MapReduce jobs execute; all nine run through the MR API | PASS | Nine jobs SUCCEEDED in the sample runs and in the tier-small run (logs/repair-02/log-tier-small.txt). |
| The DBLP parser handles record boundaries at every offset | PASS | test-engineer's offset and bzip2 multi-split cases (ADV-7.x) and DblpMarkupSpec. The look-behind caveat is in review-report.md. |
| The pair-generation fixtures pass | PASS | The 1, 2, 3, 4 (with a repeated author) and 12-author fixtures, and GiantTeamSpec. tier-small pairs 751,715 match the dataset report. |
| Counters and rejects are visible; the oversize paths ran in the low-cap fixture | PASS | Run C (team cap 5, block cap 3): OVERSIZE_PAIRS 91, OVERSIZE_BLOCKS 3, re-keyed. tier-small: 22 oversize teams and 27 re-keyed blocks. |
| A repeated run is logically equivalent | PASS | compare-AB: ALL EQUAL. compare-AC (negative control) differs. |
| The samples and outputs carry provenance | PASS | Every input has its own manifest snapshot label, and J01 and J02 refuse to run without one (P4-3, P4-23). `pending/` entries carry provenance (P4-13). |
| test-engineer's adversarial cases pass | PASS | integrationTests 130 passed. |
| The venue proposal has measured counts; the human picks; the tiers are cut after the decision | PASS | venue-proposal.md. Option D was chosen (P4-5). The three tiers were cut, and their works counts are 56,345, 101,934 and 394,713, exactly as measured. |
| code-reviewer: APPROVE | PASS | review-report-3.md |

## Repair rounds
- **Wave-level repairs during the first run:**
  - domain-engineer: wave 0 repair-01 and wave 1 repair-01;
  - hadoop-engineer: the seven defects recorded by test-engineer's expected-failure tests, plus the J05 conflict defect.
- **repair-01** (findings 1 to 14, venue choice):
  - truncated J04 groups never match;
  - J05 collapses exact groups inside each block, reading J04's root;
  - snapshot labels are required, with no fallback;
  - the tiers include their authors' homepages;
  - the limits moved into core configuration, with ToolRunner;
  - `_task-stats/` replaced the per-task counters;
  - the committed local driver;
  - the bundled DTD is byte-identical to the pinned file;
  - the three tiers were cut.
- **repair-02** (review-report-2 findings 1 to 10):
  - a collapse is final only in a block that ends within the cap (P4-21);
  - evicted group members are never dropped (P4-22);
  - one label per input (P4-23);
  - dblp disambiguation, group and noshow pages are not researchers (P4-24);
  - WORK-WORK candidates are ratified (P4-25);
  - the nits;
  - the full tier-small run.

  hadoop-engineer showed the new J05 tests catch the defects: it broke the code three ways, each new test failed, and the file was restored byte-identical.

## Real-scale run (tier-small, 2024, 56,345 works; run F1)
- **Totals:** all nine jobs SUCCEEDED in 4,581 s. J06 took 2,254 s and J09 1,979 s, on the local single-machine runner.
- **Maximums:** the largest team is 133, the largest pair expansion 8,778, the largest block 2,100 before re-keying and 992 after.
- **Counts:**

  | Measure | Count |
  |---|---:|
  | Emitted pairs | 751,715 |
  | Oversize pairs, from 22 teams | 69,106 |
  | Match candidates | 15,917,551 |
  | Exact-match groups | 24,606 |
  | Conflict or truncated groups | 0 |

- **Researchers:** 115,340, plus 11,371 non-person homepages (11,354 disambiguation, 5 group, 12 noshow). Before repair-02, all 126,711 homepages were researchers.
- **EMR run (H8):** pending for Phase 12/13, as planned. This is not a failure.

## Independent verification by the human (2026-11-12), on throwaway copies outside Claude Code
- **After the first run:** `sbt clean check` passed (core 142 on each Scala version, keys 54, hadoop 132, integrationTests 121). The manifest validation and both dataset test scripts passed.
- **After repair-01:** `sbt clean check` passed (core 145 on each Scala version, keys 54, hadoop 167, integrationTests 126). The dataset checks passed.
- **On the final tree:** `sbt clean check` passed (core 149 on each Scala version, keys 54, hadoop 184, integrationTests 130). The manifest validation and both dataset test scripts passed. The scans found no literal secrets and no email address.
- **Findings 1, 3 and 4 of review-report.md** were confirmed by reading the code before repair-01.
- **Name-only checks:**
  - a filename check found no `.env*` files (P4-17);
  - a count on the tier files found the disambiguation pages behind P4-24: 11,353 in tier-small, 14,022 in tier-main and 19,267 in tier-large. J01 counts 11,354 in tier-small. The off-by-one is not investigated, and the job's total matches the tier's homepage count.
- **No large file:** nothing over 500 KB is among the files to commit.

## Decision
ACCEPTED after repair-02

Ratification statement: I ratify the Phase 4 ingestion and MapReduce pipeline as committed with this record. The spec gate passes. I accept the decisions in decisions.md, the deferred findings (P4-32) and the remaining risks below.

## Deviations and refinements
- **Subsets are cut before Hadoop** into bzip2 tier files (H3). The tiers use one venue set, nested by year (P4-5).
- **Tier sizes:** tier-large is 394,713 works, 98.7% of the 400k example. P3-8's temporal windows (2015–2019 and 2020–2024) are computed on tier-large.
- **Contract changes inside schemaVersion 1**, on the P3-1 precedent (P4-7, P4-25):
  - pair positions;
  - mention endpoints;
  - the handoff records;
  - the same-kind rule;
  - WORK-WORK candidates.

  From this commit on, any wire change bumps the version.
- **J05 de-duplicates exact groups inside each block** instead of excluding members before blocking (P4-2, P4-21, P4-22).
- **dblp homepages with a `publtype` are not researchers** (P4-24).
- **Local runs use `hadoop/Test/runMain`** through the committed drivers `run-local-chain.sh` and `run-tier-chain.sh` (P4-12, P4-26).

## Process notes
- **Reports and diffs:** the orchestrator saved every report verbatim, because subagents cannot write under docs/agent-runs/**. It also archived the diffs: with git in the first run, and against a pre-wave snapshot in each repair, because Phase 4 was uncommitted.
- **Recorded process deviations**, all inside the writers' own paths and all disclosed (P4-16, P4-29, P4-35):
  - two shell writes against the P3-18 rule;
  - dataset-engineer's repeated full-dump reads;
  - hadoop-engineer's cleanup under `target/`;
  - one guard-blocked step routed to the wrong agent and then rerouted;
  - two overlapping `sbt check` runs.
- **Guard false blocks** (M1, W4, X1, K2 and the `.env` Glob) were accepted as known limits. None was worked around (P4-17).
- **MCP:** the github server's header (P2-16) and the aws-api retirement are in the Phase 12 backlog. No step needed MCP (P4-18).
- **Unattended mode:** acceptEdits with the Bash allow rules in .claude/settings.local.json. The guard and the deny rules stayed in force.
- **The planning session** described in the Phase 1 gate helped here again. At the human's direction it:
  - drafted prompt.md;
  - wrote decisions.md, repair-01-prompt.md, repair-02-prompt.md and this file;
  - ran the independent checks above on throwaway copies, and the counts on the tier files.

  It wrote no agent-owned path and no constitutional file.

## Manual changes
- docs/agent-runs/phase-04/** is human-owned.
- datasets/raw/dblp/2026-11-01/ holds the pinned dump, the DTD, the tier files and the venue count tables. It is gitignored and not committed. The human deletes the superseded `venue-counts/` folder by hand (P4-19).
- .claude/settings.local.json and its backup `.claude/settings.local.json.bak` are human-local and not committed (P4-30).

## Remaining risk
- **EMR (H8)** is not run yet: the counter limit, real bzip2 split behaviour on S3, and timing at scale.
- **Candidate volume:** 15.9M candidates for 56k works. Phase 5 tunes `maxBlockSize` and the key scheme against the gold set (P4-28, P4-34).
- **Never-compared records:** oversize-block members, including collapse-buffer overflow, and missing-key rejects become UNRESOLVED in Phase 5 (P4-9, P4-34).
- **Deferred to Phase 5 housekeeping (P4-32):**
  - MINOR 1: a rerun with an existing run ID deletes that run's job summaries;
  - NIT 6: one label for a multi-file glob input;
  - NITs 2 to 5: doc drift and ADV-10.02.
- **A J04 clash among evicted members** shows up as truncated, not conflict. Neither is ever merged (P4-20).
- **Still UNVERIFIED** (P3-10, P3-11): the OpenAlex CC0 license and the provisional enum and algorithm defaults.

## Accepted commit
See commit.txt.

**Accepted commit (as recorded in commit.txt):** eaf54f892ea7545ab2f18d4b9af2968f97a5a67f
