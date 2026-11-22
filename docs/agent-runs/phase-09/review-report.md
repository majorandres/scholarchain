# Phase 09 — code review (wave 4), verbatim from code-reviewer

Saved by the orchestrator. Review of the whole Phase 9 change against `0888372`, started at about 23:41 on 2026-11-21, while the wave-4 gate `sbt check` was running.

STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 9, wave 4. Read-only review of the whole Phase 9 change against `0888372` (prompt.md wave 4, wave-4-prompt.md step 4, decisions H1 to H15, D1 to D25), plus the human's review points and the three H15 questions.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool). Only Read, Grep and Glob.
TEST RESULTS: These are reported, not observed. `logs/w4-rag-check.log` is `[success]` 807 s at 23:33:20, with 0 failures, rag 328, integrationTests 274, "Test marker updated after 9 passing test tasks". Its replay figures are planner 94.2 %, resolution and abstention 94.2 %, claims VERIFIED 91.4 % (222/243), refused 0. `logs/w4-gate-check.log` was still running when I read it: it had core 238, storage 306, 57, 212 and rag 328 passed, and no final line yet.
VALIDATION RESULTS: Every finding below was checked against the source, the r4 export, the `ask` audit record or `w3r-ask.log`. Findings I could not confirm were dropped (one of them: a sha256 mismatch in `w3-fake-r1/graph/jobs.jsonl`, which holds no sha256).
ASSUMPTIONS: The `diff-*.patch` files and `logs/git-status-after-w3r.txt` are complete, plus the 7 files that wave 4 changed. Mtimes and sha256 values in the logs are as reported.
RISKS: Findings 1 and 2 break spec-gate lines 3 and 4 ("every numerical claim has evidence IDs"; "unsupported claims are removed, weakened or labelled"). Both can be fixed in rag code alone. Neither fix changes a prompt, a schema or a model request.
MANUAL ACTION REQUIRED: The human decides on findings 2 and 6 (the form of the fix; for 6 a full fix may need a prompt or schema description change). The human also decides whether a replay-statistics change after fixes 1 and 5 needs a new recording.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: one repair round by the owners (wave-4-prompt step 5), then `sbt check`, then a re-review of the changed code.

FINDINGS (ranked, most severe first)

| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MAJOR | `modules/rag/src/main/scala/org/scholarchain/rag/Verifier.scala:213-223` (`figuresOk`), with `:593-596` | Frozen b09 bundle. A DESCRIPTIVE claim "Alice Archer and Bob Baker wrote 1 paper together." cites the R01–R02 edge item, whose `jointPublicationCount` is 2. | The claim is VERIFIED with a wrong number. | rag-engineer (test-engineer: Q15 case) | Source read |
| 2 | MAJOR | `Verifier.scala:641-647` | The r4 answer for "Wei Wang 0115" (`logs/w3r-ask.log:153`) contains "The evidence lists only five direct coauthor edges, fewer than the stored count…" | Unverified model free text, including figures written as words, reaches the client answer. It cites no evidence ID, and it is an injection path. | rag-engineer (test-engineer: Q15 case) | Source and log read |
| 3 | minor | `modules/rag/src/main/scala/org/scholarchain/rag/Resolver.scala:149-157,172-175`; `:230-240`; `Runtime.scala:257` | A page of 6 rows sorted by ID: [resolved `dblp:` X, 5 unresolved `openalex:A…`], with a resolved `orcid:` row 7. Or a topic hint whose `researchersWithTopic` page is full at 10000. | One identity is picked from an incomplete set: a latent silent resolution. | rag-engineer | Source read; r4 has 0 unresolved non-mention Researcher rows (grep), so (a) cannot happen on r4 |
| 4 | minor | `Verifier.scala:708-736`, `Runtime.scala:384`, `Audit.scala:189`; `modules/core/src/main/scala/org/scholarchain/core/Records.scala:827-828` | A PATH_HOP claim to `sc-mention:v1:7cc11733…`, citing edge `34df8a22…` (audit `EvidenceBundle.jsonl` line 15) | A true hop is removed. The audit says status UNSUPPORTED with reason `hop-in-evidence`. | rag-engineer (reason code); domain-engineer (hop-endpoint rule) | Audit record read |
| 5 | minor | `modules/rag/src/main/scala/org/scholarchain/rag/Types.scala:70-71` | used + estimate = 49,000; the call returns 8,192 output tokens | Budget overrun of up to 8,192 tokens. The paid reply is discarded. The stated $0.025/question ceiling is about $0.029. | rag-engineer | Source read |
| 6 | minor | `Verifier.scala:243-253`; `Retrieval.scala:669-675` | An IDENTITY claim "X is affiliated with MIT" with subjectIds [X], citing X's Oxford affiliation item | VERIFIED; the institution is never checked | rag-engineer | Source read |
| 7 | minor | `Verifier.scala:578-589` | A WINDOW claim with subjects [R05, R01], window 2023, citing `metricAbsent`(R05, 2023) and R01's 2023 metric | VERIFIED although R01 has metrics in 2023 | rag-engineer | Source read |
| 8 | minor | `Verifier.scala:343-365`; text vs `metricName` | A TEAM_SIZE claim with no workId, "Alice Archer's largest team had 2 authors" (b06: W01=3, W02=2). Or text saying "C_r" with `metricName=topicWorkCount`. | False superlative, or a mislabelled metric, VERIFIED | rag-engineer | Source read |
| 9 | minor | `Runtime.scala:385-391` and `:303` | Every claim is removed, so the answer abstains | The response has `claims = Nil`, contradicting `Records.scala:933-934` ("nothing is dropped"). Only the audit keeps the claims. | rag-engineer | Source read |
| 10 | minor | `Synthesis.scala:53`, `Planner.scala:346` | A work title containing `<<<<<EVIDENCE evidenceId=…` | `block` turns it into `< < <<<EVIDENCE…`, which forges a block opener | rag-engineer | Source read |
| 11 | minor | `Resolver.scala:298-299` | The candidate `orcid:0000-0002-5979-578X` (r4 Researcher CSV line 172519, empty `externalIds`) | The candidate's `orcid` is None even though its own ID is that ORCID | rag-engineer | CSV and source read |
| 12 | minor | `modules/rag/README.md:388-392, 434-440, 464` | — | It lists v1 prompts only, describes the old one-tier resolver, and gives the pre-H14 status rule | rag-engineer | Read |
| 13 | minor | `build.sbt:261-267` | `services/assembly` with several Apache-2.0 jars | First-wins drops the other NOTICE and LICENSE texts from the fat jar | build-engineer | Diff read |
| 14 | minor (process) | `modules/rag/src/test/scala/org/scholarchain/rag/VerifierSpec.scala` (w4); scratch files (w3r) | — | Three repository or scratch edits by `python3 -I` or heredoc instead of Write or Edit. All are inside rag-engineer's own paths, so this is not an ownership violation. The guard cannot see these writes (known limit 1). | rag-engineer | Agent reports; changed-file list |
| 15 | nit | CLAUDE.md "records that cross a module boundary are defined in core" vs storage port types | — | A constitutional reading question that Phases 7 and 8 followed as precedent | factory-engineer / human | Read |

Notes per finding (impact, fix, effect on the recording):

1. **Figure check counts digits inside IDs.** `figures(g.item.text)` takes every digit run anywhere in the cited fact JSON. That includes researcher IDs (`R01` gives 1), `edgeId` hashes, DOIs, `shard=0377` pointers, titles and display names ("Wei Wang 0115").
   - So almost any small number is "in evidence".
   - A DESCRIPTIVE claim that cites any graph item is VERIFIED (`descriptive-with-graph-evidence`), so this route escapes the typed checks.
   - On r4: "Wei Wang 0115 and Kunbo Zhang share 222 papers", citing `e1af593a…` (b = `dblp:homepages/222/3947`), would be VERIFIED.
   - The existing tests use 99 and 17 (`VerifierSpec.scala:526`, `tests/adversarial/Q15ModelOutputSpec.scala:151`), which appear in no ID, so they pass with this defect.
   - **Fix:** take allowed figures only from the numeric fields of the fact (value, counts, sizes, ranks, hops, years) and the typed fields. Code only. No prompt, schema or request change. The replay "claims VERIFIED" share may drop, but nothing is refused.
2. **`limitations` free text reaches the answer.** Only items that contain a digit are dropped.
   - The answer then holds unverified numerical claims written in words, and relational claims ("One coauthor is an unresolved name mention…"), with no evidence ID.
   - Retrieved text can steer the model to write any statement without digits there.
   - No Q15 test covers `limitations` (grep of `tests/adversarial`).
   - **Fix (human picks the form):** drop the model's limitations and keep only the deterministic notes, or label each one explicitly as an unverified model note. Code only; the recording stays valid.
3. **Resolver picks from an incomplete page.**
   - `complete` is ignored when exactly one resolved researcher remains.
   - Topic narrowing does not check whether the 10000-row page was full.
   - The limits note calls unresolved real researchers "author mentions".
   - **Fix:** abstain when `!complete`, or treat a full page as unknown and skip that hint. Code only.
4. **Reason code and hop endpoints.**
   - The verifier passed the model's PATH_HOP claim. `toCore` then dropped the `sc-mention` endpoint (`Ids.isResearcherId` is false for it), the core validator failed, and the claim was rewritten as DESCRIPTIVE/UNSUPPORTED. The old reason was kept.
   - **Fix:** write a fixed code such as `core-validation-failed` when the fallback applies. domain-engineer and the human decide whether mention-ID Researcher vertices (51,427 on r4) may be hop endpoints. No prompt or schema change; the schema has no ID pattern.
5. **Budget check does not reserve the output cap.**
   - **Fix:** reserve `request.maxOutputTokens` in the pre-call check.
   - No prompt change, but a recorded retry near the budget could now abstain. The human decides.
6. **Affiliation claims check only the researcher.**
   - A full fix needs the institution ID in `subjectIds`. That is probably a prompt or schema description change, so a new recording. The human decides.
7. **WINDOW "metric absent" claims.**
   - **Fix:** use `forall` over the subjects. Code only.
   - The H15-era meaning ("WINDOW plus a researcher means metric absent") also means a correct window claim that names a researcher with stored metrics becomes CONFLICTING and is removed. The prompt documents it, so this is acceptable.
8. **Superlatives and metric labels in claim text.**
   - D25 holds at the typed level: auxiliary names never read `metric` or `bridge` facts, and P_r to W_r never read `topicResearcher` or `edge` facts (`Verifier.scala:257-339`).
   - The text itself is not checked: it can call a topic count "C_r", or call a non-maximal team "the largest".
   - **Fix (code only):** a TEAM_SIZE claim without a workId must equal the maximum cited `teamSize`; refuse text that names a different metric than `metricName`.
9. **All-removed answer drops its claims.** **Fix:** keep the claims in the abstaining response. Code only.
10. **Delimiter neutralization can be bypassed.** **Fix:** escape `<` and `>`, or repeat the replacement until nothing changes. There are no runs of 4 or more `<` or `>` in `modules/rag/src/test/resources` (grep), so the recorded input hashes should not change.
11. **Candidate ORCID.** **Fix:** use `Some(c.researcherId).filter(Ids.isOrcid)` first, as the `dblpKey` line already does. Code only.
12. **README.** Documentation update only.
13. **License and notice merge.** **Fix:** concatenate or deduplicate NOTICE and LICENSE files. Packaging only.
14. **Process deviation.** Recorded for the human; no code change.

FINDINGS BY OWNER
- rag-engineer: 1, 2, 3, 4 (reason code), 5, 6, 7, 8, 9, 10, 11, 12, 14
- domain-engineer: 4 (whether hop endpoints may be `sc-mention` IDs)
- build-engineer: 13
- test-engineer: the Q15 cases for 1 and 2 (`tests/**`)
- factory-engineer / human: 15

CHECKLIST

**1. Spec gate**

| Gate line | Result | Evidence |
|---|---|---|
| No user text becomes database code | Holds | Every template is a constant built from closed allowlists and safe window labels (`GraphWindows.SafeLabel`). Values go only in `parameters` (`CypherTemplates.scala`, `CypherGraphReader.scala`). |
| Ambiguous names do not resolve silently | Holds on r4 | Latent gaps in finding 3 |
| Every numerical and path claim has evidence IDs | Fails | `limitations` text (finding 2) |
| Unsupported claims are removed, weakened or labelled | Weakened | Findings 1 and 2 |
| Prompt-injection tests pass | Reported green | They do not cover `limitations` |
| Graph and semantic retrieval are evaluated separately | Holds | Graph layer 52/52; semantic recall@k reported apart |

**2. Q1 to Q16, K1 to K8, D1 to D25, H1 to H15**
- Implemented as reconciled.
- H14 is correct in both modules: core `Enums.scala:185-189` and `Records.scala:983`; rag `Verifier.scala:665`.
- The three-tier resolver and the re-query match H9 on r4 data (Radu Timofte resolves; "Wei Wang" abstains).
- D24 is settled: a mention-only vertex is never a candidate (`Resolver.scala:158-171`).
- D19 is enforced: a TEAM_SIZE value equal only to M_r gives `m_r-is-not-team-size`.

**3. No caller text reaches query text.** Holds (see the spec-gate row above).

**4. The allowlist cannot be widened**
- `QueryOperation` is a sealed, closed enum, and the validator uses `fromWire`.
- Metric names come from code lists.
- `bridgeMetric` is validated against a code list (`Configuration.scala:985`).
- Model output is re-validated after the schema check.

**5. No thinking text or key is stored or logged**
- `SdkLlm` keeps text blocks only.
- `RecordingLlm` stores text and hashes only.
- The audit stores the question as a sha256 only.
- `AskMain` checks only that a key is present, and `configFor` strips the secret variables.

**6. Benchmark expectations came first**
- The live `benchmark-v1.jsonl` reads identical to `benchmark-frozen-w2/benchmark-v1.jsonl`: 53 lines, compared in full.
- The recording header's `benchmarkSha256` is `248e35fc…`, the same as `SHA256SUMS`.
- I did not observe byte identity, because I cannot hash.
- The mtimes (17:17 and 17:19, before the first prompt at 17:20) are as reported.

**7. No AWS or model call in `sbt check`**
- Tests use a loopback stub (`AnthropicLlm.forBaseUrl` to localhost), injected factories (AskMainSpec), and fakes.
- No test builds a client from the environment.

**8. Ownership**
- Every changed path is under its owner's paths.
- Nothing changed under `modules/entity-resolution/**`.
- The build diff adds structure (a new entry plus merge rules), not version values only.
- The process deviations are finding 14.

**9. r4 export rerun**
- `logs/w0-spark-r4-compare.log`: 1048 of 1052 files byte-identical; the 4 that differ were expected; 0 unexpected; 0 row mismatches.
- I confirmed the new `Researcher` header ends `nameKey,baseNameKey`.
- These results are reported, not observed.

HUMAN'S POINTS

From `morning-report.md`, item 3:
- **D25:** sound at the typed level. The text-level gap is finding 8.
- **Budget:** finding 5.
- **`limitations`:** finding 2 (MAJOR).
- **IDENTITY for institutions:** finding 6.
- **WINDOW with a researcher:** finding 7.

From `stop-report.md`, item 6:
- **First-wins license merge:** finding 13.
- **`baseNameKey` cuts a non-DBLP four-digit number:** acceptable. It only widens the candidate set, so it gives more abstentions, never a silent pick. `nameKey` keeps the number.
- **`.crc` renames:** acceptable. Renames only, inside spark-engineer's `target/`.
- **Port types in storage:** finding 15.
- **Audit record in rag (D10):** acceptable for Phase 9. It must move to core if Phase 10 parses it.
- **`PROFILE` unused (D5):** acceptable.
- **Prompts load by path (D22):** acceptable now. Phase 10 must ship `prompts/` or use `--prompts`.
- **D24:** settled by H9 and implemented.

**H11 (the three planner misses)**
- b37, b38 and b44 are recorded as a known limit in `decisions.md` H11 and `orchestrator-notes.md`, and here.
- Nothing depends on them. The replay test asserts only that no request is refused and the result count (`BenchmarkSpec.scala:217-230`). Every test that uses b37 feeds the fixed graph-layer plan.
- `modules/rag/README.md` does not list them under its known limits (folded into finding 12).

H15 QUESTIONS

**1. Dacheng Tao: almost certainly one person split into two vertices upstream, not real homonyms.**
- `dblp:homepages/46/3391` (CSV line 131037):
  - resolved true, mentionCount 343, hasResearcherRecord true;
  - externalIds `dblp:homepages/46/3391;orcid:0000-0001-7225-5449;orcid:0000-0002-5979-578X`;
  - C_r all 555. This is the "Dacheng Tao" ranked fourth.
- `orcid:0000-0002-5979-578X` (CSV line 172519):
  - resolved true, mentionCount 7, hasResearcherRecord false;
  - empty externalIds;
  - C_r all 33.
  - 7 `RESOLVES_TO` edges reach it, all `exact_id`.
- Its ID is one of the two ORCIDs listed on the DBLP record. Entity resolution (Phases 5 and 6) did not merge them, plausibly because the DBLP record carries two ORCIDs, which the policy treats as conflicting authoritative IDs.
- Under H9 the resolver behaved correctly: two resolved Researcher vertices match, so it abstains AMBIGUOUS_RESEARCHER with both listed. Merging them at runtime would be a silent merge.
- The split itself is outside Phase 9 (A8). It is for the human and entity-resolution-engineer.
- Finding 11 hides the ORCID on the second candidate.

**2. `hop-in-evidence` is not a correct reason for that claim.**
- It is the verifier's verdict on the model's PATH_HOP claim, which is true: edge `34df8a22…` joins `dblp:homepages/35/7092-0115` and `sc-mention:v1:7cc11733…`.
- The assembler then rewrote the claim as DESCRIPTIVE/UNSUPPORTED, because the core validator refuses a mention ID as a hop endpoint. The reason was not updated (finding 4).

**3. The removed IDENTITY claim cited `sc-evidence:v1:df145974c8d657eb7262998eb4a49650cff965cc84868e2c020ab2c25628cd4b`.**
- The bundle's IDENTITY item is `sc-evidence:v1:df145974c8d655eb7262998eb4a49650cff965cc84868e2c020ab2c25628cd4b`.
- They differ in one hex character, the 14th (`5` became `7`). The model mis-copied the ID.
- `unknown-evidence-id` is the correct verdict. No code defect.

Relevant files:
- /home/majorandres/scholarchain/modules/rag/src/main/scala/org/scholarchain/rag/Verifier.scala
- /home/majorandres/scholarchain/modules/rag/src/main/scala/org/scholarchain/rag/Resolver.scala
- /home/majorandres/scholarchain/modules/rag/src/main/scala/org/scholarchain/rag/Runtime.scala
- /home/majorandres/scholarchain/modules/rag/src/main/scala/org/scholarchain/rag/Types.scala
- /home/majorandres/scholarchain/modules/rag/src/main/scala/org/scholarchain/rag/Synthesis.scala
- /home/majorandres/scholarchain/modules/core/src/main/scala/org/scholarchain/core/Records.scala
- /home/majorandres/scholarchain/build.sbt
- /home/majorandres/scholarchain/docs/agent-runs/phase-09/logs/w3r-ask.log
- /home/majorandres/scholarchain/modules/rag/target/ask-audit/tables/EvidenceBundle.jsonl

VERDICT: REQUEST_CHANGES

---

# Re-review of the wave-4 repair round, verbatim from code-reviewer

Appended by the orchestrator, 2026-11-22. The same code-reviewer was resumed by SendMessage at about 03:38, after the repair gate `logs/w4-repair-gate-check.log` (`[success]`, 03:35:13).

## Re-review of the wave-4 repair round (wave-4-prompt.md step 5)

**Verdict: APPROVE.** Both major findings (1 and 2) are fixed, and no major finding remains. Every repaired finding has a test that failed before its fix, except finding 12, which is documentation only. The repair round added four new minor items, R1 to R4. One of them (R1) is a small regression: some correct claims about researchers whose DBLP name ends in a homonym number are now removed. All four are conservative or cosmetic, and each can be fixed in code without touching a prompt, schema or model request.

STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 9, wave 4, step 5. One read-only re-review of the code changed in the repair round, covering findings 1, 2, 3, 4 (reason code only), 7, 8, 9, 10, 11, 12 and 13, plus the new Q15 cases.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool). I used only Read, Grep and Glob.
TEST RESULTS: Reported, not observed.
- `logs/w4-repair-gate-check.log` ends `[success]` in 821 s at 03:35:13, with "Test marker updated after 9 passing test tasks".
- Totals: core 238, storage 306 (1 ignored), 57, 212, rag 357, sparkAnalytics 377, 201, integrationTests 291 of 291, contract tests 50 (1 ignored).
- Replay: planner 94.2 %, resolution and abstention 94.2 %, claims VERIFIED 90.1 % (219/243), refused 0.
- Red runs: `logs/w4-r1-rag-red.log` shows 23 of 79 failing, one test or more for each of findings 1, 2, 3, 4, 7, 8, 9, 10 and 11. The orchestrator's list also has `-red2`, `w4-r1b-rag-red.log`, `w4-r1c-rag-red.log` and the `w4-r1*-q15-red.log` files.
VALIDATION RESULTS: I checked each repaired finding in the current source: `Verifier.scala`, `Resolver.scala`, `Runtime.scala`, `Facts.scala`, `Audit.scala`, `build.sbt` and `tests/adversarial/Q15FiguresAndNotesSpec.scala`.
ASSUMPTIONS: The regenerated diffs and `logs/git-status-after-w4.txt` are complete.
RISKS: Only minor items remain (R1 to R4 and the open notes below).
MANUAL ACTION REQUIRED: none for this verdict. Items R1 to R4 are optional and code-only.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Phase 9 human gate.

## New findings from the re-review

| # | Severity | File:line | Failing input | Impact | Owner | Prompt or schema change? |
|---|---|---|---|---|---|---|
| R1 | minor (regression from the finding-1 fix) | `modules/rag/src/main/scala/org/scholarchain/rag/Verifier.scala:281,286-307` | On r4, a correct claim about a homonym researcher that cites only a fact with no name field. Example: "Wei Wang 0115's largest team had 7 authors", citing a `work` item. The same happens with `membership`, `path`, `metricAbsent` or `group` items. | The suffix "0115" becomes the figure 115. It is no longer exempt, because those facts carry no `displayName`/`aName`/`bName`/`queryName`, and the subject IDs no longer add figures. So a true claim is removed, and the answer may abstain. Never unsafe. | rag-engineer | No. Fix: also exempt the homonym suffix of the display names, anywhere in the bundle, of the researchers that the claim's subjects or cited facts name. |
| R2 | minor | `Verifier.scala:277-278,306` (`IdTokenRe`) | A DESCRIPTIVE claim "Alice Archer and Bob Baker wrote doi:7 papers together." (or `s2/7`, `repo:7`, `sc-x:7`) citing the b09 edge | Any ID-shaped token is removed before figures are read, even one that is in no cited fact. So a figure glued to a namespace goes unchecked. The result reads oddly, which lowers the risk. | rag-engineer | No. Fix: exempt only tokens that equal an ID string in the cited facts. |
| R3 | nit | `Verifier.scala:918` | A VERIFIED claim that the core validator refuses (for example a hop to an `sc-mention` endpoint) | `RuntimeResult.claims` pairs a core claim with status UNSUPPORTED and a verdict with status VERIFIED and reason `core-validation-failed`. The audit and `AskMain` read the core status, so they are consistent. A Phase 10 consumer, or a test that reads `_._2.status` (as `Q15FiguresAndNotesSpec.statuses` does), sees VERIFIED for a removed claim. | rag-engineer | No. Fix: `Verdict(Unsupported, CoreValidationFailed)`. |
| R4 | nit | `modules/rag/src/main/scala/org/scholarchain/rag/Resolver.scala:198-202` | More than 10,000 rows share a name key, and only one real researcher appears among them | The answer abstains INSUFFICIENT_EVIDENCE for a name problem, which H9's wording excludes. Core forbids an AMBIGUOUS_RESEARCHER abstention with fewer than two candidates. It is reachable only past `CypherTemplates.MaxLimit`. | rag-engineer (the human decides the wording) | No |

Process items the agents reported themselves (findings 13 and 14 class: minor, no ownership violation):
- rag-engineer ran two `sbt check` processes at once, and they overwrote one shared log. Its final checks ran alone, and the gate check is the orchestrator's.
- test-engineer made one `sed -i` edit to its own test file.
- build-engineer ran a scratch `python3 -I` helper outside the repository.
- All of these stayed inside the agents' own paths.

## Answers to the orchestrator's questions

**1. Each repaired finding.**

| Finding | Status | What changed, and the test |
|---|---|---|
| 1 | Fixed | Allowed figures now come only from the JSON numbers of the cited facts, the string `value`, the typed `value` and `window`, and the configured window labels (`Verifier.scala:255-320`). Red evidence: the b09 "1 paper" test, the shard-pointer test, and every digit run of the edge's strings. Regression: R1. |
| 2 | Fixed, in the chosen form | See question 3 below. Red evidence: the number-word, label and audit-count tests. |
| 3 | Fixed | An incomplete set never picks one researcher (`Resolver.scala:181-202`). A hint whose read came back full is skipped and noted (`:257-327`). The limits note now tells unresolved researcher records from author mentions (`Runtime.scala:256-265`). Red evidence: six tests. |
| 4 (reason code) | Fixed, as narrowed | `core-validation-failed` is used only when the fallback overturns a kept verdict (`Verifier.scala:917-919`). Red evidence: `w4-r1b-rag-red.log`. Note: R3. |
| 7 | Fixed | `worst` over every subject (`Verifier.scala:686-698`). Red. |
| 8 | Fixed | A TEAM_SIZE claim with no `workId` must equal the largest cited team (`:459-468`), and `metric-label-differs` was added (`:241-245`). Red. Small false-positive risk: the alias "rank" in a C_r claim. Conservative. |
| 9 | Fixed | An abstaining response keeps its removed claims, with status absent (`Runtime.scala:419-428, 462`). Red. |
| 10 | Fixed | `Facts.neutralize` repeats until no run of three `<` or `>` is left (`Facts.scala:62-66`), and is used in the planner, synthesis, `clean` and the semantic context. Input with no run of five or more is unchanged. Red. |
| 11 | Fixed | `Resolver.scala:364`. Red. |
| 12 | Fixed | The README covers the v2 prompt and schema, the three tiers, H14, the model notes, and the known limits, including H11's b37, b38 and b44. Documentation only, so no red test. |
| 13 | Fixed | `build.sbt:263-269` now uses `MergeStrategy.concat`. The jar evidence shows NOTICE text from 68 sources (reported). The Apache text repeats in the jar: harmless. |

**2. The narrowed finding-1 rule.**
- **Can a quoted fact string still carry an unchecked figure? Titles and other fact strings: no.** Their digits count as figures. Two narrow routes remain:
  - an ID-shaped token, which need not be in any fact (R2);
  - the trailing four digits of a cited display name that ends in " dddd". That is data-controlled only, for example a crafted DBLP name.
- **Is a legitimate homonym name still verified? Yes, when the cited fact carries the name.** The control test with "Wei Wang 0001" verifies. **No** when the cited fact has no name field (R1).
- **Is "Agent 7 Smith" text checked? Yes.** The 7 is a figure, so the claim is UNSUPPORTED unless 7 is a number of a fact. This is conservative: a true claim naming such a person is removed.

**3. Finding 2's form against spec-gate lines 3 and 4.**
- **Line 4 ("explicitly labelled") holds.** Model notes appear only after "Model notes (not verified against the evidence): ".
  - `Facts.clean` turns newlines into spaces, so a note cannot forge a "Note:" line or a section.
  - Notes change no verdict, status or abstention, and the Q15 tests show it.
  - The audit records only the counts of kept and dropped notes, never their text.
- **Line 3 holds for numbers** in digits and in the listed number words.
- **Residual, which the human accepted by choosing this form:**
  - quantity words outside the list ("several", "both", "most") still pass;
  - relational sentences still pass, for example "Alice coauthored with Bob" or "no path exists", including text prompted by an injection.

  These reach the client only under the "not verified" label. Dropping all model notes stays a code-only alternative.

**4. No prompt, schema or model request changed.**
- No file under `prompts/` was edited. rag-engineer reports sha256 of all 8 files identical before and after, and the recording sha256 `94a30fde…` unchanged.
- The replay fingerprint includes a sha256 of the system prompt and the user message. The repair gate reports `replay refused: 0` for all 52 questions, so every recorded request is byte-identical.
- Observed by me: the request-building changes (`neutralize`, `clean`) leave any input without a run of five or more `<` or `>` unchanged, and the fixture resources have no run of four or more.

**5. Anything else major: none found.** The out-of-scope items (finding 4's endpoint rule, 5, 6, 15, and the "Dacheng Tao" split) remain with the human.

VERDICT: APPROVE
