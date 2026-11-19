# Phase 05 Part A — orchestrator notes

Recorded by the orchestrator (main session), 2026-11-12. These notes record routing. They do not change prompt.md.

## Diff baseline

- Pre-A0 state: HEAD `8eac1af` (phase-04 accepted commit `eaf54f8` plus the commit-hash record). The working tree was clean except `docs/agent-runs/phase-05/` (git status at 2026-11-12T16:49:38-06:00).
- Snapshot taken at 2026-11-12T16:49:44-06:00 in this session's scratchpad (`.../b9dd18bd-c936-4158-8e31-8ef815356e38/scratchpad/baseline/`). It holds the 154 files that `git ls-files -co --exclude-standard` lists, except `docs/agent-runs/**` and `.claude/**`. The `diff-<area>-part-a.patch` files are `git diff --no-index` between that snapshot and the current files.

## A0

- Launched in parallel at about 16:50: domain-engineer (E5, E8 record, core keys, NIT 5, E16 list), dataset-engineer (fetch_enrichment.py, E4 labels), build-engineer (anthropic-java in entityResolution), hadoop-engineer (E15: MINOR 1, NIT 6, NITs 2 and 3), test-engineer (E15: ADV-10.02).
- Each brief says: if `sbt check` fails only because of another agent's in-progress paths, report the failing test names and do not touch those paths.
- build-engineer (anthropic-java 3.8.0) and test-engineer (ADV-10.02) report their own work done, but neither observed a green `sbt check`. Both saw only scalafmt failures in other agents' in-progress files. The `sparkAnalytics / Compile / scalafmtCheck` failure test-engineer asks about is core's: sparkAnalytics compiles core's sources by source inclusion (build-engineer's module graph), so its three flagged files are the three core files domain-engineer was editing. No spark-engineer routing is needed.
- test-engineer did not show ADV-10.02 failing with collapse off. The test instead compares, inside the suite, against a J05 run with collapse disabled (`exactRoots = Nil`). E15 asks for "fails with collapse disabled". This is flagged for the review.
- hadoop-engineer: the four E15 items are done. The two behaviour tests failed with the fix reverted and pass with it. It also edited `Params.scala` (its own path), outside the work order, because core's new `HadoopConfig.skipSameSourcePairs` field broke the hadoop compile. It only reads the key; the J06 skip itself stays in A2. Its `sbt check` failed in core ValidationSpec (1 of 172) and sparkAnalytics tests while core was mid-edit. Waiting for domain-engineer's report before rerouting anything.
- domain-engineer: complete. It observed a green `sbt check` at the end. For the human:
  - the new `llm.adjudicationModel` duplicates the existing `llm.adjudicationModelId`. A2 is told to read only `adjudicationModel`.
  - the effort values are limited to low, medium and high.
- **A0 gate: the orchestrator's `sbt check`** (log: `logs/a0-check.txt`), 17:30:27 to 17:44:08. Exit 0, 0 failures. core 172 (Scala 3 and 2.12), entityResolutionKeys 54, hadoop 187, integrationTests 130. It ended with "Test marker updated after 9 passing test tasks".

## A1 and A2

- A1: the orchestrator asks the human to run the fetch.
  - It suggests a 20-DOI smoke run into a scratch output root first (dataset risk 2).
  - It notes that the OpenAlex `select` has no `ids` or `locations`, so OpenAlex will carry no arXiv IDs. E5 says "where present", so that is allowed.
- A2 launched in parallel with the fetch: hadoop-engineer and entity-resolution-engineer.
  - Both are told that a J04 `dblpname` group is capped at `maxBlockSize` (1000). A prolific author's group over the cap goes to `exact-truncated/` and is never must-link (P4-1).
  - hadoop-engineer measures it on tier-small. A change to the cap rule is a human decision.
- hadoop-engineer A2: done. hadoop 201 passed. Mutation check: 7 of 13 new tests failed with the three new conditions disabled. The tier-small run `p5small2` (DBLP only) measured:
  - `dblpname` cap risk closed: largest group 120 (cap 1000), 0 truncated, 532 conflicts (all ORCID clashes).
  - Same-source skip: 8,385,237 pairs skipped, so 0 candidates on DBLP-only tier-small, as expected.
  - Three integrationTests specs (ADV-4.11, ADV-5.06, ADV-10.02) assert the behaviour before E1. They are routed to test-engineer under the repair-02 Wave C rule: a test broken by a decision is updated to the decided behaviour. The brief also asks again for the collapse-disabled failure of ADV-10.02.
- For the human:
  - 29,004 of 281,190 tier-small DBLP mentions (10.3%) carry an unsuffixed disambiguation-page name, so E1 gives them no dblp identity. With E2 they are never compared inside DBLP, only across sources.
  - hadoop-engineer's choice that `10.48550/arXiv.<id>` equals arXiv `<id>`: a preprint and its published version then become an `exact-conflicts` group in `doi`, not a match.
  - Both questions are moot for arXiv at tier-main, which has 0 arXiv links and 0 arXiv DOIs.
- test-engineer A2 follow-up: ADV-4.11, ADV-5.06 and ADV-10.02 updated to E1; integrationTests 132 passed. ADV-10.02 was shown failing with collapse disabled (SpilledCollapseSpec.scala:236), which closes the A0 gap.
- entity-resolution-engineer A2: complete. It reports its own green `sbt check` (ER 115, keys 57, core 172, hadoop 201, integrationTests 132), and the E13 plant failed LeakageSpec, then was removed.
  - Frozen before labeling: `er-policy-v1` (file sha256 f2b95688…), thresholds 0.90 and 0.40, hand-set weights, `prompt-v1` (sha256 f95f91d2…), queue strata of 310 pairs.
  - For the human and the review:
    - assumption 1, a conservative E7 OpenAlex cannot-link (any two OpenAlex author IDs in a cluster);
    - assumption 2, work cannot-links added by analogy;
    - assumption 4, path and candidate carried in `MatchDecision.reasons`;
    - B2 needs `SCHOLARCHAIN_LLM_MAX_TOKENS_PER_RUN` of about 400000, because the core default of 200000 is below 300 calls at worst case;
    - 2.1 GB of scratch under `modules/entity-resolution/target/`, which the human may delete.
- **A2 gate: the orchestrator's `sbt check`** (log: `logs/a2-check.txt`), 19:09:15 to 19:23:28. Exit 0, 0 failures. core 172 (Scala 3 and 2.12), entityResolution 115, entityResolutionKeys 57, hadoop 201, integrationTests 132. It ended with "Test marker updated after 9 passing test tasks".
- `datasets/raw/fetch-receipt.json` exists (finished 2026-11-13T01:19:43Z). It is not the full fetch:
  - `distinct_dois` is 20, with 20 OpenAlex records, 0 Crossref, and ORCID 1,997 ok plus 3 misses (409).
  - It is a 20-DOI run written into the real output root.
  - Its ORCID set (the full 2,000 cap) was chosen while only 20 OpenAlex works were cached, so it is almost all homepage-only iDs, not the "on both a homepage and an OpenAlex authorship first" order that favours silver pairs.
  - On resume, the cap counts the cached keys, so the full run would fetch no more ORCID.
  - A3 is not started. The orchestrator asks the human.
- The human then ran the full fetch. Receipt finished 2026-11-13T13:43:20Z: 75,938 distinct DOIs; OpenAlex 75,898 ok, 25 miss, 15 failed; Crossref 0 ok, 25 miss (all 404); ORCID 2,445 ok, 3 miss, 2,448 keys. The smoke receipt was renamed to `fetch-receipt.20261113T011943Z.json`.
- The human recorded decisions P5-1 (Crossref fixed sample, `--crossref-sample`, default 3000, sha256(DOI) order) and P5-2 (fetch facts, not defects) in `decisions.md`. Instruction: delegate P5-1 to dataset-engineer, run the dataset tests, then stop for the human's rerun. A3 is not started. The manifest PENDING fields are not filled yet, because the rerun writes a new receipt.
- dataset-engineer P5-1: complete (report `agent-report-dataset-a2-p5-1.md`). `fetch-enrichment-v2`, receipt_version 2, `crossref_selection` block in the receipt. Misses first, then the sha256 sample, then cap 3000. Offline dry-run plan for the rerun: OpenAlex 15 requests (the failed ones only), Crossref 25 + 3000 − 2 overlap = 3023, cap keeps 3000 (23 sample DOIs dropped), 2,975 new requests, about 50 min at 1 rps. ORCID 0 unless the 15 retried works add ORCIDs. J02 fields kept, no abstract. Disclosed deviation: the first edit of `fetch_enrichment.py` was a Python heredoc through Bash, not Edit.
- Orchestrator check (log `logs/p5-1-dataset-tests.log`): validate_manifest OK; 28 passed; no `.pyc` or `__pycache__`; no file under `datasets/raw/` newer than the receipt. One guard block on my first attempt (W4: `$L` as a redirect target); rerun with a literal path.
- Stopped for the human's rerun. A3 not started.

## A3

- The human says the new fetch receipt exists. `datasets/raw/fetch-receipt.json` (sha256 6b315eb3…c7f5): `fetch-enrichment-v2`, receipt_version 2, 2026-11-13T13:58:20Z to 14:48:45Z, keyless-single.
  - OpenAlex: 75,913 ok, 25 miss, 0 failed, 75,938 keys, 76,113 data records (75,913 + the 200 P5-2 duplicates). This run: 15 requests, 15 ok.
  - Crossref: selection misses 25, sample 3000, overlap 2, union 3023, kept 3000, dropped 23. Index 2,970 ok, 30 miss (25 old + 5 new 404), 0 failed. This run: 2,976 requests (1 retry; one HTTP 0 then success).
  - ORCID: 2,446 ok, 3 miss, 2,449 keys. This run: 1 request (one new ORCID from the 15 retried works, as dataset-engineer's risk predicted).
  - The previous full receipt was renamed `fetch-receipt.20261113T134326Z.json`.
- The tier-main chain script reads fixed input paths, not manifest values, so the manifest fill and the chain start in parallel.
- Run name `a3`; RUNHEX64 is the sha256 of the receipt file, so the run ID names the exact enrichment inputs: `sc-run:v1:6b315eb376aacb13ef9d2cafc48f90e88ad3509ddb24139ec2c27319caadc7f5`.
- Launched in parallel: dataset-engineer (manifest receipt fields), hadoop-engineer (tier-main chain, background, 4 h ceiling). entity-resolution-engineer runs after the chain.
- dataset-engineer A3: complete (report `agent-report-dataset-a3.md`). Manifest PENDING fields filled from the receipt; all six sha256 and byte counts match disk; validate_manifest OK; 28 passed. For the review: a second disclosed shell write (a `python3 -B -` heredoc rewriting two note phrases in the manifest), against "Write and Edit only". The 2026-11-12 date in the OpenAlex notes comes from the human's P5-2 account, not from a receipt.
- hadoop-engineer A3: complete (report `agent-report-hadoop-a3.md`). Exit 0, 4,223 s total (J06 1,502 s, J09 1,813 s). 11,984,945 candidates (11,984,688 researcher, 257 work); 15,280,365 same-source pairs skipped. J04: 386,606 match groups, 1,729 conflict groups (990 dblpname vs orcid, 739 orcid vs openalex), largest group 334, no truncated or oversize groups. J05: 107 oversize researcher blocks, all rekeyed, largest after rekey 909; no missing-blocking-key rejects. Output 4.0 GB. No leftover chain or sbt process (orchestrator pgrep).
- Orchestrator reading of the J02 off-by-one the agent left untraced: the counters reconcile if the Crossref `invalid_value` reject ("author 6 has no name") is an author-level reject inside an accepted record. Then reads are 76,113 + 2,970 + 2,446 = 81,529 = `INPUT_RECORDS`, accepted 75,913 + 2,970 + 2,440 = 81,323 = `ACCEPTED_RECORDS`, and rejects 200 + 1 + 6 = 207. The agent's sum used 2,971 for Crossref and 2,445 for ORCID. Not verified in code; flagged for the review.
- For the human: `ARXIV_KEYS_FROM_DOIS` is 9 at tier-main, against the A2 statement of 0 arXiv DOIs in DBLP tier-main; they presumably come from OpenAlex or Crossref DOIs. No J04 `arxiv` group formed.
- The agent did not run `sbt check`; no source changed. The orchestrator runs the final `sbt check` for the validation log.
- entity-resolution-engineer A3: complete (report `agent-report-entity-resolution-a3.md`). `resolve` exit 0, 1,269 s; `queue` exit 0, 1,038 s. No source change, no label, no adjudication.
  - Researcher: unresolved 48,557 of 12,011,396 decisions (0.40%); 2,444,277 exact_id CONFLICT, of which 2,304,742 are `id_conflict:orcid` on candidates; 10,825 accepted edges demoted by cannot-links. Never-compared 0, truncated 0.
  - Work: 257 decisions; 183 CONFLICT on `id_conflict:doi`, 1 accepted, 13 rejected, 60 unresolved (23.3%).
  - Queue: 274 rows against the frozen 310. The shortfall is all work strata (path3_accept 1 of 25, path3_reject 13 of 25), because only 74 work pairs were scored. Header has no score, path, outcome or stratum column; `features` (raw f1 values, including `id_*` flags) is visible to the labeler by the A2 design.
  - For the human: one ORCID sits on 22,461 candidates; the agent suggests a hadoop-engineer or dataset-engineer look.
- Diffs: the current non-ignored file set (same rule as the baseline: `git ls-files -co --exclude-standard`, minus `docs/agent-runs/**` and `.claude/**`; 205 files) was copied to `scratchpad/current/`. `git diff --no-index baseline/<area> current/<area>` gives `diff-{build,core,datasets,hadoop,entity-resolution,tests}-part-a.patch` (2, 13, 7, 19, 46 and 3 files). 90 files changed in total, all inside those areas; `docs/` outside agent-runs and the root files (`CLAUDE.md`, `.mcp.json`, `.gitignore`, `.scalafmt.conf`) are unchanged. Patch paths carry the `baseline/` and `current/` prefixes. The ER patch includes the three `gold/review-queue-v1.*` files, which are not git-ignored.
- **A3 gate: the orchestrator's `sbt check`** (log: `logs/a3-check.txt`), 11:55 to 12:10 -05:00. Exit 0, 0 failures. core 172 (Scala 3 and 2.12), entityResolution 115, entityResolutionKeys 57, hadoop 201, integrationTests 132. It ended with "Test marker updated after 9 passing test tasks". Two Stop-hook blocks arrived while it ran (the queue files were newer than the marker); answered BLOCKED-ON and waited for the running check.
- `logs/part-a-validation.log` written: sbt check (full output), validate_manifest OK, 28 dataset tests passed, no `.pyc` or `__pycache__`, `git status --short`.
- Gate checks by the orchestrator: `gold/` holds only the three queue files (no `labels-v1.csv`); no `adjudications/` directory; the queue header has no score, path, outcome, stratum, label or decision column.
- **Part A stops here for the human labeling gate.** Nothing committed.
- dataset-engineer: complete. Risk 2 (`select` on a single-entity OpenAlex GET has not been tried against the live API) gets a 20-DOI smoke run suggested at A1.

## A4 (Part A repair, `part-a-repair-prompt.md`, decisions P5-4 to P5-9)

Recorded by the orchestrator (session cadbb237), 2026-11-13.

- Pre-repair snapshot: 2026-11-13T12:17:56-05:00, same rule as the Part A baseline (`git ls-files -co --exclude-standard` minus `docs/agent-runs/**` and `.claude/**`; 205 files), in this session's scratchpad `pre-a4/`. The first snapshot command was refused by the guard (W4, `$S` in a write target); rerun with literal paths. The post-repair snapshot `post-a4/` has 214 files. `diff -rq` shows changes only under `modules/core/` (4 files) and `modules/entity-resolution/` (20 entries). `diff-core-a4.patch` and `diff-entity-resolution-a4.patch` are `git diff --no-index pre-a4/<area> post-a4/<area>`; paths carry those prefixes. The ER patch includes the four new `gold/review-queue-v2*` files.
- Wave 1, in parallel: domain-engineer (the P5-6 core key) and entity-resolution-engineer (P5-6 measurement, then P5-4 to P5-8 as `er-policy-v2`).
  - domain-engineer: complete (report `agent-report-domain-a4.md`). Field `EntityResolutionConfig.maxFamilyNameKeysPerIdGroup: Int`, default 2, `Checks.positive`, env `SCHOLARCHAIN_ER_MAX_FAMILY_NAME_KEYS_PER_ID_GROUP`. E16 addition. core 173 passed. Its full `sbt check` failed only on entity-resolution scalafmt while that agent was mid-edit. The failing-first evidence is a compile failure of the new test, not a red assertion. The orchestrator relayed the field name and the scalafmt note to entity-resolution-engineer.
  - entity-resolution-engineer: complete (report `agent-report-entity-resolution-a4-wave1.md`). It reports its own green `sbt check`. For the review: it did not revert source to show red runs. The new tests could not compile before the change, and each rule test also asserts the v1 result under the v1 rule flags. The v1 policy file is unchanged (sha256 f2b95688…1ba84). v2 sha256 is d9b2a558…0561, both confirmed by the orchestrator with `sha256sum`.
  - Two Stop-hook blocks arrived during wave 1. Both were answered BLOCKED-ON, waiting for the agents and for the running check.
  - **Wave-1 gate: the orchestrator's `sbt check`** (log `logs/a4-wave1-check.txt`), 12:48 to 13:02:56 -05:00. Exit 0, 0 failures. core 173 (Scala 3 and 2.12), entityResolution 158, entityResolutionKeys 57, integrationTests 132, hadoop 201. It ended with "Test marker updated after 9 passing test tasks".
- Wave 2: a fresh entity-resolution-engineer ran `resolve` and `queue` with `SCHOLARCHAIN_ER_POLICY_VERSION=er-policy-v2` on run-a3, same run ID. Core's committed `policyVersion` stays `er-policy-v1`; the env override is how v2 was selected. Report `agent-report-entity-resolution-a4-wave2.md`. Both runs exit 0. Its own `sbt check` exit 0. No source change.
  - The orchestrator checked `gold/`: v1 files unchanged (11:53 timestamps), four v2 files, no label file, no `adjudications/` directory. The only `*label*` file in the module is the A2 test fixture `src/test/resources/eval/labels-synthetic.csv`, unchanged. The queue-v2 header has `entity_kind` and no score, path, outcome, stratum or feature column. The features file header is `candidateId,entity_kind,features`. `f1.` occurs 0 times in the queue csv, md and strata json.
- Final validation: `logs/a4-validation.log` (`sbt check` and `git status --short`). One guard refusal first (W4, relative log path after `cd` in a line with a pipeline); rerun with absolute paths.
- For the human at the labeling gate:
  - The 739 J04 ORCID conflict groups all conflict only on `openalex` (OpenAlex splits of one person, which P5-5 calls legitimate). Under P5-4 their members stay CONFLICT (112,827 candidate and 9,389 group decisions). They hold all ten of the most-candidate ORCIDs. Changing this is a J04 (hadoop-engineer) or ER rule decision.
  - The P5-6 guard hit 8 of 149,838 complete groups (0.005%, below 1%), 126 mentions. The agent judges about five of the eight to be false positives from name-order family keys on non-Western or particle names (e.g. "Van Linh Ngo", "Venktesh V Viswanathan", "do Nascimento"). The counters say 132 members against J04's 126 mention members; the 6 extra are untraced.
  - Researcher exact_id ACCEPTED rose by 1,489 from v1 to v2, untraced by the agent.
  - Queue v2: 294 rows (researcher 170, work 124), every quota filled.
- **A4 stops here for the human labeling gate (review-queue-v2).** Nothing committed.

## A5 (Part A repair 02, `part-a-repair-02-prompt.md`, decisions P5-10 to P5-14)

Recorded by the orchestrator (session cadbb237), 2026-11-13.

- Pre-A5 snapshot `pre-a5/` (214 files, same rule as A4) in this session's scratchpad. Post-A5 snapshot `post-a5/` has 215 files (the one new file is `OpenAlexOnlyConflictSpec.scala`). `diff -rq` shows changes only under `modules/core/` (2 files) and `modules/entity-resolution/` (15 entries, including the four regenerated `gold/review-queue-v2*` files). `modules/hadoop/**` is unchanged and there was no hadoop rerun. Patches: `diff-core-a5.patch`, `diff-entity-resolution-a5.patch` (`git diff --no-index pre-a5/<area> post-a5/<area>`).
- Wave 1, in parallel:
  - domain-engineer (P5-12): complete (report `agent-report-domain-a5.md`). `scholarchain.conf` `policyVersion` is now `er-policy-v2`, and the env override is kept. ConfigSpec showed red by assertion (2 of 32), then green. Its own `sbt check` failed only in entityResolution (33 failures). The cause was ER tests that relied on the v1 default; the orchestrator relayed this to entity-resolution-engineer.
  - entity-resolution-engineer (P5-10, P5-14, README): complete (report `agent-report-entity-resolution-a5-wave1.md`). New flag `Rules.openAlexOnlyConflictIsComplete` (true in v2, absent in v1, so false there). New `OpenAlexOnlyConflictSpec` (5 tests). The v1-dependent tests now set `SCHOLARCHAIN_ER_POLICY_VERSION=er-policy-v1`. The red-green log (`logs/a5-red-green.log`) shows a red run by assertion (Total 4, Failed 2), then green (Total 5, Failed 0). v2 sha256 is now f11ef1e9…edd4. v1 is unchanged (f2b95688…1ba84). The orchestrator confirmed both with `sha256sum`.
  - **Wave-1 gate: the orchestrator's `sbt check`** (`logs/a5-wave1-check.txt`), green. A stale subagent wait loop (PID 596330) kept the orchestrator's own `pgrep` wait from ever ending. The orchestrator stopped its own wait task and ran the check directly. The human later asked to close unused shells, and PID 596330 was killed.
- Wave 2: a fresh entity-resolution-engineer (report `agent-report-entity-resolution-a5-wave2.md`) did the following:
  - Traced P5-13 (below).
  - Moved the A4 v2 resolve directory and the four A4 `gold/review-queue-v2*` files with `mv` into `modules/entity-resolution/target/a4-superseded/` (not deleted).
  - Ran `resolve` on run-a3 (same run ID) with the core default, no env variable. `summary.json` says `er-policy-v2`. It took 1,048 s.
  - Ran `queue` (819 s).
  - Ran its own `sbt check`, green.
  - Four guard refusals were all its own mistakes, and it reran each differently: K2 heredoc `set(`, K2 `env | grep`, W4 relative `cat >>` after `cd`, M1 `ls` naming the marker.
  - Logs archived: `logs/a5-resolve.log`, `logs/a5-queue.log`, `logs/a5-wave2-check.txt`, `logs/a5-resolve-summary.json`.
- P5-13 traces:
  - **+1,489 exact-ID ACCEPTED.** This is a decision-stage counting effect. 1,494 v1 `id_conflict:orcid` candidates sit in one complete group through another identifier. They are counted ACCEPTED (`exact_group`) and then demoted by `cluster_cannot_link:two_orcids` (1,493) or `two_dblp_homepages` (1), so they end as CONFLICT. File-level final exact-ID ACCEPTED went from 53,981 to 54,076 (+95). No new merges.
  - **132 against 126.** Confirmed: 126 mentions plus 6 dblp RESEARCHER members (six groups each hold one). The UNRESOLVED counter counts mentions only.
- P5-11 stop check: 10 suspect groups of 150,577 complete groups (0.0066%), 146 members (139 mentions). This is below 1%, so the queue was written. There are 2 new groups, both from the 739 openalex-only groups, and both look like name-order variants:
  - orcid:0000-0002-8607-5067: `m`, `oramas`, `roeck`.
  - orcid:0000-0003-3771-0199: `li`, `lizhiyu`, `zhiyuli`.
- A5 against A4 (researcher):
  - exact_id CONFLICT went from 139,535 to 17,542. What remains is the 990 `dblpname` groups.
  - exact_id ACCEPTED (decision stage) went from 55,887 to 174,014. Most of this is the same counting effect plus the 737 openalex-only groups that now give must-links.
  - `output.accepted` went from 153,310 to 269,286.
  - Cluster demotions `two_orcids` went from 10,241 to 11,527.
  - The unresolved rate went from 0.405% to 0.399%. Work is unchanged (23.35%).
  - The largest cluster is unchanged at 359.
  - Cluster count went from 343,483 to 342,980.
- Queue v2 regenerated: 294 rows (researcher 170, work 124), seed `er-queue-v2/seed-1`, every quota met.
- Gate checks by the orchestrator:
  - `gold/` holds only the three v1 queue files and the four v2 queue files. There is no label file.
  - No adjudication cache or `adjudications/` directory exists. The only `*label*` file in the module is still the A2 synthetic test fixture.
  - The queue-v2 header has 26 raw columns with `entity_kind`, and no score, path, outcome, stratum or feature column.
  - `f1.` occurs 0 times in the queue csv and md.
  - The csv and the features file each have 294 data rows.
- **Final validation:** `logs/a5-validation.log`, 16:32 to 16:50:55 -05:00. `sbt check` exited 0 with 0 failures: core 174, entityResolution 163, entityResolutionKeys 57, hadoop 201, integrationTests 132. It ended with "Test marker updated after 9 passing test tasks". `git status --short` follows. One guard refusal came first (W4, a relative write target after `cd` while building the post-A5 file list); the orchestrator reran it with absolute paths.
- Shell-write rule: no source, test, resource, README or manifest file was written through the shell in A5. The only shell writes were logs under `target/`, the `mv`s into `target/a4-superseded/`, and the orchestrator's evidence files.
- **A5 stops here for the human labeling gate (review-queue-v2).** Nothing committed.
