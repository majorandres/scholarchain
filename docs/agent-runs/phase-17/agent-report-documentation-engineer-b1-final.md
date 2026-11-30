# Agent report: documentation-engineer, wave B1-final (Phase 17 Part B)

Saved verbatim by the orchestrator on 2026-11-29; only the harness's two-space indent was removed. Two hand-backs:
the main run (subagent tokens 124,419; 63 tool uses; 194 s) and the follow-up after the orchestrator sent the
clean-checkout counts by message (130,216 cumulative; 8 tool uses; 22 s).

## Main run

```text
STATUS: COMPLETE (items 1, 2, 4, 5, 7 done; item 3, the clean-checkout markers, left open because no message with the counts arrived)
OWNER: documentation-engineer
WORK ORDER: Phase 17 Part B, wave B1-final (cleanup, cost and clean-checkout fill-in)
FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/README.md
- /home/majorandres/scholarchain/docs/deliverables.md
- /home/majorandres/scholarchain/reports/final-report.md
- /home/majorandres/scholarchain/docs/runbook.md
- /home/majorandres/scholarchain/docs/demo-script.md
- /home/majorandres/scholarchain/docs/evaluation.md
- /home/majorandres/scholarchain/docs/threat-model.md
- /home/majorandres/scholarchain/docs/architecture.md
OUTPUTS: /tmp/claude-1001/p17/link-check-2.log
COMMANDS RUN: reads (Read, grep, sed -n, ls) of the records and documents; `python3 -I <scratchpad>/linkcheck.py /home/majorandres/scholarchain /tmp/claude-1001/p17/link-check-2.log` (rc 0); `cd experiments/results/phase-16 && sha256sum -c --quiet SHA256SUMS`; one `ls` of the linked record files. One command was blocked by the guard (see VALIDATION RESULTS).
TEST RESULTS: no sbt run, as instructed. Phase 16 freeze check: `sha256sum -c --quiet SHA256SUMS` rc=0, with no output.
VALIDATION RESULTS:
- Link check, totals per file (relative links | resolved | broken | expected later):
  - README.md: 162 | 105 | 0 | 57
  - docs/agents.md: 0 | 0 | 0 | 0
  - docs/api.md: 66 | 66 | 0 | 0
  - docs/architecture.md: 64 | 60 | 0 | 4
  - docs/data-lake...: n/a. docs/data-lineage.md: 57 | 57 | 0 | 0
  - docs/deliverables.md: 249 | 234 | 0 | 15
  - docs/demo-script.md: 98 | 84 | 0 | 14
  - docs/evaluation.md: 207 | 207 | 0 | 0
  - docs/runbook.md: 87 | 69 | 0 | 18
  - docs/service-limits.md: 41 | 41 | 0 | 0
  - docs/spark-driver-collects.md: 0 | 0 | 0 | 0
  - docs/threat-model.md: 128 | 122 | 0 | 6
  - reports/final-report.md: 214 | 202 | 1 | 11
  - TOTAL: 1373 | 1247 | 1 | 125
- The one BROKEN link is the expected one: reports/final-report.md:638 -> docs/agent-runs/phase-17/final-report.md (the orchestrator writes it later). No other link is broken.
- The checker puts every link under `docs/agent-runs/phase-17/logs/` in "expected later". I checked by hand with `ls` that every record I linked exists: the 5 files in logs/cleanup/, cleanup-final.log, cleanup-rehearsal.log, replay/25-check.log, replay/L11-terraform.log, and in evidence/p17-final/ archive-record.json, evidence-manifest.sha256, dynamodb/RunLedger.json, dynamodb/EvidenceBundle.json and records/. Links still pending: clean-checkout-check.log (none written yet, because the counts are open), final-report.md, and reports/releases/release-manifest.json (threat-model.md:519).
- Guard block (not retried or worked around): one compound command that piped the link-check log through `sed 's/.* -> //'` and then ran the sha256sum check. Class K1 (the `.*` segment can match the `.aws` directory). I replaced it with a plain `ls` and a separate `sha256sum -c`; the block-triggering existence loop was not rerun in any other form.
ASSUMPTIONS:
- The post-cleanup check time is written as 19:40 UTC. The work order said 19:38, but the first line of post-cleanup-check.log reads 2026-11-29T19:40:18Z, so I followed the log. Please confirm, or tell me to change it.
- "An unrelated project's resources" is the only wording used for the CDK bootstrap repository and the WikiVerifyStack tables.
- The retained 13, named by kind from will-keep.txt: for each of the reports and logs buckets, the bucket, lifecycle configuration, ownership controls, bucket policy, public access block and SSE configuration (12), plus versioning for reports only (1). The 26 data sources are called "not resources". The state bucket is described as in neither list.
RISKS: The statement that the script's cleanup mode deletes the two secret containers without a recovery window comes from the runbook and the module, not from the cleanup logs. I labelled it "not replayed" in the final report. The post-cleanup check does show zero ScholarChain secrets. The "11 changed of 16 planned; the other 5 bucket policies not confirmed identical" wording is stated as observed, in the README, runbook, deliverables and final report. Clean-checkout markers remain open until the B3-t counts arrive. The checker treats all links under phase-17/logs/ as expected-later, so its "expected later" count (125) hides real checks. I did them by hand for the existing files.
MANUAL ACTION REQUIRED: Send me the B3-t clean-checkout result if the five clean-checkout markers should be filled in this wave. The human copies clean-checkout-check.log into docs/agent-runs/phase-17/logs/. The B4 markers stay for the human.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: the orchestrator sends the clean-checkout counts for a short follow-up fill. Then B4 (release manifest by documentation-engineer, and the human's B4 edits), then code-reviewer's re-review.

Markers filled (file:line after edit, approximate where several sit together):
- Billed totals (item 1):
  - docs/evaluation.md: 6.2 table row (line 667) plus a new "Billed totals, label aws, billed, as posted" paragraph (668 onward); 9.1 table row (about 1060); 9.3 billed bullet (about 1093); 10.2 A10 bullet (about 1138), with both bases and the A11 credits. No measured value, table value or frozen link was changed.
  - reports/final-report.md section 20: the closing paragraphs (about lines 733 to 755), carrying billed totals, A10 on both bases, A11 and the provider totals. The section 20 intro sentence "none is a final billed total" was updated. Line 39 was updated for the cleanup date.
  - README.md: the A10 bullet in section 9 (line about 688).
  - docs/deliverables.md: D16 status and D18 status.
- Cleanup and D20 (item 2):
  - README.md: line 23 (deployed application), line 29 (inventories), line 99, section 8.7 (intro, the "What was observed on 2026-11-29" block, the old destroy-not-run sentence), the L-table A10 row, the D20 row, and the submission-checklist inventory row.
  - docs/deliverables.md: the intro date line, the "final state versus archived plan" row, and D20 (new rows for the evidence archive and final cleanup, a retained-state paragraph, status changed to delivered).
  - reports/final-report.md section 25 "Cleanup rehearsal and inventories (D20)" (about lines 870 to 884); all mentions of "planned for 2026-11-30" corrected, except the deadline-extension lines 70 to 71, which are the instructor's deadline and were left alone.
  - docs/runbook.md: header (line 8), section 9 intro, the evidence-bucket sentence, step 2 (rehearsal observed), step 4 (new "What was observed on 2026-11-29 (D20)" block), step 5 (retained resources by kind), the `--delete-evidence-buckets` sentence, and section 10.
  - docs/demo-script.md: item 22 table row, section 22 body, and the "Gaps" lines about Monday and the live stack.
  - docs/threat-model.md: the cleanup rehearsal bullet (about line 426 to 436).
  - docs/architecture.md: line 8.
- Item 4 (manual steps): reports/final-report.md about line 671, replaced with the done and still-to-come lists, citing the orchestrator notes and billed-totals.md.
- Item 5 (factory counts): reports/final-report.md line 638, now a link to docs/agent-runs/phase-17/final-report.md, section "Factory counts" (the one expected-later broken link).

Markers left:
- Clean-checkout (waiting for the message): reports/final-report.md:518; docs/threat-model.md:6; docs/demo-script.md:158 and :294; docs/deliverables.md:89. The README has no clean-checkout marker of its own; its L3 row (line 779) still names the B3 run without counts.
- Release manifest (B4): reports/final-report.md:917 "release-manifest fields without a record". Plus descriptive mentions of the marker kinds at reports/final-report.md:29 and docs/deliverables.md:16.
- HUMAN B4 markers, untouched: README.md 3, 22, 27, 28, 91, 241, 580, 823, 836, 843, 844, 849; reports/final-report.md 3, 9, 33 (description), 916; docs/demo-script.md 9, 73, 433; docs/deliverables.md 18 (description), 35, 36, 37, 77, 329, 420, 430.

sha256sum -c rc (cd experiments/results/phase-16 && sha256sum -c --quiet SHA256SUMS): 0.

Replayed commands:
- `python3 -I .../scratchpad/linkcheck.py /home/majorandres/scholarchain /tmp/claude-1001/p17/link-check-2.log`: rc 0, "done [1373, 1247, 1, 125]".
- `sha256sum -c --quiet SHA256SUMS` in experiments/results/phase-16: rc 0, no output.
- `ls` of the 13 linked record files and 2 folders: all exist.

Not replayed (the AWS items, documented from the human's logs only): `cleanup.sh --list-only`, `cleanup.sh --yes-destroy-course`, `archive-evidence.sh --phase 17 --label p17-final --export-dynamodb`, the post-cleanup read-only counts, and the billed-total readings. Evidence: docs/agent-runs/phase-17/logs/cleanup-rehearsal.log, cleanup-final.log, logs/cleanup/*, evidence/p17-final/*, billed-totals.md.

Link check: see the totals above and /tmp/claude-1001/p17/link-check-2.log. One unresolved link (final-report.md, expected later), no other defect.
```

## Follow-up after the clean-checkout counts

```text
STATUS: COMPLETE. All five clean-checkout markers and the README L3 row are filled with the B3-t facts exactly as sent (label: local, no per-project attribution). I ran no sbt and no link check after these edits.

FILES MODIFIED: /home/majorandres/scholarchain/reports/final-report.md, /home/majorandres/scholarchain/docs/threat-model.md, /home/majorandres/scholarchain/docs/demo-script.md, /home/majorandres/scholarchain/docs/deliverables.md, /home/majorandres/scholarchain/README.md

Markers filled (line numbers as of the earlier grep, before these edits):
- reports/final-report.md:518 (section 19). It carries the full facts, links the log and test-engineer's report, and states the line-for-line equality with 062bc7b.
- docs/threat-model.md:6
- docs/demo-script.md:158 and :294
- docs/deliverables.md:89 (D1 evidence row)
- README.md L3 row (about line 779). It is a "Clean checkout" sentence with the full facts, placed before "Recorded:".

Markers left: no clean-checkout markers remain.
- The release-manifest marker at reports/final-report.md:917 and every HUMAN B4 marker are untouched.
- The descriptive mentions of the marker kinds are also untouched: reports/final-report.md:29 and docs/deliverables.md:16.

New links added: docs/agent-runs/phase-17/logs/clean-checkout-check.log (expected later; the human copies it now) and docs/agent-runs/phase-17/agent-report-test-engineer-b3t.md (the file was not in the directory listing I took before the edits; if it is not archived yet, those links will not resolve).

RISKS: The earlier link-check-2.log predates these edits.
```

---
Orchestrator notes (2026-11-29):
- The post-cleanup check time: the log's first line reads 2026-11-29T19:40:18Z; the human's message said 19:38. The
  log wins (19:40).
- The orchestrator rechecked every "expected later" target of `link-check-2.log`, resolving each link from its source
  file's folder: all exist except `reports/releases/release-manifest.json` (B4), `logs/clean-checkout-check.log`
  (the human's copy) and `docs/agent-runs/phase-17/final-report.md` (the orchestrator's). (A first attempt resolved
  them from the repository root, which was wrong; a second was blocked by W4 on a `$S` redirect target and rerun with
  literal paths.)
- `agent-report-test-engineer-b3t.md` was archived just before the follow-up; its links resolve.
- The B4 run reruns the link check after the manifest exists.
