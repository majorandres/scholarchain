STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: phase-16 W1-F (add the masked-key cross-check, H-12 consistency, gates, freeze). Decision D-W1E-1 (g4-06 is "affected, handled") and D-W1E-2 applied. All 8 gates passed in order. The results folder is frozen and nothing under experiments/results/phase-16/ was changed after the freeze.

FILES CREATED:
- experiments/results/phase-16/SHA256SUMS (written by freeze.py)
- experiments/results/phase-16/7-reproducibility/masked-key-resolution.csv (script output)

FILES MODIFIED:
- experiments/evaluation/g7_masked.py (new `masked_key_details`, writes masked-key-resolution.csv, g4-06 outcome text, g4 join line numbers)
- experiments/evaluation/g7_reproducibility.py (new measure g7.masked.affected_keys_resolved_uniquely)
- experiments/evaluation/g4_answers.py (wildcard check at the nearest-start-time fallback, new measure, rule text extended)
- experiments/evaluation/g6_factory.py (evidence-7.csv columns dropped, count-7 row of not-derived.csv)
- experiments/results/phase-16/INPUTS.sha256 rebuilt: 1,814 entries, 0 differences
- Regenerated outputs: 4-answers/{aws-answers.csv, aws-source-rules.json, summary.json}, 6-factory/{evidence-7.csv, not-derived.csv}, 7-reproducibility/{masked-joins.csv, summary.json}

COMMANDS RUN:
- Edits with Edit only.
- A scratch join-line check (every cited line contains its code text).
- `inputs.py build` and `check`, then `sha256sum -c --quiet experiments/results/phase-16/INPUTS.sha256`.
- g4, g6 and g7 twice into /tmp/claude-1001/p16-w1f/a and /b, then `diff -r`.
- g4, g6 and g7 into the default out-root.
- `regenerate.py pre-freeze-3 --against tree`.
- The output scan.
- `freeze.py`.
- `cd experiments/results/phase-16 && sha256sum -c --quiet SHA256SUMS`.
- `regenerate.py post-freeze-1 --against sha256sums`.
- No AWS, sbt or git write.

TEST RESULTS:
- Gate 1: INPUTS check "1814 entries, 0 differences"; `sha256sum -c` OK.
- Gate 2: `diff -r` of a and b identical.
- Gate 4: ALL EQUAL (stdout below).
- Gate 5 (output scan): 82 non-PNG files, 6 PNGs skipped. 12-digit numbers outside hashes 0; emails 0; `/home/` 0; `/tmp/` 0; `/mnt/` 1 (the accepted hit, 6-factory/evidence-4.csv:149); ANTHROPIC 0; VOYAGE_API 0; AKIA 0; key-shaped `sk-` 0.
- Gate 6 stdout: `freeze: 88 files -> /home/majorandres/scholarchain/experiments/results/phase-16/SHA256SUMS`
- Gate 7: `sha256sum -c --quiet SHA256SUMS` OK. SHA256SUMS sha256: b7caaad4d0869ff4b90a921571730df7be32137fa10160930f5958c4b0ec71fa. It has 88 lines.
- Gate 8: ALL EQUAL (stdout below).

New measures:
- `g7.masked.affected_keys_resolved_uniquely` = 8, n = 8 ("8 of 8").
- `aws.e.masked_queryid_fallback_agrees_with_wildcard` = 2, n = 2. Rows fused/G/q1/r0 and vector/G/q1/r0 both agree.
- Unchanged: `g7.masked.joins_affected` = 2 (g3-02, g4-06) and `g7.masked.only_w1a_affected` = false.
- g4 now has 132 measures (131 plus the new one). No other figure changed: in aws-answers.csv only the rule text of lines 10 and 74 is extended (now ending "...nearest start time (0.30 s); wildcard match of the masked spend queryId agrees" and the 1.40 s equivalent).
- The g4 script exits 3 before writing if any row disagrees; none did.

Updated g4-06 outcome text (masked-joins.csv):
"affected, handled (a spend row whose queryId is not in the scan is linked to an unattributed bundle by the nearest request start time inside the E run window (5 s tolerance), join g4-07; group 4 measure aws.e.masked_queryid_fallback_agrees_with_wildcard shows the wildcard match equals that bundle (2 of 2), and masked-key-resolution.csv lists each key)"

masked-key-resolution.csv, all 8 rows (columns: join_id, file, location, masked value as stored, number of full values matching on the other side, matched full value). The file path for g3-02 is docs/agent-runs/phase-15/evidence/p15-w2/experiments/exp-e-retrieval-modes-2rep-extra/05-audit-scan-masked.json. The matched full value is the same for all six g3-02 rows.
- g3-02 | line 1212 col 214 | 4d216c710013c27468ed967c5aeedd3bdbf<account-id>e6e896d0ee10a0351 | 1 | 4d216c710013c27468ed967c5aeedd3bdbf635323300444e6e896d0ee10a0351
- g3-02 | line 1338 col 214 | (same masked value) | 1 | (same full value)
- g3-02 | line 680 col 214 | (same masked value) | 1 | (same full value)
- g3-02 | line 792 col 214 | (same masked value) | 1 | (same full value)
- g3-02 | line 834 col 214 | (same masked value) | 1 | (same full value)
- g3-02 | line 92 col 214 | (same masked value) | 1 | (same full value)
- g4-06 | .../exp-e-retrieval-modes-2rep-extra/04-spend-E-per-request.tsv | line 4 col 82 | sc-query:v1:31a4b7896d32385eb430401b9990c6c1f855e7000d<account-id>ccbed717d5 | 1 | sc-query:v1:31a4b7896d32385eb430401b9990c6c1f855e7000d445287680577ccbed717d5
- g4-06 | same file | line 68 col 80 | sc-query:v1:1a35b501725f30d897ad8b07378d77c<account-id>dd622df3730291817b234 | 1 | sc-query:v1:1a35b501725f30d897ad8b07378d77c872354793179dd622df3730291817b234

Line numbers corrected in g7_masked.py (old to new, all in g4_answers.py):
- g4-01 211 to 212; g4-02 238 to 239; g4-03 562 to 569; g4-04 310 to 311; g4-05 348 to 349; g4-06 357 to 358; g4-07 376 to 377; g4-08 387 to 394; g4-09 392 to 399; g4-10 402 to 409; g4-11 548 to 555; g4-12 558 to 565; g4-13 810 to 825; g4-14 831 to 846; g4-15 915 to 930; g4-16 927 to 942.
- No other group's line numbers moved. The check now reports "68 joins; 0 bad lines".

Task 2:
- evidence-7.csv header is now `phase,file,line,text,class,hook,where`; the two empty columns are gone.
- The count-7 row of not-derived.csv reads: "Classification of each candidate (stopped an unsafe action, or a false block) is not derived and needs human judgment (known limit, decision H-12)".

Regenerate stdout, step 4 (verbatim):
```
regenerate: label=pre-freeze-3 against=tree groups=g1,g2,g3,g4,g5,g6,g7
g1: g1_entity_resolution.py rc=0
g2: g2_graph.py rc=0
g3: g3_retrieval.py rc=0
g4: g4_answers.py rc=0
g5: g5_performance.py rc=0
g6: g6_factory.py rc=0
g7: g7_reproducibility.py rc=0
files regenerated: 86
files in baseline (tree): 86
equal: 86
differing: 0
missing in baseline (regenerated only): 0
missing in regenerated (baseline only): 0
RESULT: ALL EQUAL
```
Regenerate stdout, step 8 (verbatim):
```
regenerate: label=post-freeze-1 against=sha256sums groups=g1,g2,g3,g4,g5,g6,g7
g1: g1_entity_resolution.py rc=0
g2: g2_graph.py rc=0
g3: g3_retrieval.py rc=0
g4: g4_answers.py rc=0
g5: g5_performance.py rc=0
g6: g6_factory.py rc=0
g7: g7_reproducibility.py rc=0
files regenerated: 86
files in baseline (sha256sums): 86
equal: 86
differing: 0
missing in baseline (regenerated only): 0
missing in regenerated (baseline only): 0
RESULT: ALL EQUAL
```

VALIDATION RESULTS: Both affected joins are confirmed by the data and by the scripts' own output. The masked-key-resolution.csv rows and the 2 of 2 measure are part of the frozen, regenerated output. The 86 regenerated files are the 88 frozen files minus INPUTS.sha256 and ENVIRONMENT.txt, which are outside the comparison.

ASSUMPTIONS: The wildcard in g4 is applied only to spend rows whose queryId holds `<account-id>`. The group 4 check uses the same wildcard rule as g7. The full values in masked-key-resolution.csv restore a 12-digit decimal run inside a hash; my output scan finds no unmasked 12-digit number outside hashes. I treated the restored run as part of a hash, not an account number.

RISKS:
- The restored hash text in masked-key-resolution.csv contains runs of 12 decimal digits (for example 635323300444). They sit inside hex hashes, so they pass the scan. The coordinator asked for the full value; the human may want to confirm none of them equals an account number.
- No guard block occurred in this work order.
- The earlier W1-E guard blocks and the denied heredoc edit are as reported in that report.
- Stale `/tmp/claude-1001/p16-regen/{pre-freeze-1,t1,t3,t4}/6-factory/human-fill.csv` trees from earlier runs still exist; I did not touch them.

MANUAL ACTION REQUIRED: none from this run. The human commits the results by explicit paths.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none

NEXT GATE: Orchestrator checks the frozen folder (SHA256SUMS b7caaad4…c71fa), then Wave 2. After the freeze any fix needs a -v2 folder.

Run record: HEAD 062bc7b (working tree untracked: experiments/evaluation/, experiments/results/phase-16/); INPUTS.sha256 1,814 entries; regenerate labels pre-freeze-3 and post-freeze-1; determinism runs in /tmp/claude-1001/p16-w1f/a and /b; local only, no Region; 2026-11-29.
Raw result locations: experiments/results/phase-16/{1-entity-resolution, 2-graph, 3-retrieval, 4-answers, 5-performance, 6-factory, 7-reproducibility}/, INPUTS.sha256, ENVIRONMENT.txt, SHA256SUMS.
Observed measurements: see TEST RESULTS.
Failed runs: none. One of my own script bugs (a tuple format in the new g4 measure note) was fixed before any gate ran.

---
Orchestrator check (2026-11-29):
- `sha256sum SHA256SUMS` = b7caaad4…c71fa; 88 lines; `sha256sum -c --quiet SHA256SUMS` passes (run in
  `experiments/results/phase-16/`). No `human-fill` entry. `masked-key-resolution.csv`, `not-derived.csv`,
  `ratings-joined.csv` and `ratings-groups.csv` are in the freeze.
- The restored 12-digit runs: `scripts/lib/common.sh:125-127` (`sc_mask_registry`) and the looser rule used on the
  E collection files mask a 12-digit pattern, not the literal account number. Three different runs were masked, so
  they are not all the account number. The restored full values already appear unmasked in the archived evidence
  (`EvidenceBundle.json` queryIds; the question-11 hash is the sha256 of a committed question line). The file adds
  no new exposure. The human is told and may confirm.
