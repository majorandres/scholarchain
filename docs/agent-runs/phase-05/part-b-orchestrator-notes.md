# Phase 05 Part B — orchestrator notes

Recorded by the orchestrator (main session d9dfb318), 2026-11-17. These notes record routing. They do not change prompt.md, part-b-prompt.md or decisions.md.

## Preconditions

- Read decisions.md P5-1 to P5-16, part-b-prompt.md and prompt.md (E1 to E16).
- `gold/labels-v2.csv`: sha256 `907f36095e7f52ee05895c84628a97160e8f9073066cc9ab4d64c225fb73a918`, matching P5-16. Header `candidateId,label,notes`, 294 data rows. Its mode is 0755 (executable bits); recorded, not changed (no agent writes under `gold/`).
- No `modules/entity-resolution/adjudications/` directory exists before B2.
- Chain root for Part B: `modules/hadoop/target/tier-main-chain/run-a3` (the A5 resolve log). The v2 resolve output of A5 is `modules/entity-resolution/target/resolve/er-policy-v2/run=sc-run-v1-6b315e…c7f5/`.
- Only core reads `llm.adjudicationModelId` (its own loader, validation and ConfigSpec; orchestrator grep over `*.scala`, `*.conf` and `*.md` outside `target/`). `ErSettings.scala` and the ER README mention it only in text.

## Diff baseline

- Pre-Part-B snapshot: 2026-11-17T23:42:12-06:00, HEAD `8eac1af`, in this session's scratchpad `pre-b/`. Same rule as Part A: `git ls-files -co --exclude-standard` minus `docs/agent-runs/**` and `.claude/**`; 216 files (the A5 set of 215 plus `gold/labels-v2.csv`).
- My first snapshot command was refused by the guard (M1): it ended with an `ls` that named the test marker. Rerun without that `ls`.

## Wave 1

- Launched in parallel at about 23:45 -06:00:
  - domain-engineer: P5-9, remove `llm.adjudicationModelId` if nothing reads it, else report the reader and change nothing.
  - entity-resolution-engineer: confirm or fix that `evaluate` reads `labels-v2.csv` and the features file, reports exact-path REJECTED apart from scored REJECTED, and leaves out and counts unsure labels. Make the v2 cache `adjudications/adjudications-v2.jsonl`. Write the B2 command into the README. Run the B2 `--dry-run` once (no call, no key). Update the prose about `adjudicationModelId`.
  - test-engineer: the B1 list plus P5-8 (labeler CSV columns), P5-4 (`id_differs:orcid`, never scored) and P5-10 (openalex-only ORCID groups give must-links; orcid or dblpname clashes do not).
- domain-engineer: complete (report `agent-report-domain-b1.md`). Removed `llm.adjudicationModelId`: the field, its loader and validation entries, the conf entry, and env `SCHOLARCHAIN_LLM_ADJUDICATION_MODEL_ID`. No reader exists outside core. core 175 passed on Scala 3 and 175 on 2.12 (via `sparkAnalytics/test`). Its full `sbt check` stopped at `entityResolution / Compile / scalafmtCheck`, which is entity-resolution-engineer's in-progress path. The failing-first evidence is by inspection only; the agent did not run the test against the old code. Dead env entries remain in `modules/hadoop/src/test/.../UnitSpec.scala:251` (hadoop-engineer) and `tests/adversarial/AdvSupport.scala:84` (test-engineer). These are harmless and not routed now.
- entity-resolution-engineer: complete (report `agent-report-entity-resolution-b1.md`). ER 168 passed. Its `sbt check` stopped at `integrationTests / Test / scalafmtCheck`, on 6 in-progress test-engineer files.
  - Confirmed: `evaluate` under v2 reads `labels-v2.csv`, `review-queue-v2.csv` and the features file. Exact-path REJECTED is reported apart from scored REJECTED; this already existed and now has a test.
  - Fixed: unsure labels are now counted per kind (`resolution.<kind>.unsureLeftOut`), not only as one total. Red run by assertion.
  - The `adjudicate` default cache now follows the policy (`adjudications-v2.jsonl` under v2). The B2 command also passes `--cache` explicitly.
  - Dry run (no key, no call, 472 s): the band holds 47,815 candidates (researcher 47,755, work 60). 120 review-queue-v2 pairs are in the band (60 researcher, 60 work) and are selected first. 300 selected, 0 cache hits. Estimated input 327,586 tokens. **The worst case of 634,786 tokens (input plus 1,024 output per call) exceeds the 400,000 bound of P5-9.** The bound is checked per call against actual use, so it bites only if real output is large. A stop is clean and resumable from the cache. This is put to the human.
  - No file was created under `adjudications/`. `gold/` sha256 values are unchanged, and the policy files are unchanged.
  - One K2 false block (`set` inside a grep pattern), rerun differently.
- test-engineer: BLOCKED-ON formatting only (report `agent-report-test-b1.md`). It added 6 new files: `tests/integration/{ErFx,ErConflictNeverMergesSpec,ErPolicyV2RulesSpec,ErAdjudicationSpec}.scala`, `tests/adversarial/ErLabelLeakageSpec.scala` and `tests/contracts/ErLabelerQueueSpec.scala`. The new suites pass 59 of 59, and integrationTests passes 191 of 191 (132 old, 59 new). `sbt check` stopped at `integrationTests / Test / scalafmtCheck` on those six files, because the scalafmt CLI is missing, so the PostToolUse hook does not format. The agent asked for authorization to run the formatter.
  - Orchestrator decision: authorized `sbt integrationTests/Test/scalafmt` only, as a reported deviation from "Write or Edit only". entity-resolution-engineer had already done the same for its own module (`sbt entityResolution/scalafmt entityResolution/Test/scalafmt`) without flagging it as a deviation. Both are recorded here for the review.
  - Three findings for entity-resolution-engineer and the B4 review (no test left failing):
    1. Two singleton mentions in a CONFLICT pair that share an ORCID get the same `canonicalId` in `assignments/`. A consumer grouping by `canonicalId` (Phase 6) would merge them.
    2. An abstained or invalid adjudication has `adjudicated=true` and path `llm_adjudicated` while it stays UNRESOLVED.
    3. The module's `LeakageCheck` forbids only the literal `labels-v1`, not `labels-v2`. test-engineer's ErLabelLeakageSpec covers every `labels-vN` name.
- decisions.md gained **P5-17** during wave 1: label corrections in `gold/label-corrections-v2.csv`, corrected labels in a new file, the evaluation reported before and after the corrections, and confidence intervals for each precision and recall. The wave-1 briefs predate it. `evaluate` support for it is not built yet. This is put to the human.
- test-engineer follow-up: ran `sbt integrationTests/Test/scalafmt` ("Reformatted 6 Scala sources", its six files only), then `sbt check`, which exited 0 and updated the marker. Appended to `agent-report-test-b1.md`.
- Orchestrator checks after wave 1: `gold/` is byte-identical to the pre-Part-B snapshot (`diff -rq`). The policy sha256 values are unchanged: v1 f2b95688…1ba84, v2 f11ef1e9…edd4. No `adjudications/` directory exists. The README carries the B2 command at line 74 and its `--dry-run` form at line 91.
- **Wave-1 gate: the orchestrator's `sbt check`** (log `logs/b-wave1-check.txt`), 00:14:56 to 00:32:57 -06:00. Exit 0, 0 failures. core 175 (Scala 3 and 2.12), entityResolution 168, entityResolutionKeys 57, hadoop 201, integrationTests 191. It ended with "Test marker updated after 9 passing test tasks". `git status --short` lists 57 entries.
- Stop hook during wave 1: the marker was older than `gold/labels-v2.csv` (the human's P5-16 file). Answered BLOCKED-ON; the wave-1 gate `sbt check` refreshes the marker.
- **Wave 1 stops here for B2 (the human).** Nothing committed.
- Each brief says: Write or Edit only; no key read and no API call; nothing under `gold/`; commit nothing; if `sbt check` fails only on another agent's in-progress paths, report it and do not touch them.

## B2 (the human) and the P5-18 and P5-19 rulings

- The human reports B2 done. P5-18 accepts wave 1: the token bound is now 650,000; sbt scalafmt on an agent's own files counts as a tool, not a deviation; the canonicalId fix and P5-17 come at the start of wave 2, before B3. P5-19 records the B2 facts: 300 selected (120 queue pairs), 270 calls, 30 cache hits, accept 2, reject 79, abstain 219, invalid 1, tokens 505,961 in and 45,875 out, $0.0735.
- Orchestrator reading of the output files only: `adjudications/adjudications-v2.jsonl` holds 270 lines, 526,131 bytes, sha256 `eed227cd…ab8de`, last written 01:07 -06:00. `gold/` is still byte-identical to the pre-Part-B snapshot. No `gold/label-corrections-v2.csv` exists. The B2 console output was not saved as a file; P5-19 is the record of it.

## Wave 2

- Wave 2a launched at about 01:20 -06:00. A single agent, entity-resolution-engineer, handles:
  - the canonicalId fix (P5-18): no two clusters kept apart share a `canonicalId`, with a red test by assertion;
  - P5-17 in `evaluate`: the corrections file, validated fail-closed; `labels-v2-corrected.csv` in the evaluation output under `target/`, never `gold/`; before and after side by side; 95% Wilson intervals for each precision and recall;
  - the P5-19 abstention rate and its reasons by kind;
  - the README: the 650k bound and the B3 commands with a distinct `--out`.
- Orchestrator choice, put to the human: the corrected-labels file is written by `evaluate` into its output directory. No agent writes under `gold/`.
- Wave 2a stopped once on a network error (EAI_AGAIN) right after a deliberate red run with the old canonicalId rule restored. The orchestrator resumed the same agent. Its first check confirmed the fixed rule is back (`Clusterer.scala` lines 125 and 134).
- entity-resolution-engineer wave 2a: complete (report `agent-report-entity-resolution-b3a.md`).
  - canonicalId: an identifier claimed by two or more clusters is taken by none of them. Each such cluster falls back to its next unshared identifier, or to a hashed ID of its smallest member. Counted in `summary.json` as `canonicalIdCollisions`.
  - P5-17: the corrections file is validated fail-closed. `labels-v2-corrected.csv` goes to the evaluation output. Results are reported before and after. 95% Wilson intervals, with small-sample notes when n < 30.
  - The LLM-path report gives the abstention rate and its reasons by kind.
  - README: the 650k bound and the B3 commands, with `--out target/resolve-b3/…`.
  - Red by assertion: `logs/b3a-canonicalid-red.log`, 3 of 7 failed with the old rule. Green: `logs/b3a-canonicalid-green.log`.
  - The agent's `sbt check` log (`logs/b3a-check.log`, copied from `target/b2a-check.log`) is green, with "Test marker updated after 9 passing test tasks" at 11:23:57. It shows core 175 (Scala 3 and 2.12), entityResolution 185, entityResolutionKeys 57, hadoop 201 and integrationTests 191. No checked file is newer than that log (`find -newer`). The orchestrator accepts this as the wave-2a gate and does not rerun it; B4 runs the full `sbt check` again.
  - The policy, labels and cache sha256 values are unchanged.
- B3 launched in a fresh entity-resolution-engineer session. Steps: the dry run against the filled cache to confirm the 30 hits, then `resolve` with the cache into `target/resolve-b3/`, then `evaluate`.
- B3 (first run): the agent's first hand-back was the word "placeholder", sent while its dry run was still running. The orchestrator checked the live process (`--dry-run` present) and waited. After both runs exited 0 (`resolve` 11:58, 1,318 s; `evaluate` 12:10, 732 s), the orchestrator asked for the full report.
  - Report `agent-report-entity-resolution-b3-unfixed.md`: BLOCKED-ON entity-resolution-engineer.
  - **Defect:** `adjudication/Applier.scala:27` looks cache entries up by candidate ID, not by the E10 key. The 30 candidates whose canonical input equals another candidate's got no answer in `resolve`. All 30 are work pairs ("Front Matter.", PVLDB 2024), and all are labeled non-match. The orchestrator confirmed line 27 by reading the code.
  - Dry run against the filled cache: 300 selected, 300 hits, 0 calls. The cache holds 270 distinct keys, so 30 identical inputs within the run (P5-19).
  - Researcher results are unaffected. The work LLM path and the work unresolved rate are not final.
  - The small outputs of this run (`summary.json`, `evaluation/*`, `b3-*.log`) are archived in `docs/agent-runs/phase-05/b3-unfixed/` (12 files) as evidence of the unfixed state. The full output stays in `target/resolve-b3/`.
- Orchestrator decision: route the fix to entity-resolution-engineer (wave 2b), then rerun B3 into a new `--out`. This is a code-to-spec defect (E10 and the README), not tuning on labels: the fix applies answers that the cache already holds by design. Put to the human at the gate.
- entity-resolution-engineer wave 2b: complete (report `agent-report-entity-resolution-b3b.md`).
  - `CacheApplier.apply` now looks entries up by the recomputed key.
  - A hit written for another candidate counts `adjudication.applied_by_shared_key` and adds the reason `llm_shared_key_from:<id>`.
  - `stale_cache_entry` is still counted when the candidate ID has an entry but no key matches.
  - Red by assertion (`logs/b3b-shared-key-red.log`, 1 of 32 failed), then green (`logs/b3b-shared-key-green.log`, 32 of 32).
  - Its `sbt check` (`logs/b3b-check.log`) is green: core 175 (Scala 3 and 2.12), entityResolution 186, entityResolutionKeys 57, hadoop 201, integrationTests 191, marker updated. No checked file is newer than that log. Accepted as the wave-2b gate.
- B3 rerun launched in a fresh session into `target/resolve-b3r/…`. The first output in `target/resolve-b3/` is kept untouched.
- B4 preparation while B3r runs (no source changes in B3r):
  - Post-Part-B snapshot `post-b/` (230 files, same rule). `diff -rq pre-b post-b` shows changes only under `modules/core/` (3 files), `modules/entity-resolution/` (17 entries, including the new `adjudications/` cache and the `evalv2` fixtures) and `tests/` (6 new files).
  - Patches: `diff-core-part-b.patch`, `diff-entity-resolution-part-b.patch` and `diff-tests-part-b.patch` (`git diff --no-index pre-b/<area> post-b/<area>`).
  - For the whole-phase review against `eaf54f8`:
    - `diff-phase-05-tracked-vs-eaf54f8.patch`: tracked files, excluding `docs/agent-runs`, `.claude`, and the `gold/` and `adjudications/` data;
    - `phase-05-tracked-name-status.txt`: 39 tracked files changed;
    - `phase-05-untracked-files.txt`: 76 new files.
- B3 rerun (`target/resolve-b3r/`): complete, exit 0 (`resolve` 921 s). Report `agent-report-entity-resolution-b3r-partial.md`: BLOCKED-ON entity-resolution-engineer.
  - **Second defect:** `Resolver.scala:99-109` loads details only for cache-entry endpoints, so `applied_by_shared_key` is 18, not 30. The orchestrator confirmed the code by reading it.
  - The 12 unanswered pairs are work "Front Matter." pairs, all labeled non-match.
  - Against the first B3 run, every difference is explained by the 18 shared-key answers. Researcher results are unchanged.
  - The agent also reports 34 labeled pairs with no decision record, the same in both runs, untraced.
  - Small outputs are archived in `docs/agent-runs/phase-05/b3r-partial/` (6 files).
- Wave 2c launched (entity-resolution-engineer):
  - load details for every unresolved-band candidate's endpoints, sharing the `adjudicate` selection path;
  - a red test for an entry reached only through a shared key;
  - a fixture check that the dry-run hit set equals the `resolve` applied set;
  - a read-only trace of the 34 pairs without a decision record.
- Lesson recorded: the wave-2b test did not cover endpoints missing from the cache. The wave-2c brief asks for exactly that case, plus the dry-run-equals-applied check.
- entity-resolution-engineer wave 2c: complete (report `agent-report-entity-resolution-b3c.md`).
  - New `UnresolvedBand`, shared by `adjudicate` and `resolve`. `Prepared.of` is now the single path from a candidate to its model input. Details are loaded for every band endpoint. New counters `adjudication.details_missing` and `adjudication.band_endpoints`.
  - Red by assertion (`logs/b3c-red.log`, 2 of 3 failed), then green (`logs/b3c-green.log`, 3 of 3). The orchestrator confirmed the fix is in place after the red run (`Resolver.scala:112` calls `UnresolvedBand.endpointIds`).
  - Its `sbt check` (`logs/b3c-check.log`) is green: core 175 (Scala 3 and 2.12), entityResolution **189** (the report's "201" is hadoop's count, a misreading), entityResolutionKeys 57, hadoop 201, integrationTests 191, marker updated. No checked file is newer. Accepted as the wave-2c gate.
  - The trace of the 34 pairs: they are cluster-level pairs from J04 complete exact groups, never J06 candidates. They come from 25 work `exact_doi.work` and 9 researcher `exact.researcher` stratum rows. `evaluate` scores them as exact_id ACCEPTED (`recorded=false`) when the two canonical IDs are equal. The exact_id metrics and part of "recall among candidate pairs" rest on them. This is a reporting caveat for B4 and the human, not changed.
- One guard refusal of mine (W4: `$f` in a `cp` target in a loop); rerun with literal paths.
- B3 final run launched in a fresh session into `target/resolve-b3c/`, with acceptance checks first and a supplementary read-only view without the `recorded=false` pairs.
- The B4 Part B patches made earlier predate waves 2b and 2c; they are regenerated before the review.
- B3 final run (`target/resolve-b3c/`): complete (report `agent-report-entity-resolution-b3.md`). `resolve` exited 0 in 1,305 s (+42% for the band pre-pass) and `evaluate` exited 0 in 729 s.
  - The agent again first handed back an interim "Not final" note. The orchestrator confirmed the live process (`resolve`, `--out resolve-b3c`) and, after both runs exited, asked for the report.
  - Acceptance: `details_missing` 0 and work probabilistic UNRESOLVED 0 are met. `applied_by_shared_key` is 31 and 301 answers were applied (accept 3), against the expected 30 and 300.
  - The 301st answer is a researcher pair outside the B2 selection whose canonical input equals a cache entry's: the same DBLP mention against OpenAlex and Crossref copies of one paper. It closes a triangle in an existing cluster of 3; nothing new merges. The agent judges it the E10 design and records it as a finding. It is put to the reviewer (E9 bound) and the human (P5-19 note).
  - Final results archived in `docs/agent-runs/phase-05/b3-results/`: 11 files plus `SHA256SUMS`. The large outputs stay under `target/resolve-b3c/` with sha256 values in the report.
  - Supplementary view without the 34 `recorded=false` pairs: researcher all precision 1.000 [0.912, 1.000] n=40, recall 0.444 [0.346, 0.547] n=90. Work has no accepted recorded candidate, and both exact_id rows become undefined.
- One guard refusal of mine (X1, an inline `python3 -c` with a variable after `(`); reread with `grep`.
- B4:
  - Final snapshot `final-b/` (232 files). The Part B patches were regenerated from it: core 3 files, entity-resolution 20 files, tests 6 files. The whole-phase patch and file lists against `eaf54f8` were regenerated too: 39 tracked files and 78 new.
  - `sbt check` started into `logs/part-b-validation.log`, followed by `git status --short`.
  - code-reviewer launched in parallel; it is read-only and runs no sbt.
- **B4 `sbt check`** (`logs/part-b-validation.log`): exit 0, 0 failures. core 175 (Scala 3 and 2.12), entityResolution 189, entityResolutionKeys 57, hadoop 201, integrationTests 191. It ended with "Test marker updated after 9 passing test tasks". `git status --short` follows in the same log, 58 lines.
- **B4 code-reviewer: REQUEST_CHANGES** (`review-report.md`). There are 2 MAJOR, 8 MINOR and 7 NIT findings. No label leakage (E13), no secret read or logged (E11), and no over-merge path.
  - MAJOR 1: `evaluate` mixes the 34 non-candidate exact-stratum pairs into the exact_id and "all" rows under the label "recall among candidate pairs". Reporting fix plus an `evaluate` rerun.
  - MAJOR 2: the run ID and `summary.json` do not record the adjudication cache. A5, b3, b3r and b3c all carry the same run ID with different outcomes. Fix plus a `resolve` and `evaluate` rerun.
  - The reviewer leaves both to the human: route them, or record a ruling in human-gate.md.
- **Part B stops at the human gate.** Nothing committed. No fix routed after the review.

## Part B repair-01 (`part-b-repair-01-prompt.md`, decisions P5-20 to P5-23)

- Pre-repair snapshot `pre-r1/`: 2026-11-18T14:47:52-06:00, 232 files, same rule. It is identical to `final-b/` (`diff -rq` empty).
- Wave R1 launched in parallel:
  - domain-engineer: `maxAdjudicationsPerRun` default 1000 to 300; ConfigSpec:326 pins 1000 today.
  - entity-resolution-engineer, items 1 to 4: the `exact_group_check` row; the cache sha256 in the run ID and `summary.json`; the P5-21 fixes; the Clusterer comment. Each item has a red and a green log, named `target/r1-<item>-*.log`.
- domain-engineer R1: complete (report `agent-report-domain-r1.md`). The default is now 300, and ConfigSpec asserts it.
  - Red by assertion: 1 of 33 failed, "obtained 1000, expected 300". Then green.
  - 2.12: 175 passed. Its `sbt check` exited 0.
- entity-resolution-engineer R1: complete (report `agent-report-entity-resolution-r1.md`). All four items are done. Red by assertion per item, all archived in `logs/r1-*.log`:
  - item 1: 4 of 4 red;
  - item 2: 4 of 6;
  - the CLI guards: 4 of 6;
  - leakage: 2 of 3, plus a real-source plant failing 3 tests, then removed;
  - the report notes: 4 of 4.
  - `--max` above the bound is clamped and printed. Bad values are refused.
  - EvaluationSpec expectations moved to the P5-20 counting.
  - Its `sbt check` (`logs/r1-sbt-check.log`) is green: core 175 (Scala 3 and 2.12), entityResolution 212, entityResolutionKeys 57, hadoop 201, integrationTests 191, marker updated.
  - No checked file is newer than that log, no `PLANT` string remains, and no sbt process is left. Accepted as the R1 gate.
- Post-R1 snapshot `post-r1/` (237 files). The repair changed core 2 files and entity-resolution 13 (5 new R1 specs). Nothing changed under the policy, prompt, Scorer, Decider, `gold/` or `adjudications/`.
  - Patches: `diff-core-part-b-repair-01.patch` and `diff-entity-resolution-part-b-repair-01.patch`.
  - The whole-phase patch and file lists were regenerated: 39 tracked files, 83 new.
- Wave R2 launched in a fresh session: `resolve` into `target/resolve-b3d/` with no `--run-id`, then `evaluate`.
- After the power-off: the host was suspended, not rebooted (uptime from 04:48). The R2 `resolve` (started 15:17) resumed and finished. The R1 agent's leftover background task ended; every file is byte-identical to `post-r1/` (orchestrator `cmp` over the full file set).
- entity-resolution-engineer R2: complete (report `agent-report-entity-resolution-r2.md`). All acceptance checks are met:
  - Run ID `sc-run:v1:f0c9d0c8…0364`, different from A5's. `summary.json` records the cache path, sha256 eed227cd…ab8de, 270 entries and the chain inputs.
  - 301 answers applied, 31 by shared key, `details_missing` 0.
  - A recursive diff against b3c differs only in `runId`, `adjudicationCache` and `chainInputs`.
  - `exact_group_check` holds 34 pairs (9 researcher, 25 work).
  - Researcher candidate pairs: precision 1.000 [0.912, 1.000] n=40, recall 0.444 n=90. Work has no accepted recorded candidate, so precision is undefined.
  - sbt printed "Total time: 12031 s" for `resolve` because the clock jumped across the suspend.
  - Results archived in `docs/agent-runs/phase-05/b3-results-final/` (11 files plus `SHA256SUMS`; the checksums match the report). `b3-results/` is left as the superseded evidence.
- R3 launched: `sbt check` into `logs/part-b-repair-01-validation.log`, with `git status --short` after it. The code-reviewer re-review runs in parallel.
- **R3 `sbt check`** (`logs/part-b-repair-01-validation.log`): exit 0, 0 failures. core 175 (Scala 3 and 2.12), entityResolution 212, entityResolutionKeys 57, hadoop 201, integrationTests 191. It ended with "Test marker updated after 9 passing test tasks". `git status --short` follows in the same log, 58 lines.
- **R3 code-reviewer re-review: APPROVE** (`review-report-repair-01.md`).
  - Findings 1 and 2 are fixed. Findings 3 (the module part), 4, 5, 6, 8 and 10 are fixed. Finding 7: only the comment changed. The P5-22 items are deferred and unchanged.
  - No policy, prompt, Scorer, Decider, label, gold or cache file changed. E11 and E13 hold.
  - New findings, none BLOCKER or MAJOR:
    - N1 (MINOR): an explicit `--run-id` together with `--adjudications` still bypasses the cache hash. The human decides: accept it as a known limit, or route a fix.
    - N2 (MINOR): no test pins the no-cache run-ID formula to a literal.
    - N3 to N5 (NIT): the cache is hashed and read at separate times without a consistency check; `evaluate --adjudications` drops a missing file; the blocking-recall definition is worded two ways.
- **Part B repair-01 stops at the human gate.** Nothing committed.
- The B2 notes above were appended with a Bash heredoc (an evidence file under `docs/agent-runs/`, not a source file). A second heredoc append was refused by the guard (X1: backticks in the body read as command substitution, a known false block). This entry was made with Edit.
