STATUS: BLOCKED-ON
OWNER: entity-resolution-engineer
WORK ORDER: Phase 05 Part B, B3 (run-and-report, no source change). `resolve` v2 and `evaluate` on tier-main run-a3 both ran to exit 0 (resolve 11:58, evaluate 12:10). One defect found, so the status is BLOCKED-ON. This is the full report; the earlier "placeholder" hand-back was my mistake.

FILES CREATED (outputs only, under /home/majorandres/scholarchain/modules/entity-resolution/target/; R = run=sc-run-v1-6b315eb376aacb13ef9d2cafc48f90e88ad3509ddb24139ec2c27319caadc7f5):
Size in bytes, sha256, path relative to target/resolve-b3/er-policy-v2/R/:
- 5964 79d854536e1ff3e0fb980e535763959b228d9ed63913923a3079794bd28e5e3d summary.json
- 42227286 d7eb25a38a12d5993cd291b2b2cd80fe6d9074b3c78e10e0de2222dea60d683e accepted/part-00000.gz
- 76078261 31d23c8e1e29e414461e8eacc5e88d945cbdf4564640dbdeee4de80ef8ef6c0e assignments/part-00000.gz
- 3304664 55b149c7ca6cfffc63a277b9384bb86d8f8af8a28ed0f36014af0f600821a3f8 conflict/part-00000.gz
- 1450538 ab376b864b97920797df005d28004fc049ee9ed091f869ec7d63e06b1a3e0063 conflict-links/part-00000.gz
- 20 ac73670af3abed54ac6fb4695131f4099be9fbe39d6076c5d0264a6bbdae9d83 invalid-input/part-00000.gz (empty)
- 20 ac73670af3abed54ac6fb4695131f4099be9fbe39d6076c5d0264a6bbdae9d83 never-compared/part-00000.gz (empty)
- 1602399480 8db868780bfbe6b861c0c5e22a9d7232b7b4b65ec9a801cf4ec57adfc4d356d0 rejected/part-00000.gz
- 7739761 18c511b4f673d178b918c3fbea4b9bc0bf688791dfc43140530078373ea69f59 unresolved/part-00000.gz
- 58748 053b3ab99bfa058bf50ae40115737f79da0cec8df2181aa1c8024c2f365c4e8b evaluation/evaluation.json
- 6669 ea8870d337a0d9073514e2a1fcf6fae6de0302d81971db8b81c7c3f4495260fd evaluation/evaluation.md
- 58661 0d4c1a3710027bc5520a4a892ac531ce1027fdfc7efbf5682432f7271ddd91e6 evaluation/false-negatives.csv
- 2754 4bc321ec99c7c32a1505fec30a5a991226ee9ff57950e44355985317675daeb4 evaluation/false-positives.csv
- 29140 e68d259cc8d2c38a46872001a476867627e6008aa6bccd442b7903624126e510 evaluation/labels-v2-corrected.csv
- 3056 ca7cba9ef9173e50038df08f3e5c7db7e48b5bb4f885d43eb0ff71ef4fd5a92a evaluation/llm-path.json
- 17163 011b0f9c8cc312641453d1605fd134c6a5e7b2ebf6ba28e365d2ee5fe2a87abe evaluation/threshold-sensitivity-researcher.csv
- 6855 82b679e630d81b138b87f1b417d4447d8a386885b64923c845b3e225910458d3 evaluation/threshold-sensitivity-work.csv
Logs in target/: b3-dryrun.log (1210 bytes, ec964963…a10a6), b3-resolve.log (1536, 6066bb54…), b3-evaluate.log (17818, 51a1ecb3…), b3-cache-sha-before.txt.
Scratch scripts (python3 -I, read-only on outputs) in /tmp/claude-1001/-home-majorandres-scholarchain/d9dfb318-1ae0-47c9-a6c3-b7323c78db2b/scratchpad/.

FILES MODIFIED: none.

COMMANDS RUN:
- The README B2 command with `--dry-run` (SCHOLARCHAIN_LLM_MAX_TOKENS_PER_RUN=650000, -J-Xmx8g), 429 s.
- The README B3 `resolve` (1318 s) and `evaluate`, verbatim.
- Read, grep, sha256sum and python3 -I scripts (read-only).
- Four of my commands were blocked by the guard and I did not work around them, each my own mistake: a `$R` variable as command word (X1); a relative-path `cat >>` after `cd` (W4); a relative-path redirect after `cd` (W4); one more of the same kind. I reran each as a script file with absolute paths.
- No `sbt check`, no `adjudicate` without `--dry-run`, no API call, `ANTHROPIC_API_KEY` not read. Nothing rerun that had exited 0.

TEST RESULTS: not run (no source change; B4 runs `sbt check`). If the Stop hook blocks, no checked file changed.

VALIDATION RESULTS: see the results sections below.

ASSUMPTIONS:
- A pair is a predicted match only when ACCEPTED. Precision n is accepted pairs, recall n is labeled matches.
- The 30 unapplied cache hits are all work pairs, inferred from the evaluate output and the cache arithmetic.

RISKS:
- The defect below makes the work LLM path half applied, so the work metrics, work unresolved rate and LLM counts are not final. Researcher results are unaffected.
- Samples are small. Read the intervals, not the point values.
- Blocking recall numbers are lower bounds of a design effect, not a miss rate.
- rejected/ is 1.6 GB; the orchestrator archives it for Phase 16.

MANUAL ACTION REQUIRED: route the defect to entity-resolution-engineer (a new code wave). Then rerun `resolve` (about 22 min) and `evaluate` to a new `--out` (resolve never overwrites). Keep this output as evidence of the unfixed state.

BLOCKED-ON OWNER: entity-resolution-engineer
BLOCKED-ON EVIDENCE: /home/majorandres/scholarchain/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/adjudication/Applier.scala line 27, `cache.forCandidate(c.candidateId)`. `resolve` looks cache entries up by candidate ID; the key check at lines 30 to 45 only runs on entries found that way. The cache holds the ID of the first candidate for each key, so the 30 candidates that share a key with another candidate (the P5-19 hits) never get an answer. Observed: `adjudication.applied.*` sums to 270 (accept 2, reject 58, abstain 209, invalid 1) against 300 selected. Work `probabilistic` UNRESOLVED stays 30, all labeled non-match "Front Matter." pairs whose inputs equal cache entries. `adjudicate` hits by key and `resolve` looks up by candidate ID, so they disagree; the README says an entry applies when its key equals the recomputed key. Suggested fix for the owner to decide: look up by the recomputed key. Expected effect: work `llm_adjudicated` from 30 to 60 decisions, work unresolved from 38 toward 8 to 17 of 257; researcher unchanged.

NEXT GATE: new code wave (entity-resolution-engineer), then a B3 rerun, then B4 (`sbt check` and code-reviewer).

## 1. The 30 cache hits
- `--dry-run` writes nothing: `Main.adjudicate` only does `new AdjudicationCache(path)`, which reads. The only write path is `AdjudicationCache.append`, never called in the dry-run branch. The cache sha256 is eed227cdca3d7d71b7a83092d7a2fcc35c148b5f7b624cc4a6ba169b397ab8de before and after.
- Dry run: band 47,815 (researcher 47,755, work 60); review-queue pairs in the band 120 (60 researcher, 60 work); selected 300; complete inputs 300; cache hits 300; calls needed 0; worst case 0 against the 650,000 bound.
- The cache has 270 lines, 270 distinct keys and 270 distinct candidate IDs. So 300 selected candidates map onto 270 keys: exactly 30 candidates share a key with another one. Identical canonical inputs within the run (the cache was empty before B2).
- Which: all 30 are WORK pairs, all labeled non-match. They are "Front Matter." front matter of PVLDB 2024, a cross product of DBLP records (ZhangS24, ZhangS24a, ZhangS24b, ZhangS24c, PalpanasT24, PalpanasT24a, PalpanasT24b) against OpenAlex works W4404644510, W4404782136, W4404782204, W4404782887, W4404783278, W4404784121.
- Examples. Candidate sc-candidate:v1:7706c47d…0956 (dblp PalpanasT24a, openalex W4404782204) and sc-candidate:v1:8d3659bc…ebd9e (dblp ZhangS24, openalex W4404782204). Their input matches the cache entries sc-candidate:v1:…b8a9b301 (dblp ZhangS24c, openalex W4404782204) and sc-candidate:v1:…e207235c (dblp ZhangSFCDSTATWXGPBWHSOZ24, openalex W4404782887).
- Why equal: the canonical input holds title, venue, year, author list, author count and feature values, and no identifier. Records with the same title ("Front Matter." and "Front Matter"), venue, year and authors give the same input.
- Caveat: I paired the 30 with cache entries by title and year from the queue rows, not by recomputing the key. The count 30 is exact (300 minus 270).
- Cost, from the cache: 270 calls, 30 hits, 505,961 input tokens, 45,875 output tokens (both equal P5-19), $0.0735336 at $0.10 / $0.50 per million (P5-19 $0.0735). Usage is recorded per entry (`inputTokens`, `outputTokens`), for the 270 calls, not for hits. Cache by kind: researcher 240 (accept 2, reject 36, abstain 201, invalid 1), work 30 (reject 22, abstain 8). From P5-19's 300-level counts (accept 2, reject 79, abstain 219 incl. invalid 1) the 30 hits are 21 reject and 9 abstain. I did not confirm the split, since no code path applies them.

## 2. Counts compared with A5 (logs/a5-resolve-summary.json)
Everything equal except the lines below.
- researcher probabilistic UNRESOLVED 47,755 to 47,515 (-240). Researcher llm_adjudicated (new): ACCEPTED 2, REJECTED 36, UNRESOLVED 202.
- work probabilistic UNRESOLVED 60 to 30. Work llm_adjudicated (new): REJECTED 22, UNRESOLVED 8.
- Researcher exact_id: ACCEPTED 174,014, CONFLICT 17,542, REJECTED 2,301,896, UNRESOLVED 167, all as in A5. deterministic_bibliographic ACCEPTED 72,155; probabilistic ACCEPTED 34,117, REJECTED 9,354,748. Work exact_id REJECTED 183; work probabilistic ACCEPTED 1, REJECTED 13.
- Unresolved rate: researcher 47,884 of 12,002,394 = 0.399% (A5 0.399%); work 38 of 257 = 14.79% (A5 23.35%). The work number is not final.
- Conflicts: 17,542 `exact_group_conflict`; cluster cannot-links two_orcids 11,527, two_dblp_homepages 819, same_source_work 545, two_dblp_keys 1. Equal to A5; the conflict files' cluster-conflict key sets are identical (0 differences).
- Never-compared 0 and invalid-input empty. Entities 1,069,310, same entity set. Assignments by path unchanged (researcher exact_id 751,060; deterministic_bibliographic 74,025; probabilistic 11,981; singleton 51,427; work exact_id 154,736; singleton 26,081). No matchPath differs.
- Cluster-size histogram, researcher, buckets 1, 2, 4, 8, 16, 32, 64, 128, 256, 512: B3 75,504; 86,469; 37,432; 23,361; 11,441; 4,669; 1,677; 450; 80; 5. A5 differs only at 1 (75,505), 2 (86,470) and 4 (37,431). Cause: the 2 LLM accepts changed the cluster size of 3 entities. Work (26,081; 72,913; 2,970) is unchanged.
- canonicalId vs A5: 652 entities differ (650 displaced records plus 2 from the LLM-merged cluster). The changes are orcid to hashed sc-researcher ID 516, orcid to openalex 89, openalex to sc-researcher 45, openalex to dblp 2. Distinct canonicalIds went from 342,980 to 343,052.
- Every difference is therefore the adjudications or the canonicalId rule.

## 3. canonicalIdCollisions (tier-main)
- Researcher: 407 shared identifiers (openalex 167, orcid 240), 295 displaced clusters, 650 displaced records.
- Work: 0 shared, 0 displaced clusters, 0 displaced records.

## 4. Metrics (frozen labels; 0 corrections, so after equals before). 289 labeled pairs; unsure left out: researcher 2, work 3, total 5.
Intervals are 95% Wilson; "small n" means n < 30.
Researcher, 168 pairs (97 match, 71 non-match):
- all: precision 0.959 [0.863, 0.989] n=49; recall among candidate pairs 0.485 [0.388, 0.583] n=97; recall among decided pairs 0.783 [0.664, 0.869] n=60; F1 0.644; coverage 0.720. Confusion (rows labels; columns ACCEPTED / REJECTED / CONFLICT / UNRESOLVED): match 47 / 2 / 11 / 37; non-match 2 / 59 / 0 / 10.
- exact_id (19): precision 0.778 [0.453, 0.937] n=9 (small n); recall 1.000 [0.646, 1.000] n=7 (small n); F1 0.875; coverage 1.000. Match 7 / 0 / 0 / 0; non-match 2 / 10 / 0 / 0.
- deterministic_bibliographic (20): precision 1.000 [0.832, 1.000] n=19 (small n); recall 0.950 [0.764, 0.991] n=20 (small n); F1 0.974; coverage 1.000. Match 19 / 0 / 1 / 0; no non-match.
- probabilistic (70): precision 1.000 [0.839, 1.000] n=20 (small n); recall 0.667 [0.488, 0.808] n=30; F1 0.800; coverage 1.000. Match 20 / 0 / 10 / 0; non-match 0 / 40 / 0 / 0. The 10 CONFLICT matches were accepted by score and demoted by clustering cannot-links.
- llm_adjudicated (59): precision 1.000 [0.207, 1.000] n=1 (small n); recall 0.025 [0.004, 0.129] n=40; recall among decided 0.333 [0.061, 0.792] n=3 (small n); F1 0.049; coverage 0.203. Match 1 / 2 / 0 / 37; non-match 0 / 9 / 0 / 10.
- Exact-path REJECTED (`id_differs`, not scored): 10 pairs, all labeled non-match. Scored REJECTED: 51 pairs (49 non-match, 2 match; the 2 are the LLM rejects).
Work, 121 pairs (26 match, 95 non-match):
- all: precision 1.000 [0.867, 1.000] n=25 (small n); recall 0.962 [0.811, 0.993] n=26 (small n); F1 0.980; coverage 0.686. Match 25 / 1 / 0 / 0; non-match 0 / 57 / 0 / 38.
- exact_id (48): same precision, recall, F1 0.980, coverage 1.000. Match 25 / 1 / 0 / 0; non-match 0 / 22 / 0 / 0.
- deterministic_bibliographic: 0 labeled pairs, all metrics undefined (n=0).
- probabilistic (43): non-match 13 REJECTED, 30 UNRESOLVED; no labeled match, so precision and recall are undefined (n=0); coverage 0.302.
- llm_adjudicated (30): non-match 22 REJECTED, 8 UNRESOLVED; precision and recall undefined (n=0); coverage 0.733.
- Exact-path REJECTED (`id_differs:doi`): 23 pairs (22 non-match, 1 match). Scored REJECTED: 35 pairs, all non-match.

## 5. LLM path
- Researcher: 240 answers (accept 2, reject 36, abstain 201, invalid 1), abstention rate 0.842 = (abstain + invalid) / answers. Work: 30 answers (reject 22, abstain 8), rate 0.267. Over the 270 entries 210 are abstain or invalid (77.8%). P5-19's 73% includes the 30 unapplied hits, so I cannot reproduce it from B3 outputs.
- Abstain reason codes, researcher: NAME_COMPATIBLE 200, COMMON_NAME_RISK 200, INSUFFICIENT_EVIDENCE 186, VENUE_MISMATCH 173, NO_COAUTHOR_OVERLAP 124, TITLE_MISMATCH 86, COAUTHOR_OVERLAP 79, YEAR_CONSISTENT 36, AFFILIATION_MISMATCH 24, VENUE_MATCH 8, AFFILIATION_MATCH 7, NAME_CONFLICT 3, YEAR_INCONSISTENT 2, TITLE_MATCH 1. Work: AUTHOR_LIST_MISMATCH 8, INSUFFICIENT_EVIDENCE 8, TITLE_MATCH 8, COMMON_NAME_RISK 3, VENUE_MISMATCH 3, YEAR_CONSISTENT 1.
- Invalid-response reason: `cited_field_not_in_input: right.affiliation` (1, researcher). All 270 entries have stop reason `end_turn`.
- Metrics on labeled pairs the LLM decided: researcher 12 decided (accept 1, a true match; reject 11, of which 9 non-match and 2 matches wrongly rejected). Work 22 decided, all reject, all correct. In all, 1 of 1 accepts correct and 31 of 33 rejects correct. Tiny n; nothing tuned on them.

## 6. Threshold sensitivity (descriptive only, P5-17; LLM answers not applied; chosen with gold labels only under a new policy version)
Full grid (accept and reject 0.05 to 0.95, step 0.05, 171 rows each) is in threshold-sensitivity-researcher.csv and threshold-sensitivity-work.csv. Columns: accept, reject, pairs, tp, fp, precision, recall, F1, coverage, unresolved_rate. Researcher, 129 scored pairs, selected rows (accept / reject: tp, fp, P, R, F1, coverage):
- 0.60 / 0.40: 69, 18, 0.793, 0.985, 0.878, 0.984
- 0.80 / 0.40: 33, 0, 1.000, 0.471, 0.640, 0.565
- 0.90 / 0.05: 30, 0, 1.000, 0.428, 0.600, 0.534
- 0.90 / 0.40 (policy): 30, 0, 1.000, 0.428, 0.600, 0.542
- 0.90 / 0.55: 30, 0, 1.000, 0.428, 0.600, 0.558
- 0.95 / 0.40: 14, 0, 1.000, 0.200, 0.333, 0.418
Work, 73 scored pairs: accept 0.80 or lower gives tp 0, fp 60 (precision 0, coverage 1.0); accept 0.90 or 0.95 gives tp 0, fp 0, coverage 0.178, unresolved 0.821 (precision and recall undefined). There are no scored work matches in the sample.

## 7. False positives and false negatives
False positives: 2 exist (fewer than 10). Both are researcher exact_id ACCEPTED, labeled non-match:
1. sc-candidate:v1:a5d50d339ce2…eadb, "Keqing He" / "Keqing He", openalex W4400105980 and W4404783276 (https://openalex.org/W4400105980, https://openalex.org/W4404783276), both ORCID 0000-0002-7554-3638. Human note: shared IDs from one merged OpenAlex profile.
2. sc-candidate:v1:d494ae013896…b596, "Xiaodong Li" / "Xiaodong Li", openalex W4385823210 and W4400909666, both ORCID 0000-0002-0749-8150. Human note: shared IDs from one merged OpenAlex profile.
Cause: one wrong ORCID in the source; the suspect guard does not fire (one family key). This explains exact_id precision 0.778.
False negatives: 51 exist: 37 researcher llm_adjudicated UNRESOLVED (scores 0.6 to 0.8); 10 researcher probabilistic CONFLICT (accepted by score at 0.908 to 0.995, then demoted by clustering); 2 researcher llm_adjudicated REJECTED; 1 researcher deterministic_bibliographic CONFLICT; 1 work exact_id REJECTED. Traced examples (source record IDs; links in false-negatives.csv for both sides):
- Probabilistic CONFLICT: "Shiwei Chen" 0.9137 doi 10.18653/v1/2024.findings-emnlp.222 and dblp conf/acl/ZhangYLC0X23; "Hongyan Liu 0002" / "Hongyan Liu" 0.9835 conf/iccv/PengWSXZH0F23 and W4402726971; "Chang Liu 0030" / "Chang Liu" 0.9137 conf/cvpr/QiaoSLSJC24 and W4386076265; "Yong Jiang 0005" / "Yong Jiang" 0.9083 conf/acl/JiangHJWXT23 and W4404783567; "Xin Song" 0.9137 conf/coling/WangTSZPTH024 and W4385701761; "Hang Xu" 0.989 conf/ijcai/LiuXCZM0D23 and W4402754271; "Qin Zhu" 0.9213 conf/emnlp/ZhuCPLPLQ024 and W4385571266; "Yun Ye" 0.9213 W4393148069 and conf/cvpr/WangZZHYXCW23; "Yang Yu" / "Yang Yu 0001" 0.9083 W4382202823 and conf/icml/Zhang000JZ024; "Zhiqiang Gao" 0.9953 W4392438923 and conf/icassp/SataerSGFLG23. I did not extract each cannot-link reason; a dblp suffix on one side suggests `two_dblp_homepages`, unverified.
- Deterministic CONFLICT: "Yuxiang Huang" / "Yuxiang Huang 0001", W4404782823 and conf/emnlp/ZhaoH0XXZFZL024.
- LLM rejected labeled matches: "Bo Zhang 0069" / "Bo Zhang" (0.8998) conf/nips/MeiMYWCLFZCDSHL24 and W4386076030; "Chang Liu 0030" / "Chang Liu" (0.6755) conf/nips/WangZQCZLSJC23 and W4386065436.
- Work exact_id REJECTED (labeled match): "Bias in Book Recommendation." dblp conf/recsys/Daniil24 and openalex W4403219603; same title, author, venue, year; the OpenAlex record also carries a thesis DOI, so P5-4 `id_differs:doi` rejected it.
- LLM UNRESOLVED (6 of 37): Dilip Krishnan 0.6755 W4404725027 and conf/iclr/LiBT0BKLCK24; Feng Yao 0.7006 conf/acl/ZhouYD0S24 and W4404783032; Hui Xue 0.6774 doi 10.1109/icassp49357.2023.10095398 and W4402115918; Salvatore Calcagno 0002 0.7231 conf/miccai/RapisardaGCG24 and W4372259816; Zhenwei Miao 0.6774 conf/cvpr/GuoMJLLHP24 and W4382450230; Tianzhu Zhang / Tianzhu Zhang 0001 0.6997 W4393159404 and conf/cvpr/RenYZ023.

## 8. Blocking recall on silver pairs (lower bound)
ORCID (mentions): 31,392 of 554,697 cross-source silver pairs are in the J06 candidate set = 5.66%. DOI (works): 0 of 81,823 = 0%. J05 collapses the members of a complete group and the two ends of a DOI-linked pair are already one complete exact group, so they are not emitted as candidates. These are design effects, not blocking misses, and the bound is not informative about real blocking recall.

## 9. P5-11 limit (suspect groups)
Checked complete groups 150,577; suspect groups 10; members 146 (139 mentions plus 7 dblp researcher members); rate 6.64e-05; `above1Percent` false; limit 2 family-name keys. All are ORCID groups and they stay UNRESOLVED (`suspect_identifier:<key>`, path exact_id): the family-name key depends on name order ("Van Linh Ngo", "P M Prathap"), the safe side. Groups, with mention counts and family keys: 0000-0001-5885-2175 (16: venktesh 8, v 7, viswanathan 1); 0000-0001-7511-2910 (3: liu, sun, liang); 0000-0002-0011-5137 (13: van 9, linh 3, ngo 1); 0000-0002-3195-6481 (6: nascimento 3, donascimento 2, filho 1); 0000-0002-4708-8308 (3: pm, m, prathap); 0000-0002-7944-3458 (11: sun 9, xu 1, wang 1); 0000-0003-0725-2211 (57: xia 55, jiang 1, huang 1); 0000-0003-2204-0890 (17: bapi 14, surampudi 2, raju 1); and the two new in A5: 0000-0002-8607-5067 (7 mentions plus 1 dblp researcher: m 3, oramas 3, roeck 1; 21 UNRESOLVED candidates) and 0000-0003-3771-0199 (6 mentions: li 4, lizhiyu 1, zhiyuli 1; 15 UNRESOLVED candidates).

## 10. The two A5 numbers for B4
- exact_id UNRESOLVED 131 to 167 (+36): the two new suspect groups give 21 + 15 = 36 UNRESOLVED candidates, and `group_decisions.suspect` moves 128 to 164 (+36). Both groups come from the openalex-only conflict groups that P5-10 reads as complete and then passes through the P5-6 guard; their names fit the name-order pattern of P5-11.
- `two_orcids` split rise 10,241 to 11,527 (+1,286, decision-stage counter): traced at file level on `conflict/`, distinct `two_orcids` pairs go from 9,474 (A4) to 10,742 (A5 and B3): 1,324 new, 56 gone, net +1,268. Of the 1,324 new pairs, 1,314 have an endpoint among the 12,665 members of the 739 openalex-only ORCID groups. P5-10 makes those groups must-link stars (score 1.0); a star edge that joins a member to a cluster carrying a different ORCID is a cannot-link and is demoted to CONFLICT `two_orcids`. These are demoted merges, not new merges. Of the 56 pairs that disappeared, 45 have an endpoint in those groups; I did not trace why beyond that.

## 11. Policy, features, weights, thresholds, model and prompt
- Policy `er-policy-v2` (core default), feature version `f1`, sha256 f11ef1e93a73d020a20429fbe30c00b3156e6da2151b651c3b5c737ef2b0edd4. Accept 0.90, reject 0.40; `thresholdsChosenWithGoldLabels` false. Rules all true: idDiffersRejects, openAlexCannotLinkWithinWorkOnly, suspectIdentifierGuard (limit 2), openAlexOnlyConflictIsComplete.
- Formula: score = 1 / (1 + exp(-(bias + sum of terms))); bias -4.0 (researcher), -7.0 (work); a term is weight x feature, or weight x min(feature, cap); an absent feature adds nothing. Identifier features are not terms.
- Researcher weights: name_exact +1.8; given_initials_compatible +0.6; name_given_jw +0.8; given_full_conflict -4.0; name_single_token -1.5; coauthor_overlap_count +1.4 each capped at 3; coauthor_jaccard +2.0; venue_equal +0.7; year_distance -0.04 per year capped at 30; affiliation_equal +1.5; affiliation_token_jaccard +0.8.
- Work weights: title_exact +3.5; title_token_jaccard +3.0; title_trigram_dice +2.0; first_author_key_equal +1.2; author_key_jaccard +2.0; author_count_equal +0.3; venue_equal +0.5; year_distance -0.9 per year capped at 5. Feature definitions are in modules/entity-resolution/keys/README.md. Weights are hand-set, nothing fitted.
- Paths: exact_id (complete J04 groups; REJECTED `id_differs:orcid` or `id_differs:doi`; CONFLICT for conflict groups; UNRESOLVED for suspect or truncated groups), deterministic_bibliographic, probabilistic, llm_adjudicated.
- LLM: model `claude-haiku-5-5`, effort `low`, prompt `prompt-v1`, schema `decision-schema-v1.json` (accept, reject, abstain), $0.10 / $0.50 per million tokens, 300-call and 650,000-token bounds.

## 12. Unchanged checks (step 4)
gold/labels-v2.csv 907f36095e7f52ee05895c84628a97160e8f9073066cc9ab4d64c225fb73a918; review-queue-v2.csv adb32cd8…; review-queue-v2-features.csv 893e2442…; adjudications-v2.jsonl eed227cd…ab8de; er-policy-v1.json f2b95688…1ba84; er-policy-v2.json f11ef1e9…edd4. No label-corrections-v2.csv exists, so zero corrections. The A5 output's summary.json (sha256 7709cd9c…, 4574 bytes) is byte-equal to the archived a5-resolve-summary.json and no A5 file is newer than this session.
