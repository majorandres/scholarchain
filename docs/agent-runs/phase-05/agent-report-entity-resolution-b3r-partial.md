STATUS: BLOCKED-ON
OWNER: entity-resolution-engineer
WORK ORDER: Phase 05 Part B, B3 rerun after the wave-2b shared-key fix. Run `resolve` and `evaluate` to a new `--out`, with no source change. Both ran to exit 0. One defect remains: the fix applied 18 of the 30 shared-key candidates, not 30. This is the full final report.

FILES CREATED (outputs only, nothing in source, gold, cache or policy). R = /home/majorandres/scholarchain/modules/entity-resolution/target/resolve-b3r/er-policy-v2/run=sc-run-v1-6b315eb376aacb13ef9d2cafc48f90e88ad3509ddb24139ec2c27319caadc7f5/
Size in bytes, sha256, path under R:
- 6012 a50ae5ff76365008e3386279e4de8778f94033c52b8100d1c8c67fa438c3d52f summary.json
- 42227286 d7eb25a38a12d5993cd291b2b2cd80fe6d9074b3c78e10e0de2222dea60d683e accepted/part-00000.gz
- 76078261 31d23c8e1e29e414461e8eacc5e88d945cbdf4564640dbdeee4de80ef8ef6c0e assignments/part-00000.gz
- 3304664 55b149c7ca6cfffc63a277b9384bb86d8f8af8a28ed0f36014af0f600821a3f8 conflict/part-00000.gz
- 1450538 ab376b864b97920797df005d28004fc049ee9ed091f869ec7d63e06b1a3e0063 conflict-links/part-00000.gz
- 20 ac73670af3abed54ac6fb4695131f4099be9fbe39d6076c5d0264a6bbdae9d83 invalid-input/part-00000.gz (empty)
- 20 ac73670af3abed54ac6fb4695131f4099be9fbe39d6076c5d0264a6bbdae9d83 never-compared/part-00000.gz (empty)
- 1602401835 4bed6042e7b8ce303c0b670d594f6630ddd680aaaffc56a7ca28714ffe898a27 rejected/part-00000.gz
- 7738883 016797d114becf769b73bd4713d07108f23506af7bcfd16e124bd5e03e9c0c0e unresolved/part-00000.gz
- 58584 f34436a1d60a03eed7570e8918e4d530c963e433aa781828c06da52a86b353af evaluation/evaluation.json
- 6669 8d09e5073d3361ef4ba71b0c08e59018baa83ca73c085e23371bc956d925215e evaluation/evaluation.md
- 3048 da64e0f927f830263de88d9cd3c9d8a1cd6be5ab2d630534a9c0a011b3d80e93 evaluation/llm-path.json
- 58661 0d4c1a3710027bc5520a4a892ac531ce1027fdfc7efbf5682432f7271ddd91e6 evaluation/false-negatives.csv (same hash as the first B3)
- 2754 4bc321ec99c7c32a1505fec30a5a991226ee9ff57950e44355985317675daeb4 evaluation/false-positives.csv (same)
- 29140 e68d259cc8d2c38a46872001a476867627e6008aa6bccd442b7903624126e510 evaluation/labels-v2-corrected.csv (same)
- 17163 011b0f9c8cc312641453d1605fd134c6a5e7b2ebf6ba28e365d2ee5fe2a87abe evaluation/threshold-sensitivity-researcher.csv (same)
- 6855 82b679e630d81b138b87f1b417d4447d8a386885b64923c845b3e225910458d3 evaluation/threshold-sensitivity-work.csv (same)
Logs in modules/entity-resolution/target/: b3r-resolve.log (1538 bytes, sha256 464bd2f231dc…, ends `exit 0`, Total time 921 s) and b3r-evaluate.log (17767 bytes, sha256 3e8397125b96…, ends `exit 0`).
The first run's `target/resolve-b3/` is untouched (its summary.json is still 79d85453…).

FILES MODIFIED: none.

COMMANDS RUN:
- The README B3 `resolve` with only `--out` changed to `…/resolve-b3r/…`. It ran in the background with `-J-Xmx8g` under `timeout 5400`, and exited 0 in 921 s.
- The README B3 `evaluate` on that output, exit 0.
- sha256sum and python3 -I reads of the outputs, the cache, gold and the policy files.
- The guard blocked two of my commands. I had put a variable in command position, and a heredoc contained `set(`. I did not work around either block. I re-ran both as script files written with the Write tool.
- No `adjudicate`, no API call, `ANTHROPIC_API_KEY` not read, no `sbt check`, nothing deleted or committed.

TEST RESULTS: not run (no source change).

VALIDATION RESULTS:
- Before/after sha256 over `modules/entity-resolution/gold/*`, `adjudications/*` and `src/main/resources/policy/*` is identical (diff reported UNCHANGED).
  - labels-v2.csv is 907f3609…a918.
  - The cache is eed227cd…ab8de.
  - er-policy-v1.json is f2b95688…1ba84.
  - er-policy-v2.json is f11ef1e9…edd4.
- `gold/` lives at modules/entity-resolution/gold, not at the repository root.
- There is no label-corrections file, so there are zero corrections.
- Diff against the first B3 `summary.json`: only the work LLM lines and the adjudication counters differ (section 9). The researcher side and every other counter are identical. The evaluation.json diff against the first B3 also touches only work.

ASSUMPTIONS:
- A predicted match is an ACCEPTED pair. Precision n is accepted pairs, recall n is labeled matches.
- "Intervals" are 95% Wilson. n < 30 is marked small.

RISKS:
- The shared-key fix is incomplete. The work LLM path is still partly unapplied, so the work numbers are not final. Researcher numbers are unaffected, because every one of the 240 researcher candidates has its own cache entry.
- Samples are small, so read the intervals.
- rejected/ is 1.6 GB.

MANUAL ACTION REQUIRED: route the defect below to entity-resolution-engineer, for a code wave with a red-then-green test. Then rerun `resolve` and `evaluate` to a new `--out`. Keep `resolve-b3/` and `resolve-b3r/` as evidence.

BLOCKED-ON OWNER: entity-resolution-engineer
BLOCKED-ON EVIDENCE: /home/majorandres/scholarchain/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/resolve/Resolver.scala, the applier construction around lines 99 to 109.
- The code is `val ids = cache.entries.flatMap(e => List(e.leftId, e.rightId)).toSet` followed by `Details.load(chain, ids, mentions)`.
- `CacheApplier.apply` (adjudication/Applier.scala, lines 33 to 41) returns None when `details.get(c.leftId)` or `details.get(c.rightId)` is missing. The key is then never computed and no stale counter fires.
- `details` therefore holds only the endpoints that appear in some cache entry.
- A shared-key candidate whose own endpoint is in no entry gets no answer, even though its canonical input equals an entry's.

Observed, in the 12 work pairs that stay unanswered:
- All 12 are probabilistic UNRESOLVED (reason `in_unresolved_band`), all labeled non-match, and all are "Front Matter." PVLDB 2024.
- The DBLP side is `dblp:journals/pvldb/ZhangS24a` or `dblp:journals/pvldb/ZhangS24b`, six pairs each. Neither ID appears in any of the 270 cache entries; the DBLP IDs there are ZhangS24, ZhangS24c, ZhangS24d, ZhangSFCDSTATWXGPBWHSOZ24, PalpanasT24, T24a, T24b and T24c.
- The OpenAlex side is W4404644510, W4404782136, W4404782204, W4404782887, W4404783278 or W4404784121.
- The dry-run in the B3 report counted 300 of 300 as cache hits. `adjudicate` reaches the key through `AdjInput.build` with full details, so `adjudicate` and `resolve` still disagree.
- This also explains why 18 of the 30 shared-key candidates were applied and 12 were not. The 18 are the pairs whose endpoints do appear in some entry.

Suggested fix, for the owner to decide: load details for every unresolved-band candidate's endpoints, or for all candidate endpoints, not only the cache's. Expected effect after the fix:
- work `llm_adjudicated` goes 48 to 60 (reject 43, abstain 17);
- work `probabilistic` UNRESOLVED goes 12 to 0;
- work unresolved goes 27 to 17 of 257 (6.6%);
- `adjudication.applied_by_shared_key` goes 18 to 30;
- applied totals reach accept 2, reject 79, abstain+invalid 219, which equals P5-19.

NEXT GATE: new code wave (entity-resolution-engineer), then a B3 rerun, then B4 (`sbt check` and code-reviewer).

## Policy
- `er-policy-v2` (core default), feature version `f1`, policy sha256 f11ef1e93a73d020a20429fbe30c00b3156e6da2151b651c3b5c737ef2b0edd4.
- Accept 0.90, reject 0.40. `thresholdsChosenWithGoldLabels` is false.
- Rules, all on: idDiffersRejects, openAlexCannotLinkWithinWorkOnly, suspectIdentifierGuard (limit 2 family-name keys), openAlexOnlyConflictIsComplete.
- Score = 1 / (1 + exp(-(bias + sum of terms))). A term is weight × feature, or weight × min(feature, cap). An absent feature adds nothing. Identifier features are not terms. Bias is -4.0 for researchers and -7.0 for works.
- Researcher weights: name_exact +1.8; given_initials_compatible +0.6; name_given_jw +0.8; given_full_conflict -4.0; name_single_token -1.5; coauthor_overlap_count +1.4 each, capped at 3; coauthor_jaccard +2.0; venue_equal +0.7; year_distance -0.04 per year, capped at 30; affiliation_equal +1.5; affiliation_token_jaccard +0.8.
- Work weights: title_exact +3.5; title_token_jaccard +3.0; title_trigram_dice +2.0; first_author_key_equal +1.2; author_key_jaccard +2.0; author_count_equal +0.3; venue_equal +0.5; year_distance -0.9 per year, capped at 5.
- Feature definitions are in modules/entity-resolution/keys/README.md. The weights are hand-set, nothing fitted.
- Paths: exact_id; deterministic_bibliographic; probabilistic; llm_adjudicated.
- LLM: model `claude-haiku-5-5`, effort `low`, prompt `prompt-v1`, schema `decision-schema-v1.json` (accept, reject, abstain), $0.10 / $0.50 per million tokens, bounds 300 calls and 650,000 tokens.

## Evaluation
289 labeled pairs; 5 unsure left out (researcher 2, work 3). 0 corrections, so before equals after. Confusion columns are ACCEPTED / REJECTED / CONFLICT / UNRESOLVED. "Recall" is recall among candidate pairs. Every number below is from this run, and the researcher numbers equal the first B3.

Researcher, 168 pairs (97 match, 71 non-match):
- all: precision 0.959 [0.863, 0.989] n=49; recall 0.485 [0.388, 0.583] n=97; recall among decided 0.783 n=60; F1 0.644; coverage 0.720. Match 47 / 2 / 11 / 37; non-match 2 / 59 / 0 / 10.
- exact_id (19): precision 0.778 [0.453, 0.937] n=9 (small n); recall 1.000 [0.646, 1.000] n=7 (small n); F1 0.875; coverage 1.000. Match 7/0/0/0; non-match 2/10/0/0.
- deterministic_bibliographic (20): precision 1.000 [0.832, 1.000] n=19 (small n); recall 0.950 [0.764, 0.991] n=20 (small n); F1 0.974; coverage 1.000. Match 19/0/1/0; no non-match.
- probabilistic (70): precision 1.000 [0.839, 1.000] n=20 (small n); recall 0.667 [0.488, 0.808] n=30; F1 0.800; coverage 1.000. Match 20/0/10/0; non-match 0/40/0/0. The 10 CONFLICT matches were accepted by score and demoted by clustering cannot-links.
- llm_adjudicated (59): precision 1.000 [0.207, 1.000] n=1 (small n); recall 0.025 [0.004, 0.129] n=40; recall among decided 0.333 n=3 (small n); F1 0.049; coverage 0.203. Match 1/2/0/37; non-match 0/9/0/10.
- Exact-path REJECTED (`id_differs`, not scored): 10 pairs, all non-match. Scored REJECTED: 51 pairs (49 non-match, 2 match, the 2 LLM rejects).

Work, 121 pairs (26 match, 95 non-match). Changed from the first B3 in the rows marked ***:
- all: precision 1.000 [0.867, 1.000] n=25 (small n); recall 0.962 [0.811, 0.993] n=26 (small n); F1 0.980; coverage 0.777 *** (first B3: 0.686). Match 25 / 1 / 0 / 0; non-match 0 / 68 / 0 / 27 *** (first B3: 57 / 38).
- exact_id (48): same precision, recall and F1; coverage 1.000. Match 25/1/0/0; non-match 0/22/0/0.
- deterministic_bibliographic: 0 labeled pairs, everything undefined (n=0).
- probabilistic (25) ***: was 43. Non-match 13 REJECTED and 12 UNRESOLVED (first B3: 30). No labeled match, so precision and recall are undefined (n=0). Coverage 0.520.
- llm_adjudicated (48) ***: was 30. Non-match 33 REJECTED and 15 UNRESOLVED (first B3: 22 and 8). Precision and recall are undefined (n=0). Coverage 0.688.
- Exact-path REJECTED (`id_differs:doi`): 23 pairs (22 non-match, 1 match). Scored REJECTED: 46 pairs *** (first B3: 35), all non-match.
- Pairs without a decision record: 34. This is identical to the first B3, so it is not from the fix. I did not trace it.

Threshold tables, descriptive only (P5-17; the CSVs are byte-identical to the first B3). The grid runs accept and reject 0.05 to 0.95 in steps of 0.05, with the LLM answers not applied.
- Researcher, 129 scored pairs (accept / reject: tp, fp, P, R, F1, coverage): 0.60/0.40: 69, 18, 0.793, 0.985, 0.878, 0.984. 0.80/0.40: 33, 0, 1.000, 0.471, 0.640, 0.565. 0.90/0.05: 30, 0, 1.000, 0.428, 0.600, 0.534. 0.90/0.40 (policy): 30, 0, 1.000, 0.428, 0.600, 0.542. 0.90/0.55: 30, 0, 1.000, 0.428, 0.600, 0.558. 0.95/0.40: 14, 0, 1.000, 0.200, 0.333, 0.418.
- Work, 73 scored pairs: accept 0.80 or lower gives tp 0, fp 60. Accept 0.90 or 0.95 gives tp 0, fp 0, coverage 0.178. There are no scored work matches in the sample.

Blocking recall on silver pairs (lower bound, same as the first B3):
- ORCID (mentions): 31,392 of 554,697 = 5.66%.
- DOI (works): 0 of 81,823 = 0%.
- These are design effects, not blocking misses: J05 collapses the members of a complete group, so the pairs are never emitted as candidates.

LLM path (cache sha256 unchanged):
- Researcher, 240 answers: accept 2, reject 36, abstain 201, invalid 1. Abstention rate 0.842. Reasons across the abstentions, as counts: NAME_COMPATIBLE 200, COMMON_NAME_RISK 200, INSUFFICIENT_EVIDENCE 186, VENUE_MISMATCH 173, NO_COAUTHOR_OVERLAP 124, TITLE_MISMATCH 86, COAUTHOR_OVERLAP 79, YEAR_CONSISTENT 36, AFFILIATION_MISMATCH 24, VENUE_MATCH 8, AFFILIATION_MATCH 7, NAME_CONFLICT 3, YEAR_INCONSISTENT 2, TITLE_MATCH 1. Invalid: `cited_field_not_in_input: right.affiliation` (1).
- Work, applied in this run: 48 answers (reject 33, abstain 15), abstention rate 0.3125. Reasons across the 15 abstentions: AUTHOR_LIST_MISMATCH 15, INSUFFICIENT_EVIDENCE 15, TITLE_MATCH 15, VENUE_MISMATCH 7, COMMON_NAME_RISK 5, YEAR_CONSISTENT 3. Cache work entries: 30 (reject 22, abstain 8), rate 0.267.
- Labeled pairs the LLM decided:
  - Researcher: 12 decided. Accept 1 (a true match). Reject 11, of which 9 are non-match and 2 are matches wrongly rejected.
  - Work: 33 decided, all reject, all correct (non-match).
  - In all, 1 of 1 accepts is correct and 42 of 44 rejects are correct. The samples are tiny and nothing was tuned on them.
- Reconciliation with P5-19. The 300-level counts are accept 2, reject 79, abstain+invalid 219; 219 includes the single invalid answer, because 2+79+219 = 300.
  - Applied now: accept 2, reject 69, abstain 216, invalid 1, which is 288.
  - Unapplied: reject 10 and abstain 2, which is 12. This equals the 12 unanswered work pairs: work reject is 43 at the 300-level and 33 applied; work abstain is 17 and 15 applied.
  - `adjudication.applied_by_shared_key` is 18, not 30. The 18 are 11 rejects and 7 abstains. The first run applied 270 and this one 288; the 18 extra are exactly the shared-key answers, and 12 remain missing.
- Calls, tokens and dollars (from the cache, unchanged): 270 calls, 30 hits, 505,961 input tokens, 45,875 output tokens, $0.0735 at $0.10 / $0.50 per million. This equals P5-19. The work-level 73% abstention at P5-19 is (219/300) and cannot be reproduced from this output until the 12 are applied. Today's applied rate is 217/288 = 75.3%.

canonicalIdCollisions (same as the first B3):
- Researcher: 407 shared identifiers (openalex 167, orcid 240); 295 displaced clusters; 650 displaced records.
- Work: 0.

Counts per path and outcome (`decisionsByKindPathOutcome`):
- Researcher exact_id: ACCEPTED 174,014, CONFLICT 17,542, REJECTED 2,301,896, UNRESOLVED 167.
- Researcher deterministic_bibliographic: ACCEPTED 72,155.
- Researcher probabilistic: ACCEPTED 34,117, REJECTED 9,354,748, UNRESOLVED 47,515.
- Researcher llm_adjudicated: ACCEPTED 2, REJECTED 36, UNRESOLVED 202.
- Work exact_id: REJECTED 183.
- Work probabilistic: ACCEPTED 1, REJECTED 13, UNRESOLVED 12.
- Work llm_adjudicated: REJECTED 33, UNRESOLVED 15.

Unresolved rate:
- Researcher: 47,884 of 12,002,394 = 0.399% (unchanged).
- Work: 27 of 257 = 10.51%. First B3: 38 (14.79%). A5: 60 (23.35%).

Other counts:
- Conflicts: 17,542 `exact_group_conflict`; cluster cannot-links two_orcids 11,527, two_dblp_homepages 819, same_source_work 545, two_dblp_keys 1.
- Never-compared: 0. Invalid-input: empty. Entities: 1,069,310.
- Cluster-size histogram, researcher: 1: 75,504; 2: 86,469; 4: 37,432; 8: 23,361; 16: 11,441; 32: 4,669; 64: 1,677; 128: 450; 256: 80; 512: 5. Work: 26,081; 72,913; 2,970.
- Assignments by path: researcher exact_id 751,060; deterministic_bibliographic 74,025; probabilistic 11,981; singleton 51,427. Work exact_id 154,736; singleton 26,081.

Comparison with the first B3 and A5:
- Against the first B3, every difference is in the work LLM path and in the adjudication counters. Eleven lines differ:
  - work `llm_adjudicated`: REJECTED 22 to 33, UNRESOLVED 8 to 15;
  - work `probabilistic` UNRESOLVED: 30 to 18 fewer, so 12;
  - work unresolved: 38 to 27;
  - `adjudication.applied.reject`: 58 to 69;
  - `adjudication.applied.abstain`: 209 to 216;
  - the new counter `applied_by_shared_key` 18.
- These are all explained by the 18 shared-key answers (11 reject, 7 abstain). Nothing else differs: the histogram, conflicts, assignments, canonical collisions and researcher counts are byte-for-byte equal in meaning.
- Against A5, the differences are those listed in the first B3 report (the researcher llm path, the 3-entity histogram change, 652 canonicalId changes, exact_id UNRESOLVED 131 to 167, the two_orcids rise), plus the work numbers above.
- The one finding is the defect in BLOCKED-ON EVIDENCE: 12 of the 30 shared-key candidates received no answer.

## Representative errors
- False positives: 2 exist (fewer than 10), both researcher exact_id ACCEPTED, labeled non-match. They are unchanged:
  1. "Keqing He" / "Keqing He", openalex W4400105980 and W4404783276, candidate sc-candidate:v1:a5d50d339ce2…eadb. Both carry ORCID 0000-0002-7554-3638.
  2. "Xiaodong Li" / "Xiaodong Li", openalex W4385823210 and W4400909666, candidate sc-candidate:v1:d494ae013896…b596. Both carry ORCID 0000-0002-0749-8150.
  - The human note on both is "shared IDs from one merged OpenAlex profile". The suspect guard does not fire (one family key).
- False negatives: 51 exist, unchanged: 37 researcher llm_adjudicated UNRESOLVED; 10 researcher probabilistic CONFLICT; 2 researcher llm_adjudicated REJECTED; 1 researcher deterministic_bibliographic CONFLICT; 1 work exact_id REJECTED. Traced examples (source record IDs):
  - Probabilistic CONFLICT (the 10 listed in false-negatives.csv): "Shiwei Chen" 0.9137 (doi 10.18653/v1/2024.findings-emnlp.222 and dblp conf/acl/ZhangYLC0X23); "Hongyan Liu 0002" 0.9835 (conf/iccv/PengWSXZH0F23 and W4402726971); "Chang Liu 0030" 0.9137 (conf/cvpr/QiaoSLSJC24 and W4386076265); "Yong Jiang 0005" 0.9083 (conf/acl/JiangHJWXT23 and W4404783567); "Xin Song" 0.9137 (conf/coling/WangTSZPTH024 and W4385701761); "Hang Xu" 0.989 (conf/ijcai/LiuXCZM0D23 and W4402754271); "Qin Zhu" 0.9213 (conf/emnlp/ZhuCPLPLQ024 and W4385571266); "Yun Ye" 0.9213 (W4393148069 and conf/cvpr/WangZZHYXCW23); "Yang Yu" / "Yang Yu 0001" 0.9083 (W4382202823 and conf/icml/Zhang000JZ024); "Zhiqiang Gao" 0.9953 (W4392438923 and conf/icassp/SataerSGFLG23). I did not extract each cannot-link reason.
  - Deterministic CONFLICT: "Yuxiang Huang" / "Yuxiang Huang 0001", W4404782823 and conf/emnlp/ZhaoH0XXZFZL024.
  - LLM-rejected labeled matches: "Bo Zhang 0069" / "Bo Zhang" (0.8998), conf/nips/MeiMYWCLFZCDSHL24 and W4386076030; "Chang Liu 0030" / "Chang Liu" (0.6755), conf/nips/WangZQCZLSJC23 and W4386065436.
  - Work exact_id REJECTED, a labeled match: "Bias in Book Recommendation.", dblp conf/recsys/Daniil24 and openalex W4403219603. The OpenAlex record also carries a thesis DOI, so P5-4 `id_differs:doi` rejected it.
  - LLM UNRESOLVED (6 of 37 shown): Dilip Krishnan 0.6755 (W4404725027 and conf/iclr/LiBT0BKLCK24); Feng Yao 0.7006 (conf/acl/ZhouYD0S24 and W4404783032); Hui Xue 0.6774 (doi 10.1109/icassp49357.2023.10095398 and W4402115918); Salvatore Calcagno 0002 0.7231 (conf/miccai/RapisardaGCG24 and W4372259816); Zhenwei Miao 0.6774 (conf/cvpr/GuoMJLLHP24 and W4382450230); Tianzhu Zhang / Tianzhu Zhang 0001 0.6997 (W4393159404 and conf/cvpr/RenYZ023).
- New in this run: the 12 unanswered work pairs, all labeled non-match "Front Matter." (ZhangS24a / ZhangS24b against six OpenAlex works), described under BLOCKED-ON EVIDENCE.

P5-11 limit (unchanged): 150,577 complete groups checked; 10 suspect groups with 146 members (139 mentions plus 7 dblp researcher members); rate 6.64e-05; `above1Percent` false; limit 2 family-name keys. All 10 are ORCID groups and stay UNRESOLVED (`suspect_identifier:<key>`, path exact_id), because the family-name key depends on name order ("Van Linh Ngo", "P M Prathap"). The ten groups are:
- 0000-0001-5885-2175
- 0000-0001-7511-2910
- 0000-0002-0011-5137
- 0000-0002-3195-6481
- 0000-0002-4708-8308
- 0000-0002-7944-3458
- 0000-0003-0725-2211
- 0000-0003-2204-0890
- 0000-0002-8607-5067 (new in A5)
- 0000-0003-3771-0199 (new in A5)

The two A5 numbers for B4 (traces unchanged from the first B3):
- exact_id UNRESOLVED 131 to 167 (+36). The two new suspect groups, 0000-0002-8607-5067 (21 UNRESOLVED candidates) and 0000-0003-3771-0199 (15), add 36, and `group_decisions.suspect` goes 128 to 164. Both come from openalex-only conflict groups that P5-10 reads as complete and then passes through the P5-6 guard; their names fit the name-order pattern of P5-11.
- `two_orcids` rise 10,241 to 11,527 (+1,286, decision-stage counter). At file level on `conflict/`, distinct `two_orcids` pairs go from 9,474 (A4) to 10,742: 1,324 new and 56 gone. Of the 1,324 new pairs, 1,314 have an endpoint among the 12,665 members of the 739 openalex-only ORCID groups. P5-10 makes those groups must-link stars, and a star edge that joins a member to a cluster carrying a different ORCID is demoted to CONFLICT `two_orcids`. These are demoted merges, not new merges. I did not trace why 11 of the 56 gone pairs left.
