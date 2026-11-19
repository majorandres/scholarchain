STATUS: COMPLETE for the entity-resolution work. The full `sbt check` is NOT green. It stops at `integrationTests / Test / scalafmtCheck`, because 6 files under `tests/` (test-engineer's in-progress paths) are unformatted. I did not touch them.
OWNER: entity-resolution-engineer
WORK ORDER: phase-05 Part B, wave 1 (B1 confirmations and fixes, B2 command, dry run, prose).

FILES CREATED:
- /home/majorandres/scholarchain/modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/EvaluateV2Spec.scala
- /home/majorandres/scholarchain/modules/entity-resolution/src/test/resources/evalv2/labels-v2.csv (synthetic, 11 rows)
- /home/majorandres/scholarchain/modules/entity-resolution/src/test/resources/evalv2/review-queue-v2.csv (synthetic)
- /home/majorandres/scholarchain/modules/entity-resolution/src/test/resources/evalv2/review-queue-v2-features.csv (synthetic)
- Log: /home/majorandres/scholarchain/modules/entity-resolution/target/b1-check.log

FILES MODIFIED:
- /home/majorandres/scholarchain/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/cli/Main.scala
- /home/majorandres/scholarchain/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/evaluation/Evaluation.scala
- /home/majorandres/scholarchain/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/config/ErSettings.scala (scaladoc only)
- /home/majorandres/scholarchain/modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/CliAndIoSpec.scala
- /home/majorandres/scholarchain/modules/entity-resolution/README.md

VALIDATION RESULTS:

Final B2 command, verbatim from the README. Run it from the repo root in a plain shell with `ANTHROPIC_API_KEY` set:
```text
SCHOLARCHAIN_LLM_MAX_TOKENS_PER_RUN=400000 sbt -J-Xmx8g "entityResolution/runMain org.scholarchain.entityresolution.cli.Main adjudicate --chain-root modules/hadoop/target/tier-main-chain/run-a3 --queue modules/entity-resolution/gold/review-queue-v2.csv --cache modules/entity-resolution/adjudications/adjudications-v2.jsonl --max 300"
```
- Dry-run form: the same command with `--dry-run` appended after `--max 300`.
- It prints the band, the review-queue pairs in it, the band by kind, the selected count, cache hits, calls, accept/reject/abstain/invalid counts, skips by the call or token bound, tokens in and out, and dollars.
- It appends one line per answer to `modules/entity-resolution/adjudications/adjudications-v2.jsonl` and writes nothing else.

Dry run, run once with this exact command plus `--dry-run`. The key was not set, read or checked. It took 472 s.
- Unresolved band: 47815 candidates (researcher 47755, work 60).
- Review-queue-v2 pairs in the band: 120 in total, researcher 60 and work 60. These come first in the selection, so every gold pair in the band is adjudicated before any other (E9).
- Selected: 300 of at most 300. All 300 have complete inputs.
- Cache hits: 0. Calls needed: 300.
- Estimated input tokens (chars/3): 327586.
- **Worst-case tokens for the 300 calls (chars/3 plus 1024 output each): 634786, against the bound of 400000.** This exceeds the bound.
- The real run's token check adds actual tokens used so far to each next call's worst-case estimate. Real usage should be about 327k input (an estimate) plus roughly 100 to 200 output tokens per call. That comes to about 360 to 390k, so it fits with little margin. The run stops cleanly and reports "skipped by token bound" if the bound bites, and a rerun resumes from the cache.
- Decision for the human or orchestrator: accept that margin, or raise `SCHOLARCHAIN_LLM_MAX_TOKENS_PER_RUN`. I did not change it.
- Afterwards, `modules/entity-resolution/adjudications/` does not exist, so the dry run created nothing there.
- The sha256 of every file under `gold/` is identical before and after.
- `labels-v2.csv` sha256 is still `907f3609…a918`.

Task results:
1. **Confirmed.** Under v2, `evaluate` takes the labels name from the policy's queue name (`labels-v2.csv`), the queue `review-queue-v2.csv`, and the features file `review-queue-v2-features.csv` next to the queue. Only `evaluate` reads the features file, and its values appear only in the `features` column of the false-positive and false-negative lists.
   - I extracted the path logic into `Main.evaluatePaths(args, policy, erDir)` so a test can check it. The test also checks that v1 keeps its names and that explicit options win.
2. **Confirmed, no fix needed.** `resolution.<kind>.rejected` already split `exactPath` from `scored` (with labeled match and non-match counts), and `evaluation.md` already stated it. It had no test, so I added one.
3. **Gap, fixed.** `unsure` was counted only as one total. It is now `resolution.<kind>.unsureLeftOut` per kind, plus a line per kind in `evaluation.md`. The total `unsureLeftOut` stays. Unsure pairs are excluded from every metric, as before.
4. **Tests** (`EvaluateV2Spec`, 5 tests; `CliAndIoSpec` dry-run test extended).
   - Red evidence: for the unsure fix, I temporarily renamed the output key and the test failed with `key not found: unsureLeftOut`. I then restored it. For `evaluatePaths` and `defaultCacheName`, the failing-first state is a compile error, because the functions did not exist.
   - The exact-path split test is a confirmation, so it has no red run.
   - The dry-run extension (`band by kind`, `worst-case tokens` lines) was not run red.
5. **Cache name.**
   - `adjudicate` now defaults to `adjudications-<vN>.jsonl`, taken from the policy version via `Main.defaultCacheName`: v1 gives `adjudications-v1.jsonl`, v2 gives `adjudications-v2.jsonl`. The B2 command still passes `--cache` explicitly.
   - `adjudicate` reads `gold/review-queue-v2.csv` by default and `--queue` overrides.
   - `resolve --adjudications` takes an explicit path and has no default.
   - `evaluate` does not read the cache.
   - The README gives the `resolve --adjudications modules/entity-resolution/adjudications/adjudications-v2.jsonl` form for B3.
6. **README.** Added a section "B2: the adjudication run" with the command, what it prints and where it writes, and the dry-run form. Updated the v1-only cache statements, the commands text, the file layout and the evaluate section.
7. **Dry run.** Done, as reported above.
8. **Prose.** README line 12 and the `ErSettings` scaladoc now say the key was removed in Part B (P5-9). The README also now says the core default is `er-policy-v2`, replacing the old "still v1" sentence. No code that reads `llm.adjudicationModel` changed.
- The dry run now also prints the worst-case token line and the per-kind band lines. I added these to `adjudicate` so the figures you asked for can be read directly.
- The policy files are untouched. sha256 of v1 is `f2b95688…1ba84` and of v2 is `f11ef1e9…edd4`, both unchanged.

COMMANDS RUN (observed):
- `sbt entityResolution/test`
- `sbt "entityResolution/testOnly *EvaluateV2Spec"` (several runs, including the red run)
- `sbt entityResolution/scalafmt entityResolution/Test/scalafmt`
- `sbt entityResolution/scalafmtCheck entityResolution/Test/scalafmtCheck entityResolution/test`
- The dry run above
- `sha256sum` on the policy and gold files
- `ls` on `adjudications/`
- `git status --short`
- `sbt check`, with output in `target/b1-check.log`

TEST RESULTS:
- `sbt entityResolution/test` and `scalafmtCheck` (main and test) pass in the final state: Total 168, Failed 0, Errors 0, Passed 168.
- `sbt check` FAILED at `integrationTests / Test / scalafmtCheck`: "6 files must be formatted (/home/majorandres/scholarchain/tests)".
  - The files are `adversarial/ErLabelLeakageSpec.scala`, `contracts/ErLabelerQueueSpec.scala`, `integration/ErAdjudicationSpec.scala`, `integration/ErConflictNeverMergesSpec.scala`, `integration/ErFx.scala` and `integration/ErPolicyV2RulesSpec.scala`.
  - These belong to test-engineer and are in progress. The check stopped there, so the remaining integration tests did not run.
  - `sbt check` needs a rerun after test-engineer runs `scalafmt` on those files.

ASSUMPTIONS:
- The fixtures use realistic ID shapes (`dblp:homepages/...`, `doi:...`), because the wire reader rejects others.
- The ordering "review-queue pairs first" is the existing `BandSelector` rank. I relied on it for E9, and 120 is under 300.

RISKS:
- The worst-case estimate of 634786 against the 400000 bound, described above.
- The dry run takes about 8 minutes and about 3 GB on tier-main. The real run takes similar load time plus 300 calls.
- The Bash guard falsely blocked one command containing `grep -v "^\[info\] \(load|welcome|set\)"` (K2, the known `set` false positive). I reran without the grep. It is not a workaround for any rule.

MANUAL ACTION REQUIRED:
- The human runs the B2 command.
- Decide whether to accept the token-bound margin or raise it.
- test-engineer must format `tests/` so `sbt check` can pass.

BLOCKED-ON OWNER: none for my work. The `sbt check` gate is held by test-engineer (`tests/**`).
BLOCKED-ON EVIDENCE: `target/b1-check.log`, lines 6 to 14 (the 6 `tests/` files above).
NEXT GATE: test-engineer and domain-engineer finish. Rerun `sbt check` after their last change. Then the human runs B2, then wave 2 (B3 resolve with `--adjudications`, then evaluate).

Policy:
- `er-policy-v2` (the core default per P5-12); v1 stays frozen.
- Thresholds are unchanged: accept 0.90, reject 0.40.
- Prompt `prompt-v1`, model `claude-haiku-5-5`, effort `low`.
- Rates: $0.10 / $0.50 per million input / output tokens.
- Calls are limited by `--max 300`, `maxOutputTokens` 1024 and `SCHOLARCHAIN_LLM_MAX_TOKENS_PER_RUN=400000`.

Evaluation: not run in this wave. B3 has no resolve-with-cache output yet, and the real labels were not used in any test. Wave 2 will run it.

Representative errors: none yet (wave 2).
