STATUS: COMPLETE (acceptance checks 1 and 2 fail by one answer; traced, and it is the E10 design, not a defect. Recorded as a finding.)
OWNER: entity-resolution-engineer
WORK ORDER: Phase 05 Part B, B3 final run (`resolve` and `evaluate` on run-a3 into `resolve-b3c`), no source change, plus the trace of the 31st shared-key answer. This is the full final report. It replaces my earlier "Not final" message.

FILES CREATED (outputs only). R = /home/majorandres/scholarchain/modules/entity-resolution/target/resolve-b3c/er-policy-v2/run=sc-run-v1-6b315eb376aacb13ef9d2cafc48f90e88ad3509ddb24139ec2c27319caadc7f5/
Size in bytes, sha256, path under R:
- 5978 16f7356e97a35ad43c98501537786531969afd09221df6fcef512100ed506ad6 summary.json
- 42227370 8f086217e3141095133c11db0d3f7961455aaee9bcabeb65a020ecccf56a00dc accepted/part-00000.gz
- 76078313 ac21df299b37de293647e1bf85c5738643d72552ded2207131a715942e01b377 assignments/part-00000.gz
- 3304664 55b149c7ca6cfffc63a277b9384bb86d8f8af8a28ed0f36014af0f600821a3f8 conflict/part-00000.gz
- 1450538 ab376b864b97920797df005d28004fc049ee9ed091f869ec7d63e06b1a3e0063 conflict-links/part-00000.gz
- 20 ac73670af3abed54ac6fb4695131f4099be9fbe39d6076c5d0264a6bbdae9d83 invalid-input/part-00000.gz (empty)
- 20 ac73670af3abed54ac6fb4695131f4099be9fbe39d6076c5d0264a6bbdae9d83 never-compared/part-00000.gz (empty)
- 1602403897 49a234647db752c27e4efb687514c0535c985b7626a1961ccd84b2c5f9d99b91 rejected/part-00000.gz
- 7737601 b5f8a6adf272274a0fe0bd4e20d7a8643e6e6a798f1091b0ae0aa2a7e6cf7df3 unresolved/part-00000.gz
- 58647 5992e2ab9e90ec4e461c0aef3512aa0ac033b88b1cb76bf86ad8d398296c926b evaluation/evaluation.json
- 6669 fe1a50c1537bfe9417642c5ea67891a5230a071229cb681296b92c2c2f3071e6 evaluation/evaluation.md
- 3060 e7a8821864263c05607a3357765a4c718a74a52fa5769e95dbeb155e7ea63dcb evaluation/llm-path.json
- 58661 0d4c1a3710027bc5520a4a892ac531ce1027fdfc7efbf5682432f7271ddd91e6 evaluation/false-negatives.csv (same hash as b3 and b3r)
- 2754 4bc321ec99c7c32a1505fec30a5a991226ee9ff57950e44355985317675daeb4 evaluation/false-positives.csv (same)
- 29140 e68d259cc8d2c38a46872001a476867627e6008aa6bccd442b7903624126e510 evaluation/labels-v2-corrected.csv (same)
- 17163 011b0f9c8cc312641453d1605fd134c6a5e7b2ebf6ba28e365d2ee5fe2a87abe evaluation/threshold-sensitivity-researcher.csv (same)
- 6855 82b679e630d81b138b87f1b417d4447d8a386885b64923c845b3e225910458d3 evaluation/threshold-sensitivity-work.csv (same)
- Logs in /home/majorandres/scholarchain/modules/entity-resolution/target/:
  - b3c-resolve.log: 1539 bytes, sha256 28750cd49b93…, ends `exit=0`.
  - b3c-evaluate.log: 17784 bytes, sha256 69a05b55502e…, ends `exit=0`.
- Scratch scripts outside the repository, in /tmp/claude-1001/-home-majorandres-scholarchain/d9dfb318-1ae0-47c9-a6c3-b7323c78db2b/scratchpad/: summ.py and files.py.

FILES MODIFIED: none. `resolve-b3/` and `resolve-b3r/` are untouched (their summary.json hashes are still 79d85453… and a50ae5ff…).

COMMANDS RUN:
- The README B3 `resolve`, with only `--out` changed to `resolve-b3c/...`, with `-J-Xmx8g`, in the background. It exited 0 after 1305 s.
- `evaluate` on that output, which exited 0 after 729 s.
- sha256 checks and read-only `grep` and `zcat` reads for the trace.
- The guard blocked two of my commands (a variable in command position, and a relative glob I had written). I did not work around either; I re-ran them as a script file and with literal paths.
- No `adjudicate`, no API call, the key was not read, no `sbt check`, nothing rerun for the trace, nothing deleted or committed.

TEST RESULTS: not run (no source change).

VALIDATION RESULTS:
- sha256 is identical before and after for the cache (eed227cd…ab8de), labels-v2.csv (907f3609…a918), the other gold files and both policy files (v1 f2b95688…1ba84, v2 f11ef1e9…edd4). There are 0 corrections.
- Resolve took 1305 s against 921 s for b3r (+384 s, +42%). The extra pre-pass over J06, and loading details for 44,189 band endpoints (`adjudication.band_endpoints`), account for it.

Acceptance check:
1. `adjudication.applied_by_shared_key` is 31. Not the expected 30.
2. Applied totals are accept 3, reject 79, abstain 218, invalid 1, which is 301. P5-19 has accept 2, 300 in all. Not met, by one accept.
3. `adjudication.details_missing` is 0 (the counter is absent). Met.
4. Work `probabilistic` UNRESOLVED is 0. Met.
5. Differences from b3r: 12 of the 13 newly applied answers are the work answers. They account for `applied.reject` 69 to 79, `applied.abstain` 216 to 218, work `llm_adjudicated` REJECTED 33 to 43 and UNRESOLVED 15 to 17, work `probabilistic` UNRESOLVED 12 to 0, and work unresolved 27 to 17. The 13th is the researcher answer traced below. It moves `applied.accept` 2 to 3, researcher `llm_adjudicated` ACCEPTED 2 to 3, researcher `probabilistic` UNRESOLVED 47,515 to 47,514, and `output.accepted`, `cluster.edges` and `cluster.edges.merged` each +1. Nothing else differs.

TRACE OF THE 31st SHARED-KEY ANSWER (read-only):
- Candidate: `sc-candidate:v1:ca77b99e1de52f8d5d26152254db558ba7c184e738d208c738d38dbd92245712`, kind researcher.
  - Left mention `sc-mention:v1:0912cde8e002ecffa81b62e9f0e50d633770e3c86bc4d5e9ab6ada9a09d0b203`. It is DBLP `journals/kais/KumarS24`, "Kavum Muriyil Balachandran Shibu Kumar", with homepage `dblp:homepages/163/7084`.
  - Right mention `sc-mention:v1:b98364ff266f9f0b869d58bd4d8f926fbe65f499f4800b79e7ed5d9f2f93eaa9`. It is OpenAlex `W4401455792`, "K. B. Shibu kumar", author A5109761406.
  - In b3r this candidate was probabilistic UNRESOLVED, with score 0.4475.
- Answer source: cache entry `sc-candidate:v1:6b246665184873c2901a57c0ed211f4c3515a479b4a3bc8dfdc7d1a4de9fdfb6`, key 4188eadb…d2ff. It is the same left mention against `sc-mention:v1:db73e513af1a7cba10ea3dc0f031c2d5d9c0e27c0a785ce2266c2afbcc86fd66`, which is Crossref `10.1007/s10115-024-02186-4`, also "K. B. Shibu kumar". The answer is accept, confidence 0.85. Reasons: NAME_COMPATIBLE, COAUTHOR_OVERLAP, YEAR_CONSISTENT, TITLE_MATCH, AUTHOR_LIST_MATCH.
- Why the canonical inputs are equal:
  - The left mention is the same record.
  - The right mentions are two copies of one paper's author line, from Crossref and from OpenAlex. In J07's `mention-blocking-inputs` both carry name "K. B. Shibu kumar", coauthors ["Philip Samuel"] and year 2024.
  - The resolve counter confirms the keys are equal, through `llm_shared_key_from:6b246665…`.
  - I did not recompute the key's venue and title text by hand. The cached input shows venue "Knowledge and Information Systems" and the title "Noise-aware celestial clustering for hot topic detection from microblog datasets with not well-separated topics".
- Labeled: no. The candidate ID is absent from `labels-v2.csv`, `review-queue-v2.csv` and `review-queue-v2-features.csv`. The researcher confusion matrices equal b3r.
- What it merges: nothing new.
  - b3r assignments: the three mentions (DBLP, Crossref, OpenAlex) already share canonicalId `dblp:homepages/163/7084`, clusterSize 3. The DBLP and Crossref mentions are linked by decision a8911dd1…, and the Crossref and OpenAlex mentions by 40789729….
  - b3c assignments: the same canonicalId and clusterSize 3 for all three. The only change is the added decision a224f271… (DBLP to OpenAlex) in their decision lists, which closes a triangle.
  - So the cluster is identical before and after. It is a redundant edge, and `cluster.edges.merged` counts it.
- E10 design or defect: E10 design. It is not a defect.
  - A cache hit means the same canonical input gives the same answer with no API call.
  - A5's candidate set had a 30-pair gap of this kind in the selected 300. The b3c fix extends the key to every band candidate, as its work order said.
  - The `--max 300` selection only limits calls. `resolve` applies the cache to every band candidate with an equal key.
  - The correct expectation under the b3c rule is therefore 31 shared-key and 301 applied. P5-19's 300 counts only the selected pairs.
  - The answer is also factually right: it is one paper.
- Residual note for the human or reviewer: one researcher LLM accept now exists on a pair no model call saw. A different unselected pair could in principle have a different true answer under the same input, but the input is the whole prompt content, so the model would be shown the same text.

BLOCKED-ON OWNER: none. I report this as a finding, because it is not a defect.
BLOCKED-ON EVIDENCE: none.
MANUAL ACTION REQUIRED: the human or orchestrator should note in P5-19 that 301 applied answers and 31 shared-key is the expected outcome of the b3c fix, and that `adjudicate`'s dry run does not predict unselected shared-key hits.
NEXT GATE: B4 (`sbt check` and the code-reviewer pass).

ASSUMPTIONS:
- A predicted match is an ACCEPTED pair.
- Intervals are 95% Wilson. n below 30 is marked small.
- The supplementary view subtracts the 34 `recorded=false` pairs by arithmetic, because `evaluation.json` holds no per-pair data. The 34 come from the b3c trace: all exact_id ACCEPTED, researcher 7 match plus 2 non-match, work 25 match. The subtracted counts equal the full exact_id ACCEPTED totals, so the result is consistent. I did not re-trace the pairs.

RISKS:
- The samples are small, so read the intervals.
- `rejected/` is 1.6 GB.
- Resolve time rose 42%.

## Policy
- `er-policy-v2`, feature version `f1`, sha256 f11ef1e9…edd4.
- Accept 0.90, reject 0.40, `thresholdsChosenWithGoldLabels` false.
- Rules: idDiffersRejects, openAlexCannotLinkWithinWorkOnly, suspectIdentifierGuard (limit 2 family-name keys), openAlexOnlyConflictIsComplete.
- Score = 1 / (1 + exp(-(bias + sum of terms))). Bias is -4.0 for researchers and -7.0 for works.
- Researcher weights: name_exact +1.8; given_initials_compatible +0.6; name_given_jw +0.8; given_full_conflict -4.0; name_single_token -1.5; coauthor_overlap_count +1.4 each, capped at 3; coauthor_jaccard +2.0; venue_equal +0.7; year_distance -0.04 per year, capped at 30; affiliation_equal +1.5; affiliation_token_jaccard +0.8.
- Work weights: title_exact +3.5; title_token_jaccard +3.0; title_trigram_dice +2.0; first_author_key_equal +1.2; author_key_jaccard +2.0; author_count_equal +0.3; venue_equal +0.5; year_distance -0.9 per year, capped at 5.
- Feature definitions are in modules/entity-resolution/keys/README.md. The weights are hand-set.
- Paths: exact_id; deterministic_bibliographic; probabilistic; llm_adjudicated.
- LLM: model `claude-haiku-5-5`, effort `low`, prompt `prompt-v1`, schema `decision-schema-v1.json` (accept, reject, abstain). Rates are $0.10 / $0.50 per million tokens, with bounds of 300 calls and 650,000 tokens.

## Evaluation
289 labeled pairs; 5 unsure left out (researcher 2, work 3). 0 corrections. Confusion columns are ACCEPTED / REJECTED / CONFLICT / UNRESOLVED. "Recall" is recall among candidate pairs.

Researcher, 168 pairs (97 match, 71 non-match). Every researcher metric equals b3r.
- all: precision 0.959 [0.863, 0.989] n=49; recall 0.485 [0.388, 0.583] n=97; recall among decided 0.783 [0.664, 0.869] n=60; F1 0.644; coverage 0.720. Match 47/2/11/37; non-match 2/59/0/10.
- exact_id (19): precision 0.778 [0.453, 0.937] n=9 (small n); recall 1.000 [0.646, 1.000] n=7 (small n); F1 0.875; coverage 1.000. Match 7/0/0/0; non-match 2/10/0/0.
- deterministic_bibliographic (20): precision 1.000 [0.832, 1.000] n=19 (small n); recall 0.950 [0.764, 0.991] n=20 (small n); F1 0.974; coverage 1.000. Match 19/0/1/0; no non-match.
- probabilistic (70): precision 1.000 [0.839, 1.000] n=20 (small n); recall 0.667 [0.488, 0.808] n=30; F1 0.800; coverage 1.000. Match 20/0/10/0; non-match 0/40/0/0.
- llm_adjudicated (59): precision 1.000 [0.207, 1.000] n=1 (small n); recall 0.025 [0.004, 0.129] n=40; F1 0.049; coverage 0.203. Match 1/2/0/37; non-match 0/9/0/10.
- Exact-path REJECTED (`id_differs`, not scored): 10 pairs, all non-match. Scored REJECTED: 51 pairs (49 non-match, 2 match).

Work, 121 pairs (26 match, 95 non-match). Only coverage and the non-match UNRESOLVED counts changed from b3r.
- all: precision 1.000 [0.867, 1.000] n=25 (small n); recall 0.962 [0.811, 0.993] n=26 (small n); F1 0.980; coverage 0.860 (b3r 0.777). Match 25/1/0/0; non-match 0/78/0/17 (b3r 0/68/0/27).
- exact_id (48): precision 1.000 [0.867, 1.000] n=25 (small n); recall 0.962 [0.811, 0.993] n=26 (small n); F1 0.980; coverage 1.000. Match 25/1/0/0; non-match 0/22/0/0.
- deterministic_bibliographic: 0 labeled pairs, so every metric is undefined (n=0).
- probabilistic (13, was 25): non-match 13 REJECTED, 0 UNRESOLVED. Precision and recall are undefined (n=0). Coverage 1.000.
- llm_adjudicated (60, was 48): non-match 43 REJECTED, 17 UNRESOLVED. Precision and recall are undefined (n=0). Coverage 0.717.
- Exact-path REJECTED (`id_differs:doi`): 23 pairs (22 non-match, 1 match). Scored REJECTED: 56 pairs, all non-match.
- Pairs without a decision record: 34 (same as b3r).

Supplementary view, read-only and not a change to `evaluate`. It leaves out the 34 `recorded=false` pairs, which are cluster-level exact-group pairs and never J06 candidates. "As reported" equals `evaluate`'s output.

| Kind and path | Variant | Pairs | Precision (n) | Recall (n) | F1 | Coverage |
|---|---|---|---|---|---|---|
| researcher all | as reported | 168 | 0.959 [0.863, 0.989] (49) | 0.485 [0.388, 0.583] (97) | 0.644 | 0.720 |
| researcher all | recorded only | 159 | 1.000 [0.912, 1.000] (40) | 0.444 [0.346, 0.547] (90) | 0.615 | 0.704 |
| researcher exact_id | as reported | 19 | 0.778 [0.453, 0.937] (9) | 1.000 [0.646, 1.000] (7) | 0.875 | 1.000 |
| researcher exact_id | recorded only | 10 | undefined (0) | undefined (0) | undefined | 1.000 |
| work all | as reported | 121 | 1.000 [0.867, 1.000] (25) | 0.962 [0.811, 0.993] (26) | 0.980 | 0.860 |
| work all | recorded only | 96 | undefined (0) | 0.000 [0.000, 0.793] (1) | undefined | 0.823 |
| work exact_id | as reported | 48 | 1.000 [0.867, 1.000] (25) | 0.962 [0.811, 0.993] (26) | 0.980 | 1.000 |
| work exact_id | recorded only | 23 | undefined (0) | 0.000 [0.000, 0.793] (1) | undefined | 1.000 |

Reading the table:
- With the 34 pairs left out, researcher exact_id has no matches and no accepted pair left.
- Work has no accepted pair among the recorded candidates. Its one labeled match is the `id_differs:doi` rejection.
- The two exact_id false positives (Keqing He and Xiaodong Li) are among the 34, so they leave the numbers too.

Threshold tables, descriptive only (P5-17). The CSVs are byte-identical to b3 and b3r. The grid runs accept and reject 0.05 to 0.95 in steps of 0.05, with the LLM answers not applied.
- Researcher, 129 scored pairs (accept / reject: tp, fp, P, R, F1, coverage):
  - 0.60/0.40: 69, 18, 0.793, 0.985, 0.878, 0.984.
  - 0.80/0.40: 33, 0, 1.000, 0.471, 0.640, 0.565.
  - 0.90/0.05: 30, 0, 1.000, 0.428, 0.600, 0.534.
  - 0.90/0.40 (policy): 30, 0, 1.000, 0.428, 0.600, 0.542.
  - 0.90/0.55: 30, 0, 1.000, 0.428, 0.600, 0.558.
  - 0.95/0.40: 14, 0, 1.000, 0.200, 0.333, 0.418.
- Work, 73 scored pairs: accept 0.80 or lower gives tp 0, fp 60. Accept 0.90 or 0.95 gives tp 0, fp 0, coverage 0.178. There are no scored work matches in the sample.

Blocking recall on silver pairs. This is a lower bound, because J05 collapses the members of a complete group, so those pairs are never emitted as candidates. The values are design effects, not blocking misses.
- ORCID (mentions): 31,392 of 554,697 = 5.66%.
- DOI (works): 0 of 81,823 = 0%.

Unsure labels left out: 5 (researcher 2, work 3).

LLM path (cache sha256 unchanged):
- Researcher, 241 answers applied (the cache has 240; the extra is the shared-key accept traced above): accept 3, reject 36, abstain 201, invalid 1. Abstention rate 0.838 (cache alone 0.842).
  - Abstention reason codes: NAME_COMPATIBLE 200, COMMON_NAME_RISK 200, INSUFFICIENT_EVIDENCE 186, VENUE_MISMATCH 173, NO_COAUTHOR_OVERLAP 124, TITLE_MISMATCH 86, COAUTHOR_OVERLAP 79, YEAR_CONSISTENT 36, AFFILIATION_MISMATCH 24, VENUE_MATCH 8, AFFILIATION_MATCH 7, NAME_CONFLICT 3, YEAR_INCONSISTENT 2, TITLE_MATCH 1.
  - Invalid: `cited_field_not_in_input` (1).
- Work, 60 answers applied (the cache has 30 work entries): reject 43, abstain 17. Abstention rate 0.283 (cache alone 0.267).
  - Abstention reasons: AUTHOR_LIST_MISMATCH 17, INSUFFICIENT_EVIDENCE 17, TITLE_MATCH 17, VENUE_MISMATCH 7, COMMON_NAME_RISK 5, YEAR_CONSISTENT 3.
- Overall: 301 answers applied, 219 abstain or invalid, rate 0.728. P5-19's 300-level rate is 219/300 = 0.730.
- Labeled pairs the LLM decided:
  - Researcher: 12 decided. Accept 1 (a true match). Reject 11, of which 9 are non-match and 2 are matches wrongly rejected.
  - Work: 43 decided, all reject, all correct (non-match).
  - In all, 1 of 1 accepts and 52 of 54 rejects are correct. Nothing was tuned on them.
- Calls, tokens and dollars, from the cache and unchanged: 270 calls, 30 hits, 505,961 input tokens, 45,875 output tokens, $0.0735 at $0.10 / $0.50 per million. This equals P5-19. This run made no call.

canonicalIdCollisions (same as b3r):
- Researcher: 407 shared identifiers (openalex 167, orcid 240); 295 displaced clusters; 650 displaced records.
- Work: 0.

Counts per path and outcome:
- Researcher exact_id: ACCEPTED 174,014, CONFLICT 17,542, REJECTED 2,301,896, UNRESOLVED 167.
- Researcher deterministic_bibliographic: ACCEPTED 72,155.
- Researcher probabilistic: ACCEPTED 34,117, REJECTED 9,354,748, UNRESOLVED 47,514 (was 47,515).
- Researcher llm_adjudicated: ACCEPTED 3 (was 2), REJECTED 36, UNRESOLVED 202.
- Work exact_id: REJECTED 183.
- Work probabilistic: ACCEPTED 1, REJECTED 13.
- Work llm_adjudicated: REJECTED 43, UNRESOLVED 17.

Unresolved rate:
- Researcher: 47,883 of 12,002,394 = 0.399% (b3r 47,884).
- Work: 17 of 257 = 6.61%. b3r 27 (10.51%), first B3 38 (14.79%), A5 60 (23.35%).

Other counts:
- Conflicts: 17,542 `exact_group_conflict`. Cluster cannot-links: two_orcids 11,527, two_dblp_homepages 819, same_source_work 545, two_dblp_keys 1.
- Never-compared: 0. Invalid-input: empty. Entities: 1,069,310.
- Cluster-size histogram, identical to b3r. Researcher: 1: 75,504; 2: 86,469; 4: 37,432; 8: 23,361; 16: 11,441; 32: 4,669; 64: 1,677; 128: 450; 256: 80; 512: 5. Work: 26,081; 72,913; 2,970.

## Representative errors
- False positives: 2 exist (fewer than 10). Both are researcher exact_id ACCEPTED, labeled non-match, unchanged, and both are among the 34 `recorded=false` pairs.
  1. "Keqing He", openalex W4400105980 and W4404783276, candidate `sc-candidate:v1:a5d50d339ce2…eadb`, ORCID 0000-0002-7554-3638.
  2. "Xiaodong Li", openalex W4385823210 and W4400909666, candidate `sc-candidate:v1:d494ae013896…b596`, ORCID 0000-0002-0749-8150.
  - The human note on both is "shared IDs from one merged OpenAlex profile".
- False negatives: 51 exist, unchanged. They are 37 researcher llm_adjudicated UNRESOLVED, 10 researcher probabilistic CONFLICT, 2 researcher llm_adjudicated REJECTED, 1 researcher deterministic_bibliographic CONFLICT and 1 work exact_id REJECTED. Traced examples:
  - Probabilistic CONFLICT (the 10 in `false-negatives.csv`):
    - "Shiwei Chen" 0.9137 (doi 10.18653/v1/2024.findings-emnlp.222 and conf/acl/ZhangYLC0X23).
    - "Hongyan Liu 0002" 0.9835 (conf/iccv/PengWSXZH0F23 and W4402726971).
    - "Chang Liu 0030" 0.9137 (conf/cvpr/QiaoSLSJC24 and W4386076265).
    - "Yong Jiang 0005" 0.9083 (conf/acl/JiangHJWXT23 and W4404783567).
    - "Xin Song" 0.9137 (conf/coling/WangTSZPTH024 and W4385701761).
    - "Hang Xu" 0.989 (conf/ijcai/LiuXCZM0D23 and W4402754271).
    - "Qin Zhu" 0.9213 (conf/emnlp/ZhuCPLPLQ024 and W4385571266).
    - "Yun Ye" 0.9213 (W4393148069 and conf/cvpr/WangZZHYXCW23).
    - "Yang Yu" / "Yang Yu 0001" 0.9083 (W4382202823 and conf/icml/Zhang000JZ024).
    - "Zhiqiang Gao" 0.9953 (W4392438923 and conf/icassp/SataerSGFLG23).
  - Deterministic CONFLICT: "Yuxiang Huang" / "Yuxiang Huang 0001", W4404782823 and conf/emnlp/ZhaoH0XXZFZL024.
  - LLM-rejected labeled matches:
    - "Bo Zhang 0069" / "Bo Zhang" (0.8998), conf/nips/MeiMYWCLFZCDSHL24 and W4386076030.
    - "Chang Liu 0030" / "Chang Liu" (0.6755), conf/nips/WangZQCZLSJC23 and W4386065436.
  - Work exact_id REJECTED, a labeled match: "Bias in Book Recommendation.", conf/recsys/Daniil24 and W4403219603. The OpenAlex record also carries a thesis DOI, so P5-4 `id_differs:doi` rejected it.
  - LLM UNRESOLVED (6 of 37 shown):
    - Dilip Krishnan 0.6755 (W4404725027 and conf/iclr/LiBT0BKLCK24).
    - Feng Yao 0.7006 (conf/acl/ZhouYD0S24 and W4404783032).
    - Hui Xue 0.6774 (doi 10.1109/icassp49357.2023.10095398 and W4402115918).
    - Salvatore Calcagno 0002 0.7231 (conf/miccai/RapisardaGCG24 and W4372259816).
    - Zhenwei Miao 0.6774 (conf/cvpr/GuoMJLLHP24 and W4382450230).
    - Tianzhu Zhang / Tianzhu Zhang 0001 0.6997 (W4393159404 and conf/cvpr/RenYZ023).
- The 12 "Front Matter." PVLDB 2024 work pairs that were unanswered in b3r are now applied and correct: 10 LLM rejects and 2 LLM abstains, all labeled non-match.

P5-11 limit (unchanged):
- 150,577 complete groups were checked. 10 are suspect, with 146 members (139 mentions plus 7 dblp researcher members). The rate is 6.64e-05, `above1Percent` is false, and the limit is 2 family-name keys.
- All 10 are ORCID groups and stay UNRESOLVED (`suspect_identifier:<key>`, path exact_id). The family-name key depends on name order ("Van Linh Ngo", "P M Prathap"), so a name-order mismatch can flag a genuine group.
- The ten groups: 0000-0001-5885-2175, 0000-0001-7511-2910, 0000-0002-0011-5137, 0000-0002-3195-6481, 0000-0002-4708-8308, 0000-0002-7944-3458, 0000-0003-0725-2211, 0000-0003-2204-0890, 0000-0002-8607-5067 (new in A5), 0000-0003-3771-0199 (new in A5).

The two A5 numbers for B4 (traces unchanged from b3 and b3r, since nothing in them moved):
- exact_id UNRESOLVED 131 to 167 (+36).
  - The two new suspect groups, 0000-0002-8607-5067 (21 UNRESOLVED candidates) and 0000-0003-3771-0199 (15), add 36.
  - `group_decisions.suspect` goes 128 to 164. Both come from openalex-only conflict groups that P5-10 reads as complete and then passes through the P5-6 guard.
- `two_orcids` rise 10,241 to 11,527 (+1,286, decision-stage counter).
  - At file level on `conflict/`, distinct `two_orcids` pairs go from 9,474 (A4) to 10,742: 1,324 new and 56 gone.
  - Of the 1,324 new pairs, 1,314 have an endpoint among the 12,665 members of the 739 openalex-only ORCID groups.
  - P5-10 makes those groups must-link stars. A star edge that joins a member to a cluster with a different ORCID is demoted to CONFLICT `two_orcids`. These are demoted merges, not new merges.
