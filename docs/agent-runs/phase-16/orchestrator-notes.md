# Phase 16 — orchestrator notes

Session start 2026-11-28, about 17:15Z. Phase 15 is closed at c12541f (`commit.txt` 062bc7b). The tree was clean at
session start.

## Human decisions received at session start (H-1 to H-7, the human's words, summarized)
- **H-1 (Y6, 50k).** Run the graph checks on the local r4 run only. For the 50k run, cite the B loader's
  verification (12/12 counts, 200/200 sampled edges). Copy nothing from S3.
- **H-2 (Y8).** Compare the two B runs' outputs with the run ID set aside, and cite the Phase 15 check.
- **H-3 (retrieval).** recall@K and MRR on the 8 T questions only. The 8 G questions are "not measured". No new labels.
- **H-4 (Y7 answer text).** In Wave 0, look first in the archived evidence. If the text is not there, stop and tell
  the human, who does a read-only export. No agent AWS calls.
- **H-5.** Billed totals are added at the gate.
- **H-6 (Y10 threats to validity, additions):**
  - A10 not met on the strict basis;
  - the F-api job-poll 403 flaw;
  - dead-letter behaviour not shown;
  - the cold-start abstention;
  - A6's configuration hash not matching by construction.
- **H-7.** If the harness refuses a subagent writing `docs/evaluation.md` or another report, the subagent returns the
  text between marker lines, and the human saves it.

## Human decisions after Wave 0 (2026-11-29, about 05:20Z)
- **H-8 (Y7).** Export skipped. The human's read-only QuerySession scan at about 05:15Z returned 0 items, because
  the TTL had already deleted everything. The rating sheet uses the 12 archived answers (difference 9). This is
  listed as a limit, with the reason: 24 h TTL, export not made in time.
- **H-9 (Wave 1b).** Option (a). The human created `/tmp/claude-1001/p16-clean` from `git archive HEAD` (062bc7b).
  test-engineer runs `sbt clean check` there only, never in the main checkout, so
  `modules/rag/target/p9-w4-r1-replay.log` stays safe.
- **H-10.** The three choices of the Wave 0 stop are accepted:
  - the input hashes are written by experiment-engineer's first script, which checks the pins (difference 1);
  - retrieval reports recall@1/3/5 and MRR; recall@10 is not measured; graph-only recall is not applicable, and
    its found-target rate is a separate, labelled figure (difference 8);
  - Wave 1b runs alongside Wave 1 (difference 14).

## Wave 1 plan (orchestrator)
- **W1-0:** experiment-engineer writes the shared input tooling (`experiments/evaluation/inputs.py` and
  `inputcheck.py`, the pin file, `ENVIRONMENT.txt`, and a first `INPUTS.sha256`). It runs first, because the
  three group runs depend on it.
- **W1b:** test-engineer, in parallel from the start: `sbt clean check` in `/tmp/claude-1001/p16-clean` only.
- **W1-A, W1-B, W1-C:** experiment-engineer, three runs in parallel after W1-0, with disjoint files:
  - W1-A: groups 1, 2 and 3;
  - W1-B: groups 4 and 5, the rating sheet, and the ratings join;
  - W1-C: groups 6 and 7, and `regenerate.py`.

  No sbt in any of them.
- **W1-D:** experiment-engineer, after A to C: rebuild and check `INPUTS.sha256`, and run the full pre-freeze
  regeneration. Then the human ratings stop.
- **After the ratings:** the join, the freeze (`SHA256SUMS`), and the post-freeze regeneration against
  `SHA256SUMS`.

## Wave 1 results that correct Wave 0 (the evidence wins)
Reports: `agent-report-experiment-engineer-w1-0.md`, `-w1-a.md`, `-w1-b.md` and `-w1-c.md`.
- **C-1, correcting difference 8 and H-10: recall@10 is measured.** The cap is 2 × `maxCandidates` = 10
  (`SemanticStage.scala:128`, `scholarchain-defaults.conf:148`). Every fused and vector bundle in E holds 10
  entries. The derived `06b-T-entities.json` kept only 5 keys, and the orchestrator read the cap from it. H-10's
  "recall@10 not measured" rested on that wrong premise, so W1-A measured recall@10 from the primary audit scan.
  The human is told at the ratings stop.
- **C-2, correcting difference 3.** A `COAUTHORED_WITH` endpoint is a Researcher vertex only. The 51,427
  unresolved mentions are their own Researcher vertices with `sc-mention:` IDs (resolved=false), and no edge
  endpoint is an AuthorMention vertex.
- **C-3, correcting difference 10.** `human-approvals.md:163` is the window-1 10k loader (2,010,057 vertices,
  3,920,243 edges, run `29e274d2…`). The 50k B-4core verification is line 101 only, plus `RunLedger.json` Items
  108 to 110.
- **C-4, correcting difference 7.** `bundleId` is not unique: 273 audit bundles have 85 distinct values, because
  identical evidence gives an identical bundle ID. The key is `queryId`, unique at 273. The Phase 15 AWS set is 271
  bundles (7 + 139 + 125) and 1,518 claims. Orchestrator check: the scan's 1,537 claims minus the 19 in the two
  2026-11-25 bundles = 1,518, and the VERIFIED counts per type match.
- **C-5, data quality of the Phase 15 archive.** The account-ID masking replaced a 12-digit decimal run inside
  question 11's `questionSha256` (6 bundles) with `<account-id>`. W1-A linked those bundles with a 12-character
  wildcard, each to exactly one question. Other hashes in the masked scans may carry the same artefact. This is a
  threat to validity for any join on a masked hash.
- **C-6, rating sheet.** R02 and R12 were created on 2026-11-25 at about 22Z, during Phase 14's 22:51Z full smoke
  on run 8 (`phase-14/human-gate.md:15`). They are not Phase 15 queries, so the ratings summary reports the 10
  Phase 15 items as the primary figure and the 2 Phase 14 items separately (W1-D).
  - The questions of the two post-start smokes and block C are not in a committed file. W1-B reconstructed them
    and proved each by its full SHA-256 against the audit `questionSha256`.
  - Four answers carry the verifier's own in-text notes ("claim(s) were removed", "[partially supported…]"),
    shown as returned to users.
- **C-7, a new reproducibility difference (group 7).** `06-s3-prefix-sizes.txt` differs between B-2core and
  B-4core in 18 of 40 leaves: the byte sizes of 16 prefixes (all 8 Hadoop job prefixes and the resolved prefix),
  the graph total, and the `graph/communities` object count (659 against 675). The Phase 15 check covered only
  the five unit files, which are identical. No cause is inferred in the raw output. HYPOTHESIS, for the write-up
  only: part-file counts depend on the cluster's parallelism, so byte sizes and object counts differ even if the
  records are equal. This is not verified, because the records are not on disk.
- **C-8, group 3 is at ceiling.** The target is rank 1 in 32 of 32 fused and vector bundles, and the T questions
  name the researcher, so retrieval is close to a name lookup. This is a threat to validity.
- **Orchestrator spot checks:**
  - the pins, see W1-0;
  - group 6's 46 BLOCKED-ON report files, by phase (1, 2, 7, 7, 1, 5, 1, 1, 1, 11, 9 for phases 01, 02, 04, 05,
    07, 09, 11, 12, 13, 14, 15), recomputed with `grep -l '^STATUS: BLOCKED-ON'` (equal);
  - group 4's AWS claim totals (C-4).
- **Process, disclosed by the agents:**
  - W1-A edited `g2_graph.py` once with a `python3` heredoc instead of Edit (a shell write against "Files change
    only through Write or Edit", within its own path);
  - W1-A, W1-B and W1-C inspected files with Bash `grep`, `sed` and `cat`, because the Grep tool was not available
    to them;
  - W1-C deleted its own `/tmp/claude-1001/p16a` scratch folder, which W1-A was also using. The parallel runs
    shared one `/tmp` name, and W1-A reran into its own folder. No output was affected;
  - guard blocks, none worked around: W1-A 3 (X1, W4, K1), W1-B 5 (K1 ×2, K2 ×2, X1, W4; reported as 5 items),
    W1-C 6 (X1 ×5, W4).

## Wave 1 closed (W1-D), human ratings stop (2026-11-29)
- **W1b:** clean checkout PASS (`logs/phase-16-validation.log` section 1; log sha256 `10c94065…64bc5`).
- **W1-D:**
  - the ratings summary split into Phase 15 (n=10, primary) and Phase 14 (n=2, R02 and R12);
  - the sheet is unchanged (`85ebdd9c…`);
  - `INPUTS.sha256` holds 1,812 entries and verifies;
  - the pre-freeze regeneration is ALL EQUAL, 80 of 80 (validation log section 2).
- **The `/mnt/` scan hit** (`6-factory/evidence-4.csv:149`) is a quoted generic Windows path inside guard evidence.
  It holds no user name, account or key, so it stays (orchestrator decision).
- **Guard blocks on the orchestrator's own commands in Wave 1:** two X1 (`$(...)` inside an echo). Each was rerun
  without the substitution.
- **Waiting for the human:**
  1. `docs/agent-runs/phase-16/human-ratings.csv` (Y7).
  2. Optional at this stop, otherwise at the gate: the factory counts that the script marks `HUMAN AT GATE`
     (`6-factory/human-fill.csv`, 78 rows: count 1 ×32, 8 ×16, 6b ×16, 6 ×10, 5 ×3, 7 ×1 with its 36-row
     candidate list in `evidence-7.csv`).
- **After the ratings (experiment-engineer, one run):**
  - add the file to `g4.list`, then `inputs.py build` and `check`;
  - rerun g4;
  - `freeze.py`;
  - `regenerate.py post-freeze-1 --against sha256sums`. The orchestrator appends the stdout to the validation log.
- Then Wave 2 (documentation-engineer).

## Human decisions at the ratings stop (2026-11-29, about 15:45Z; the human's words, summarized)
- **H-11 (Y7 ratings).** The ratings are saved in `docs/agent-runs/phase-16/human-ratings.csv` (12 rows). Several
  answers were near-identical, so the human rated them in five groups, and the items in a group share scores:
  R01/R11, R02/R12, R03/R04/R07/R08, R05/R09/R10, and R06. The write-up says so.
  - Orchestrator consequence: the 10 Phase 15 items are 4 independent judgements (R01/R11, R03/R04/R07/R08,
    R05/R09/R10, R06), and the 2 Phase 14 items are 1 (R02/R12). Means over items weight the groups by size.
- **H-12 (factory counts).** The human filled only the 3 repair-round rows (count 5, phases 05, 14 and 15) in
  `docs/agent-runs/phase-16/human-factory-counts.csv`. Every other factory count is listed in `docs/evaluation.md`
  as "not derived (needs human judgment)", as a known limit. It is not asked for again at the gate.
- **H-13 (recall@10).** C-1 is accepted: recall@10 is measured.
- **H-14 (retrieval at ceiling).** The write-up says plainly that the T questions name the researcher, so the 1.0
  scores are close to a name lookup.
- **H-15 (50k size difference).** C-7 is recorded as a finding. The part-file explanation is labelled an unverified
  guess.
- **H-16 (masked hash).** C-5 is recorded as a known limit. The write-up lists every Phase 16 join that matches on a
  masked value, and confirms that none besides W1-A (group 3, question 11) was affected.
- **H-17.** Go ahead with the join, the freeze, the regeneration check and Wave 2. Commit nothing; the human commits
  by explicit paths.

## Plan after the ratings stop (orchestrator)
- **W1-E** (experiment-engineer, no freeze):
  - the ratings join (g4);
  - the 3 repair-round values joined into g6, and the status of the remaining human counts renamed from
    `HUMAN AT GATE` to "not derived (needs human judgment)" (H-12);
  - the masked-value join audit (H-16), as a deterministic output of group 7;
  - `inputs.py build` and `check`; the pre-freeze regeneration against the tree; the output scan.
- **W1-F** (experiment-engineer): after the orchestrator checks W1-E, `freeze.py`, then
  `regenerate.py post-freeze-1 --against sha256sums`. The freeze is split off so that nothing found in the W1-E check
  needs a `-v2` folder.
- Then Wave 2.

## W1-E result and orchestrator decisions (2026-11-29)
Report: `agent-report-experiment-engineer-w1-e.md` (STATUS BLOCKED-ON orchestrator, as ordered when a second
join is affected).
- Ratings joined (H-11 groups checked). Phase 15: 10 items, 4 groups; usefulness 3.7 over items, 3.25 over groups;
  clarity 3.4 and 3.5. Phase 14: 2 items, 1 group; 5.0 and 3.0.
- Repair rounds supplied by the human (05 = 3, 14 = 0, 15 = 1) are joined and marked human-supplied. The file-name
  cross-checks disagree for 05 (highest `repair-NN` 2), 14 (4 repair-named agent reports) and 15 (7). The human's
  values stand; the write-up shows both.
- `human-fill.csv` was replaced by `not-derived.csv` (75 rows); the status is "not derived (needs human judgment)".
- Masked-join audit: 68 joins inventoried by hand, 34 exposed, **2 affected**:
  - g3-02 (W1-A, question 11, 6 bundles, wildcard);
  - **g4-06**, new: 2 of 96 E spend rows (fused/G/q1/r0 and vector/G/q1/r0) carry a masked queryId and are
    linked by the nearest-start-time fallback.

  0 are unhandled. The cause is that the E collection files were masked with a looser rule than
  `EvidenceBundle.json`, which keeps the full queryIds.
- **D-W1E-1 (orchestrator).** g4-06 is "affected, handled". The orchestrator checked both rows. With the 12-digit
  run restored, each masked queryId is exactly the queryId the fallback attributed (`aws-answers.csv` lines 10 and
  74). No figure changes. The answer to H-16 is therefore "two joins were affected, both handled, no figure
  changed", not "only W1-A". The human is told.
- **D-W1E-2 (orchestrator).** Before the freeze, W1-F makes the cross-check part of the regenerated output:
  - for each masked key of g3-02 and g4-06, the number of wildcard matches on the other side and the matched
    value;
  - for g4-06, whether the wildcard match equals the fallback attribution.

  It also drops the two empty `human_*` columns of `evidence-7.csv` (H-12), then freezes.

## W1-F result: the freeze (2026-11-29)
Report: `agent-report-experiment-engineer-w1-f.md` (COMPLETE).
- `masked-key-resolution.csv`: 8 of 8 masked keys resolve uniquely, and
  `aws.e.masked_queryid_fallback_agrees_with_wildcard` = 2 of 2.
- The freeze: `SHA256SUMS`, 88 files, sha256 `b7caaad4…c71fa`, verified by the orchestrator.
- Post-freeze regeneration: ALL EQUAL, 86 of 86 (validation log section 2).
- From here on no raw output changes (Y9). A fix writes a `-v2` folder.

## Wave 2 dispatched (2026-11-29)
- documentation-engineer writes `docs/evaluation.md` only, from the frozen folder. It verifies `SHA256SUMS` first.
- The brief carries H-6, H-8, H-11 to H-16, C-1, C-5 to C-8 and D-W1E-1 into the threats, the missing data and the
  interpretation.
- It requires a link check, a number check (at least 30 numbers over all groups) and an output scan.
- If the write is refused, H-7 applies: marker lines.

## Wave 2 result (2026-11-29)
Report: `agent-report-documentation-engineer-w2.md` (COMPLETE). `docs/evaluation.md` has 1,033 lines and 149 links
(0 broken). 64 numbers were checked (0 mismatches). The output scan is clean, and the freeze is unchanged.
- **C-7a, correcting C-7 (the evidence wins).** In `replay-differences.csv` (extra/06, 18 rows), 7 Hadoop job
  prefixes differ in bytes (j01, j03, j04, j05, j07, j08 and j09), not all 8. The object count differs for the
  graph total (3,787 against 3,803) as well as for `graph/communities` (659 against 675). The human was given the
  wrong wording at the ratings stop and is told.
- **Open for the review:** for phase 14, the human's repair-round value is 0 (gate repair rounds), while the script's
  note counts the four in-wave `-repair` reports. The document shows both and does not resolve it.

## Wave 3 dispatched (2026-11-29)
Two code-reviewer runs in parallel, saved together as `review-report.md` (part A, then part B). The split is by
scope, because the review covers 6,633 script lines, 88 raw outputs and a 1,033-line document.
- **A:** groups 1 to 4 (scripts, raw outputs, document sections 1 to 5, and their Missing-data and threat entries).
- **B:** the shared tooling, groups 5 to 7, and document sections 6 to 11, including the completeness of the
  masked-join inventory.

The combined verdict is REQUEST_CHANGES if either part requests changes.

## Wave 3 result and the human's Wave 4 decisions (2026-11-29)
`review-report.md`: part A REQUEST_CHANGES (1 MAJOR: fused equals vector-only by construction), part B
REQUEST_CHANGES (2 MAJOR: first-pass figures shown as definite, 35 guard blocks an undercount). No reported point
value is wrong. The orchestrator confirmed A-F1, A-F2 and B-2 against the code and evidence (notes in the report).
The human's answers:
- **H-18 (Wave 4 scope).** Doc fixes plus stated limits. No `-v2` folder.
  - The write-up must not present the 0 %/100 % intervals or the 16-repeat intervals as valid. It marks them
    "not reliable" (the repeats are not independent) and gives the plain counts instead.
  - 35 guard blocks are reported as a lower bound, citing the missed Phase 15 lines.
  - Orchestrator reading of the scope:
    - "0 %/100 % intervals" means the group 4 claim measures where the script switches to claim-level Wilson at
      k=0 or k=n (A-F4);
    - "16-repeat intervals" means the group 3 intervals that pool the two E repeats as n=16 (A-F5);
    - the group 1 Wilson intervals over gold pairs (Y5, as Phase 5) and the per-repeat n=8 retrieval intervals
      are not affected.
  - The script hardening (B-12 freeze guard, B-13 deleted-file check) and the other raw-output defects are carried
    to Phase 17 for experiment-engineer and listed in the write-up as known defects of the frozen outputs.
- **H-19 (repair-round basis).** The human's values count repair rounds recorded at the phase gate. The in-wave
  review-and-repair cycles are listed next to them as a separate figure, with their files. The values stay.
- **H-20 (labeller's name, A-O1).** Keep. It is already in a committed gate file; the frozen outputs do not change.

## Wave 4 (2026-11-29)
- documentation-engineer repaired `docs/evaluation.md` (`agent-report-documentation-engineer-w4.md`): 1,266 lines,
  196 links (0 broken). The freeze is still intact (orchestrator `sha256sum -c`).
- Re-review: one fresh code-reviewer run, saved as `review-report-2.md`.
- `final-report.md` was drafted while the re-review ran. Its review section is completed from `review-report-2.md`.
- For the commit: `.git/info/exclude` line 19 lists `docs/agent-runs/phase-16/`. The human is told in the final
  report.
- **Re-review (`review-report-2.md`): APPROVE.** New MINOR N-1 (confirmed by the orchestrator against
  `exp-f-api-collection.md:111`) and NITs N-2 to N-9, all in `docs/evaluation.md`. The one repair round is used, so
  N-1 goes to the human at the gate (a one-line erratum now, or Phase 17).
- `final-report.md` completed. **Phase 16 stops at the human gate.**

## Human gate decisions (2026-11-29; the human's words, summarized)
- **H-21 (F-api erratum, N-1).** Fix it now. The human authorizes this one-line correction outside the repair-round
  count. documentation-engineer changes `docs/evaluation.md` line 85 to say the 8 replays returned "202 QUEUED" as new
  jobs, which later SUCCEEDED (per the incident record timeline), and removes them from the negative results. No
  other edits. Done: `agent-report-documentation-engineer-erratum.md`. The orchestrator's diff against the pre-edit
  copy shows the single hunk.
- **H-22 (billed totals).** Deferred to Phase 17, after the final AWS cleanup, so the numbers are final. The
  placeholders stay.
- **H-23 (clean-checkout log).** The human copied it to `logs/p16-clean-check.log`. The orchestrator verified the
  sha256 (`10c94065…`) and scanned it (validation log section 1).
- **H-24 (gate record and carry).** The orchestrator drafts `human-gate.md` with a DRAFT note and [CONFIRM] marks.
  It records:
  - the 5 rating groups;
  - the Wave 4 scope;
  - repair rounds counted at the gate;
  - the name kept in the group 1 quote;
  - the F-api correction;
  - the billed totals deferred;
  - the 8 nits and the 10.11 defects carried to Phase 17.

  Commit commands go to the human by explicit paths, with `git add -f` for `docs/agent-runs/phase-16/`. No commit.
- **Pre-commit scan by the orchestrator** (a script, after an X1 guard block on a grep with `$` in its regex; the
  block was not worked around). The scan covered 130 non-PNG files in `docs/agent-runs/phase-16/`,
  `docs/evaluation.md`, `experiments/evaluation/` and `experiments/results/phase-16/`:
  - 0 email addresses, 0 AWS key IDs, 0 Anthropic keys;
  - 2 12-digit hits, both the restored hash fragments quoted in `agent-report-experiment-engineer-w1-f.md:109` and
    `review-report.md:218`. Review part B shows they are not the account number;
  - 4 key-name hits, all rule text or the "not set" log message;
  - 77 `/home/<user>` path lines in agent reports. 573 committed files already contain the same path.
- Wilson interval wording fixed (requests, questions, answer pairs); no value changed.
- Pre-freeze regeneration 2: ALL EQUAL, 85 of 85.
- Process: guard blocks 3 (K2, K1, X1), none worked around. The auto-mode classifier denied one `python3` heredoc
  edit of `g6_factory.py`; the agent redid it with Edit.

## Wave 0: reconcile

### Read
- `phase-15/`: `human-gate.md`, `final-report.md` and the `evidence/` tree (393 files, 28 MB). All five archives verify:
  `sha256sum -c evidence-manifest.sha256` rc=0 for `p15-w1`, `p15-w1-records`, `p15-w2`, `p15-w2-records` and `p15-demo`.
- `phase-05/b3-results-final/`: `evaluation.md` and the `evaluation.json` structure. `SHA256SUMS -c` is OK.
- `phase-08/human-gate.md`; `phase-09/human-gate.md`, the relevant lines of `final-report.md`, and `logs/`.
  `benchmark-frozen-w2/SHA256SUMS -c` is OK.
- `phase-11/coverage-map.md`, rows 7 and 8, for the known-graph tests.
- The dispositions, known limits, manual changes and review rounds of every `human-gate.md`, phases 00 to 15. An
  Explore subagent extracted them read-only. They are used below and later as the orchestrator's cross-check of
  the Group 6 counts. They are not a substitute for the script's file:line counts.

### Differences between the work order and the evidence (the evidence wins)
1. **INPUTS.sha256 location (Y3, Wave 0).** The guard lets the main thread write only under
   `docs/agent-runs/phase-*/`, and `experiments/**` belongs to experiment-engineer. So Wave 0 writes the input list
   and the pinned hashes in this file, below. The first Wave 1 script (experiment-engineer) hashes every listed
   input into `experiments/results/phase-16/INPUTS.sha256`. It refuses to run if a pinned hash below differs. After
   Wave 1, the orchestrator recomputes the pinned hashes independently.
2. **"representativeWorkIds" (Y6).** The r4 export has no field of that name. `COAUTHORED_WITH` rows carry:
   - `supportingWorkIds`, the inline first K supporting works (export invariant
     `inlineIdsNotFirstKOfSupportingWorks` = 0);
   - `supportingWorkCount`;
   - `evidencePointer`, which points to `export/evidence/coauthor/shard=NNNN.jsonl#<edgeId>` (the full list).

   The support-rate check uses these fields and the evidence shard. Each work must exist, and both endpoints must
   be among its authors (`AUTHORED`, or `RESOLVES_TO` for a mention).
3. **Edge endpoints.** A `COAUTHORED_WITH` endpoint can be a Researcher vertex (`dblp:homepages/...` or
   `orcid:...`) or an unresolved `sc-mention:v1:` AuthorMention vertex. Referential integrity checks against
   Researcher ∪ AuthorMention IDs, with Work IDs for the work-side edges. 51,427 mentions are their own researcher
   vertex (`export.mentions.notExportedBecauseTheyAreTheirOwnResearcherVertex`).
4. **Which r4 export.** `w3-r4` holds `export/neptune/` (named by `load-manifest.json`) and the older
   `export.phase7/` (`load-manifest.phase7.json`). Use `export/neptune/` and state it. The CSVs are 1.9 GB, so read
   them streaming.
5. **"Audit records of the Phase 9 replay" (Y6, answer quality, local).** `AskMain replay-benchmark` writes no audit
   record. It prints, per question, the plans, every claim with type, status and verifier reason, the abstention,
   and the answer text. That output is saved in `modules/rag/target/p9-w4-r1-replay.log` (2026-11-22 00:47, replay
   of `recording-v1.jsonl` `94a30fde…`). Its summary is 219/243 claims VERIFIED, planner 49/52, resolution and
   abstention 49/52, replay refused 0. These equal the accepted Phase 9 figures and the Phase 15 block-A
   `sbt check` (`p15-demo/experiments/block-a/07-sbt-check.log:2036-2040`). Wave 1 parses that log, so **no sbt run
   is needed**. Its claim counts are METRIC 100, IDENTITY 41, PATH_HOP 31, TEAM_SIZE 21, BRIDGE 19, COMMUNITY 17,
   DESCRIPTIVE 7, PUBLICATION 5 and WINDOW 2, which total 243. The earlier
   `phase-09/logs/w3r-replay-test.log` shows the pre-repair 222/243 and is not used.
   - Local live, separate: `modules/rag/target/ask-audit/tables/` (20 EvidenceBundle and 20 QuerySession rows, the
     human's Phase 9 `ask` runs on r4) and `phase-09/logs/w3r-record-benchmark.log` (the live recording run).
     These are labelled local live, never pooled with the replay.
6. **Contradiction rate (Y6).** The code defines it as status CONFLICTING: `VerificationStatus.Conflicting`,
   strength 0, "a conflicting claim contradicts the evidence"
   (`modules/core/src/main/scala/org/scholarchain/core/Enums.scala:145-169`). The field is `verification[].status`
   in the AWS audit, and the claim status in the replay log. In the AWS EvidenceBundle scan, no claim is
   CONFLICTING.
7. **The Phase 15 AWS audit set (Y6).** `p15-w2/dynamodb/EvidenceBundle.json` holds 787 items: 273 audit bundles
   (with `answerStatus` or an abstention) and 514 evidence rows.
   - Two audit bundles were created on 2026-11-25T22, before window 1, on Phase 14 run 8 (`sc-run:v1:9177977c…`).
   - The Phase 15 set is the audit bundles created from 2026-11-26 to 2026-11-28 (7 + 139 + 125 by createdAt hour
     group).
   - Experiment-engineer states the rule and the counts. The W1 bundles are also in
     `p15-w1/experiments/w1-runtime-extra/raw-evidencebundle-scan.json`, so dedupe by `bundleId`.
   - Questions join by `questionSha256` against the committed question files (`load-tests/questions-e.txt`, D's
     questions and the smoke questions).
8. **Retrieval labels (Y6, H-3).** The versioned labels are the T targets in the header of the committed
   `load-tests/questions-e.txt` (T0 to T7, vector keys `researcher-profile:<id>:all`). The deterministic rule is in
   `experiments/scripts/generate_e_questions.py`. The ranked retrieval is
   `exp-e-retrieval-modes-2rep-extra/06b-T-entities.json`, `semanticKeys` in rank order, 48 rows = 8 T × 3 modes ×
   2 repeats.
   - **Each answer holds at most 5 semantic keys.** recall@1 and recall@3 are measurable, and recall@5 is the
     largest K observed. recall@10 is "not measured: at most 5 entries returned" unless the code shows otherwise.
     Experiment-engineer confirms the cap at file:line.
   - **Graph-only returns no semantic entries** (`semanticKeys: []`, by design). Semantic recall for graph-only is
     "not applicable". A separate, labelled figure is whether the target ID is in `resolvedResearcherIds`. It is not
     pooled with recall@K.
   - Precision@K and nDCG: "not measured: one relevant unit per question, no graded labels". OpenSearch: "not
     implemented".
   - The Phase 8 fixture figure (recall@1 9/10, recall@3 10/10, `BenchmarkSpec` in the same block-A log) is cited
     as a **fixture** figure and not recomputed.
   - Because no local figure is computed, the `w3-store` check (Phase 11 G5) is not needed. This is stated.
9. **Y7 answer text: NOT sufficiently on disk (H-4 stop).** The audit stores only `answerSha256`. Full answer text
   exists only in QuerySession job results. The archive has 12 full answers from the Phase 15 AWS queries:
   - 9 from window 1 (`p15-w1/.../raw-querysession-scan.json`; the same 9 in `masked-rows.json`);
   - 1 from block C (`p15-w2-records/experiments/demo-c/14-result.json`);
   - 2 from the post-start smokes (`p15-w2/experiments/smoke-after-start-extra/job-A.json` and `job-B.json`; job-A
     is 93 characters, probably the cold-start abstention).

   E's G answers have only 48 openings (85 to 160 characters, `06-G-entities.json` `answerTextStart`). Nothing is
   kept for E's T answers, D or F-api. The QuerySession TTL is `sessionTtlSeconds = 86400`
   (`scholarchain-defaults.conf:166`; the Terraform TTL attribute is `expires_at`). Window-2 items expire at about
   19:21Z (E) and 19:53Z (D) on 2026-11-28, and about 03:31Z (F-api) on 2026-11-29. The human was told at about
   17:45Z, with the read-only scan command (see "Stop" below).
10. **50k graph checks (Y6, H-1).** The 50k export is not on disk. The figures come from the B-4core loader's
    verification:
    - `p15-w2/dynamodb/RunLedger.json` (`verify`, `edgesSampled`);
    - `phase-15/human-approvals.md:101` and `:163` (12/12 counts equal, 200/200 edges, 0 failures, 8,306,611
      vertices, 19,796,466 edges).

    They are labelled AWS and cited, not computed.
11. **Bounded pipeline replay (Y8, H-2).** The B outputs on disk are:
    - `exp-b-scale-2core-extra/` and `-4core-extra/` `08-export-report.json`, `09-semantic-units-line-counts.txt`
      and `10`/`11`;
    - the two run folders.

    The Phase 15 check is `exp-b-scale-4core-extra/15-determinism-b4-vs-b2.txt`, run IDs dropped. It finds the
    export reports differing only in `runId` and 9 `timingsMillis` leaves, and the unit files identical after
    dropping `runId`. Compare the on-disk files with the run ID set aside, and cite item 15.
12. **Deployment from the approved plan (Y8).** The inputs are the Phase 14 deploy record
    `phase-14/evidence/phase-14-close/records/deploy-record.json` and the plan records
    `phase-14/evidence/phase-14-close/plans/*.record`. The Phase 15 deploy records and plan records, in
    `p15-w1/plans`, `p15-w2/plans` and `*/records/deploy-record.json`, are supporting evidence.
13. **Clean checkout (Y8, Wave 1b): blocked by the guard as written.** `git archive` is not in the guard's git
    allowlist (`.claude/hooks/guard-dangerous.sh:1176-1182`), so test-engineer cannot run `git archive HEAD`. Writes
    under `/tmp/` are allowed (`guard-dangerous.sh:601-603`). Two options for the human:
    - (a) the human runs the one-line `git archive` into `/tmp/claude-1001/p16-clean`, then test-engineer runs
      `sbt clean check` there;
    - (b) the human approves an agent copy of the tracked files (`git ls-files` plus `cp`, after
      `git diff --quiet HEAD` shows no tracked change).

    The orchestrator does not choose (b) alone, because it routes around a blocked command.
14. **Timing.** Wave 1 needs no sbt (item 5), so Wave 1b's `sbt clean check` can run alongside Wave 1 and still be
    the only sbt process. Proposed to save time before the deadline.
15. **Kept folders.** `w3-r4`, `w3-fake-r1`, `w3-store` and `ask-audit` are kept until the Phase 16 gate (phase-10
    G9, phase-11). Deleting them after the gate is the human's action. `INPUTS.sha256` keeps their hashes.

### Inputs per group
Paths are repo-relative. `R4` = `modules/spark/target/w3-r4/out/run=sc-run-v1-08187dc437c8d6af50d513c6b44ed4368472efc7430096fbfdc45703cf718231`.
`E15` = `docs/agent-runs/phase-15/evidence`.

| Group | Inputs |
|---|---|
| 1 Entity resolution | `docs/agent-runs/phase-05/b3-results-final/*` (verify `SHA256SUMS`); the confusion matrices per type and path in `evaluation.json` (`resolutionBefore.<type>.byPath.<path>.confusionMatrix`, match/non-match × ACCEPTED/REJECTED/CONFLICT/UNRESOLVED); `false-negatives.csv`, `false-positives.csv` and `llm-path.json`. The bootstrap may resample from the confusion matrix (state it). If per-pair rows are read from `modules/entity-resolution/target/resolve-b3d/**`, hash them too. Nothing is rerun (A8). |
| 2 Graph correctness | `R4/export/neptune/{vertices,edges}/*.csv`, `R4/export/evidence/coauthor/*.jsonl`, `R4/export/export-report.json`, `R4/load-manifest.json` and `R4/run-manifest.json`; 50k: `E15/p15-w2/dynamodb/RunLedger.json` plus `phase-15/human-approvals.md`; known-graph: `docs/agent-runs/phase-11/coverage-map.md` rows 7 and 8 (cite test names, no rerun). |
| 3 Retrieval | `load-tests/questions-e.txt` (labels), `E15/p15-w2/experiments/exp-e-retrieval-modes-2rep-extra/06b-T-entities.json`, `02-per-question.tsv`, `05-audit-scan-masked.json`, and the E run folder `exp-e-retrieval-modes-2rep/run-20261127T192158Z-69d41a627267/`; the fixture figure from `E15/p15-demo/experiments/block-a/07-sbt-check.log`. |
| 4 Answer quality | Local replay: `modules/rag/target/p9-w4-r1-replay.log`, `modules/rag/src/test/resources/benchmark/{benchmark-v1.jsonl,world.json,recording-v1.jsonl}`. Local live (separate): `modules/rag/target/ask-audit/tables/*.jsonl`. AWS: `E15/p15-w2/dynamodb/EvidenceBundle.json`, `E15/p15-w1/experiments/w1-runtime-extra/raw-evidencebundle-scan.json` and `raw-querysession-scan.json`, `E15/p15-w2-records/experiments/demo-c/14-result.json`, `E15/p15-w2/experiments/smoke-after-start-extra/job-{A,B}.json`, `06-G-entities.json`, and the human's export (Stop, below) if made. |
| 5 Performance | D: `E15/p15-w2/experiments/exp-d-query-load/run-20261127T195349Z-60cd923344d3/**` and `exp-d-query-load-extra/*`. C: run 2 `exp-c-embedding-backlog/run-20261127T193336Z-60cd923344d3/**` and `exp-c-embedding-backlog-extra/*`. F-api: attempt 2 `exp-f-api-task-stop/run-20261128T033117Z-60cd923344d3/**` and `exp-f-api-task-stop-extra/*`. EMR (A6): both B run folders and `-extra`. `E15/p15-w2/cloudwatch/metrics.json` and `docs/agent-runs/phase-15/cost-log.md`. |
| 6 Factory | `docs/agent-runs/phase-00/**` to `phase-15/**` (1,580 files; the script names which it reads). |
| 7 Reproducibility | Item 11 above; item 12 above; the Wave 1b log; the regeneration rerun. |

### Pinned hashes (sha256, computed by the orchestrator 2026-11-28; Wave 1 must match)
```
e68d259cc8d2c38a46872001a476867627e6008aa6bccd442b7903624126e510  docs/agent-runs/phase-05/b3-results-final/labels-v2-corrected.csv
5a8814e1f8e443d585c384666d14f3145d1fda9b3403b3be8448524c5363d541  docs/agent-runs/phase-05/b3-results-final/evaluation.json
4f837ad26ccb5c465c5764c172eb5cba7c1510e7437e7fadd48cb5a5a4f4f046  docs/agent-runs/phase-05/b3-results-final/SHA256SUMS
248e35fccbedf6b65059b47c9012e4caaa4d0de5b9486d0722d0ef6fff998d34  modules/rag/src/test/resources/benchmark/benchmark-v1.jsonl
d7593aef84ea26ce4817391bb20856b8d7f1cf0864c4346c05473839b444c841  modules/rag/src/test/resources/benchmark/world.json
94a30fde95dabede43519b36cae6c207899df2419c50daeac0f775f26e143a39  modules/rag/src/test/resources/benchmark/recording-v1.jsonl
fdc1a45392ae40f349d44669e38acd8715327aef902c312504ce31d6065973ed  docs/agent-runs/phase-09/benchmark-frozen-w2/SHA256SUMS
204b6cf251079d5953833ce1782ce34c5e1742918817c06243b982ee0ac255f1  load-tests/questions-e.txt
322a941ce6ea6deaff4f03379bc765a53a3b6d6ec66852acf85f66dbeeddcc29  modules/rag/target/p9-w4-r1-replay.log
5b7844ed0a723ee1f1ed160cfbd0fd7d3162caa81496d4348535e53b6cc3ca07  docs/agent-runs/phase-09/logs/w3r-record-benchmark.log
b47353eaaff3a07e1d8c68262a872e3d17746e0cddf66721eac95401eb0d8a1b  modules/rag/target/ask-audit/tables/EvidenceBundle.jsonl
0567a1946af3fc46c4a3703de9e20422f6f1e1d0c52cb5abafe7aeac2fb1b5d5  modules/rag/target/ask-audit/tables/QuerySession.jsonl
5979494f17f2e6390d06d4f693036ecbb43a3e1de310ea1726db62be0796a0c0  R4/load-manifest.json
2c93715305320b11f50f3c9e5ef2353c488de7d1f9054b365d6f67f76fdb0b01  R4/export/export-report.json
36a6861e24e7975d614aa1925453a4a9093d37038676ad22dbfaf8cb88fe9608  docs/agent-runs/phase-15/evidence/p15-w2/dynamodb/EvidenceBundle.json
ec1f7ecff295c133d8f616082708d50bcbe65f3853894741e9149d1b8a737c55  docs/agent-runs/phase-15/evidence/p15-w2/dynamodb/RunLedger.json
2d5373603f7694e7751435325a98d7ca979d05bf15a4c4c868efa87e54971147  docs/agent-runs/phase-15/evidence/p15-w2/experiments/exp-e-retrieval-modes-2rep-extra/06b-T-entities.json
4c8340fb5be2c6c3f405b88e6a38c972e617a25b057a6d849e69fbd5b5418796  docs/agent-runs/phase-15/evidence/p15-w2/experiments/exp-b-scale-4core-extra/15-determinism-b4-vs-b2.txt
7c0f4ff66e54a4caba16968380f67a0ca4b3ae577725149f52c8e75449ba7788  docs/agent-runs/phase-14/evidence/phase-14-close/records/deploy-record.json
08eb8b378c07bb8f75daf9ef28c736efb0885c4cb8348f1e6861d77589453750  docs/agent-runs/phase-15/cost-log.md
c33c8282699edc9293c35b90c3a5b6b1d47ac5aab6eb8426c87271fe6656b660  docs/agent-runs/phase-11/coverage-map.md
8fefdc8914850a62023023e3abebffdc6abe9b0159b372c57c45f72790293c63  docs/agent-runs/phase-15/evidence/p15-w1/evidence-manifest.sha256
b0406639ff9df16794a0470aefbf218cc222e8cf458f82db01a3a4edb123a8cf  docs/agent-runs/phase-15/evidence/p15-w1-records/evidence-manifest.sha256
018f2614ef3a1f5ca33f3e0743d6f1c01e8ac40cc457298b158e66287e32484a  docs/agent-runs/phase-15/evidence/p15-w2/evidence-manifest.sha256
8ea0d7943400cbd88807968083230a87d4e85a56aa4da2a700c52aebc1e18d70  docs/agent-runs/phase-15/evidence/p15-w2-records/evidence-manifest.sha256
9f8c7fc716cfc147cb605bcbfe5174e0ef1b665e95c48e2c836b5adb81a0fbe1  docs/agent-runs/phase-15/evidence/p15-demo/evidence-manifest.sha256
```
The five evidence manifests cover every Phase 15 archive file, so a script that verifies them pins every Phase 15
record it reads. `cost-log.md` is pinned as it stands now. The human may add billed totals at the gate (H-5). If
that happens before Wave 1 hashes it, the pin is updated here first.

## Stop (H-4, Y4): waiting for the human
1. **Y7 export (time-sensitive).** The human was given the read-only command at about 17:45Z:
   `AWS_PROFILE=scholarchain-ro aws dynamodb scan --table-name scholarchain-course-QuerySession --output json`. After
   the scan:
   - check that Count equals ScannedCount and that there is no LastEvaluatedKey;
   - mask each 12-digit account number as `<account-id>`;
   - save the scan as `docs/agent-runs/phase-16/evidence/querysession-scan-2026-11-28.json`.

   Without it, the rating sheet uses the 12 archived answers (item 9).
2. **Wave 1b route:** option (a) or (b) in item 13.
3. **Confirm or correct:** items 1, 8 (recall@10 and graph-only), 14 (1b alongside Wave 1).

## Process record, Wave 0
- **Guard blocks, not worked around.** Each was followed by the documented form only.
  - K1, a relative glob in `cd .../run=*/` (fail closed). Rerun with the literal run directory.
  - K2, `set(` inside `python3 -c` (known false block X-06-5). Rerun as a script file in the session scratchpad.
  - X1, `VAR=...; sha256sum ... | sed "s|$VAR|...|"` (variables in the command). Rerun with literal paths.
  - X1, a `for` loop with `$(...)`. Rerun as five literal `cd ... && sha256sum -c` commands.
- **Shell writes:** three helper scripts were written to the session scratchpad (outside the repository): two with
  a bash heredoc, one with Write. No repository file was written by shell. This file was written with Write.
- **No AWS, Anthropic or Voyage call.** No sbt. No agent other than one read-only Explore subagent.
