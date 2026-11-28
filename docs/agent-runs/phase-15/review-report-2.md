STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 15 close, re-review after the one repair round of prompt.md step 6. Checked the repaired L13 summary text and the changed derive test against the 13 first-review findings, the raw files and the records. Returns a verdict as text, for archiving as docs/agent-runs/phase-15/review-report-2.md.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool). Read, Grep and Glob only.
TEST RESULTS: Reported, not observed: the orchestrator re-ran `python3 -I experiments/tests/test_derive_phase15_tables.py`, "Ran 12 tests ... OK". I ran nothing and computed no hash.
VALIDATION RESULTS: Checked against primary sources:
- **A6:** both B `pipeline-record.json` files (equal commit, imageTag, slice, profile, dataset block, 12 stage-argument sha256 values and 6 artifact sha256 values; configurationHash `f68bad60…` against `216ddc10…`). Both manifests at :54-57 ("seven fields" is correct). `run-bounded-pipeline.sh:333, :359, :385, :388-395, :420-423`. `spark.json:3, :21-24`.
- **A10:** `cost-log.md:7-9, :23-27, :44-45, :57-58, :101-102, :120-124`. `instructor-approval-2026-11-19.md:25, :46`. The A and B4 pipeline records end at 18:37:34Z and 17:00:19Z.
- **F shutdown:** `ServiceMain.scala:148-151`, `HttpLayer.scala:284, :400-403`, `ServiceApp.scala:262-265`, `QueryService.scala:508-514`. Zero `awaitTermination` in `modules/*/src/main`. Zero stopTimeout/stop_timeout in `infra/terraform`.
- **Incident record:** section 7 verdict at :163.
- **Raw files:**
  - Vector TSVs: 12 G abstentions with 0 claims; `requests-w1.tsv:8` has 1 claim.
  - C run 2 `events.jsonl:11-12`; C run 1 run-record commit.
  - The SHA256SUMS inventory in both `/tmp` trees.
  - Splice counts: 44 in 3 files, 75 in 5 files.
- **Secrets:** a scan of summary lines 60-488 for bounded 12-digit runs, `arn:`, `s3://` and `amazonaws` found 0 hits. The only 12-digit string in the saved file is the placeholder at L11, in the repair report, outside the summary.
ASSUMPTIONS:
- "S L<n>" means line n of /home/majorandres/.claude/projects/-home-majorandres-scholarchain/5c180c2c-76a3-4704-9e91-a2e1e8e80fd9/tool-results/toolu_01U8hHNKRM2kLbHr66UQwrgG.txt. The summary is S L60-488.
- First-review checks that I did not repeat still stand: the EMR describe-cluster equality, the B step arithmetic and the phase-14 run-8 identity.
- Disclosure under my law 6: the A6 and A1 repair text follows wording I proposed in the first review. I verified it against the raw files, not against my proposal. N3 below shows one place where my own proposed citation was wrong. The human may want an independent look at the A6 and A1 rows.
RISKS:
- Raw data exists only under /tmp/claude-1001/ until the archive runs.
- The archive drops every extensionless SHA256SUMS file and rewrites bytes when it redacts. The summary now discloses both (S L71-75).
- `experiments/results/phase-15/SHA256SUMS` does not cover summary.md (S L486).
MANUAL ACTION REQUIRED:
- The human saves summary.md from S L60-488, without the BEGIN and END markers, and may add its hash.
- The human decides the A10 basis and whether to accept the raw-file deviation.
- The human runs archive-evidence.sh.
- The four MINOR findings below go to the human's gate. No repair round is planned.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: The human's Phase 15 gate (the A10 basis, the deviation, and whether to fix N1-N4 at save time or in Phase 17).

VERDICT: APPROVE

No CRITICAL or MAJOR finding remains. Both MAJORs from the first review are fixed in the text. A10 stays OPEN by design, and its basis is the human's decision. Four new MINOR findings remain. None changes a measured number or a condition status.

FINDINGS (remaining or new, ranked)

| # | Severity | File:line | Failing input / evidence | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| N1 | MINOR | S L372, S L454 | **Wrong file in two README citations (new in this round; absent from the first draft).** S L372 cites `README.md:98` for the staleness rule. S L454 cites `README.md` "Known limits" (`:250`). In the root README, :98 is about `scripts/check.sh`, :250 is inside the Phase 02 replay steps, and "Known limits" is section 9 at :458. Both cited lines exist only in `modules/services/README.md`: :95-98 has the JOB_ABANDONED rule and :250 is "## Known limits". | A reader lands on unrelated text. S L454 also has documentation-engineer add the Phase 17 entry, but the cited section is in `modules/services/**`, which service-engineer owns. So either the file or the owner is wrong. The substance holds: neither README has a task-stop or SIGTERM entry (Grep). | experiment-engineer (summary). The same citations are in `/home/majorandres/scholarchain/docs/incidents/2026-11-28-f-api-task-stop.md:139, :141, :223` (incident-responder), copied from the service-engineer report (:94, archived evidence). Both are outside this diff. | Read both READMEs at the cited lines. Grep for "Known limits" in every README. Grep of the first draft for README.md found 0 hits. |
| N2 | MINOR | `experiments/tests/test_derive_phase15_tables.py:175-193` against `experiments/scripts/derive_phase15_tables.py:94, :693`; summary S L110, S L488 | **Two mutations still pass all 12 tests.** (a) `parse_ts` returns `d` without `.astimezone(timezone.utc)` (:94). Aware datetimes still subtract correctly, so the tests at :175-187 pass. But `fmt_ts` (:97-102) would then print `-06:00` wall-clock times with a "Z" suffix in emr-steps.csv (:584), in emr-run-summary.csv firstStepStart and lastStepEnd (:216), and in c-scale-events.csv (:634). No test reads a formatted time that came from an offset input. (b) The `scrub` call at :693 (tables.md) is removed. The fixture's only 12-digit value is D's `requestMode`, which tables.md does not show (D Markdown columns, :653-655), so the tests at :189-193 and :237-242 still pass. S L488 says "the offline test checks that it does", which is true only for the CSV path. | Regression risk only. Today's outputs are correct (first-review recomputation). | experiment-engineer | Read both files. |
| N3 | MINOR | S L472 (A1 row) | The row cites `phase-14/final-report.md:27, :34` for "tier-small, 56,345 works and 250,678 mentions". Line 27 has `ap7-tier-small-8` and line 34 has 250,678 mentions, but the report gives no works count anywhere (Grep for 56,345, 56345 and "works": 0 hits). The figure itself is true: `exp-b-scale-2core.json:46-47` (tier-small, sliceWorks 56345), and phase-14 decisions.md plus 8 other phase-14 records give it. This citation came from my own first-review finding 10. | The cited lines do not support one of the three facts. | experiment-engineer | Read final-report.md:26-35. Grep phase-14. |
| N4 | MINOR | S L487, S L71 | S L487 says "A, B2, B4, C and F-attempt run folders have none". F attempt 2's run folder does hold `metrics/SHA256SUMS`, and the same sentence lists "F's metrics/" as having sums. S L73 states it correctly ("F attempt 1"). S L71's extension list leaves out `yml`, which `archive-evidence.sh:175` also copies. | Text precision only. | experiment-engineer | Glob of SHA256SUMS in both `/tmp` trees. Read archive-evidence.sh:174-181. |

PER-FINDING STATUS (first review 1 to 13)
1. **FIXED.**
   - S L171 lists the equal fields, and they match both pipeline records.
   - S L173: the manifest rule is quoted correctly. The hash composition is stated with :385, :388-395, :420-423 and :333. The `--j09`/`--er` run paths `bd9bb520…` and `a09b425d…` match `outputPrefixes` :86 in each record. "Identical arguments" and the wrong cause guess are gone.
   - Also at S L212, L444 and L477.
2. **FIXED (text).**
   - S L417-422, L453 and L481 state A10 as OPEN, with both bases and their figures. Nothing claims met.
   - The EMR-timing wording is now true: A's cluster ran 17:48Z to about 18:55Z and the failed cluster 16:28-17:04Z (cost-log :23-27); B4's cluster ran to 17:28Z (cost-log :58); the pipeline records end at 18:37:34Z and 17:00:19Z.
   - The basis remains a human decision.
3. **FIXED.** S L337, L373-375, L454 and L462. Every code citation was verified. Note N1 on S L454.
4. **FIXED.** S L380, L457 and L462 label the signing cause as a HYPOTHESIS every time.
5. **FIXED.** S L68, L70-75 and L486-487. Note N4.
6. **FIXED.** S L77 and L464. Counts re-verified: 44 in 3 files (A extra, including `04-emr-list-steps.json`) and 75 in 5 files (E extra).
7. **FIXED.** S L143, L185, L200 and L407. No "fee only" wording remains.
8. **FIXED.** S L206. The ER jar is `ee56874e…ef2da` against `a20af84a…a88b`, at :53 of each record. The Spark and Hadoop jars are equal.
9. **FIXED.** S L315-316 and L319.
10. **FIXED in substance** at S L472. The citation is imperfect (N3).
11. **FIXED as claimed.** The test adds the mixed-offset case at :41-47, :78-79 and :175-187, and the scrub case at :108-109 and :189-193. See the argument below. Residual gaps are in N2. The `c_durations` ordering note from the first review is still untested; it was a note, not a required fix.
12. **FIXED.** S L125 (B4 and C run 1 are now in the commit list), S L219 and S L237 (`events.jsonl:11-12` at 19:48:01Z; run-record `endedUtc` 19:49:29Z).
13. **CLOSED.** No text change was needed. It is recorded at decisions.md:259-262 and :278. The repair says it used Edit only and read-only `sed -n` (reported, not observed).

ITEM ANSWERS
- **A6 (check 2): accurate.** S L477 reads "Met in substance; the manifest's literal hash rule not met (cannot match by construction)". It cites the manifests at :55-57 and :56, and `run-bounded-pipeline.sh` at :385, :388-395, :420-423 and :333. S L173 gives the full reasoning, and S L212 and L444 repeat the not-met status.
- **A10 (check 3): OPEN, with both bases and their figures.**
  - L11 basis (a): $11.53 pre-tax ($13.26 with tax) posted; projection $19.4-19.95 with tax; excludes the accident ($27.86 pre-tax, about $32.0 with tax).
  - The instructor's wording: the bill was $40.35 including $5.24 tax before window 1, citing instructor-approval :25 and :46.
  - The known unknowns are listed, and no "met" claim is left.
  - The EMR-timing wording is true.
  - One looseness, not a finding: S L421 says the orchestrator's $20.5-21.5 figure "counts basis (a) plus these". The cost-log line (:120-124) counts window 1-2 Anthropic and window-2 Voyage, not credits and not earlier-phase spend. This does not change OPEN.
- **Tests (check 4): yes to both.**
  - **Offsets.** The exports step runs from `06:00:00-06:00` (12:00Z) to `12:05:00Z` (B2) and to `12:02:30.500Z` (B4). Suppose `parse_ts` drops offsets: it strips them, or sets tzinfo to UTC unconditionally at :92-94. The start then reads 06:00Z and the durations become 21,900.0 s and 21,750.5 s, so the tests at :178-180 fail (they expect 300.0, 150.5 and 1.99). The test at :187 also fails (it expects 300.0).
  - **Scrub.** `requestMode` "000000000000" goes through `d_levels` (:383) into the CSV row. There it sits between commas, so `ACCOUNT_RE` (:34) matches it and `write_csv` (:161) replaces it. If `write_csv` stopped calling `scrub`, the cell would keep 000000000000. Then :191 fails, :193 fails, and :242 now fails too.
- **Nothing new wrong (check 5).**
  - The secrets scan of S L60-488 is clean.
  - Hypotheses are labelled: H1-H3, the A-to-B2 fixed costs, the 30-minute lifetime, the TLS reading, the SIGTERM delay, the exception link and class, the 403 signing cause and the cold start (S L201-203, L206, L255, L293-294, L374-375, L380, L439, L462).
  - All new numbers match their sources.
  - The only new defects are the citation and precision items N1, N3 and N4.

FINDINGS BY OWNER
- **experiment-engineer:** N1, N2, N3, N4
- **incident-responder (outside this diff, for the orchestrator to route):** the same README citations as N1, at docs/incidents/2026-11-28-f-api-task-stop.md:139, :141, :223
- **human (decisions, not defects):** the A10 basis; acceptance of the raw-file deviation

---
Orchestrator notes (not part of the reviewer's report):
- Archived verbatim; only the harness's two-space indent was removed. "S L<n>" refers to the saved repaired summary
  (sha256 03a920cf...8747).
- The L13 review passes (APPROVE). N1-N4 go to the human's gate: fix at save time or record for Phase 17.
- N1 in the incident record (wrong README file in three citations) is routed to incident-responder now, as a
  citation-only fix to its own file, no sbt. The service-engineer report carries the same citation (:94); it is
  archived evidence and is not edited.
