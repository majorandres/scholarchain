STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 05 B4. Read-only adversarial review of the whole Phase 5 change against eaf54f8 (HEAD 8eac1af adds only phase-04 evidence). Checked against prompt.md (spec Phase 5, E1 to E16), decisions.md P5-1 to P5-19, part-b-prompt.md B4, CLAUDE.md and docs/agents.md.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool). I used only Read, Grep and Glob.
TEST RESULTS: These are as reported, not observed. Wave gates: b-wave1, b3a, b3b and b3c `sbt check` each exited 0 (core 175 on Scala 3 and 2.12, entityResolution 189, entityResolutionKeys 57, hadoop 201, integrationTests 191). Red runs are in logs/b3a-canonicalid-red.log, b3b-shared-key-red.log and b3c-red.log. The B4 `sbt check` into logs/part-b-validation.log was still running at launch. I did not wait for it or read its result, so it is unverified here.
VALIDATION RESULTS: Every finding below was checked against the cited lines. sha256 values are from the reports and orchestrator notes. I cannot compute hashes.
ASSUMPTIONS: The snapshot-based patches and file lists are complete. The agent reports describe correctly who wrote each file. git authorship cannot be checked because nothing is committed.
RISKS: The hadoop, dataset and core changes were reviewed by spot check (E1, E2, E5, E16, J02 Crossref, P5-9), not line by line. Part A gates and reports cover them.
MANUAL ACTION REQUIRED: The human decides on findings 1 and 2. Finding 9 asks for a correction to the P5-9 wording.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Route findings 1 and 2 to entity-resolution-engineer. Rerun `evaluate` after finding 1, and `resolve` plus `evaluate` after finding 2, then re-review. Alternatively the human records a ruling on either finding in human-gate.md.

VERDICT: REQUEST_CHANGES

Two MAJOR findings remain, both owned by entity-resolution-engineer. Neither is label leakage or a secret exposure. No CRITICAL finding.

FINDINGS (ranked, most severe first)

| # | Severity | File:line | Failing input or scenario | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MAJOR | modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/evaluation/Evaluation.scala:221-227, :412, :594, :673 | The 34 labeled exact-stratum pairs (25 `exact_doi.work`, 9 `exact.researcher`) have no MatchDecision because J05 collapses complete groups, so they are never J06 candidates. `lookup` scores each one as `Found("ACCEPTED","exact_id",None,recorded=false)` when the two canonicalIds are equal. They then enter `metrics()` for the exact_id row and the "all" row with no split. | The archived raw results (b3-results/evaluation.md and evaluation.json) label these rows "recall (among candidate pairs)". `recallStatement` at :673 says the same. That is false for 34 non-candidate pairs. Work "all" precision 1.000 (n=25) and recall 0.962 are 25 of 25 from these cluster-level checks. Every researcher exact_id accept (n=9, including both FPs) is from them. Without them, work has no accepted pair. evaluation.md does not disclose this. evaluation.json carries only the count `pairsWithoutDecisionRecord`. The b3 report's supplementary view is outside the raw results that Phase 16 and 17 will use. This answers work-order item 8: it is a gate issue, not only a caveat. The fix is reporting only: split by `recorded` in the json and md, report the exact-stratum checks as their own row, and drop the "candidate pairs" label for rows that include them. It needs only an `evaluate` rerun. No label, threshold or policy is touched. | entity-resolution-engineer | Read lookup, assemble, metrics, the md writers and the json writer. Confirmed in b3-results/evaluation.md lines 11-31 and evaluation.json line 1921. The trace is in agent-report-entity-resolution-b3c.md lines 82-101. |
| 2 | MAJOR | modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/resolve/Resolver.scala:47-50, :106, :632-649 | (a) `deriveRunId` hashes the policy, the prompt and the chain directory names only. `resolve` with and without `--adjudications` derives the same run ID, and the README B3 command pins `--run-id sc-run:v1:6b315e…c7f5` (README.md:112). The A5 output (no cache) and the b3, b3r and b3c outputs (three code states, with different LLM outcomes: 12 work answers and 1 researcher accept differ) all carry runId sc-run:v1:6b315e…c7f5 and er-policy-v2 in every MatchDecision and EntityAssignment provenance. (b) summary.json, the run's only manifest, records neither the adjudication cache path nor its sha256 nor the input chain paths. Confirmed: b3-results/summary.json has no such field. | CLAUDE.md Provenance says "Every run is reproducible from an immutable run manifest that records … configuration, and output locations" and "Report every result with … run ID". The run ID and the manifest do not say whether, or which, LLM answers were applied. Phase 6 cannot tell an adjudicated output from an unadjudicated one by provenance. decisionIds are stable per pair and policy by the Phase 3 formula, so one decisionId carries different outcomes across these runs with nothing in the record to tell them apart. Fix: put the cache sha256 into the derived run ID or record it, and write the cache path and sha256 plus the chain inputs into summary.json. Regenerate the B3 outputs. | entity-resolution-engineer | Read deriveRunId, the applier construction and buildSummary. Grep of summary.json for cache, adjudications and sha found only counters. Run IDs confirmed in the b3 report and README. |
| 3 | MINOR | LeakageSpec.scala:14,18; tests/adversarial/ErLabelLeakageSpec.scala:23; cli/Main.scala:213-243 | Both scanners exempt the `cli` package, and `cli` holds the `adjudicate` selection (`planBand`) and the `resolve` wiring. Planting `Evaluation.readLabels(...)` in `planBand`, or passing a labels path into Resolver from `cli`, passes both tests. The module scanner still forbids only `labels-v1`. Neither scanner reads resources (prompt-v1, policy JSON), and a split string such as "go"+"ld" defeats both. E13 says "only the evaluation entry point reads gold/", yet `adjudicate` reads gold/review-queue-v2.csv. That read is needed by E9 and reads only the first column, but it is not recorded as an exception. | No leakage exists today: I read planBand, BandSelector, Prepared.of and AdjInput.build. The tests would not catch a regression in the selection code, though. Fix: move planBand and dryRunHits into `adjudication/` or `resolve/`, forbid `labels-v[0-9]+` in the module check, and scan resources. | entity-resolution-engineer (LeakageSpec, package placement); test-engineer (ErLabelLeakageSpec resource scan) | Read both specs and Main.scala. |
| 4 | MINOR | cli/Main.scala:265; core scholarchain-defaults.conf:39 and :64 | `--max N` replaces `maxAdjudicationsPerRun` with no ceiling, and `--max abc` throws NumberFormatException instead of a Refused. The core default is 1000, not E9's 300. 300 holds only because the B2 command passes `--max 300`. | The configured call bound is advisory. Cost stays bounded only by `maxTokensPerRun` (default 200,000; 650,000 by env for B2). | entity-resolution-engineer (clamp to the configured bound, parse safely); domain-engineer if the default should be 300 | Read both. |
| 5 | MINOR | resolve/Resolver.scala:106 | `resolve --adjudications typo.jsonl` names a missing file. `.filter(Files.exists(_))` silently runs without the cache, with no refusal and no counter. `evaluate --corrections` fails closed on a missing explicit file (Main.scala:363-364). | A B3-style run could silently report zero LLM answers. The fail-open behaviour is inconsistent with the rest of the CLI. | entity-resolution-engineer | Read. |
| 6 | MINOR | adjudication/Applier.scala:41-46, Decider.scala:229 | A cached answer is applied to every band candidate whose canonical input equals an entry's, selected or not. b3c applied 301 answers (31 by shared key) against 300 calls. | This is within E9: band only, and no new call is made. It is also E10 by design (a key hit). The answer count is not bounded by `--max`, so one cached ACCEPT on a junk input (for example "Front Matter.") could merge several unselected pairs. Cannot-links still apply. README, E9 text and P5-19 should state "answers applied ≥ calls" and report `applied_by_shared_key` beside calls. | entity-resolution-engineer (README); human (P5-19 note) | Read the code and the b3 trace. The merged cluster was unchanged (a triangle edge). |
| 7 | MINOR | clustering/Clusterer.scala:127-141; Resolver.scala:367-398 | The P5-18 rule holds: an identifier held by two or more clusters is taken by none, so no two kept-apart clusters share an ID (reasoning below). Two side effects. (a) One stray kept-apart record holding a large cluster's dblp homepage or ORCID strips that identifier from the large cluster (295 clusters, 650 records at tier-main), so canonical IDs now depend on the whole run, not on the cluster alone. (b) The comment "Both fallbacks name one member, so they are never shared" is false for works. A Crossref work `doi:X` whose DOI another kept-apart cluster also holds falls back to its own ID `doi:X`, which is a shared identifier. Uniqueness still holds, because no other cluster may take a shared ID and work IDs are unique per cluster. But the summary's "taken by none" is inaccurate in that case, and no test covers it. | Phase 6 lookups by dblp homepage or ORCID miss the displaced clusters. | entity-resolution-engineer | Reasoned over claimPass keys (root index, unlinked index, looseKey), claims order and both fallbacks. |
| 8 | MINOR | evaluation/Evaluation.scala:280-323 | Blocking recall on silver pairs measures J06 candidates. Complete-group members are collapsed by J05, so DOI is 0 of 81,823 and ORCID 5.66% by construction. | E14 wants a lower bound on blocking recall. This value carries no information. It is labeled a lower bound, which is honest. It should be measured on pre-collapse blocking membership instead. | entity-resolution-engineer | Read. |
| 9 | MINOR | hadoop Plumbing.scala:264; SourceNormalizeJob.scala:34-37; SourceNormalizers.scala:539-542 and :212-216 | P5-9's premise does not match the code. A Crossref author with no name is dropped at author level, with a `rejects/invalid_value/` row that carries the record ID and the line. The record and its other authors are kept, so this is not a silent drop. But `rejector.reject` increments REJECTED_RECORDS for notes on accepted records, so INPUT ≠ ACCEPTED + REJECTED. That is the A3 off-by-one, as the orchestrator guessed in the part-a notes, line 72. Separately, a single AuthorMention that fails validation does reject the whole record (`mentionsOf`, collectFirst), with a schema_failure row. That did not fire at tier-main. No test covers the Crossref nameless-author path. | Counter semantics mislead reconciliation. A latent whole-record loss for one bad author exists. Fix: a separate field-level counter, and a test. The human should correct the P5-9 wording. | hadoop-engineer | Read all four locations. |
| 10 | MINOR | evaluation/Evaluation.scala:460, :520-531, :676, :683 | `evaluate` writes with `Files.write`, which overwrites. Rerunning into the same `--out` silently replaces the raw results. `resolve` refuses to overwrite (Resolver.scala:70-71, JsonlOut). | Phase 16 raw results are mutable in place. The archived copies with SHA256SUMS mitigate this. | entity-resolution-engineer | Read. |
| 11 | NIT | adjudication/Applier.scala:39-50 | Missing details also count `stale_cache_entry` when the candidate has its own entry. A stale entry of a candidate's own is not counted when a shared key matches. | Counters are slightly mislabeled. | entity-resolution-engineer | Read. |
| 12 | NIT | evaluation/Evaluation.scala:226-227; Resolver.scala:225 | A pair with no record and unequal canonicalIds is scored UNRESOLVED, even when a cannot-link demoted it (it should be CONFLICT). Group decisions carry no `candidate:` reason, so lookup cannot match them. This did not occur in the data. | Possible misclassification later. | entity-resolution-engineer | Read. |
| 13 | NIT | adjudication/Cache.scala:69-76 | Entries are indexed by their stored `key`. The key is never recomputed from the stored input, prompt, model and policy, so a hand-edited committed line is applied. The key leaves out effort and the schema version. E10 names four parts only. | Integrity rests on the recorded sha256 (eed227cd…ab8de). | entity-resolution-engineer | Read. |
| 14 | NIT | core HandoffRecords.scala:402, :410 | The EntityAssignment scaladoc says the work fallback is `StableIds.workIdFallback` and gives the policy as `er-policy-v1`. The code uses the smallest member work ID, which is safer, under v2. | Contract doc drift. | domain-engineer | Grep. |
| 15 | NIT | Resolver.scala:94-98, :276-287 | `invalid-input/` lines carry no runId, policy or provenance. `conflict-links/` carries runId and policy but no snapshot. | Small provenance gaps in auxiliary outputs. | entity-resolution-engineer | Read. |
| 16 | NIT | io/JsonLines.scala:115 | OutputGuard accepts any path with a `target` segment, for example modules/entity-resolution/gold/target/x. | An output could land under gold/. | entity-resolution-engineer | Read. |
| 17 | NIT | agent-report-entity-resolution-b3.md:230-233 | The two_orcids trace leaves 10 of the 1,324 new pairs and the 56 gone pairs unexplained. The decision counter (11,527) is not reconciled with the file-level count (10,742). | The trace is incomplete. The direction (demoted merges, not merges) is sound. | entity-resolution-engineer | Read. |

FINDINGS BY OWNER
entity-resolution-engineer: 1, 2, 3, 4, 5, 6, 7, 8, 10, 11, 12, 13, 15, 16, 17
test-engineer: 3
hadoop-engineer: 9
domain-engineer: 4 (default value only), 14
human: 6 (P5-19 note), 9 (P5-9 wording)

ANSWERS TO THE WORK-ORDER CHECKS

1. E1 to E16 and P5-1 to P5-19.
   - Hold:
     - E1 (DblpMapping keeps non-person names for J03 to exclude).
     - E2 (CandidateJoinJob same-source skip, counter, core key wired through Params).
     - E5 (StableIds normalizers per namespace).
     - E6 (paths, 0.90/0.40, v2 frozen before labels).
     - E7 as amended by P5-5 and P5-18.
     - E10 after waves 2b and 2c.
     - E11.
     - E12 as amended by P5-7 and P5-8.
     - E13 (no leakage found).
     - E16 (MatchPath and EntityAssignment are new; the Phase 5 namespaces and keys are additions; the ExactIdentifierGroup check only adds rules for new namespaces).
     - P5-4 (Decider.idDiffers), P5-5 (Clusterer skipId3), P5-6, P5-10, P5-11.
     - P5-12 (scholarchain.conf:35 is er-policy-v2).
     - P5-17 (code verified), P5-18, P5-19 (a dry run on the filled cache gave 300 hits on 270 distinct keys, which confirms the 30 hits were within the run).
   - Partly:
     - E8: provenance gaps (findings 2 and 15).
     - E9: the bound depends on `--max` (finding 4).
     - E14: the recall label and the work aggregation (finding 1); blocking recall (finding 8).
     - P5-9: premise inaccurate (finding 9).
   - Taken from reports and not re-verified: E3, E4, E15, P5-1 to P5-3, P5-13, P5-14 (red logs exist).

2. Spec gate.
   - 294 labeled, 289 used (researcher 168, work 121), so at least 200 holds.
   - Metrics are given per kind and per path. Work path 2 is not applicable. Work paths 3 and 4 have no labeled match, so P and R are undefined (n=0). This is reported honestly, but see finding 1.
   - FPs: 2 exist (fewer than 10 available). FNs: 51, traced with source record IDs in false-negatives.csv.
   - The threshold grid is 0.05 to 0.95 in steps of 0.05.
   - The report fields are present: policy version, feature definitions, thresholds, model and prompt, confusion matrix, unresolved rate and errors.

3. E13 leakage. No leakage found.
   - Evaluation is the only label reader (`readLabels`). `adjudicate` reads only column 1 of the queue (ReviewQueue.readCandidateIds).
   - AdjInput holds fields and non-`id_` features only, with no ID and no label. The cache holds no label (grep).
   - Part B changed no policy, prompt, schema, Scorer or Decider file: they are absent from the Part B patch file list. The policy sha256 values are as reported.
   - Test limits: finding 3.

4. E11.
   - The key is checked only for set or not set (Client.scala:93). The SDK reads it itself, and the `ClientError` message is dropped, not printed.
   - Tests pass `Map.empty`. No real client is constructed in tests.
   - No print or log of env. The cache holds bibliographic fields, decisions, reason codes and token counts only; grep found no key-like strings.

5. P5-9. Finding 9. Not silent, but counted as a record reject. This explains the off-by-one.

6. A5 numbers.
   - exact_id UNRESOLVED +36 = 21 + 15 from the two new suspect groups, consistent with `group_decisions.suspect` going from 128 to 164. Holds.
   - two_orcids: the explanation (P5-10 stars demoted by cannot-link, not merged) is sound. Small residue: finding 17.

7. Part B fixes.
   - canonicalId: E7 order kept among unshared IDs. No two kept-apart clusters can share an ID (finding 7 notes the side effects).
   - P5-17 is fail-closed: header, width, unknown ID, old-label match, label set, ISO date, justification, no-op and duplicates are all checked. It is validated in Main and again in Evaluation.run.
   - Wilson math is correct: hand-checked 1/1 gives [0.207, 1.000] and 7/9 gives [0.453, 0.937]. n=0 is shown as undefined.
   - Corrected labels go to the `--out` directory under target/, never gold/. The Part B patch has no gold/ entry.
   - Cache fixes: `resolve` and `adjudicate` now share UnresolvedBand and Prepared.of. SharedKeyResolveSpec test 1 fails under either old defect: lookup by candidate ID, or details loaded only for cache endpoints. Test 2 ties the dry-run hits to the applied keys.
   - The 301st answer is within E9 and E10 (finding 6).

8. Evaluation caveat. MAJOR (finding 1).

9. Tests.
   - CanonicalIdSpec (red 3 of 7) and SharedKeyResolveSpec (red 2 of 3) catch regressions of the defects they target.
   - The leakage tests have lexical limits (finding 3).
   - No test covers the Crossref nameless-author path (finding 9).

10. Ownership.
   - Every changed path is in its author's area by the path map: build.sbt and the new Dependencies entry (build-engineer; a structural addition, not version-only); core (domain-engineer); datasets (dataset-engineer); hadoop including scripts/run-tier-main-chain.sh (hadoop-engineer); modules/entity-resolution including keys (entity-resolution-engineer); tests (test-engineer).
   - gold/: labels are human-written (P5-16). The Part B snapshot diff shows no gold/ change. Test fixtures under src/test/resources/evalv2 are synthetic, not copies.
   - Disclosed shell writes: P5-3 (dataset), P5-9 (fetch_enrichment heredoc), scalafmt (P5-18), and orchestrator heredocs into docs/agent-runs.
   - No constitutional file is in the change set.

11. Determinism and provenance.
   - Determinism holds: the edge sort is by score, then candidate ID in byte order; claims are sorted; selection is by sha256 of the candidate ID.
   - Outputs go under target/, except gold/ queue files by E12 design and the committed cache by E10.
   - Provenance gaps: findings 2 and 15.

12. Other areas.
   - No over-merge path found. Conflicts become CONFLICT, demoted edges are never merged, and an id_differs pair is REJECTED before scoring.
   - The cost is as reported ($0.0735). Resolve now takes about 42% longer.
   - rejected/ is 1.6 GB, kept local under target/.

CHECKED AND FOUND SOUND
- Clusterer.cannotLink, the merge and demotion flow, and conflict outputs for demoted edges (Resolver.scala:271-339).
- Decider order under v2.
- UnresolvedBand as the single band definition.
- CacheKey over the four E10 parts; the append-only cache.
- Adjudicator bounds:
  - the call cap;
  - the per-call token estimate against `maxTokensPerRun`;
  - a stop after 3 consecutive errors;
  - refusal and max_tokens recorded as invalid.
- DecisionSchema validation against the input fields.
- The prompt treats input as data.
- Corrections, Wilson, LlmReport (reads no labels).
- Evaluation keeps unsure labels out, counted per kind, and reports the exact-path and scored REJECTED split (P5-4).
- review-queue-v2.csv header: raw fields only (P5-8).
- arXiv, S2, repo and dblpname normalizers.
- J06 same-source skip and its wiring.
- Phase 5 namespace validation.
- EntityAssignment validator.
- Tests use the fake client only.
