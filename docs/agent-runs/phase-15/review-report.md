STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 15 close, step 6 of docs/agent-runs/phase-15/prompt.md. Review of the L13 summary draft, the derivation script and its test, the derived outputs and the raw files.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool). Read, Grep and Glob only.
TEST RESULTS: as reported in the work order, not observed by me: the orchestrator re-ran `python3 -I experiments/tests/test_derive_phase15_tables.py` (9 OK) and verified the derived SHA256SUMS. I did not compute any hash.
VALIDATION RESULTS: I recomputed these by hand from the raw files, and they match the draft and `derived/`:
- **B:** every step time, converted from the EMR `-06:00` timestamps. Spark 1,966.2 s and 842.1 s, ratio 2.33. Pipeline 3,467 s and 2,069 s, ratio 1.68. Sum of steps 1.76, first-to-last 1.72, other 11 steps 1.18. Exports 276.1 s and 192.1 s. Runner cost inputs 2.90 and 2.917 node-hours, $0.696 and $0.700.
- **A:** 2,453 s, Spark 1,200.1 s, S3 sizes and export counts.
- **C:** the seed-end to desired-2 interval of 264.7 s, plus the 303.0, 878.8, 360.0, 2,078.8 and 0.2 s intervals, and the alarm conversions.
- **D:** c1 p50 17.43, p95 22.85, max 22.97. c10 and c50 status splits. The 204 application 429s and 20 gateway 429s, the two HTTP 000s, and the spend of $0.1159.
- **E:** per mode and group counts and latencies, 13 abstentions, the 202 timing, spend $0.202645.
- **F:** 34.0, 36.2, 36.8, 35.1, 36.9 and 40.4 s, 52 x 202 and 8 x 500, 670 and 174 polls all 403, replays 51/1/8, and 4 jobs in flight.
- **Vectors:** 9,500 in total. **A4** coverage figures. Clock offsets.
- **Secrets:** a grep of the draft (report lines 102-510) and of `experiments/results/phase-15/**` for ARNs, `s3://`, amazonaws hosts and bounded 12-digit runs found 0 matches.
ASSUMPTIONS:
- "Draft L<n>" means line n of the saved report file `/home/majorandres/.claude/projects/-home-majorandres-scholarchain/5c180c2c-76a3-4704-9e91-a2e1e8e80fd9/tool-results/toolu_011WGwJ2uQdmwZf5QKi7nTq9.txt`.
- I used the work order's severity words. BLOCKER is my role file's CRITICAL. No BLOCKER was found.
RISKS:
- The raw run folders still hold unredacted bucket names with the account number. Example: `metrics/emr-steps.json` in both B run folders, lines 49-51. That is expected before the archive step, and it makes the archive step mandatory before anything from `/tmp` reaches the repository.
- Raw data lives only under `/tmp/claude-1001/` until the archive runs.
MANUAL ACTION REQUIRED:
- The human decides the A10 basis (finding 2) and whether to accept the raw-file deviation (finding 5).
- After the repair round, the human saves `summary.md` and regenerates `experiments/results/phase-15/SHA256SUMS`. Today it covers only the 12 files under `derived/`, although draft L508 says it covers `summary.md`.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: one repair round by experiment-engineer on the draft text and the test, then a re-review. The human decides on A10 and the deviation at the Phase 15 gate.

VERDICT: REQUEST_CHANGES

## Findings (most severe first)

| # | Severity | File:line | Failing input / evidence | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MAJOR | Draft L204, L499. `experiments/manifests/exp-b-scale-2core.json:55-57` (the 4-core manifest has the same rule at :56) | **A6 is marked "Met", but the manifest's own comparison rule fails.** That rule says all seven fields, `configurationHash` included, must be equal, "otherwise the pair is not a comparison and the derived table says so". B2 and B4 hashes differ (`f68bad60…` against `216ddc10…`). Neither the draft nor the derive script states or checks the rule. The draft's guess, "it includes the run label or cluster size", is half wrong. L204 also says the two Spark steps have "identical arguments", but their `--j09` and `--er` paths differ (`run=sc-run-v1-bd9bb520…` against `run=sc-run-v1-a09b425d…`). | A grader comparing the manifest with the summary finds an instructor condition declared met against a pre-registered rule the record says was broken. | experiment-engineer | Read both pipeline records, `scripts/run-bounded-pipeline.sh:326-335, 385, 388-395, 420-423`, `scripts/emr/stage-args/dblp-only/spark.json:21-22`, both `03-emr-describe-cluster.json` files and both `emr-steps.json` files. Details under "A6 determination" below. |
| 2 | MAJOR | Draft L503, L445, L446 | **A10 is marked "Met on the estimate" on a basis the instructor never approved.** The figure used is the L11 basis (a): about $19.4-19.95 with tax, which excludes the Nov 21-22 accident ($27.86 pre-tax; `cost-log.md:8`). A10 is "AWS before credits plus all API costs" (`instructor-approval-2026-11-19.md:25, 46`). No record shows the instructor accepting that exclusion. A grep for "accident" in docs/agent-runs outside phase-15 finds nothing relevant. The November bill was already $40.35 with tax before window 1 (`cost-log.md:7`). The draft's sum also leaves out Voyage (about $0.44, its own L426) and earlier-phase Anthropic spend. `cost-log.md:120-124` puts the A10 total at $20.5-21.5 with tax. The row also says "EMR was off whenever no pipeline step ran", which `cost-log.md:23-27, 58` contradicts. A's cluster ran to about 18:55Z, after its pipeline ended at 18:37:34Z. B4's cluster ran to about 17:28Z, after its pipeline ended at 17:00:19Z ("incl. the collection and runtime-plan wait"). | A condition is reported met although, on the instructor's wording and the whole-month bill, it is not met or cannot yet be decided. | experiment-engineer (text); the basis is a human decision | Read cost-log.md in full, the instructor-approval file and human-approvals.md. Grep for "accident" across docs/agent-runs. |
| 3 | MINOR | Draft L402, L477-484 | **F is stale on the shutdown diagnosis.** L402 says "Whether a stop should mark in-flight jobs is routed to service-engineer". `decisions.md:263-268` records that diagnosis as done: the verdict is "partly a defect". The shutdown hook has no drain and calls `shutdownNow` (`ServiceMain.scala:148-151`, `HttpLayer.scala:400-404, :284`, `QueryService.scala:508-514`), and it is a Phase 17 known limit. The draft never mentions the defect. It also never mentions the SIGTERM delay of about 10-12 s, which service-engineer labels a hypothesis (`agent-report-service-engineer-f-api-stop-look.md:73`). | The explanation of F's lost job is incomplete, and the known-limits list misses one decided limit. | experiment-engineer | Read the service-engineer report and decisions.md C1. |
| 4 | MINOR | Draft L408, L479 against L484 | **The 403 cause is labelled inconsistently.** L484 lists it as a hypothesis ("by elimination, not reproduced"). L479 states "colon paths signed with curl `--aws-sigv4` get 403" as fact. L408 asserts it is "the same failure as decision K34". | This breaks the summary's own rule that hypotheses are labelled. | experiment-engineer | Re-read the cited lines. |
| 5 | MINOR | Draft L110-112, L508-509 | **The deviation statement is clear on what, why and the ask, but incomplete.** (a) The run folders of A, B2, B4, C1, C2 and F1 have no `SHA256SUMS` at all, against L6. L509 reads as if every raw result has an integrity record. (b) `archive-evidence.sh:174-180` skips every extensionless file, including all `SHA256SUMS`, `07-SHA256SUMS`, `08-SHA256SUMS` and `SHA256SUMS-final`. It also rewrites bytes during redaction (:271-278), so the archived copies cannot be checked against the collection-time sums. (c) Until the archive runs, the raw data exists only under `/tmp`. | The human accepts the deviation without the full integrity and data-loss picture. | experiment-engineer | Glob of every run folder. Read archive-evidence.sh lines 169-191 and 269-298. |
| 6 | MINOR | Draft L486, L509. Raw collection files | **Collection files have `<account-id>` spliced into hex IDs, and the draft does not say so.** 75 occurrences in 5 files under `exp-e-retrieval-modes-2rep-extra/`, and 44 in 3 files under `exp-a-baseline-extra/`. Examples: `04-emr-list-steps.json:149` (the ER jar sha256), and job and query IDs in `02-per-mode-group.json` and `04-spend-E.json`. The runner-written run folders are clean. The derive script's bounded regex is not the cause. | Some IDs and hashes in the archived evidence cannot be re-linked or verified, and the draft says the raw file behind each collection number is in its folder. | experiment-engineer (disclose; raw files are not edited) | Grep for `[0-9a-f]<account-id>|<account-id>[0-9a-f]` in both results folders. |
| 7 | MINOR | Draft L178, L231 | "EMR fee only" is wrong. The raw `cost-inputs.json:10` says "EC2 plus EMR fee; excludes EBS, NAT", and $0.24 per node-hour is the all-in EC2 plus EMR rate (`infra/terraform/README.md:121`). | The cost basis is mislabelled. | experiment-engineer | Read the three cost-inputs files. |
| 8 | MINOR | Draft L237 | The draft says only "the Spark jar sha256 is the same" between A and B. The entity-resolution jar differs: A `ee56874e…ef2da`, B `a20af84a…a88b`, at line 53 of the A and B2 pipeline records. | The A-to-B entity-resolution step change (26.1 s to 56.1 s) mixes jar versions, and the draft does not say so. | experiment-engineer | Read the A and B pipeline records. |
| 9 | MINOR | Draft L350 | "The client labels an abstention `SUCCEEDED` with 0 claims." The vector-mode T abstention has 1 claim (`load-vector/requests-w1.tsv:8`: `SUCCEEDED 1 INSUFFICIENT_EVIDENCE`). `derived/tables.md:130` shows the same. | A factual over-generalization, 1 of 13. | experiment-engineer | Grep of the vector TSVs. |
| 10 | MINOR | Draft L494 | The A1 row cites "Phase 14 run 8" without its size. Run 8 is `ap7-tier-small-8`: tier-small, 56,345 works, 250,678 mentions (`phase-14/final-report.md:27, 34`). That is the same slice as B and larger than A. | A11 asks for actual dataset sizes, and the reader cannot judge "small". | experiment-engineer | Read the phase-14 final report. |
| 11 | MINOR | `experiments/tests/test_derive_phase15_tables.py:41-44, 89-99, 163-169, 213-218` | **Two named behaviours are not exercised by the test.** (a) The UTC conversion: in the B fixture both ends of every step carry the same `-06:00`, and the C fixture uses `+00:00`. A `parse_ts` that dropped offsets would still pass, although real C intervals mix `Z` and `-06:00`. (b) The output scrub: the fixture holds no 12-digit number, so the test passes even if `write_csv` stopped calling `scrub`. Only `test_scrub` covers the function directly. Note: `c_durations` uses the first AlarmHigh transition in file order and the latest AlarmLow ALARM. That is correct for this data, which is chronological with one transition each (`05-alarm-history.json`), but untested otherwise. | These tests would pass with broken behaviour. The current outputs are correct (my recomputation). | experiment-engineer | Read the test and the script. |
| 12 | MINOR | Draft L160, L268 | L160 leaves B4 (and C run 1) out of the commit list. L268 pairs `end` with 19:49:29Z, but `events.jsonl:12` has `end` at 19:48:01Z. 19:49:29Z is the run record's `endedUtc`. | Text precision. | experiment-engineer | Read events.jsonl and run-record.json. |
| 13 | MINOR | `agent-report-experiment-engineer-l13-summary.md` (saved report L41); `prompt.md:113` | The agent edited `derive_phase15_tables.py` with a `python3 -` heredoc, against "Files change only through Write or Edit". The agent disclosed it, and decisions.md:278 records it. | Process breach. I found no content defect in the script as it stands. | experiment-engineer | Agent disclosure; read the script in full. |

### A6 determination (work order item)
`configurationHash` is the sha256 of the canonical Step Functions execution input (`run-bounded-pipeline.sh:420-423`). That input contains three things:
- **The cluster ID** (`:385`). The two B runs used separate clusters, `j-06567512…` and `j-00209213…`.
- **Every filled stage-argument array** (`:388-395`). These embed `@RUN_SEG@` and `@RUN_HEX@` (for example `spark.json:21-22`).
- **The run label, indirectly.** `run_hex` hashes the run label (`:333`), and the labels differ by design (D4).

So the hash cannot match across two runs, by construction. The core-node count is not in the hash.

The evidence supports "the same configuration" in substance:
- Equal commit, stage-argument file sha256s and the jar, wrapper and bootstrap sha256s.
- Equal `ReleaseLabel` emr-7.14.0, `OSReleaseLabel` 2023.12.20261117.0, Hadoop 3.4.2 and Spark 3.5.8.
- Empty `Configurations`, the same `m5.xlarge` instances and the same 32 GB EBS volumes.

The defect is in the reporting, not the experiment:
- The manifest's rule cannot be met as written.
- The draft calls A6 "Met" without stating this, and its cause guess is partly wrong.

Repair: state the hash's composition with these citations, say that the pre-registered `configurationHash` criterion was not met literally and why, and list the equal fields.

### Checked and found sound
- **Failed and cut runs are all present:** C run 1; C run 2's runner failure and manual purge; F attempt 1; F's invalid poll counts; the exit-3 embed; the E 202; the 13 abstentions; D-c100; worker F; the 4-repeat E; exp-b-burst; W1-K1; the refused toggles-off-1; load attempt 1; both DEPLOYED-SMOKE-FAILED records; the cold-start smoke.
- **Timestamps:** UTC throughout, and the `-06:00` conversions are correct.
- **Hypotheses:** H1-H3, the cold start, the TLS reading and the exception link are labelled.
- **Script:** deterministic (sorted globs, insertion-ordered dicts, stable sort), standard library plus optional matplotlib, and no undocumented result-biasing constant.

## Findings by owner
- **experiment-engineer:** 1, 2 (text), 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13
- **human (decision, not a defect):** 2 (the A10 basis and the treatment of the Nov 21-22 accident), 5 (accepting the deviation)

---
Orchestrator notes (not part of the reviewer's report):
- Archived verbatim; only the harness's two-space indent was removed. Draft line numbers refer to the saved report
  (sha256 dde5aad8...6c8e).
- One repair round routed to experiment-engineer (findings 1, 3-12 and the A10 text of finding 2). The repaired
  summary comes back as text, because the harness refuses the subagent's write. The test fix (finding 11) is written
  in experiments/tests/. Then a re-review.
- Finding 2 is the human's decision: the instructor's A10 wording against the L11 basis (a) and the Nov 21-22
  accident. The repair states A10 as open, with both figures, instead of "met".
- Finding 13 is already recorded (decisions.md C1). The orchestrator made the same kind of breach the same night
  (cost-log.md heredoc, also recorded).
