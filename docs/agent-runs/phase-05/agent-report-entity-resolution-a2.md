STATUS: COMPLETE
OWNER: entity-resolution-engineer
WORK ORDER: Phase 05, Part A, wave A2: the entity-resolution subsystem in `entityResolution` (`modules/entity-resolution/**`, including the `keys` sub-project). It covers policy er-policy-v1 (E6), clustering with cannot-links (E7), the E8 outputs, LLM adjudication with fake-client tests (E9 to E11), the review-queue generator (E12), the leakage test (E13), the evaluation tool (E14) and one CLI with README.

FILES CREATED (all via Write):
- /home/majorandres/scholarchain/modules/entity-resolution/README.md
- Resources under /home/majorandres/scholarchain/modules/entity-resolution/src/main/resources/:
  - policy/er-policy-v1.json
  - adjudication/prompt-v1
  - adjudication/decision-schema-v1.json
- Main code under /home/majorandres/scholarchain/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/:
  - config/ErSettings.scala
  - policy/Policy.scala
  - scoring/Scorer.scala
  - model/{Model,Counters,EntityDetail}.scala
  - io/{JsonLines,Chain}.scala
  - load/{Tables,Details}.scala
  - exact/ExactLinks.scala
  - clustering/Clusterer.scala
  - resolve/{Decider,Resolver}.scala
  - adjudication/{DecisionSchema,AdjInput,Client,Cache,Adjudicator,Applier,PromptFile}.scala
  - queue/ReviewQueue.scala
  - evaluation/Evaluation.scala
  - cli/Main.scala
- Tests under /home/majorandres/scholarchain/modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/:
  - TestData, FakeClient, PolicySpec, ClustererSpec, DeciderSpec, ResolveSpec, QueueSpec, EvaluationSpec, LeakageSpec, CliAndIoSpec
  - adjudication/AdjudicationSpec
- Test resource: src/test/resources/eval/labels-synthetic.csv. It is synthetic test data, not `gold/labels-v1.csv`.
- /home/majorandres/scholarchain/modules/entity-resolution/keys/src/test/scala/org/scholarchain/entityresolution/keys/CompatibleNamesSpec.scala

FILES MODIFIED:
- /home/majorandres/scholarchain/modules/entity-resolution/keys/src/main/scala/org/scholarchain/entityresolution/keys/Names.scala. New pure functions `Names.initialsCompatible` and `Names.compatible` for path 2. No feature or key version changes.
- /home/majorandres/scholarchain/modules/entity-resolution/keys/README.md (one row).
- Nothing outside `modules/entity-resolution/**`. A core change was not needed.

COMMANDS RUN (all observed):
- `sbt entityResolutionKeys/Test/compile`, `entityResolution/Test/compile`, `entityResolution/scalafmt` and `Test/scalafmt` (same for keys), `entityResolutionKeys/test`, `entityResolution/test`, `entityResolution/testOnly ...LeakageSpec`.
- `sbt check`: exit 0, "Test marker updated after 9 passing test tasks". An earlier attempt exited 124 because of my own `timeout 598` and does not count. The passing run was started after my last source change.
- Two `sbt runMain` runs of my own CLI, writing only under `modules/entity-resolution/target/`: `resolve` on tier-small, and `resolve` plus `queue` on the sample chain `run-A`.
- `javap` and `jar tf` on the anthropic-java 3.8.0 jars.
- Read-only `ls`, `zcat`, `head`, `git status`.
- 3 Bash calls were refused by the guard (a `$VAR` command word, `$` in an awk pattern, `unzip`). Nothing was written. No file was changed through the shell.

TEST RESULTS (from the `sbt check` log):
- `entityResolution`: 115 tests passed, 0 failed.
- `entityResolutionKeys`: 57 passed, including 3 new.
- Other modules in the same run: core 172, hadoop 201, integrationTests 132, all with 0 failures.
- E13 demonstration: I added `val PlantedLeak = ".../gold/labels-v1.csv"` to `scoring/Scorer.scala`. `LeakageSpec` failed on the real tree, reporting that Scorer.scala "references the gold path" and "references the labels file". I removed the plant and `LeakageSpec` passed 5 of 5. `grep PlantedLeak` finds nothing now.

VALIDATION RESULTS:
- Scale, tier-small (`modules/hadoop/target/tier-chain/run-F1`, predates E2): 15,917,551 candidates, 281,190 mentions, 56,345 works. `resolve` with `sbt -J-Xmx7g` took 1100 s and did not run out of memory. Output was 2.1 GB, almost all in `rejected/`.
  - 99.99% of the candidates were same-source DBLP to DBLP (15,915,666 of 15,917,551).
  - researcher decisions: ACCEPTED 104,589; REJECTED 15,015,734; UNRESOLVED 166,166 (unresolved rate 1.04%); CONFLICT 629,177. The conflicts are mostly different-ORCID pairs.
  - work decisions: 1,885 CONFLICT, all `id_dblp_conflict` between different DBLP keys.
  - 460 accepted pairs were turned into CONFLICT by cannot-links: 416 two ORCIDs, 63 two dblp homepages, 122 same-source work. These counts are per demoted edge, so they overlap.
  - Assignments: 337,535 entities (researcher.exact_id 54,110; researcher.probabilistic 84,555; singleton 142,525; work.singleton 56,345).
  - This is a performance and scale check only. It is single-source and unlabeled, so it says nothing about quality.
- Sample chain `run-A` (real cross-source samples):
  - researcher decisions: 24 deterministic_bibliographic ACCEPTED, 1 probabilistic ACCEPTED, 6 REJECTED.
  - assignments: 23 deterministic, 13 exact_id, 60 singleton (mentions); 15 exact_id and 26 singleton (works).
  - `queue` produced 38 rows with readable `.md` and `.csv`, written under `target/`.
- No real API call was made. `ANTHROPIC_API_KEY` is only checked as set or not set. The adjudication `--dry-run` path was exercised in tests with an empty environment.

ASSUMPTIONS (decisions I made; the human or reviewer should check them):
1. E7 "two different OpenAlex author IDs from one work" is implemented in the conservative form: any two different OpenAlex author IDs in one cluster are a cannot-link. The same-work rule is a separate cannot-link (two mentions of one source work).
2. For works I added the analogous cannot-links: two different DOIs, DBLP keys or OpenAlex IDs, or two works of the same source dataset.
3. An authoritative-ID disagreement on a candidate (`f1.id_*_conflict`) is emitted as CONFLICT on path `exact_id` and is never scored. That includes two different DBLP keys on same-source work pairs. With E2 on, those pairs should mostly disappear.
4. `MatchDecision` has no candidate or path field, so each decision's `reasons` carry `path:<wire>` and `candidate:<id>`. Evaluation parses these. `chosenId` is the left endpoint on ACCEPTED (a representative); the canonical ID comes from assignments.
5. The `matchPath` of an assignment is the strongest path among the merged edges that touch that entity. `clusterSize` counts mention or work members only.
6. Path 2 uses `exact.sameWork`, which needs complete `doi` or `arxiv` groups. A deterministic acceptance stays inside the cannot-link checks.
7. I read the J04, J05 and J07 layouts from `modules/hadoop/README.md` and from the sample outputs. Hadoop-local J05 and J07 records are read as untyped JSON, because `entityResolution` may not depend on `hadoop`.
8. `cluster.demoted.*` counters count demoted edges, so they can overlap.
9. Evaluation treats ACCEPTED as a predicted match, REJECTED and CONFLICT as decisions not to merge, and UNRESOLVED as no decision. Recall is stated "among candidate pairs".

RISKS:
- Unverified against real A2 output: `resolve` was tested with synthetic and sample data. It has not run on a real J03/J04 `dblpname` output, because hadoop-engineer's A2 output did not exist. The sample chain has `dblpname` groups only in the new tests (synthetic groups). Whether the truncated-group count on tier-main is large is only visible in A3. `unresolved.truncated_group_members.dblpname` counts it as asked, and I did not work around it.
- Layouts never seen on real data: `round=NN/oversize-blocks/` and `round=NN/rejects/missing_blocking_key/` do not occur in tier-small or the samples. Their parsing (`entityId`, `reason`, `blockingKey`; `sourceRecordId`, `detail`) is verified only against fixtures I built from the Hadoop source. Check them in A3.
- The real Anthropic call path is compiled but unrun. I took the SDK names from `javap`: `MessageCreateParams.builder().model().maxTokens().system().addUserMessage().outputConfig()`, `OutputConfig.builder().effort(Effort.of(..)).format(JsonOutputFormat)`, a `JsonOutputFormat.Schema` built from `additionalProperties(Map)`, `Message.stopReason().asString`, `usage().inputTokens/outputTokens`, and `AnthropicOkHttpClient.fromEnv()`. I assumed stop reasons arrive as "refusal" and "max_tokens", and that the API accepts the schema (only type, properties, required, additionalProperties, enum, items, minItems 1) and `effort` low for `claude-haiku-5-5`. The first B2 call may reveal a mismatch. Run `--dry-run` first.
- B2 token bound: the guard stops a run when the worst-case estimate (chars/3 plus `llm.maxOutputTokens` 1024) would pass `llm.maxTokensPerRun`. The core default is 200000. A dry run on the sample showed about 989 estimated input tokens for one pair. 300 calls need roughly 400000 as the budget, so B2 should set `SCHOLARCHAIN_LLM_MAX_TOKENS_PER_RUN` to about 400000. The expected real cost is well under $0.50 (about 1000 input and 100 output tokens per call is about $0.05 per 300 calls at $0.10 / $0.50 per million).
- Memory: `resolve`, `queue` and `adjudicate` hold the mention and work tables, the exact-group index and the accepted edges. Use `-J-Xmx8g` for tier-main.
- Leftover scratch output under `modules/entity-resolution/target/scale-tier-small/` (2.1 GB) and `target/sample-run/`. They are not tracked, I cannot delete them (no shell deletes), and the human may delete them.
- `modules/entity-resolution/gold/` and `adjudications/` do not exist yet. The real queue is not written (A3). I wrote no label and no cache file.

MANUAL ACTION REQUIRED:
- Human: optionally delete the two `target/` scratch directories above.
- For B2: set `SCHOLARCHAIN_LLM_MAX_TOKENS_PER_RUN` (about 400000) and `ANTHROPIC_API_KEY` in the plain shell.
- Nothing else.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none

NEXT GATE: A3 once hadoop-engineer's A2 passes `sbt check` and the fetch receipt exists. I then run `resolve` (policy v1) and `queue` on the tier-main chain and report counts. The orchestrator can pass the frozen values below to the human first.

## Policy (frozen before labeling)

**Version.** `er-policy-v1`, feature version `f1`, file `src/main/resources/policy/er-policy-v1.json` (SHA-256 `f2b956887feddba50d1648d5de9d497e01aebe8667964cc0bbea00b337a1ba84`, pinned by `PolicySpec`).

**Fail-closed.** `resolve` returns an error, writes nothing and creates no directory when the configured `entityResolution.policyVersion`, `acceptThreshold` or `rejectThreshold` differ from the file. The core versioned `scholarchain.conf` already sets `policyVersion = er-policy-v1`, and 0.90 and 0.40 are the core defaults, so a default run is allowed. Tests cover the mismatch for version, accept and reject.

**Thresholds.** `acceptThreshold` 0.90 and `rejectThreshold` 0.40. Score at or above 0.90 is ACCEPTED, at or below 0.40 is REJECTED, between them is UNRESOLVED (the LLM band).

**Paths, applied to each J06 candidate in order** (class `resolve.Decider`):
1. Authoritative IDs disagree (`f1.id_*_conflict`): CONFLICT, never scored.
2. Path 1, exact ID: both ends in one complete `exact-matches/` group: ACCEPTED. Both ends in one conflict group: CONFLICT. A truncated group never merges; the pair is judged on its own evidence with the reason `exact_group_truncated:<key>`.
3. Path 2, deterministic bibliographic (mentions only): the two works are joined by complete `doi` or `arxiv` groups, and the mentions are at the same author position with `Names.compatible` names, or, if the positions differ, a compatible name is unique on each side's author list. Compatible means the same non-empty family key and initials that agree over the shorter sequence. Both names must have a given part.
4. Path 3, probabilistic: the score below.
5. Path 4, LLM: only for unresolved-band candidates, from the cache. A valid accept or reject sets the outcome. Abstain and every `invalid_response` stay UNRESOLVED.

**Formula.** `score = 1 / (1 + exp(-(bias + sum of terms)))`. A term is `weight * x` (linear) or `weight * min(x, cap)` (capped). An absent feature contributes 0. `f1.id_*` features are not terms, and a test forbids them as terms.

**Weights and how they were chosen.** Hand-set from domain reasoning, before any label exists. Nothing is fitted, not on gold and not on silver pairs.
- Reasoning: a name match is weak because blocking already forces an equal family key and first initial, so a name-only pair must land in REJECTED (logit -0.8, score 0.31). Shared coauthors across different works are the strongest cross-source evidence. A full given-name conflict is almost always two people. Careers are long, so the per-year penalty is small.
- Researcher bias -4.0. Terms (`f1.` features):

| Feature | Definition | Weight |
|---|---|---|
| `name_exact` | family and given key equal | +1.8 |
| `given_initials_compatible` | initial sequences agree over the shorter | +0.6 |
| `name_given_jw` | Jaro-Winkler of given-name keys | +0.8 |
| `given_full_conflict` | both first given names spelled out and different | -4.0 |
| `name_single_token` | one side has no given name | -1.5 |
| `coauthor_overlap_count` | shared coauthor keys | +1.4 each, capped at 3 |
| `coauthor_jaccard` | Jaccard of coauthor keys | +2.0 |
| `venue_equal` | same normalized venue | +0.7 |
| `year_distance` | absolute year difference | -0.04 per year, capped at 30 |
| `affiliation_equal` | same normalized affiliation | +1.5 |
| `affiliation_token_jaccard` | Jaccard of affiliation tokens | +0.8 |

- Work bias -7.0. Terms:

| Feature | Definition | Weight |
|---|---|---|
| `title_exact` | normalized titles equal | +3.5 |
| `title_token_jaccard` | Jaccard of title tokens | +3.0 |
| `title_trigram_dice` | Dice of title character trigrams | +2.0 |
| `year_distance` | absolute year difference | -0.9 per year, capped at 5 |
| `venue_equal` | same normalized venue | +0.5 |
| `first_author_key_equal` | first author family key and initial equal | +1.2 |
| `author_key_jaccard` | Jaccard of author keys | +2.0 |
| `author_count_equal` | same number of parsed authors | +0.3 |

- Checked by tests: researcher name-only is REJECTED; one shared coauthor is UNRESOLVED; three shared coauthors are ACCEPTED; a full given-name conflict is REJECTED.
- Not terms but kept in the records, shown to the labeler and the model: `name_family_exact`, `name_family_jw`, `name_trigram_dice`, `given_initial_match`, `dblp_suffix_*`, `title_length_ratio`, `id_*`.

**Clustering (E7).** Edges are unioned by descending score, ties by candidate ID byte order. Exact-group and path-2 edges have score 1.0. Cannot-links are listed in ASSUMPTIONS 1 and 2. The canonical researcher ID order is dblp homepage, ORCID, OpenAlex author, then `researcherIdFromIdentity` of the smallest member mention. Works use DOI, DBLP key, OpenAlex ID, then the smallest member work ID.

**Prompt and model.** `prompt-v1` (SHA-256 `f95f91d2f31825e9111d38a1c8973343da02e747cb11ca662d5ba0fb5f2543da`, pinned by test), model `claude-haiku-5-5` from `llm.adjudicationModel`, effort `low`, rates $0.10 / $0.50 per million input / output tokens (policy file). Schema `decision-schema-v1.json`: decision, citedFields, confidence and a 16-code reasonCodes enum, with `additionalProperties` false and no ID field.

**Invalid-response handling (tested with the fake client):**
- Cases: not JSON, schema failure (missing field, bad decision, confidence above 1, bad reason code, empty citedFields, extra field), a cited field not in the input (including a hidden identifier feature), an ID-like value anywhere, a refusal, and `max_tokens` even when the text parses.
- Each is stored as ABSTAIN with `invalid_response`, and `resolve` leaves the pair UNRESOLVED.

**Cache and bounds.** The cache key is SHA-256 over canonical input JSON, prompt version, model ID and policy version. The tests change each part and see a new key, and an old entry is not applied (`adjudication.stale_cache_entry`). Selection puts review-queue pairs first, then candidate-ID hash order, within `--max`. The run stops on the token bound or after three transport errors in a row. Measured tokens and dollars are printed. The cache file `adjudications/adjudications-v1.jsonl` does not exist yet.

**Review-queue strata (frozen, 310 pairs).**
- Researcher 160: path2 20; path3_accept 35; path3_reject 35; path3_unresolved 70.
- Work 100: path3_accept 25; path3_reject 25; path3_unresolved 50.
- Negatives from blocking 30: researcher 20; work 10.
- Exact-path check 20: researcher 10; work 10.
- Sampling is by SHA-256 of `seed|stratum|candidateId` with seed `er-queue-v1/seed-1`, and the rows are then shuffled by the same hash. A stratum with fewer pairs than its quota gives all it has, and the shortfall is shown in `review-queue-v1.strata.json`. Rows have no score, path or outcome (tested).

**CLI.** Main class `org.scholarchain.entityresolution.cli.Main`, subcommands `resolve`, `queue`, `adjudicate`, `evaluate`.
- B2 adjudicate command (from the README, run from the repository root): `sbt -J-Xmx8g "entityResolution/runMain org.scholarchain.entityresolution.cli.Main adjudicate --chain-root <tier-main chain dir> --max 300"`
- With `--dry-run` it makes no call and needs no key.
- If the J01, J02 and J04 to J07 inputs are in different places, use `--j01` ... `--j07`.
- `resolve` takes `--adjudications modules/entity-resolution/adjudications/adjudications-v1.jsonl` after B2.

## Evaluation
Not run: no human labels exist (Part B). The evaluation tool is implemented and tested on synthetic labels in `src/test/resources/eval/labels-synthetic.csv`. The tests check precision, recall, F1, confusion matrix and coverage separately for researcher and work resolution, and by path (exact, deterministic, probabilistic, LLM-adjudicated). They also check the 171-row accept/reject sensitivity table on the 0.05 to 0.95 grid, the false-positive and false-negative lists with source record IDs, and blocking recall on silver pairs.

## Representative errors
None to report: there are no labels, so no false positives or false negatives exist yet. Observed behaviours from the runs above:
- Different DBLP keys on same-source work pairs, and different ORCIDs on same-name mention pairs, become CONFLICT. These are the bulk of the 631,062 conflicts on tier-small.
- A pair accepted by score that would merge two dblp homepages (dm1 and dm9 in the test world) becomes a CONFLICT through the cannot-link, and the two homepages stay separate.
- The truncated-group member case is tested: all members, including the evicted one, become UNRESOLVED singletons with `exact_group_truncated:dblpname:Wei Wang`, and they are counted under `unresolved.truncated_group_members.dblpname`.
