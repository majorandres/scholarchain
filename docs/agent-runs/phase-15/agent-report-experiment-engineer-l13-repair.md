STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: Phase 15 close, repair round (prompt.md step 6): repair the L13 summary draft and the derive test after code-reviewer's REQUEST_CHANGES.
FILES CREATED: none
FILES MODIFIED: /home/majorandres/scholarchain/experiments/tests/test_derive_phase15_tables.py (Edit tool only)
COMMANDS RUN:
- Read of the review, the draft (lines 95-510), both Phase 15 service-engineer and incident records, the test and the script (lines 30-180).
- Read-only `sed -n` of docs/agent-runs/phase-15/cost-log.md and docs/agent-runs/instructor-approval-2026-11-19.md, to cite finding 2 correctly.
- `python3 -I experiments/tests/test_derive_phase15_tables.py` (run once after the edits).
- No sbt, check.sh, build, load test, AWS call or commit. No shell writes. No stop hook named `sbt check` appeared.
TEST RESULTS: `python3 -I experiments/tests/test_derive_phase15_tables.py`: Ran 12 tests, OK (it was 9 before; 3 added). I did not mutate the script to watch the new tests fail. Reason: the order allows no script change and no shell writes. By reading the code, the offset test fails if `parse_ts` drops offsets (the "exports" step would read about 21,900 s, not 300.0 and 150.5 s), and the scrub test fails if `write_csv` stops calling `scrub` (the `requestMode` cell would keep `000000000000`).
VALIDATION RESULTS:
- The script `experiments/scripts/derive_phase15_tables.py` was NOT changed. No new test exposed a defect.
- The derived outputs are unchanged, so I did not re-run the script. `experiments/results/phase-15/SHA256SUMS` is unchanged and still covers the 12 files under `derived/`. I did not recompute it.
- The summary text below names no account ID, bucket or ARN. I grepped the draft by reading it.
ASSUMPTIONS:
- The review's figures (hash composition, ER jar sha prefixes, the 75 and 44 splice counts, vector TSV line, A's cost-log lines) are taken from the review and the files I read. I did not recompute them.
- "Seven fields" for the manifest rule is the review's wording. I did not open the manifests.
- Cost-log lines I read confirm: the Nov bill of $40.35 with tax (cost-log.md:7), the accident ($27.86 pre-tax), A's cluster to about 18:55Z, B4's cluster to about 17:28Z, and the A10 total of $20.5-21.5 with tax.
RISKS:
- The A10 text states OPEN. Both figures are estimates; the bills come at Phase 16.
- SHA256SUMS does not cover summary.md. The human adds its hash after saving, if wanted. The summary text now says so (section 14).
- Raw data lives only under /tmp/claude-1001/ until the archive runs.
MANUAL ACTION REQUIRED:
- The human saves the marked text as experiments/results/phase-15/summary.md. The harness refused my write.
- The human decides the A10 basis (finding 2) and whether to accept the raw-file deviation (finding 5).
- The human runs archive-evidence.sh, and copies the extensionless SHA256SUMS files by hand if wanted.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: re-review by code-reviewer, then the human's Phase 15 gate decisions on A10 and the deviation.

## Run record
No run in this round. The summary reports the runs of windows 1 and 2 (Region us-east-1; commits fbe11ac9839e, 69d41a627267, 60cd923344d3; run IDs are in the summary sections 0, 3-8). This round re-measured nothing and made no AWS call.

## Raw result locations
Unchanged and untouched. The planned evidence paths are in summary section 0. The raw folders are under /tmp/claude-1001/phase-15-results and /tmp/claude-1001/phase-15-w2-results until the archive step.

## Observed measurements
Only the offline test count: 12 OK. All other numbers in the summary come from the raw files via the earlier draft. The review recomputed them and found them matching.

## Failed runs
None in this round. The failed runs of the phase are all kept in the summary (sections 3 to 8, 11).

## Findings: what changed and where
- 1: sections 4 (Run record) and 13 (A6 row). The hash composition is stated. The manifest's literal hash criterion is marked not met, with the reason (cannot match by construction). The equal fields and the differing fields are listed, including the `--j09` and `--er` run paths. "Identical arguments" is corrected. The wrong guess is removed. A6 is now "met in substance; the manifest's literal hash rule not met (cannot match by construction)". The manifests are untouched.
- 2: sections 10 (a new A10 basis bullet; the EMR-timing wording corrected) and 13 (A10 row is OPEN). Both figures and their bases are stated. Voyage and earlier-phase Anthropic spend are listed as known-unknowns. "EMR was off whenever no pipeline step ran" is replaced with the cost-log facts.
- 3: sections 8 (Interpretation, Failures), 12 (known limits and hypotheses) and 13 (A9 note not needed). The shutdown defect is added as a Phase 17 known limit, with file:line. The SIGTERM-delay hypothesis is added. INC-2026-11-28-F-API is cited. The stale "routed to service-engineer" sentence is removed.
- 4: sections 8 (Failures, 403 cause) and 12 (runner limits). The 403 cause is labelled a hypothesis in every place.
- 5: sections 0 and 14. The deviation statement now includes: run folders of A, B2, B4, C1, C2 and F1 have no SHA256SUMS; the archive skips extensionless files and rewrites bytes when redacting, so archived copies cannot be checked against collection-time sums; until the archive runs, the raw data exists only under /tmp. Section 14 no longer claims SHA256SUMS covers summary.md.
- 6: sections 0, 12 (last bullet) and 14. The `<account-id>` splices in hex IDs are disclosed, with counts (75 in 5 files, 44 in 3 files).
- 7: sections 3, 4 and 10. "EMR fee only" is replaced by the correct basis: EC2 plus EMR fee at $0.24 per node-hour, excluding EBS and NAT.
- 8: section 4 (Interpretation, A to B2). The entity-resolution jar differs between A and B, so the 26.1 s to 56.1 s step change mixes jar versions.
- 9: section 7 (Measured, Abstentions). The vector-mode abstentions: 12 have 0 claims, and the T abstention has 1 claim.
- 10: section 13 (A1 row). Run 8 is `ap7-tier-small-8`, with 56,345 works and 250,678 mentions, the same slice as B and larger than A.
- 11: the test file. Three tests were added: a mixed `Z` and `-06:00` "exports" step in both B fixtures (300.0 s and 150.5 s), a direct `parse_ts` check, and a bounded 12-digit placeholder in the D `requestMode` that must come out as `<account-id>`. 12 tests, OK.
- 12: sections 2 (commit list now includes B4 and C run 1) and 5 (`end` event at 19:48:01Z; 19:49:29Z is the run record's `endedUtc`).
- 13: nothing to change. I used only Write and Edit for files.

[Repaired summary text: lines 60-488 of the agent's full report, between "===== BEGIN summary.md =====" (line 59) and
"===== END summary.md =====" (line 489). Not retyped here. See the orchestrator notes.]

---
Orchestrator notes (not part of the agent's report):
- Archived verbatim up to the marked summary text (report lines 1-57). The repaired summary is kept unchanged in the
  harness's saved output, /home/majorandres/.claude/projects/-home-majorandres-scholarchain/5c180c2c-76a3-4704-9e91-a2e1e8e80fd9/tool-results/toolu_01U8hHNKRM2kLbHr66UQwrgG.txt,
  sha256 03a920cf55c2387e5179fe04b7408d018d1011684cb795fe6f3f6356feb78747. summary.md is lines 60 to 488 of that
  file. This text supersedes the first draft (toolu_011WGwJ2...).
- Orchestrator checks: the test re-run gives "Ran 12 tests ... OK". The account-shaped scan of the saved report
  finds 1 hit, the placeholder 000000000000 in the TEST RESULTS line (not in the summary text). The tree has the
  expected untracked experiments/** files and docs/incidents/, plus the modified docs/demo-script.md.
- The new tests' ability to fail on broken behaviour is argued from the code, not shown by a mutation. The re-review
  checks that by reading.
- Sent to code-reviewer for the re-review.
