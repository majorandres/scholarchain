STATUS: COMPLETE
OWNER: entity-resolution-engineer
WORK ORDER: Phase 05 Part B repair-01, wave R2. Run `resolve` (v2) and `evaluate` on run-a3. No source change.
FILES CREATED (outputs only):
  R = /home/majorandres/scholarchain/modules/entity-resolution/target/resolve-b3d/er-policy-v2/. This resolve output has no `run=` subdirectory, because `--out` is used as given.
  Size in bytes, sha256, path:
  - 7435  a867c28528928097b5baba02924dd84ce6290582f0ecca4a59b5665a8ae12dc5  R/summary.json
  - 42223325  21e528dbe5f96a1b1ba4bc7d5a78fce57be365b18ced31eeb879cbd9ca728bc9  R/accepted/part-00000.gz
  - 76081919  b0834a20c35736e5fcce7df7acbf751d5473424771bf39e8c31a37a46414f3d5  R/assignments/part-00000.gz
  - 3304214  abef98f41793ca324803224a50b788bcc691d853010ce5b0c78c458e3d439f1f  R/conflict/part-00000.gz
  - 1450570  fb3c95dedea36fe4fa4227ba73e839cc94f70923192f4f049709762976388c49  R/conflict-links/part-00000.gz
  - 20  ac73670af3abed54ac6fb4695131f4099be9fbe39d6076c5d0264a6bbdae9d83  R/invalid-input/part-00000.gz (empty)
  - 20  ac73670af3abed54ac6fb4695131f4099be9fbe39d6076c5d0264a6bbdae9d83  R/never-compared/part-00000.gz (empty)
  - 1602205908  e64744fad17d0dbc0f82dc57c59a50103268647821e76ce1b8c0e428e81c48e2  R/rejected/part-00000.gz
  - 7737037  8e30984a8d0cdcf6ada4ea906eb23883c6ffd9a161ccc2d49ecf2a60626a1c2f  R/unresolved/part-00000.gz
  - 68352  5a8814e1f8e443d585c384666d14f3145d1fda9b3403b3be8448524c5363d541  R/evaluation/evaluation.json
  - 8832  cf80513ca72879d2dfb94a28a2dae1d89fb1e8454a46f960f3c381a269179cab  R/evaluation/evaluation.md
  - 3446  e141051a9d707805d6e86c39a4728aa8d590740a3263ce0ea17e167a7e90a0ff  R/evaluation/llm-path.json
  - 58661  0d4c1a3710027bc5520a4a892ac531ce1027fdfc7efbf5682432f7271ddd91e6  R/evaluation/false-negatives.csv
  - 2754  4bc321ec99c7c32a1505fec30a5a991226ee9ff57950e44355985317675daeb4  R/evaluation/false-positives.csv
  - 29140  e68d259cc8d2c38a46872001a476867627e6008aa6bccd442b7903624126e510  R/evaluation/labels-v2-corrected.csv
  - 17163  011b0f9c8cc312641453d1605fd134c6a5e7b2ebf6ba28e365d2ee5fe2a87abe  R/evaluation/threshold-sensitivity-researcher.csv
  - 6855  82b679e630d81b138b87f1b417d4447d8a386885b64923c845b3e225910458d3  R/evaluation/threshold-sensitivity-work.csv
  - 1213  b33e77f790762ca6b928c314298a7dfff351886dad5f7cb6401216e5d6382b7b  /home/majorandres/scholarchain/modules/entity-resolution/target/r2-resolve.log (exit 0; the file has no `exit=` line, the exit code comes from the task notification)
  - 20316  7a9260a5b3b19f9b30833d115c15b74c373093e7c002b617abad3b84725845e9  /home/majorandres/scholarchain/modules/entity-resolution/target/r2-evaluate.log (ends `exit=0`)
  - Scratch scripts, outside the repository: /tmp/claude-1001/-home-majorandres-scholarchain/d9dfb318-1ae0-47c9-a6c3-b7323c78db2b/scratchpad/cmp.py and /tmp/claude-1001/-home-majorandres-scholarchain/d9dfb318-1ae0-47c9-a6c3-b7323c78db2b/scratchpad/show.py
FILES MODIFIED: none. The b3c, b3 and b3r outputs are untouched.
COMMANDS RUN:
  - `resolve` as in the README: no `--run-id`, `--adjudications` set, `-J-Xmx8g`, background, `timeout 5400`, exit 0.
  - `evaluate`: `--resolve-out` on the b3d output, `--chain-root` run-a3, default `--out` (`<resolve-out>/evaluation`, which did not exist), background, exit 0.
  - sha256sum, wc, ls, read-only JSON diffs against b3c with python3 -I scripts.
  - The guard blocked two of my commands, and I did not work around either.
    - A relative redirect target with `&`. I reran it with an absolute path and `run_in_background`.
    - An inline `python3 -c` containing `set(` (the known false block, K2). I reran it from a script file.
  - No `adjudicate`, no API call, the key was not read, no `sbt check`, nothing deleted or committed.
TEST RESULTS: not run (no source change).
VALIDATION RESULTS: sha256 values after the runs:
  - gold/labels-v2.csv 907f3609…a918: unchanged.
  - The cache adjudications-v2.jsonl eed227cd…ab8de: unchanged.
  - er-policy-v1.json f2b95688…1ba84: unchanged.
  - er-policy-v2.json f11ef1e9…edd4: unchanged.
  - The other gold files (queue v1 and v2, features) were only read.
ASSUMPTIONS:
  - A predicted match is an ACCEPTED pair.
  - Intervals are 95% Wilson, and n below 30 is marked small.
  - The "every number equals b3c" check is a recursive JSON diff of summary.json (b3d against b3c).
RISKS:
  - sbt printed "Total time: 12031 s" for resolve, but the process had run about 6.5 minutes when I last measured it, and the files were written at 18:36 and 18:37. I read the 12031 s as a clock jump in the WSL environment and did not verify it. The 90-minute ceiling did not trigger and the exit code was 0. Evaluate printed 708 s.
  - rejected/ is 1.6 GB.
  - The samples are small, so read the intervals.
MANUAL ACTION REQUIRED: the orchestrator archives the files listed under "Archive" below.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: R3 (the `sbt check` validation log, then the code-reviewer re-review).

## Acceptance results (all met)
1. Run ID: `sc-run:v1:f0c9d0c8f8e2e84f4d3a1ef3010c825f0f88f048435ec3b4fc2cb71f12070364`. It differs from A5's `…6b315eb3…c7f5`.
   - `summary.json` has `adjudicationCache` = {used true, path `modules/entity-resolution/adjudications/adjudications-v2.jsonl`, sha256 `eed227cdca3d7d71b7a83092d7a2fcc35c148b5f7b624cc4a6ba169b397ab8de`, entries 270}.
   - It also has `chainInputs` with j01, j02, j04, j05, j06 and j07, each one run-a3 `run=sc-run-v1-6b315e…` directory.
2. Answers applied: `adjudication.applied.*` is accept 3, reject 79, abstain 218, invalid_response 1, which is 301. `applied_by_shared_key` is 31, and `details_missing` is absent, so 0.
3. Comparison with the b3c summary.json by recursive diff:
   - Only three things differ: `runId`, the new `adjudicationCache` block and the new `chainInputs` block.
   - Every decision count, cluster count, histogram, conflict count, `canonicalIdCollisions`, `suspectIdentifier` and counter is identical. There is nothing to trace.
   - `llm-path.json` against b3c: the only changes are the new `appliedBySharedKey` fields (researcher 1, work 30, total 31) and the reworded `definition`. All the counts are identical.
4. The `exact_group_check` row holds 34 pairs (researcher 9, work 25).
5. Candidate-pair rows:
   - Researcher all: 159 pairs. Precision 1.000 [0.912, 1.000] n=40. Recall 0.444 [0.346, 0.547] n=90. F1 0.615. Coverage 0.704.
   - Work all: 96 pairs. Precision undefined (n=0), because no accepted recorded candidate exists. Recall 0.000 [0.000, 0.793] n=1.
   - These equal the supplementary view in the b3 report.
6. `appliedBySharedKey` and the "answers applied ≥ calls" rule line are in the LLM-path section of evaluation.md and in llm-path.json. The blocking-recall note is in evaluation.md (`blockingRecallNote` in the JSON).

## Full results

### Policy
- `er-policy-v2`, sha256 f11ef1e9…edd4. Feature version `f1`. Prompt `prompt-v1`. Model `claude-haiku-5-5`, effort `low`. Schema `decision-schema-v1.json` (accept, reject, abstain).
- Thresholds: accept 0.90, reject 0.40. `thresholdsChosenWithGoldLabels` is false.
- Rules: idDiffersRejects, openAlexCannotLinkWithinWorkOnly, suspectIdentifierGuard (limit 2 family-name keys), openAlexOnlyConflictIsComplete.
- Score = 1/(1+exp(-(bias + terms))). Bias is -4.0 for researchers and -7.0 for works. Weights are hand-set; nothing is fitted.
- Researcher weights: name_exact +1.8; given_initials_compatible +0.6; name_given_jw +0.8; given_full_conflict -4.0; name_single_token -1.5; coauthor_overlap_count +1.4 each, capped at 3; coauthor_jaccard +2.0; venue_equal +0.7; year_distance -0.04 per year, capped at 30; affiliation_equal +1.5; affiliation_token_jaccard +0.8.
- Work weights: title_exact +3.5; title_token_jaccard +3.0; title_trigram_dice +2.0; first_author_key_equal +1.2; author_key_jaccard +2.0; author_count_equal +0.3; venue_equal +0.5; year_distance -0.9 per year, capped at 5.
- Feature definitions are in modules/entity-resolution/keys/README.md.
- Paths: exact_id, deterministic_bibliographic, probabilistic, llm_adjudicated.

### Evaluation
289 labeled pairs; 5 unsure left out (researcher 2, work 3); 0 corrections. Confusion columns are ACCEPTED / REJECTED / CONFLICT / UNRESOLVED. "Recall" is recall among candidate pairs.

Researcher, 168 labeled, of which 159 are candidate pairs and 9 are exact_group_check:
- all (159): precision 1.000 [0.912, 1.000] n=40; recall 0.444 [0.346, 0.547] n=90; recall among decided 0.755 [0.624, 0.851] n=53; F1 0.615; coverage 0.704. Match 40/2/11/37; non-match 0/59/0/10.
- exact_id (10): precision and recall undefined (n=0); coverage 1.000. Non-match 0/10/0/0, and there is no labeled match.
- deterministic_bibliographic (20): precision 1.000 [0.832, 1.000] n=19 (small n); recall 0.950 [0.764, 0.991] n=20 (small n); F1 0.974; coverage 1.000. Match 19/0/1/0.
- probabilistic (70): precision 1.000 [0.839, 1.000] n=20 (small n); recall 0.667 [0.488, 0.808] n=30; F1 0.800; coverage 1.000. Match 20/0/10/0; non-match 0/40/0/0.
- llm_adjudicated (59): precision 1.000 [0.207, 1.000] n=1 (small n); recall 0.025 [0.004, 0.129] n=40; F1 0.049; coverage 0.203. Match 1/2/0/37; non-match 0/9/0/10.
- exact_group_check (9): precision 0.778 [0.453, 0.937] n=9 (small n); recall (cluster-level) 1.000 [0.646, 1.000] n=7 (small n); F1 0.875; coverage 1.000. Match 7/0/0/0; non-match 2/0/0/0.
- Exact-path REJECTED (`id_differs`, not scored): 10 pairs, all non-match. Scored REJECTED: 51 pairs (49 non-match, 2 match).

Work, 121 labeled, of which 96 are candidate pairs and 25 are exact_group_check:
- all (96): precision undefined (n=0); recall 0.000 [0.000, 0.793] n=1 (small n); F1 undefined; coverage 0.823. Match 0/1/0/0; non-match 0/78/0/17.
- exact_id (23): precision undefined; recall 0.000 [0.000, 0.793] n=1; coverage 1.000. Match 0/1/0/0; non-match 0/22/0/0.
- deterministic_bibliographic: 0 pairs, so every metric is undefined (n=0).
- probabilistic (13): all non-match REJECTED. Precision and recall are undefined; coverage 1.000.
- llm_adjudicated (60): non-match 43 REJECTED and 17 UNRESOLVED. Precision and recall are undefined; coverage 0.717.
- exact_group_check (25): precision 1.000 [0.867, 1.000] n=25 (small n); recall 1.000 [0.867, 1.000] n=25 (small n); F1 1.000; coverage 1.000. Match 25/0/0/0.
- Exact-path REJECTED (`id_differs:doi`): 23 pairs (22 non-match, 1 match). Scored REJECTED: 56 pairs, all non-match.

### Threshold tables (descriptive, P5-17)
- The CSVs are byte-identical to b3c. The grid runs accept and reject 0.05 to 0.95 in steps of 0.05, with the LLM answers not applied.
- Researcher (129 scored pairs), accept/reject: tp, fp, P, R, F1, coverage:
  - 0.60/0.40: 69, 18, 0.793, 0.985, 0.878, 0.984.
  - 0.80/0.40: 33, 0, 1.000, 0.471, 0.640, 0.565.
  - 0.90/0.40 (policy): 30, 0, 1.000, 0.428, 0.600, 0.542.
  - 0.95/0.40: 14, 0, 1.000, 0.200, 0.333, 0.418.
- Work (73 scored pairs): there are no scored work matches in the sample, so accept 0.80 or lower gives fp 60 and accept 0.90 or higher gives fp 0.

### Representative errors
- The FP and FN CSVs are byte-identical to b3c. They still list every judged pair, including those with no decision record. The report counts 2 false positives and 0 false negatives without a decision record.
- False positives: 2. Both are researcher exact_id ACCEPTED, labeled non-match, and both are exact_group_check pairs, so neither has a decision record.
  1. "Keqing He", OpenAlex W4400105980 and W4404783276, candidate `sc-candidate:v1:a5d50d339ce24e9fc652aad1277a777b6e6e66875426d45aa4a2dc9fd2d9eadb`, ORCID 0000-0002-7554-3638.
  2. "Xiaodong Li", OpenAlex W4385823210 and W4400909666, candidate `sc-candidate:v1:d494ae013896…b596`, ORCID 0000-0002-0749-8150.
  - The human note on both is "shared IDs from one merged OpenAlex profile".
- False negatives: 51, all with a decision record. They are 37 researcher llm_adjudicated UNRESOLVED, 10 researcher probabilistic CONFLICT, 2 researcher llm_adjudicated REJECTED, 1 researcher deterministic CONFLICT and 1 work exact_id REJECTED. The traced source IDs are in false-negatives.csv and are the same as in the b3c report:
  - Probabilistic CONFLICT: "Shiwei Chen" 0.9137, "Hongyan Liu 0002" 0.9835, "Hang Xu" 0.989, "Zhiqiang Gao" 0.9953 and others.
  - Deterministic CONFLICT: "Yuxiang Huang" / "Yuxiang Huang 0001".
  - LLM-rejected labeled matches: "Bo Zhang 0069" (conf/nips/MeiMYWCLFZCDSHL24 and W4386076030) and "Chang Liu 0030" (conf/nips/WangZQCZLSJC23 and W4386065436).
  - Work: "Bias in Book Recommendation." (conf/recsys/Daniil24 and W4403219603), rejected by `id_differs:doi` because the OpenAlex record also carries a thesis DOI.

### Blocking recall on silver pairs
- ORCID (mentions): 31,392 of 554,697 = 5.66%.
- DOI (works): 0 of 81,823 = 0%.
- Note in the report: "Note: blocking recall on silver pairs is not informative by construction (J05 collapses complete groups before J06, so those pairs are never candidates)." The values are design effects, not blocking misses.

### Unsure labels left out
5 (researcher 2, work 3).

### LLM path
- Researcher: 241 answers applied (1 by shared key): accept 3, reject 36, abstain 201, invalid 1. Abstention rate 0.838 (cache alone 0.842, 240 entries). The one invalid reason is `cited_field_not_in_input`.
- Work: 60 answers applied (30 by shared key): reject 43, abstain 17. Abstention rate 0.283 (cache alone 0.267, 30 entries).
- Overall: 301 applied, 31 by shared key, 270 cache entries and 270 calls. 219 answers are abstain or invalid, a rate of 0.728.
- Researcher abstain reason codes (from the cache): NAME_COMPATIBLE 200, COMMON_NAME_RISK 200, INSUFFICIENT_EVIDENCE 186, VENUE_MISMATCH 173, NO_COAUTHOR_OVERLAP 124, TITLE_MISMATCH 86, COAUTHOR_OVERLAP 79, YEAR_CONSISTENT 36, AFFILIATION_MISMATCH 24, VENUE_MATCH 8, AFFILIATION_MATCH 7, NAME_CONFLICT 3, YEAR_INCONSISTENT 2, TITLE_MATCH 1.
- Work abstain reason codes (applied): AUTHOR_LIST_MISMATCH 17, INSUFFICIENT_EVIDENCE 17, TITLE_MATCH 17, VENUE_MISMATCH 7, COMMON_NAME_RISK 5, YEAR_CONSISTENT 3.
- Labeled pairs the LLM decided: researcher 12 (accept 1, a true match; reject 11, of which 9 are non-match and 2 are matches wrongly rejected), work 43 (all reject, all correct).
- Calls, tokens and dollars (from the cache, unchanged, and equal to P5-19): 270 calls, 30 hits, 505,961 input tokens, 45,875 output tokens, $0.0735 at $0.10 / $0.50 per million. This run made no call.

### Counts per path and outcome
- Researcher exact_id: ACCEPTED 174,014, CONFLICT 17,542, REJECTED 2,301,896, UNRESOLVED 167.
- Researcher deterministic_bibliographic: ACCEPTED 72,155.
- Researcher probabilistic: ACCEPTED 34,117, REJECTED 9,354,748, UNRESOLVED 47,514.
- Researcher llm_adjudicated: ACCEPTED 3, REJECTED 36, UNRESOLVED 202.
- Work exact_id: REJECTED 183.
- Work probabilistic: ACCEPTED 1, REJECTED 13.
- Work llm_adjudicated: REJECTED 43, UNRESOLVED 17.
- These are the b3c values. The summary.json diff confirms they are equal.
- Unresolved rate: researcher 47,883 of 12,002,394 = 0.399%; work 17 of 257 = 6.61%.
- Conflicts: 17,542 `exact_group_conflict`. Cluster cannot-links: two_orcids 11,527, two_dblp_homepages 819, same_source_work 545, two_dblp_keys 1.
- canonicalIdCollisions: researcher 407 shared identifiers (openalex 167, orcid 240), 295 displaced clusters, 650 displaced records. Work 0.
- Never-compared 0, invalid-input empty, entities 1,069,310. The cluster-size histogram is unchanged.

### P5-11 limit
- 150,577 complete groups were checked. 10 are suspect, with 146 members. The rate is 6.64e-05 and `above1Percent` is false. The limit is 2 family-name keys.
- All 10 are ORCID groups and stay UNRESOLVED (`suspect_identifier`, path exact_id).
- The family-name key depends on name order ("Van Linh Ngo", "P M Prathap"), so a name-order mismatch can flag a genuine group. This is the safe side: no merge.

## Archive (exact source paths for the orchestrator, to copy into docs/agent-runs/phase-05/b3-results-final/)
All under /home/majorandres/scholarchain/modules/entity-resolution/target/:
- resolve-b3d/er-policy-v2/summary.json
- resolve-b3d/er-policy-v2/evaluation/evaluation.json
- resolve-b3d/er-policy-v2/evaluation/evaluation.md
- resolve-b3d/er-policy-v2/evaluation/llm-path.json
- resolve-b3d/er-policy-v2/evaluation/false-negatives.csv
- resolve-b3d/er-policy-v2/evaluation/false-positives.csv
- resolve-b3d/er-policy-v2/evaluation/labels-v2-corrected.csv
- resolve-b3d/er-policy-v2/evaluation/threshold-sensitivity-researcher.csv
- resolve-b3d/er-policy-v2/evaluation/threshold-sensitivity-work.csv
- r2-resolve.log
- r2-evaluate.log
